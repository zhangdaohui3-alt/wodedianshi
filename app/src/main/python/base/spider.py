import json
from urllib.parse import urlencode


class Spider:
    def __init__(self):
        self.siteKey = ""
        self.extend = ""
        self.net = None
        self.local = None

    def init(self, extend=""):
        self.extend = extend or ""

    def homeContent(self, filter):
        return {"class": []}

    def homeVideoContent(self):
        return {"list": []}

    def categoryContent(self, tid, pg, filter, extend):
        return {"list": []}

    def detailContent(self, ids):
        return {"list": []}

    def searchContent(self, key, quick, pg="1"):
        return {"list": []}

    def playerContent(self, flag, id, vipFlags):
        return {}

    def liveContent(self, url):
        return ""

    def proxy(self, params):
        return [404, "text/plain", ""]

    def isVideoFormat(self, url):
        return False

    def manualVideoCheck(self):
        return False

    def action(self, action):
        return {}

    def danmaku(self, id, emit):
        raise NotImplementedError("Spider does not support danmaku")

    def destroy(self):
        pass

    def proxyUrl(self, params=None, local=True):
        params = {} if params is None else params
        if not isinstance(params, dict) or any(not isinstance(k, str) or not isinstance(v, str) for k, v in params.items()):
            raise TypeError("proxyUrl requires a string-to-string dict")
        if "do" in params or "siteKey" in params:
            raise ValueError("reserved proxy parameter")
        from com.wodedianshi.tv import VodSpiderJavaRuntime
        base = VodSpiderJavaRuntime.getProxyBaseUrl(self.siteKey, bool(local))
        return base + ("&" if "?" in base else "?") + urlencode({"do": "py", "siteKey": self.siteKey, **params})

    @staticmethod
    def page(items, pg, limit, total=None):
        pg = max(1, int(pg))
        if isinstance(limit, bool) or not isinstance(limit, int) or limit < 1:
            raise ValueError("page limit must be positive")
        if total is None:
            total = len(items)
            items = items[(pg - 1) * limit: pg * limit]
        return {"list": items, "page": pg, "pagecount": max(1, (int(total) + limit - 1) // limit),
                "limit": limit, "total": int(total)}

    @staticmethod
    def link(name, target):
        if not isinstance(target, dict):
            raise TypeError("link target must be a dict")
        value = json.dumps(target, ensure_ascii=False, separators=(",", ":"), allow_nan=False)
        return f"[a=cr:{value}/]{name!s}[/a]"
