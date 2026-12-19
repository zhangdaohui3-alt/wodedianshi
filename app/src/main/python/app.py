import importlib.util
import json
import os
import sys
import time
import threading
import http.cookiejar
from urllib.parse import urlsplit
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor


class _LockedCookieProcessor(urllib.request.HTTPCookieProcessor):
    """Serialize CookieJar mutation while leaving network I/O concurrent."""
    def __init__(self, cookie_jar, cookie_lock):
        super().__init__(cookie_jar)
        self.cookie_lock = cookie_lock

    def http_request(self, request):
        with self.cookie_lock:
            return super().http_request(request)

    https_request = http_request

    def http_response(self, request, response):
        with self.cookie_lock:
            return super().http_response(request, response)

    https_response = http_response


class _CookieJarResponse:
    """Minimal urllib response adapter for one URL-scoped Set-Cookie update."""
    def __init__(self, cookie):
        from email.message import Message
        self._headers = Message()
        self._headers.add_header("Set-Cookie", str(cookie))

    def info(self):
        return self._headers


class _JavaStreamResponse:
    """Python file-like facade over the cancellable Java OkHttp response."""
    def __init__(self, native):
        from email.message import Message
        self._native = native
        self._close_lock = threading.Lock()
        self._closed = False
        self._on_close = None
        self.code = int(native.statusCode)
        self.status = self.code
        self.url = str(native.finalUrl)
        self.headers = Message()
        for entry in native.headers.entrySet():
            name = str(entry.getKey())
            if name.lower() != "set-cookie":
                self.headers.add_header(name, str(entry.getValue()))
        # Keep the public response headers limited to the final response, while
        # retaining every redirect cookie with the URL that actually issued it.
        for cookie in native.setCookieHeaders:
            self.headers.add_header("Set-Cookie", str(cookie))
        self.cookie_updates = [
            (str(native.cookieUpdateUrls[index]), str(native.cookieUpdateHeaders[index]))
            for index in range(min(len(native.cookieUpdateUrls), len(native.cookieUpdateHeaders)))
        ]

    def read(self, size=-1):
        if size is not None:
            size = int(size)
            if size == 0:
                return b""
            if size < 0:
                size = -1
        if size is None or size < 0:
            chunks = []
            while True:
                chunk = self._native.read(65536)
                if not chunk:
                    break
                chunks.append(bytes(chunk))
            # CatVod's Python reader contract uses None as its EOF sentinel.
            # Returning b"" here makes generators that test "chunk is None"
            # yield empty chunks forever after the upstream stream ends.
            return b"".join(chunks) if chunks else None
        chunk = bytes(self._native.read(size))
        return chunk if chunk else None

    def close(self):
        with self._close_lock:
            if self._closed:
                return
            self._closed = True
        try:
            self._native.close()
        finally:
            callback = self._on_close
            self._on_close = None
            if callback is not None:
                callback()

    def __enter__(self):
        if self._closed:
            raise RuntimeError("Spider stream is closed")
        return self

    def __exit__(self, exc_type, exc_value, traceback):
        self.close()
        return False

    def info(self):
        return self.headers

    def getheader(self, name, default=None):
        return self.headers.get(name, default)

    def getcode(self):
        return self.code

    def geturl(self):
        return self.url


