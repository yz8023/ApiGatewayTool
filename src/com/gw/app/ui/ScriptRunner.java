package com.gw.app.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.gw.app.App;
import com.gw.app.Model;
import com.gw.app.Scripts;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 脚本执行器。有两种模式：
 *
 * A. 接口契约模式（数据处理）——脚本自己算，不需要联网：
 *    输入 window.__gw，写 window.__gwOut = { keys, balance, quota, quotaUsed }
 *
 * B. 油猴 / 页面模式（如「Omniai 自动签到.js」）——脚本假设自己在站点页面里跑，
 *    会读写 localStorage、用 fetch 调站点接口。这种脚本在纯 about:blank 里必然什么都做不了，
 *    所以这里用「预置站点环境」的方式跑：
 *      · 文档域 = 账号站点域（避免 CORS）
 *      · 预置 localStorage: auth_token / token / auth_user / New-Api-User（用账号的令牌与邮箱）
 *      · XHR / fetch 由原生代为发起（不受 WebView CORS 限制），带账号令牌；
 *        离线模式下直接失败，便于「演练」时看脚本走到哪一步
 *      · 捕获 console.log / error 与 fetch 结果，作为执行日志上报界面
 */
public class ScriptRunner {

    /** 内置「站点统计抓取」脚本的资源名（放在 assets/） */
    public static final String STATS_ASSET = "stats_probe.js";
    public static final String STATS_TAG = "内置统计抓取";

    public enum Mode { DATA, PAGE }

    public interface Log {
        void line(String text, boolean error);
    }

    public interface Done {
        void onResult(Scripts.Out out, String raw, List<String> logs);
    }

