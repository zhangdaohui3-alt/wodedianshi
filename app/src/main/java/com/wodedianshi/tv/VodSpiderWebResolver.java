package com.wodedianshi.tv;

import android.app.Activity;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.view.View;
import android.view.ViewGroup;

import java.io.IOException;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/** Bounded hidden-WebView media request sniffer compatible with TVBox type-0 parsers. */
public final class VodSpiderWebResolver {
    private static final Pattern SNIFFER=Pattern.compile(
            "https?://[^\\s]{12,}\\.(?:m3u8|mp4|mkv|flv|mp3|m4a|aac|mpd)(?:\\?.*)?|https?://.*?video/tos[^\\s]*|rtmp:[^\\s]+");
    private static final String BLANK="about:blank";

    private VodSpiderWebResolver(){}

    public static VodSpiderParserResolver.Resolved resolve(
            Activity activity,String pageUrl,Map<String,String> pageHeaders,String click,
            List<VodSpiderSiteConfig.SniffRule> rules,int timeoutSeconds,
            VodSpiderRuntime runtime) throws Exception {
        if(activity==null||activity.isFinishing()||activity.isDestroyed())
            throw new IOException("网页解析需要可用的前台Activity");
        if(!isHttpUrl(pageUrl))throw new IllegalArgumentException("网页解析地址必须是HTTP(S)");
        final long timeoutMs=Math.min(30000L,Math.max(1000L,timeoutSeconds*1000L));
        final CountDownLatch finished=new CountDownLatch(1);
        final AtomicReference<VodSpiderParserResolver.Resolved> resolved=new AtomicReference<>();
        final AtomicReference<Throwable> failure=new AtomicReference<>();
        final AtomicReference<WebView> webViewRef=new AtomicReference<>();
        final AtomicBoolean done=new AtomicBoolean();
        final Handler main=new Handler(Looper.getMainLooper());

        Runnable cleanup=()->{
            WebView view=webViewRef.getAndSet(null);
            if(view==null)return;
            try{view.stopLoading();}catch(Throwable ignored){}
            try{view.loadUrl(BLANK);}catch(Throwable ignored){}
            try{
                if(view.getParent() instanceof ViewGroup)((ViewGroup)view.getParent()).removeView(view);
            }catch(Throwable ignored){}
            try{view.removeAllViews();}catch(Throwable ignored){}
            try{view.destroy();}catch(Throwable ignored){}
        };
        java.util.function.Consumer<Throwable> fail=error->{
            if(done.compareAndSet(false,true)){
                failure.set(error==null?new IOException("网页解析失败"):error);
                finished.countDown();
                main.post(cleanup);
            }
        };
        java.util.function.Consumer<VodSpiderParserResolver.Resolved> succeed=media->{
            if(done.compareAndSet(false,true)){
                resolved.set(media);
                finished.countDown();
                main.post(cleanup);
            }
        };

        main.post(()->{
            if(done.get())return;
            WebView view=null;
            try{
                if(activity.isFinishing()||activity.isDestroyed())
                    throw new IOException("网页解析页面已退出");
                view=new WebView(activity);
                webViewRef.set(view);
                view.setBackgroundColor(Color.TRANSPARENT);
                view.setAlpha(0f);
                view.setFocusable(false);
                view.setFocusableInTouchMode(false);
                WebSettings settings=view.getSettings();
                settings.setJavaScriptEnabled(true);
                settings.setDomStorageEnabled(true);
                settings.setDatabaseEnabled(true);
                settings.setMediaPlaybackRequiresUserGesture(false);
                settings.setJavaScriptCanOpenWindowsAutomatically(false);
                settings.setAllowFileAccess(false);
                settings.setAllowContentAccess(false);
                settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
                String userAgent=header(pageHeaders,"User-Agent");
                if(!userAgent.isEmpty())settings.setUserAgentString(userAgent);
                CookieManager cookies=CookieManager.getInstance();
                cookies.setAcceptCookie(true);
                cookies.setAcceptThirdPartyCookies(view,true);
                String cookie=header(pageHeaders,"Cookie");
                if(!cookie.isEmpty()){
                    cookies.setCookie(pageUrl,cookie);
                    cookies.flush();
                }
                View content=activity.findViewById(android.R.id.content);
                if(!(content instanceof ViewGroup))throw new IOException("无法挂载隐藏网页解析视图");
                ((ViewGroup)content).addView(view,new ViewGroup.LayoutParams(1,1));

                List<String> scripts=sniffScripts(pageUrl,rules,click);
                AtomicBoolean scriptsStarted=new AtomicBoolean();
                view.setWebViewClient(new WebViewClient(){
                    @Override public android.webkit.WebResourceResponse shouldInterceptRequest(
                            WebView web,WebResourceRequest request){
                        if(done.get())return super.shouldInterceptRequest(web,request);
                        String candidate=request.getUrl()==null?"":request.getUrl().toString();
                        if(candidate.isEmpty()||!isMediaRequest(candidate,rules,runtime))
                            return super.shouldInterceptRequest(web,request);
                        Map<String,String> intercepted=request.getRequestHeaders();
                        Map<String,String> mediaHeaders=hitHeaders(intercepted,pageHeaders,pageUrl);
                        succeed.accept(new VodSpiderParserResolver.Resolved(candidate,mediaHeaders));
                        // Stop WebView from downloading the actual media; only the URL and headers are needed.
                        return new WebResourceResponse("text/plain","utf-8",
                                new ByteArrayInputStream(new byte[0]));
                    }

                    @Override public void onPageFinished(WebView web,String url){
                        super.onPageFinished(web,url);
                        if(done.get()||!scriptsStarted.compareAndSet(false,true))return;
                        evaluateScripts(web,scripts,0);
                    }

                    @Override public void onReceivedError(WebView web,WebResourceRequest request,
                                                          WebResourceError error){
                        super.onReceivedError(web,request,error);
                        if(request!=null&&request.isForMainFrame()&&!done.get())
                            fail.accept(new IOException("网页加载失败："+(error==null?"网络错误":error.getDescription())));
                    }
                });
                LinkedHashMap<String,String> loadHeaders=new LinkedHashMap<>();
                if(pageHeaders!=null)for(Map.Entry<String,String> row:pageHeaders.entrySet()){
                    if(row.getKey()==null||row.getValue()==null)continue;
                    if("cookie".equalsIgnoreCase(row.getKey())||"user-agent".equalsIgnoreCase(row.getKey()))continue;
                    loadHeaders.put(row.getKey(),row.getValue());
                }
                view.loadUrl(pageUrl,loadHeaders);
            }catch(Throwable error){
                if(view!=null&&webViewRef.get()==null)try{view.destroy();}catch(Throwable ignored){}
                fail.accept(error);
            }
        });

        boolean completed;
        try{completed=finished.await(timeoutMs,TimeUnit.MILLISECONDS);}
        catch(InterruptedException interrupted){
            Thread.currentThread().interrupt();
            fail.accept(interrupted);
            throw new IOException("网页解析已取消",interrupted);
        }
        if(!completed)fail.accept(new IOException("网页嗅探超时"));
        main.post(cleanup);
        VodSpiderParserResolver.Resolved media=resolved.get();
        if(media!=null)return media;
        Throwable error=failure.get();
        if(error instanceof Exception)throw (Exception)error;
        throw new IOException("网页解析失败",error);
    }