class Net:
    def __init__(self, headers=None, timeout=15, cookie_jar=None, cookie_lock=None):
        self.headers = dict(headers or {})
        self.timeout = max(1, min(30, int(timeout)))
        self.cookie_jar = cookie_jar or http.cookiejar.CookieJar()
        self.cookie_lock = cookie_lock or threading.RLock()
        self.opener = urllib.request.build_opener(
            _LockedCookieProcessor(self.cookie_jar, self.cookie_lock))
        self._closed = False
        self._closed_event = threading.Event()
        self._active_streams = set()
        self._opening_streams = set()
        self._streams_lock = threading.RLock()

    def session(self):
        # CatVod sessions are isolated: cookies and their mutation lock must
        # not be shared with the parent Spider or another session.
        return Net(self.headers, self.timeout)

    def _ensure_open(self):
        with self._streams_lock:
            if self._closed:
                raise RuntimeError("Spider network session is closed")

    def _forget_stream(self, response):
        with self._streams_lock:
            self._active_streams.discard(response)

    def close(self):
        with self._streams_lock:
            if self._closed:
                return
            self._closed = True
            self._closed_event.set()
            active = list(self._active_streams)
            opening = list(self._opening_streams)
            self._active_streams.clear()
            self._opening_streams.clear()
        for request_handle in opening:
            try:
                request_handle.cancel()
            except Exception:
                pass
        for response in active:
            try:
                response.close()
            except Exception:
                # One broken close must not prevent cancellation of other streams.
                pass

    def __enter__(self):
        self._ensure_open()
        return self

    def __exit__(self, exc_type, exc_value, traceback):
        self.close()
        return False

    def get(self, url, options=None):
        options = dict(options or {})
        options["method"] = "GET"
        return self.req(url, options)

    def post(self, url, options=None):
        options = dict(options or {})
        options["method"] = "POST"
        return self.req(url, options)

    def sleep(self, milliseconds):
        self._ensure_open()
        if isinstance(milliseconds, bool) or not isinstance(milliseconds, int) or milliseconds < 0:
            raise ValueError("sleep requires nonnegative integer milliseconds")
        if self._closed_event.wait(min(milliseconds, 30000) / 1000.0):
            raise RuntimeError("Spider network session is closed")

    @staticmethod
    def _worker_limit(value, item_count):
        if isinstance(value, bool):
            value = 4
        try:
            limit = int(value)
        except (TypeError, ValueError):
            limit = 4
        return max(1, min(16, limit, max(1, item_count)))

    def batch(self, requests, limit=4):
        """Run independent HTTP requests concurrently, preserving input order.

        Each item may be a URL string, (url, options) pair, or
        {"url": ..., "options": ...} mapping. Failed items are returned as
        structured errors, so one unavailable source does not discard others.
        """
        self._ensure_open()
        if not isinstance(requests, (list, tuple)):
            raise TypeError("net.batch expects a list or tuple")
        if len(requests) > 256:
            raise ValueError("net.batch is limited to 256 requests")
        def run(item):
            try:
                if isinstance(item, str):
                    url, options = item, None
                elif isinstance(item, (list, tuple)) and 1 <= len(item) <= 2:
                    url, options = item[0], item[1] if len(item) == 2 else None
                elif isinstance(item, dict):
                    url = item.get("url")
                    options = item.get("options", item.get("opt"))
                else:
                    raise TypeError("batch item must be a URL, pair, or request mapping")
                if not isinstance(url, str) or not url.strip():
                    raise ValueError("batch request URL is required")
                return self.req(url, options)
            except Exception as error:
                return {"code": 0, "url": "", "headers": {}, "content": b"",
                        "text": "", "error": str(error)}
        workers = self._worker_limit(limit, len(requests))
        with ThreadPoolExecutor(max_workers=workers, thread_name_prefix="mytv-spider-net") as pool:
            return list(pool.map(run, requests))

    def map(self, items, mapper, limit=4):
        """Apply mapper concurrently while preserving item order."""
        self._ensure_open()
        if not isinstance(items, (list, tuple)):
            raise TypeError("net.map expects a list or tuple")
        if len(items) > 256:
            raise ValueError("net.map is limited to 256 items")
        if not callable(mapper):
            raise TypeError("net.map mapper must be callable")
        workers = self._worker_limit(limit, len(items))
        with ThreadPoolExecutor(max_workers=workers, thread_name_prefix="mytv-spider-map") as pool:
            return list(pool.map(mapper, items))

    def getUserAgent(self):
        return self.headers.get("User-Agent", "MyTV-PythonSpider/5.50")

    def download(self, url, path, options=None):
        response = self.req(url, options)
        with open(path, "wb") as output:
            output.write(response["content"])
        return path

    def openStream(self, url, options=None):
        """Open a cancellable host-owned HTTP response for media proxying.

        The Java StreamResponse owns the OkHttp Call. Closing this Python
        wrapper invokes Call.cancel(), including while a read is blocked.
        """
        self._ensure_open()
        options = dict(options or {})
        headers = dict(self.headers)
        headers.update(options.get("headers") or {})
        method = str(options.get("method") or "GET").upper()
        if method not in ("GET", "POST"):
            raise ValueError("openStream supports GET and POST only")
        data = options.get("data")
        if isinstance(data, str):
            data = data.encode("utf-8")
        elif isinstance(data, bytearray):
            data = bytes(data)
        elif data is not None and not isinstance(data, bytes):
            raise TypeError("openStream data must be text or bytes")

        # Preserve the per-Spider CookieJar without routing media bytes through urllib.
        cookie_request = urllib.request.Request(url)
        with self.cookie_lock:
            self.cookie_jar.add_cookie_header(cookie_request)
        cookie = cookie_request.get_header("Cookie")
        if cookie and not any(name.lower() == "cookie" for name in headers):
            headers["Cookie"] = cookie

        # Chaquopy exposes the host HTTP capability as ordinary Java classes.
        from java.util import HashMap
        from com.wodedianshi.tv import VodSpiderHttpClient
        java_headers = HashMap()
        for name, value in headers.items():
            java_headers.put(str(name), str(value))
        timeout_option = options.get("timeout")
        # CatVod HTTP options express timeout in milliseconds. Only the
        # Net constructor's site default is stored in seconds.
        timeout_ms = (self.timeout * 1000 if timeout_option is None
                      else max(500, min(15000, int(timeout_option))))
        request_handle = VodSpiderHttpClient.newStreamRequestHandle()
        with self._streams_lock:
            if self._closed:
                raise RuntimeError("Spider network session is closed")
            self._opening_streams.add(request_handle)
        native = None
        try:
            native = VodSpiderHttpClient.openStreamFollowingRedirects(
                url, method, java_headers, data, None, timeout_ms, request_handle)
            response = _JavaStreamResponse(native)
            # Redirects may set cookies on intermediate hosts before the final CDN
            # response. Persist each cookie against its issuing URL so CookieJar keeps
            # domain/path scope correct for later requests from this Spider.
            with self.cookie_lock:
                for cookie_url, cookie_value in response.cookie_updates:
                    cookie_request = urllib.request.Request(cookie_url)
                    self.cookie_jar.extract_cookies(
                        _CookieJarResponse(cookie_value), cookie_request)
            with self._streams_lock:
                if self._closed:
                    raise RuntimeError("Spider network session is closed")
                response._on_close = lambda response=response: self._forget_stream(response)
                self._active_streams.add(response)
            return response
        except BaseException:
            # If Java failed before returning a response (including an Error),
            # the pending handle still owns the in-flight Call and must cancel it.
            try:
                request_handle.cancel()
            except Exception:
                pass
            # Ownership transfers only after adapter construction and cookie
            # persistence both succeed. Never leak an already-open OkHttp Call.
            if native is not None:
                try:
                    native.close()
                except Exception:
                    pass
            raise
        finally:
            with self._streams_lock:
                self._opening_streams.discard(request_handle)

    def req(self, url, options=None):
        self._ensure_open()
        options = dict(options or {})
        headers = dict(self.headers)
        headers.update(options.get("headers") or {})
        method = str(options.get("method") or "GET").upper()
        data = options.get("data")
        if isinstance(data, str):
            data = data.encode("utf-8")
        elif isinstance(data, bytearray):
            data = bytes(data)

        # Buffered CatVod requests use the same cancellable OkHttp transport as
        # media streams. This covers req/get/post/json/batch while waiting for
        # headers and while consuming a bounded response body.
        supported_methods = ("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS")
        if method in supported_methods and (data is None or isinstance(data, bytes)):
            from java.util import HashMap
            from com.wodedianshi.tv import VodSpiderHttpClient

            cookie_request = urllib.request.Request(url)
            with self.cookie_lock:
                self.cookie_jar.add_cookie_header(cookie_request)
            cookie = cookie_request.get_header("Cookie")
            if cookie and not any(name.lower() == "cookie" for name in headers):
                headers["Cookie"] = cookie
            java_headers = HashMap()
            for name, value in headers.items():
                java_headers.put(str(name), str(value))

            timeout = max(1, min(30, int(options.get("timeout", self.timeout))))
            request_handle = VodSpiderHttpClient.newStreamRequestHandle()
            with self._streams_lock:
                if self._closed:
                    raise RuntimeError("Spider network session is closed")
                self._opening_streams.add(request_handle)

            native = None
            response = None
            try:
                native = VodSpiderHttpClient.openStreamFollowingRedirects(
                    url, method, java_headers, data, None, timeout * 1000, request_handle)
                response = _JavaStreamResponse(native)
                with self.cookie_lock:
                    for cookie_url, cookie_value in response.cookie_updates:
                        cookie_request = urllib.request.Request(cookie_url)
                        self.cookie_jar.extract_cookies(
                            _CookieJarResponse(cookie_value), cookie_request)
                with self._streams_lock:
                    if self._closed:
                        raise RuntimeError("Spider network session is closed")
                    response._on_close = lambda response=response: self._forget_stream(response)
                    self._active_streams.add(response)

                body = bytearray()
                while True:
                    self._ensure_open()
                    chunk = response.read(65536)
                    self._ensure_open()
                    if chunk is None:
                        break
                    body.extend(chunk)
                    if len(body) > 8 * 1024 * 1024:
                        raise ValueError("Spider response exceeds 8 MiB")
                content = bytes(body)
                return {
                    "code": response.code,
                    "url": response.geturl(),
                    "headers": dict(response.headers.items()),
                    "content": content,
                    "text": content.decode("utf-8", errors="replace"),
                }
            finally:
                if response is not None:
                    response.close()
                elif native is not None:
                    try:
                        native.close()
                    except Exception:
                        pass
                else:
                    try:
                        request_handle.cancel()
                    except Exception:
                        pass
                with self._streams_lock:
                    self._opening_streams.discard(request_handle)

        # Retain urllib compatibility for uncommon custom methods or streaming
        # request bodies which cannot be represented by the byte-array host API.
        self._ensure_open()
        request = urllib.request.Request(url, data=data, headers=headers, method=method)
        timeout = max(1, min(30, int(options.get("timeout", self.timeout))))
        try:
            response = self.opener.open(request, timeout=timeout)
        except urllib.error.HTTPError as error:
            response = error
        try:
            body = response.read(8 * 1024 * 1024 + 1)
            if len(body) > 8 * 1024 * 1024:
                raise ValueError("Spider response exceeds 8 MiB")
            self._ensure_open()
            return {
                "code": int(response.code),
                "url": response.geturl(),
                "headers": dict(response.headers.items()),
                "content": body,
                "text": body.decode("utf-8", errors="replace"),
            }
        finally:
            response.close()

    def json(self, url, options=None):
        result = self.req(url, options)
        return json.loads(result["text"])

    def getCookie(self, url):
        request = urllib.request.Request(url)
        with self.cookie_lock:
            self.cookie_jar.add_cookie_header(request)
        return request.get_header("Cookie", "")

    def setCookie(self, url, cookie):
        parsed = urlsplit(url)
        if not parsed.hostname or not isinstance(cookie, str) or "=" not in cookie:
            raise ValueError("setCookie requires an HTTP URL and name=value cookie")
        pair = cookie.split(";", 1)[0].strip()
        name, value = pair.split("=", 1)
        if not name:
            raise ValueError("cookie name is empty")
        item = http.cookiejar.Cookie(
            version=0, name=name.strip(), value=value.strip(), port=None,
            port_specified=False, domain=parsed.hostname, domain_specified=False,
            domain_initial_dot=False, path=parsed.path or "/", path_specified=True,
            secure=parsed.scheme == "https", expires=None, discard=True,
            comment=None, comment_url=None, rest={}, rfc2109=False)
        with self.cookie_lock:
            self.cookie_jar.set_cookie(item)


