package com.wodedianshi.tv;

import org.junit.Test;

import java.io.File;
import java.util.Collections;
import static org.junit.Assert.*;

public class VodSpiderQuickJsRuntimeTest {
    @Test public void closedStreamOwnerPredicateRejectsSessionGeneratorAndRuntime() {
        java.util.Set<String> closedSessions = Collections.singleton("session-7");
        java.util.Set<String> closedGenerators = Collections.singleton("generator-9");

        assertTrue(VodSpiderQuickJsRuntime.isStreamOwnerClosed(
                "session-7", "", closedSessions, closedGenerators, false));
        assertTrue(VodSpiderQuickJsRuntime.isStreamOwnerClosed(
                "", "generator-9", closedSessions, closedGenerators, false));
        assertTrue(VodSpiderQuickJsRuntime.isStreamOwnerClosed(
                "", "", Collections.<String>emptySet(), Collections.<String>emptySet(), true));
        assertFalse(VodSpiderQuickJsRuntime.isStreamOwnerClosed(
                "session-8", "generator-10", closedSessions, closedGenerators, false));
    }

    @Test public void recognizesOnlyRemoteJavascriptApis() {
        assertTrue(VodSpiderSessionManager.isQuickJsApi("https://example.invalid/spider.js"));
        assertTrue(VodSpiderSessionManager.isQuickJsApi("https://example.invalid/path/spider.js?v=2"));
        assertFalse(VodSpiderSessionManager.isQuickJsApi("csp_Demo"));
        assertFalse(VodSpiderSessionManager.isQuickJsApi("https://example.invalid/spider.py"));
        assertTrue(VodSpiderSessionManager.isQuickJsApi("./javascript/spider.js"));
    }

    @Test public void rewritesCatVodDefaultExportAndRemovesOnlyBuiltinImport() {
        String source = "import {Spider, page, link} from \"catvod\";"
                + "export default class Demo extends Spider { homeContent(){ return {list: []}; } }";
        String transformed = VodSpiderQuickJsRuntime.transformSource(source);
        assertFalse(transformed.contains("import {Spider"));
        assertTrue(transformed.contains("const {Spider,page,link}=globalThis.__mytvCatVod;"));
        assertTrue(transformed.contains("globalThis.__MyTVSpiderClass = class Demo extends Spider"));
    }

    @Test public void rewritesCatVodHelperImportsAndAliases() {
        String source = "import {Spider, net, local, js, htmlQuery, md5X as digest} from 'catvod';"
                + "export default class Demo extends Spider {}";
        String transformed = VodSpiderQuickJsRuntime.transformSource(source);
        assertTrue(transformed.contains("const {Spider,net,local,js,htmlQuery,md5X:digest}=globalThis.__mytvCatVod;"));
    }

    @Test public void acceptsCatVodProxyUrlImport() {
        String source = "import {Spider, proxyUrl} from 'catvod'; export default class Demo extends Spider {}";
        String transformed = VodSpiderQuickJsRuntime.transformSource(source);
        assertTrue(transformed.contains("const {Spider,proxyUrl}=globalThis.__mytvCatVod;"));
    }