    static boolean isMediaRequest(String url,List<VodSpiderSiteConfig.SniffRule> rules,
                                          VodSpiderRuntime runtime){
        try{
            if(runtime!=null&&runtime.manualVideoCheck())return runtime.isVideoFormat(url);
        }catch(Exception ignored){}
        VodSpiderSiteConfig.SniffRule rule=findRule(url,rules);
        if(rule!=null){
            for(String excluded:rule.exclude)
                if(containsOrMatches(url,excluded))return false;
            for(String regex:rule.regex)
                if(url.contains(regex)||matches(regex,url))return true;
        }
        if(url.contains("url=http")||url.contains("v=http")||url.contains(".html"))return false;
        return SNIFFER.matcher(url).find();
    }

    private static VodSpiderSiteConfig.SniffRule findRule(
            String url,List<VodSpiderSiteConfig.SniffRule> rules){
        if(rules==null||rules.isEmpty())return null;
        String host=host(url),queryHost="";
        try{
            String nested=android.net.Uri.parse(url).getQueryParameter("url");
            if(nested!=null)queryHost=host(nested);
        }catch(Exception ignored){}
        String hosts=host+","+queryHost;
        for(VodSpiderSiteConfig.SniffRule rule:rules)
            for(String candidate:rule.hosts)
                if(containsOrMatches(hosts,candidate))return rule;
        return null;
    }