class Local:
    def __init__(self):
        self.values = {}

    def get(self, key, default=None):
        return self.values.get(key, default)

    def set(self, key, value):
        self.values[str(key)] = value

    def delete(self, key):
        self.values.pop(str(key), None)


def create(path, site_key, extend, headers_json, timeout):
    path = os.path.realpath(path)
    if not os.path.isfile(path) or not path.endswith(".py"):
        raise ValueError("Python Spider must be a local .py file")
    parent = os.path.dirname(path)
    if parent not in sys.path:
        sys.path.insert(0, parent)
    module_name = "_mytv_spider_" + str(abs(hash((path, site_key))))
    spec = importlib.util.spec_from_file_location(module_name, path)
    if spec is None or spec.loader is None:
        raise ImportError("Unable to load Python Spider module")
    module = importlib.util.module_from_spec(spec)
    sys.modules[module_name] = module
    spec.loader.exec_module(module)
    spider_type = getattr(module, "Spider", None)
    if spider_type is None or not callable(spider_type):
        raise TypeError("Python Spider module must export class Spider")
    spider = spider_type()
    spider._mytv_module_name = module_name
    spider.siteKey = site_key
    spider.net = Net(json.loads(headers_json), timeout)
    spider.local = Local()
    spider.init(extend or "")
    return spider