    @Test public void rejectsUnsupportedCatVodImportsExplicitly() {
        try {
            VodSpiderQuickJsRuntime.transformSource("import {Spider, qrcode} from 'catvod'; export default class Demo {}");
            fail("unsupported host helpers must fail during import validation");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("尚不支持 catvod 导入项"));
        }
    }

    @Test public void CatVodPrototypeMethodsAreBoundToTheirSpiderInstance() {
        String binding = VodSpiderQuickJsRuntime.bindSpiderMethodsSource();
        assertTrue(binding.contains("Object.getPrototypeOf(__mytvBindTarget)"));
        assertTrue(binding.contains("Object.getOwnPropertyNames(__mytvProto)"));
        assertTrue(binding.contains("Object.getOwnPropertyDescriptor(__mytvProto,__mytvName)"));
        assertTrue(binding.contains("__mytvMethod.value.bind(__mytvBindTarget)"));
        assertTrue(binding.contains("Object.prototype.hasOwnProperty.call(__mytvBindTarget,__mytvName)"));
    }

    @Test public void getAndPostMergePerRequestHeadersWithSiteDefaults() {
        String prelude = VodSpiderQuickJsRuntime.prelude();
        assertTrue(prelude.contains("get:async(u,h={})=>await __mytv_get(u,JSON.stringify(Object.assign({},globalThis.__mytvDefaultHeaders,h||{})))"));
        assertTrue(prelude.contains("post:async(u,b,h={})=>await __mytv_post(u,b,JSON.stringify(Object.assign({},globalThis.__mytvDefaultHeaders,h||{})))"));
    }

    @Test public void downloadIsExposedForSiteAndSessionWithDefaultHeaders() {
        String prelude = VodSpiderQuickJsRuntime.prelude();
        assertTrue(prelude.contains("download:async(u,path,o={})=>__mytv_download('',u,path,JSON.stringify(__mytvNet.options(o)))"));
        assertTrue(prelude.contains("download:async(u,path,o={})=>{check();return __mytv_download(id,u,path,JSON.stringify(__mytvNet.options(o)));}"));
    }

    @Test public void downloadPathsAreRestrictedToAppCache() throws Exception {
        File root = new File("/tmp/mytv-cache");
        assertEquals(new File(root, "spider/movie.bin").getCanonicalFile(),
                VodSpiderQuickJsRuntime.resolveDownloadTarget(root, "spider/movie.bin"));
        try {
            VodSpiderQuickJsRuntime.resolveDownloadTarget(root, "../outside.bin");
            fail("path traversal must be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("escapes app cache"));
        }
        try {
            VodSpiderQuickJsRuntime.resolveDownloadTarget(root, "/tmp/outside.bin");
            fail("absolute paths must be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("must be relative"));
        }
    }

    @Test public void binaryReqDecodesBase64BridgePayloadIntoArrayBuffer() {
        String prelude = VodSpiderQuickJsRuntime.prelude();
        assertTrue(prelude.contains("r.encoding==='base64'"));
        assertTrue(prelude.contains("new Uint8Array((s.length*3>>2)-pad)"));
        assertTrue(prelude.contains("r.content=out.buffer"));
    }

    @Test public void persistentTtlCacheUsesPerSiteLocalStorageAndSupportsInvalidation() {
        String prelude = VodSpiderQuickJsRuntime.prelude();
        assertTrue(prelude.contains("__mytv_net_cache_v1:"));
        assertTrue(prelude.contains("if(o.persist)__mytvPersistentWrite(k,value,o.ttl)"));
        assertTrue(prelude.contains("const persisted=o.persist?__mytvPersistentRead(k):null"));
        assertTrue(prelude.contains("__mytvPersistentDelete(k)"));
        assertTrue(prelude.contains("o.ttl"));
        assertFalse(prelude.contains("persistent TTL cache is not yet supported"));
    }

    @Test public void ttlCacheExposesPeekAndSessionScopedCacheWithoutPersistence() {
        String prelude = VodSpiderQuickJsRuntime.prelude();
        assertTrue(prelude.contains("__mytvNet.peek=k=>"));
        assertTrue(prelude.contains("const cache=new Map(),loads=new Map(),epochs=new Map()"));
        assertTrue(prelude.contains("return {cached,peek:k=>"));
        assertTrue(prelude.contains("clearCache:k=>{if(k===undefined)"));
        assertTrue(prelude.contains("let closed=false,closePromise=null"));
        assertTrue(prelude.contains("close:()=>{if(!closePromise)closePromise=(async()=>{await __mytvGeneratorCloseSession(id);closed=true;"));
        assertTrue(prelude.contains("return closePromise;"));
    }

    @Test public void oneShotWebSocketIsAvailableForSiteAndSession() {
        String prelude = VodSpiderQuickJsRuntime.prelude();
        assertTrue(prelude.contains("ws:async(u,o={})=>JSON.parse(await __mytv_ws"));
        assertTrue(prelude.contains("ws:async(u,o={})=>{check();return JSON.parse(await __mytv_session_ws"));
    }

    @Test public void persistentWebSocketConnectSupportsSiteAndSessionLifecycle() {
        String prelude = VodSpiderQuickJsRuntime.prelude();
        assertTrue(prelude.contains("connect:(u,o,cb)=>__mytvConnect('',u,o,cb)"));
        assertTrue(prelude.contains("__mytv_session_connect(owner,id,u"));
        assertTrue(prelude.contains("globalThis.__mytvSocketEvent"));
        assertTrue(prelude.contains("entry.callback(entry.socket,event)"));
        assertTrue(prelude.contains("send:data=>"));
    }

    @Test public void sessionProvidesIsolatedCookieRequestAndCloseApi() {
        String prelude = VodSpiderQuickJsRuntime.prelude();
        assertTrue(prelude.contains("__mytv_session_create"));
        assertTrue(prelude.contains("__mytv_session_req"));
        assertTrue(prelude.contains("__mytv_session_cookie_get"));
        assertTrue(prelude.contains("__mytv_session_cookie_set"));
        assertTrue(prelude.contains("__mytv_session_close"));
        assertTrue(prelude.contains("close:()=>{if(!closed)"));
    }

    @Test public void openStreamExposesBoundedChunkReaderForSiteAndSession() {
        String prelude = VodSpiderQuickJsRuntime.prelude();
        assertTrue(prelude.contains("openStream:(u,o={})=>__mytvOpenStream('',u,o)"));
        assertTrue(prelude.contains("openStream:(u,o={})=>{check();return __mytvOpenStream(id,u,o);}"));
        assertTrue(prelude.contains("__mytv_stream_read"));
        assertTrue(prelude.contains("read:async(size=65536)"));
        assertTrue(prelude.contains("if(v.eof)"));
        assertTrue(prelude.contains("return __mytvDecodeBinary(v.content||'')"));
    }

    @Test public void proxyPreludeExposesCatVodProxyAndStreamingTuple() {
        String prelude = VodSpiderQuickJsRuntime.prelude();
        assertTrue(prelude.contains("stream:async(u,o={})"));
        assertTrue(prelude.contains("return {code:r.code,contentType:r.contentType,stream:r,headers:r.headers}"));
        assertTrue(prelude.contains("proxyUrl(params={},local=true)"));
        assertTrue(prelude.contains("globalThis.proxyUrl="));
        assertTrue(prelude.contains("proxyUrl:globalThis.proxyUrl"));
        assertTrue(prelude.contains("__mytvStreamId:r.id"));
    }

    @Test public void netStreamSupportsUrlPassthroughAndAsyncGeneratorBodies() {
        String prelude = VodSpiderQuickJsRuntime.prelude();
        assertTrue(prelude.contains("stream:async(u,o={})=>__mytvStream('',u,o)"));
        assertTrue(prelude.contains("input[Symbol.asyncIterator]"));
        assertTrue(prelude.contains("__mytvGeneratorId:id"));
        assertTrue(prelude.contains("contentType:'application/octet-stream'"));
    }

    @Test public void pendingStreamCancellationMatchesOnlyItsOwner() {
        assertTrue(VodSpiderQuickJsRuntime.belongsToPendingStreamOwner("", "gen-1", null, "gen-1"));
        assertTrue(VodSpiderQuickJsRuntime.belongsToPendingStreamOwner("session-1", "gen-1", "session-1", null));
        assertFalse(VodSpiderQuickJsRuntime.belongsToPendingStreamOwner("session-2", "gen-1", "session-1", null));
        assertFalse(VodSpiderQuickJsRuntime.belongsToPendingStreamOwner("session-1", "gen-2", null, "gen-1"));
        assertFalse(VodSpiderQuickJsRuntime.belongsToPendingStreamOwner("", "", "session-1", "gen-1"));
    }

    @Test public void sessionCleanupMatchesOnlyItsOwnStreams() {
        assertTrue(VodSpiderQuickJsRuntime.belongsToSession("session-1", "session-1"));
        assertFalse(VodSpiderQuickJsRuntime.belongsToSession("session-2", "session-1"));
        assertFalse(VodSpiderQuickJsRuntime.belongsToSession("", "session-1"));
        assertFalse(VodSpiderQuickJsRuntime.belongsToSession("session-1", null));
    }

    @Test public void sessionOwnedAsyncGeneratorsAreClosedWithTheirSession() {
        String prelude = VodSpiderQuickJsRuntime.prelude();
        assertTrue(prelude.contains("const __mytvGenerators=new Map(),__mytvGeneratorOwners=new Map()"));
        assertTrue(prelude.contains("if(owner)__mytvGeneratorOwners.set(id,owner)"));
        assertTrue(prelude.contains("__mytvGeneratorCloseSession(id)"));
        assertTrue(prelude.contains("const __mytvGeneratorCloseSession=async sid=>"));
        assertTrue(prelude.contains("__mytvGeneratorOwners.delete(gid)"));
    }

    @Test public void generatorCleanupMatchesOnlyItsOwnUpstreamStreams() {
        assertTrue(VodSpiderQuickJsRuntime.belongsToGenerator("gen-1", "gen-1"));
        assertFalse(VodSpiderQuickJsRuntime.belongsToGenerator("gen-2", "gen-1"));
        assertFalse(VodSpiderQuickJsRuntime.belongsToGenerator("", "gen-1"));
        assertFalse(VodSpiderQuickJsRuntime.belongsToGenerator("gen-1", null));
    }

    @Test public void boundedMapStopsDispatchAfterMapperFailure() {
        String prelude = VodSpiderQuickJsRuntime.prelude();
        assertTrue(prelude.contains("let next=0,failed=false"));
        assertTrue(prelude.contains("while(!failed)"));
        assertTrue(prelude.contains("failed=true;throw e"));
    }

    @Test public void preservesRelativeStaticImportsForNativeModuleLoader() {
        String transformed = VodSpiderQuickJsRuntime.transformSource(
                "import helper from './lib/helper.js'; export default class Demo { value(){ return helper(); } }");
        assertTrue(transformed.contains("import helper from './lib/helper.js'"));
        assertTrue(transformed.contains("globalThis.__MyTVSpiderClass = class Demo"));
    }

    @Test public void resolvesRelativeAndParentModulePathsAgainstImporter() {
        assertEquals("https://example.invalid/spider/lib/helper.js",
                VodSpiderQuickJsRuntime.resolveModuleName(
                        "https://example.invalid/spider/main.js", "./lib/helper.js"));
        assertEquals("https://example.invalid/shared/util.js",
                VodSpiderQuickJsRuntime.resolveModuleName(
                        "https://example.invalid/spider/main.js", "../shared/util.js"));
    }

    @Test public void rejectsBareAndNonHttpModuleSpecifiers() {
        try {
            VodSpiderQuickJsRuntime.resolveModuleName("https://example.invalid/main.js", "lodash");
            fail("bare package imports must not be fetched as URLs");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("裸模块依赖"));
        }
        try {
            VodSpiderQuickJsRuntime.resolveModuleName("https://example.invalid/main.js", "file:///etc/passwd");
            fail("local file modules must remain unavailable");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("HTTP(S)"));
        }
    }

    @Test public void decodesOptionalCatVodBooleanHooksAndMissingHookFallback() {
        assertTrue(VodSpiderQuickJsRuntime.decodeSpiderBoolean("true"));
        assertFalse(VodSpiderQuickJsRuntime.decodeSpiderBoolean("false"));
        assertTrue(VodSpiderQuickJsRuntime.decodeSpiderBoolean("1"));
        assertFalse(VodSpiderQuickJsRuntime.decodeSpiderBoolean("{}"));
        assertFalse(VodSpiderQuickJsRuntime.decodeSpiderBoolean(null));
    }

    @Test public void sharedRuntimeExposesCatVodDanmakuSubscription() throws Exception {
        java.lang.reflect.Method method = VodSpiderRuntime.class.getMethod("danmaku",
                String.class, java.util.function.Consumer.class);
        assertEquals(AutoCloseable.class, method.getReturnType());
        assertTrue(method.isDefault());
        String prelude = VodSpiderQuickJsRuntime.prelude();
        assertTrue(prelude.contains("__mytvDanmaku=new Map()"));
    }

    @Test public void decodesCatVodLiveContentTextWithoutJsonQuotes() {
        assertEquals("#EXTM3U\n#EXTINF:-1,Test", VodSpiderQuickJsRuntime.decodeSpiderString("\"#EXTM3U\\n#EXTINF:-1,Test\""));
        assertEquals("{\"groups\":[]}", VodSpiderQuickJsRuntime.decodeSpiderString("\"{\\\"groups\\\":[]}\""));
    }

    @Test public void decodesCatVodActionStringWithoutJsonQuotes() {
        assertEquals("{\"ok\":true}", VodSpiderQuickJsRuntime.decodeSpiderString("\"{\\\"ok\\\":true}\""));
        assertEquals("{}", VodSpiderQuickJsRuntime.decodeSpiderString("{}"));
        assertEquals("", VodSpiderQuickJsRuntime.decodeSpiderString(null));
    }

    @Test public void rejectsScriptsWithoutCatVodDefaultSpider() {
        try {
            VodSpiderQuickJsRuntime.transformSource("function notASpider() {}");
            fail("invalid Spider module must be rejected");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("export default class"));
        }
    }

    @Test public void exposesCatVodDialogImportAndInstanceHelper() {
        String transformed = VodSpiderQuickJsRuntime.transformSource(
                "import {Spider, dialog} from 'catvod'; export default class Demo extends Spider {}");
        assertTrue(transformed.contains("const {Spider,dialog}=globalThis.__mytvCatVod;"));
        String prelude = VodSpiderQuickJsRuntime.prelude();
        assertTrue(prelude.contains("globalThis.dialog=(options,callback)=>"));
        assertTrue(prelude.contains("this.dialog=globalThis.dialog"));
        assertTrue(prelude.contains("dialog:globalThis.dialog"));
    }

}
