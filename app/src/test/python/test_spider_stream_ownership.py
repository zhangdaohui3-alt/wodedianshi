import sys
import types
import threading
import unittest
from unittest.mock import patch

from app import Net, _JavaStreamResponse


class _EntryMap:
    def __init__(self, fail=False):
        self.fail = fail

    def entrySet(self):
        if self.fail:
            raise RuntimeError("simulated response-header adaptation failure")
        return []


class _NativeStream:
    def __init__(self, fail_headers=False, cookie_updates=None):
        self.statusCode = 206
        self.finalUrl = "https://cdn.example/video.mp4"
        self.headers = _EntryMap(fail_headers)
        self.setCookieHeaders = []
        self.cookieUpdateUrls = [row[0] for row in (cookie_updates or [])]
        self.cookieUpdateHeaders = [row[1] for row in (cookie_updates or [])]
        self.read_calls = []
        self.read_values = [b"chunk", b""]
        self.closed = False

    def read(self, size):
        self.read_calls.append(size)
        if self.read_values:
            return self.read_values.pop(0)
        return b""

    def close(self):
        self.closed = True


def _java_modules(native, calls=None, request_handles=None, open_started=None):
    java = types.ModuleType("java")
    java.__path__ = []
    java_util = types.ModuleType("java.util")

    class HashMap(dict):
        def put(self, key, value):
            self[key] = value

    java_util.HashMap = HashMap
    java.util = java_util

    com = types.ModuleType("com")
    com.__path__ = []
    wodedianshi = types.ModuleType("com.wodedianshi")
    wodedianshi.__path__ = []
    tv = types.ModuleType("com.wodedianshi.tv")

    class _RequestHandle:
        def __init__(self):
            self.cancelled = False

        def cancel(self):
            self.cancelled = True
            if open_started is not None:
                open_started.set()

    class VodSpiderHttpClient:
        @staticmethod
        def newStreamRequestHandle():
            handle = _RequestHandle()
            if request_handles is not None:
                request_handles.append(handle)
            return handle

        @staticmethod
        def openStreamFollowingRedirects(*args):
            if calls is not None:
                calls.append(args)
            handle = args[-1]
            if open_started is not None:
                open_started.set()
                # Wait until the test closes the owning Session.
                import time
                for _ in range(200):
                    if handle.cancelled:
                        raise RuntimeError("request cancelled")
                    time.sleep(0.005)
            if handle.cancelled:
                raise RuntimeError("request cancelled")
            return native

    tv.VodSpiderHttpClient = VodSpiderHttpClient
    wodedianshi.tv = tv
    com.wodedianshi = wodedianshi
    return {
        "java": java,
        "java.util": java_util,
        "com": com,
        "com.wodedianshi": wodedianshi,
        "com.wodedianshi.tv": tv,
    }


class _FailingCookieJar:
    def add_cookie_header(self, request):
        return None

    def extract_cookies(self, response, request):
        raise RuntimeError("simulated cookie persistence failure")