def _json_result(value):
    if not isinstance(value, (dict, list)):
        raise TypeError("CatVod Python data entrypoints must return dict or list")
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"), allow_nan=False)


def homeContent(spider, filter):
    return _json_result(spider.homeContent(bool(filter)))


def homeVideoContent(spider):
    return _json_result(spider.homeVideoContent())


def categoryContent(spider, tid, page, filter, extend):
    return _json_result(spider.categoryContent(tid, page, bool(filter), json.loads(extend)))


def detailContent(spider, ids):
    return _json_result(spider.detailContent(json.loads(ids)))


def searchContent(spider, key, quick, page):
    return _json_result(spider.searchContent(key, bool(quick), page))


def playerContent(spider, flag, episode_id, vip_flags):
    return _json_result(spider.playerContent(flag, episode_id, json.loads(vip_flags)))


def action(spider, action_value):
    return _json_result(spider.action(action_value))


def liveContent(spider, url):
    value = spider.liveContent(url)
    return value if isinstance(value, str) else _json_result(value)


def manualVideoCheck(spider):
    value = spider.manualVideoCheck()
    if not isinstance(value, bool):
        raise TypeError("manualVideoCheck must return bool")
    return value


def isVideoFormat(spider, url):
    value = spider.isVideoFormat(url)
    if not isinstance(value, bool):
        raise TypeError("isVideoFormat must return bool")
    return value