    /** 判断脚本更像「页面/油猴脚本」还是「数据处理脚本」 */
    public static Mode detectMode(String script) {
        if (script == null) return Mode.DATA;
        String s = script;
        if (s.contains("==UserScript==")
                || s.contains("document.createElement")
                || s.contains("localStorage")
                || s.contains("window.location")
                || s.contains("GM_")
                || s.contains("document.body")) return Mode.PAGE;
        return Mode.DATA;
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    public static void run(final Activity act, final Model.Account acc, final String script,
                           final String inputJson, final Mode mode,
                           final boolean offline, final Log logger, final Done done) {
        final Handler ui = new Handler(Looper.getMainLooper());
        if (script == null || script.trim().isEmpty()) {
            done.onResult(null, null, new ArrayList<>());
            return;
        }
        final WebView[] holder = new WebView[1];
        final boolean[] finished = new boolean[1];
        final List<String> logs = new ArrayList<>();

        final String origin = acc == null ? "" : acc.origin();
        final String token = acc == null || acc.token == null ? "" : acc.token;
        final String email = acc == null || acc.email == null ? "" : acc.email;

        ui.post(() -> {
            try {
                WebView wv = new WebView(act);
                holder[0] = wv;
                WebSettings s = wv.getSettings();
                s.setJavaScriptEnabled(true);
                s.setDomStorageEnabled(true);
                s.setDatabaseEnabled(false);
                s.setAllowFileAccess(false);
                s.setAllowContentAccess(false);
                s.setBlockNetworkLoads(true);           // 真实请求走原生代发
                s.setCacheMode(WebSettings.LOAD_NO_CACHE);
                wv.setBackgroundColor(0x00000000);
                wv.setVisibility(View.INVISIBLE);
                ((ViewGroup) act.getWindow().getDecorView()).addView(wv,
                        new ViewGroup.LayoutParams(1, 1));

                wv.addJavascriptInterface(new Object() {
                    @android.webkit.JavascriptInterface
                    public void log(String text, boolean err) {
                        ui.post(() -> {
                            String line = text == null ? "" : text;
                            if (logs.size() < 200) logs.add(line);
                            if (logger != null) logger.line(line, err);
                        });
                    }

                    @android.webkit.JavascriptInterface
                    public void post(final String json) {
                        ui.post(() -> {
                            if (finished[0]) return;
                            fin(act, holder, done, json, logs);
                        });
                    }

                    @android.webkit.JavascriptInterface
                    public String fetchSync(String method, String url, String body) {
                        return nativeFetch(method, url, body, token, email, origin, offline);
                    }
                }, "GwBridge");

                wv.setWebViewClient(new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                        return true;   // 脚本不许真的跳页
                    }

                    @Override
                    public void onPageFinished(WebView view, String url) {
                        String js = buildJs(mode, inputJson, script);
                        view.evaluateJavascript(js, value -> {
                            if (finished[0]) return;
                            String v = normalize(value);
                            if (v != null) fin(act, holder, done, v, logs);
                        });
                    }
                });

                String html = "<html><head><meta charset='utf-8'></head><body>"
                        + "<div id='gw-host'></div></body></html>";
                String base = origin.isEmpty() ? "about:blank" : origin + "/";
                wv.loadDataWithBaseURL(base, html, "text/html", "utf-8", null);

                // 页面模式下脚本可能长时间轮询（等待登录），给足时间；数据模式 4 秒足够
                long timeout = mode == Mode.PAGE ? 20000 : 4000;
                ui.postDelayed(() -> {
                    if (finished[0]) return;
                    if (mode == Mode.PAGE) {
                        if (logs.size() < 200) logs.add("（已到观测上限，先收尾；脚本可能还在等你登录）");
                    }
                    fin(act, holder, done, null, logs);
                }, timeout);
            } catch (Throwable t) {
                done.onResult(null, "脚本环境不可用：" + t.getClass().getSimpleName(), logs);
            }
        });
    }

    /** 读内置统计抓取脚本（从 apk 的 assets 里读） */
    public static String builtinStatsScript(Activity act) {
        java.io.InputStream in = null;
        try {
            in = act.getAssets().open(STATS_ASSET);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            return bo.toString("UTF-8");
        } catch (Throwable t) {
            return "";
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) {}
        }
    }

    /**
     * 把脚本带回来的统计写进账号（只覆盖真的取到的字段）。
     * @return 是否写入了至少一项
     */
    public static boolean applyStats(Scripts.Out out, Model.Account acc) {
        if (out == null || acc == null) return false;
        boolean any = false;
        if (!Double.isNaN(out.totalTokens)) { acc.statTotalTokens = (long) out.totalTokens; any = true; }
        if (!Double.isNaN(out.inputTokens)) { acc.statInTokens = (long) out.inputTokens; any = true; }
        if (!Double.isNaN(out.outputTokens)) { acc.statOutTokens = (long) out.outputTokens; any = true; }
        if (!Double.isNaN(out.cacheTokens)) { acc.statCacheTokens = (long) out.cacheTokens; any = true; }
        if (!Double.isNaN(out.requests)) { acc.statRequests = (long) out.requests; any = true; }
        if (!Double.isNaN(out.totalCost)) { acc.statTotalCost = out.totalCost; any = true; }
        if (!Double.isNaN(out.todayCost)) { acc.statTodayCost = out.todayCost; any = true; }
        if (!Double.isNaN(out.avgLatencyMs)) { acc.statAvgLatency = out.avgLatencyMs; any = true; }
        if (any) {
            acc.statOk = true;
            acc.statAt = System.currentTimeMillis();
            acc.statError = "";
            acc.statBy = STATS_TAG + (out.statSource == null || out.statSource.isEmpty()
                    ? "" : " · " + out.statSource);
        }
        return any;
    }

    /** 组装注入脚本：预置环境 → 捕获 console/异常 → 执行用户脚本 */
    private static String buildJs(Mode mode, String inputJson, String userScript) {
        StringBuilder sb = new StringBuilder();
        sb.append("(function(){")
          .append("window.__gw=").append(inputJson == null ? "{}" : inputJson).append(";")
          .append("window.__gwOut=null;").append("window.__gwLogs=[];")
          .append("function __log(t,e){try{GwBridge.log(String(t), !!e);}catch(x){}}")
          .append("var _log=console.log,_err=console.error;")
          .append("console.log=function(){_log.apply(console,arguments);__log(Array.prototype.join.call(arguments,' '),false);};")
          .append("console.error=function(){_err.apply(console,arguments);__log(Array.prototype.join.call(arguments,' '),true);};")
          .append("window.onerror=function(m,src,l,c){__log('[脚本异常] '+m+' (行'+(l||0)+')',true);};");

        if (mode == Mode.PAGE) {
            // 预置站点登录态：脚本常用的几套键名都写一遍
            sb.append("try{")
              .append("var T='").append(jsEscape(App.tokenOfPublic(inputJson))).append("';")
              .append("var U=JSON.stringify({id:'gw',email:'").append(jsEscape(App.emailOfPublic(inputJson))).append("'});")
              .append("var ks=['auth_token','token','access_token'];"    )
              .append("for(var i=0;i<ks.length;i++){if(!localStorage.getItem(ks[i]))localStorage.setItem(ks[i],T);}")
              .append("if(!localStorage.getItem('auth_user'))localStorage.setItem('auth_user',U);")
              .append("}catch(e){}")

              // fetch：交给原生代发（绕过 WebView 的 CORS/网络限制）
              .append("window.fetch=function(input,init){")
              .append("init=init||{};var url=(typeof input==='string')?input:(input&&input.url)||'';")
              .append("var method=(init.method||'GET').toUpperCase();var body=init.body||'';")
              .append("__log('[fetch] '+method+' '+url,false);")
              .append("var raw=GwBridge.fetchSync(method,url,String(body));")
              .append("var st=0,json=raw;try{var o=JSON.parse(raw);st=o.status||0;json=JSON.stringify(o.data);}catch(e){}")
              .append("return Promise.resolve({ok:st>=200&&st<400,status:st,text:function(){return Promise.resolve(json);},json:function(){return Promise.resolve(JSON.parse(json||'null'));}});")
              .append("};")

              // XMLHttpRequest：简易实现，同样走原生
              .append("window.XMLHttpRequest=function(){var x=this;x.readyState=0;x.status=0;x.responseText='';")
              .append("x.open=function(m,u){x._m=m;x._u=u;x.readyState=1;};")
              .append("x.setRequestHeader=function(){};")
              .append("x.send=function(b){var raw=GwBridge.fetchSync(x._m||'GET',x._u,String(b||''));")
              .append("try{var o=JSON.parse(raw);x.status=o.status||0;x.responseText=JSON.stringify(o.data);}catch(e){x.responseText='';}")
              .append("x.readyState=4;if(x.onreadystatechange)x.onreadystatechange();if(x.onload)x.onload();};")
              .append("x.abort=function(){};};")
              .append("try{var __t='").append(jsEscape(App.tokenOfPublic(inputJson))).append("';")
              .append("window.httpGet=function(u,tk){var r=GwBridge.fetchSync('GET',u,String(tk||__t));")
              .append("try{var o=JSON.parse(r);var d=o.data;return typeof d==='string'?d:JSON.stringify(d);}catch(e){return '';}};")
              .append("window.httpPost=function(u,b,tk){var r=GwBridge.fetchSync('POST',u,String(b||''));")
              .append("try{var o=JSON.parse(r);var d=o.data;return typeof d==='string'?d:JSON.stringify(d);}catch(e){return '';}};")
              .append("}catch(e){}")
              .append("__log('[环境] 已预置站点登录态，fetch/XHR 由本机代发',false);");
        }

        sb.append("try{\n").append(userScript).append("\n")
          .append("if(window.__gwOut===null||window.__gwOut===undefined){")
          .append("window.__gwOut=(typeof result!=='undefined')?result:(typeof __gwResult!=='undefined'?__gwResult:null);}")
          .append("}catch(e){__log('[脚本异常] '+(e&&e.message||e),true);window.__gwOut={error:String(e&&e.message||e)};}")
          .append("var out=window.__gwOut;")
          .append("try{GwBridge.post(out?JSON.stringify(out):'');}catch(e){}")
          .append("}).call(window);");
        return sb.toString();
    }

    private static String jsEscape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ");
    }

    /** 原生代发请求：带账号令牌，浏览器同源限制在这里不存在 */
    private static String nativeFetch(String method, String url, String body,
                                     String token, String email, String origin, boolean offline) {
        if (offline) {
            return "{\"status\":0,\"data\":\"离线演练：未真的请求网络\"}";
        }
        HttpURLConnection c = null;
        try {
            String u = url;
            if (!u.startsWith("http")) u = origin + (u.startsWith("/") ? u : "/" + u);
            URL real = new URL(u);
            c = (HttpURLConnection) real.openConnection();
            c.setRequestMethod(method == null || method.isEmpty() ? "GET" : method);
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("Accept", "application/json, text/plain, */*");
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("User-Agent", App.store.settings.userAgent);
            if (token != null && !token.isEmpty()) {
                c.setRequestProperty("Authorization", "Bearer " + token);
                c.setRequestProperty("New-Api-User", email == null ? "" : email);
            }
            if (body != null && !body.isEmpty() && !"GET".equalsIgnoreCase(method)) {
                c.setDoOutput(true);
                byte[] b = body.getBytes("UTF-8");
                c.getOutputStream().write(b);
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            if (in != null) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                in.close();
            }
            String text = bo.toString("UTF-8");
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("status", code);
            o.put("data", text);
            return o.toString();
        } catch (Throwable t) {
            try {
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("status", 0);
                o.put("data", "请求失败：" + t.getClass().getSimpleName());
                return o.toString();
            } catch (Exception ignored) {
                return "{\"status\":0,\"data\":\"\"}";
            }
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String normalize(String value) {
        if (value == null) return null;
        String v = value.trim();
        if (v.isEmpty() || "null".equals(v)) return null;
        if (v.length() > 1 && v.charAt(0) == '"' && v.charAt(v.length() - 1) == '"') {
            try {
                return new org.json.JSONArray("[" + v + "]").getString(0);
            } catch (Exception ignored) {
                return v.substring(1, v.length() - 1);
            }
        }
        return v;
    }

    private static void fin(final Activity act, final WebView[] holder, final Done done,
                            String raw, List<String> logs) {
        Scripts.Out out = Scripts.parse(raw);
        final WebView wv = holder[0];
        holder[0] = null;
        if (wv != null) {
            try {
                ViewGroup parent = (ViewGroup) wv.getParent();
                if (parent != null) parent.removeView(wv);
                wv.destroy();
            } catch (Throwable ignored) {}
        }
        done.onResult(out, raw, logs);
    }
}