class PythonSpiderStreamOwnershipTest(unittest.TestCase):
    def test_closed_session_rejects_new_buffered_http_requests(self):
        session = Net().session()
        session.close()
        operations = (
            lambda: session.req("https://origin.example/api"),
            lambda: session.get("https://origin.example/api"),
            lambda: session.post("https://origin.example/api"),
            lambda: session.json("https://origin.example/api"),
            lambda: session.batch(["https://origin.example/api"]),
        )

        for operation in operations:
            with self.subTest(operation=operation):
                with self.assertRaisesRegex(RuntimeError, "session is closed"):
                    operation()

    def test_closed_session_rejects_new_map_work(self):
        session = Net().session()
        session.close()

        with self.assertRaisesRegex(RuntimeError, "session is closed"):
            session.map([1, 2], lambda item: item)

    def test_session_close_interrupts_sleep_wait(self):
        session = Net().session()
        started = threading.Event()
        failures = []

        def wait_in_session():
            started.set()
            try:
                session.sleep(30000)
            except Exception as error:
                failures.append(error)

        worker = threading.Thread(target=wait_in_session, daemon=True)
        worker.start()
        self.assertTrue(started.wait(2), "sleep worker did not start")
        session.close()
        worker.join(2)

        self.assertFalse(worker.is_alive(), "closing Session must interrupt sleep")
        self.assertEqual(1, len(failures))
        self.assertRegex(str(failures[0]), "session is closed")

    def test_session_uses_an_independent_cookie_jar_and_lock(self):
        parent = Net()
        child = parent.session()

        self.assertIsNot(parent.cookie_jar, child.cookie_jar)
        self.assertIsNot(parent.cookie_lock, child.cookie_lock)
        self.assertIsNot(parent.opener, child.opener)

    def test_session_close_cancels_all_open_streams(self):
        native = _NativeStream()
        modules = _java_modules(native)
        session = Net().session()

        with patch.dict(sys.modules, modules):
            response = session.openStream("https://origin.example/video.mp4")
            self.assertIn(response, session._active_streams)
            session.close()

        self.assertTrue(native.closed)
        self.assertEqual(set(), session._active_streams)

    def test_session_close_cancels_request_waiting_for_response_headers(self):
        native = _NativeStream()
        handles = []
        open_started = threading.Event()
        modules = _java_modules(native, request_handles=handles, open_started=open_started)
        session = Net().session()
        failures = []

        def open_stream():
            try:
                session.openStream("https://origin.example/slow-headers.mp4")
            except Exception as error:
                failures.append(error)

        with patch.dict(sys.modules, modules):
            worker = threading.Thread(target=open_stream, daemon=True)
            worker.start()
            self.assertTrue(open_started.wait(2), "request did not start")
            session.close()
            worker.join(2)

        self.assertFalse(worker.is_alive(), "closing Session must cancel the pending open")
        self.assertEqual(1, len(handles))
        self.assertTrue(handles[0].cancelled)
        self.assertEqual(1, len(failures))
        self.assertRegex(str(failures[0]), "cancelled")
        self.assertFalse(native.closed)

    def test_session_close_cancels_buffered_request_waiting_for_response_headers(self):
        native = _NativeStream()
        handles = []
        open_started = threading.Event()
        modules = _java_modules(native, request_handles=handles, open_started=open_started)
        session = Net().session()
        failures = []

        def buffered_request():
            try:
                session.get("https://origin.example/slow-api")
            except Exception as error:
                failures.append(error)

        with patch.dict(sys.modules, modules):
            worker = threading.Thread(target=buffered_request, daemon=True)
            worker.start()
            self.assertTrue(open_started.wait(2), "buffered request did not start")
            session.close()
            worker.join(2)

        self.assertFalse(worker.is_alive(), "Session.close must cancel a pending buffered request")
        self.assertEqual(1, len(handles))
        self.assertTrue(handles[0].cancelled)
        self.assertEqual(1, len(failures))
        self.assertRegex(str(failures[0]), "cancelled")

    def test_session_close_cancels_buffered_request_while_reading_body(self):
        class BlockingNative(_NativeStream):
            def __init__(self):
                super().__init__()
                self.read_started = threading.Event()
                self.closed_event = threading.Event()

            def read(self, size):
                self.read_started.set()
                self.closed_event.wait(2)
                return b""

            def close(self):
                self.closed = True
                self.closed_event.set()

        native = BlockingNative()
        modules = _java_modules(native)
        session = Net().session()
        failures = []

        def buffered_request():
            try:
                session.get("https://origin.example/slow-body")
            except Exception as error:
                failures.append(error)

        with patch.dict(sys.modules, modules):
            worker = threading.Thread(target=buffered_request, daemon=True)
            worker.start()
            self.assertTrue(native.read_started.wait(2), "buffered response body read did not start")
            session.close()
            worker.join(2)

        self.assertFalse(worker.is_alive(), "Session.close must interrupt a blocked buffered body read")
        self.assertTrue(native.closed)
        self.assertEqual(1, len(failures))
        self.assertRegex(str(failures[0]), "session is closed")

    def test_buffered_request_uses_host_transport_and_preserves_request_data(self):
        native = _NativeStream()
        calls = []
        modules = _java_modules(native, calls)
        session = Net(headers={"User-Agent": "SpiderTest/1"})

        with patch.dict(sys.modules, modules):
            result = session.post("https://origin.example/api", {
                "headers": {"Referer": "https://origin.example/detail"},
                "data": "token=abc",
                "timeout": 9,
            })

        self.assertEqual(206, result["code"])
        self.assertEqual("chunk", result["text"])
        self.assertEqual("POST", calls[0][1])
        self.assertEqual("token=abc", bytes(calls[0][3]).decode("utf-8"))
        self.assertEqual("https://origin.example/detail", calls[0][2]["Referer"])
        self.assertEqual(9000, calls[0][-2])
        self.assertTrue(native.closed)

    def test_session_context_manager_closes_open_streams(self):
        native = _NativeStream()
        modules = _java_modules(native)
        session = Net().session()

        with patch.dict(sys.modules, modules):
            with session as active:
                active.openStream("https://origin.example/video.mp4")

        self.assertTrue(native.closed)

    def test_closed_session_rejects_new_streams(self):
        session = Net().session()
        session.close()

        with self.assertRaisesRegex(RuntimeError, "session is closed"):
            session.openStream("https://origin.example/video.mp4")

    def test_session_cookie_updates_do_not_leak_to_parent(self):
        from http.cookiejar import Cookie

        parent = Net()
        child = parent.session()
        cookie = Cookie(
            version=0, name="sid", value="child-only", port=None,
            port_specified=False, domain="cdn.example", domain_specified=True,
            domain_initial_dot=False, path="/", path_specified=True,
            secure=False, expires=None, discard=True, comment=None,
            comment_url=None, rest={}, rfc2109=False)
        child.cookie_jar.set_cookie(cookie)

        self.assertIsNone(parent.cookie_jar._cookies.get("cdn.example"))
        self.assertEqual("child-only",
                         child.cookie_jar._cookies["cdn.example"]["/"]["sid"].value)

    def test_zero_length_read_returns_empty_without_touching_native_stream(self):
        native = _NativeStream()
        response = _JavaStreamResponse(native)

        self.assertEqual(b"", response.read(0))
        self.assertEqual([], native.read_calls)

    def test_stream_context_manager_closes_native_response(self):
        native = _NativeStream()
        with _JavaStreamResponse(native) as response:
            self.assertEqual(206, response.code)
            self.assertFalse(native.closed)

        self.assertTrue(native.closed)

    def test_bounded_read_returns_none_at_eof(self):
        native = _NativeStream()
        response = _JavaStreamResponse(native)

        self.assertEqual(b"chunk", response.read(64))
        self.assertIsNone(response.read(64))

    def test_unbounded_read_returns_none_when_stream_is_empty(self):
        native = _NativeStream()
        native.read_values = [b""]
        response = _JavaStreamResponse(native)

        self.assertIsNone(response.read())

    def test_open_stream_timeout_option_uses_milliseconds(self):
        native = _NativeStream()
        calls = []
        modules = _java_modules(native, calls)

        with patch.dict(sys.modules, modules):
            response = Net(timeout=15).openStream(
                "https://origin.example/video.mp4", {"timeout": 5000})
            response.close()

        self.assertEqual(5000, calls[0][-2])

    def test_open_stream_default_timeout_converts_site_seconds(self):
        native = _NativeStream()
        calls = []
        modules = _java_modules(native, calls)

        with patch.dict(sys.modules, modules):
            response = Net(timeout=7).openStream("https://origin.example/video.mp4")
            response.close()

        self.assertEqual(7000, calls[0][-2])

    def test_open_stream_closes_native_call_when_response_adapter_fails(self):
        native = _NativeStream(fail_headers=True)
        modules = _java_modules(native)

        with patch.dict(sys.modules, modules):
            with self.assertRaisesRegex(RuntimeError, "response-header adaptation"):
                Net().openStream("https://origin.example/video.mp4")

        self.assertTrue(native.closed)

    def test_open_stream_closes_native_call_when_cookie_persistence_fails(self):
        native = _NativeStream(cookie_updates=[
            ("https://origin.example/video.mp4", "sid=abc; Path=/")
        ])
        modules = _java_modules(native)
        net = Net(cookie_jar=_FailingCookieJar())

        with patch.dict(sys.modules, modules):
            with self.assertRaisesRegex(RuntimeError, "cookie persistence"):
                net.openStream("https://origin.example/video.mp4")

        self.assertTrue(native.closed)


if __name__ == "__main__":
    unittest.main()