def proxy(spider, params_json):
    value = spider.proxy(json.loads(params_json))
    if not isinstance(value, (list, tuple)) or len(value) not in (3, 4):
        raise TypeError("proxy must return [status, mime, body, optional headers]")
    status, mime, body = value[:3]
    if isinstance(status, bool) or not isinstance(status, int) or not 100 <= status <= 599:
        raise ValueError("proxy status must be an HTTP status integer")
    if not isinstance(mime, str) or not mime:
        raise TypeError("proxy MIME must be a nonempty string")
    if not isinstance(body, (str, bytes, bytearray)) and not (
            callable(getattr(body, "read", None)) and callable(getattr(body, "close", None))):
        raise TypeError("proxy body must be text, bytes or a readable/closable stream")
    headers = value[3] if len(value) == 4 else {}
    if not isinstance(headers, dict):
        raise TypeError("proxy headers must be a dict")
    is_stream = not isinstance(body, (str, bytes, bytearray))
    return [status, mime, body, headers, is_stream]


def destroy(spider):
    module_name = getattr(spider, "_mytv_module_name", None)
    try:
        spider.destroy()
    finally:
        if module_name:
            sys.modules.pop(module_name, None)


def danmaku(spider, episode_id, emitter):
    stop = spider.danmaku(episode_id, lambda item: emitter.emit(
        json.dumps(item, ensure_ascii=False, separators=(",", ":"), allow_nan=False)))
    if not callable(stop):
        raise TypeError("danmaku must return a stop function")
    return stop