    static List<String> sniffScripts(String url,List<VodSpiderSiteConfig.SniffRule> rules,
                                             String click){
        ArrayList<String> result=new ArrayList<>();
        VodSpiderSiteConfig.SniffRule rule=findRule(url,rules);
        if(rule!=null)result.addAll(rule.scripts);
        if(click!=null&&!click.trim().isEmpty()&&!result.contains(click.trim()))
            result.add(0,click.trim());
        return result;
    }

    private static void evaluateScripts(WebView view,List<String> scripts,int index){
        if(view==null||index>=scripts.size())return;
        String script=scripts.get(index);
        if(script==null||script.trim().isEmpty()){
            evaluateScripts(view,scripts,index+1);
            return;
        }
        try{view.evaluateJavascript(script,ignored->evaluateScripts(view,scripts,index+1));}
        catch(Throwable ignored){evaluateScripts(view,scripts,index+1);}
    }

    private static Map<String,String> hitHeaders(Map<String,String> intercepted,
            Map<String,String> pageHeaders,String pageUrl){
        LinkedHashMap<String,String> result=new LinkedHashMap<>();
        Map<String,String> base=intercepted!=null&&!intercepted.isEmpty()?intercepted:
                (pageHeaders==null?Collections.emptyMap():pageHeaders);
        for(Map.Entry<String,String> row:base.entrySet()){
            if(row.getKey()==null||row.getValue()==null||"range".equalsIgnoreCase(row.getKey()))continue;
            result.put(row.getKey(),row.getValue());
        }
        if(header(result,"Referer").isEmpty())result.put("Referer",pageUrl);
        if(header(result,"User-Agent").isEmpty()){
            String ua=header(pageHeaders,"User-Agent");
            if(!ua.isEmpty())result.put("User-Agent",ua);
        }
        return result;
    }

    private static String header(Map<String,String> headers,String name){
        if(headers==null)return "";
        for(Map.Entry<String,String> row:headers.entrySet())
            if(row.getKey()!=null&&row.getKey().equalsIgnoreCase(name))return row.getValue()==null?"":row.getValue();
        return "";
    }

    private static boolean containsOrMatches(String text,String pattern){
        if(text==null||pattern==null||pattern.isEmpty())return false;
        if(text.contains(pattern))return true;
        return matches("^(?:"+pattern+")$",text);
    }

    private static boolean matches(String pattern,String value){
        try{return Pattern.compile(pattern).matcher(value).find();}
        catch(RuntimeException invalid){return false;}
    }

    private static String host(String value){
        try{URI uri=URI.create(value);return uri.getHost()==null?"":uri.getHost().toLowerCase(java.util.Locale.ROOT);}
        catch(RuntimeException invalid){return "";}
    }

    private static boolean isHttpUrl(String value){
        try{
            URI uri=URI.create(value);
            String scheme=uri.getScheme();
            return uri.getHost()!=null&&uri.getUserInfo()==null
                    &&("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme));
        }catch(RuntimeException invalid){return false;}
    }
}
