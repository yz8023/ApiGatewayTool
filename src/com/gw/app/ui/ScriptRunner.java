package com.gw.app.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.gw.app.Scripts;

/**
 * 在本机 WebView 沙箱里跑用户脚本（不联网：about:blank + 仅内存）。
 * 跑完把结果交回回调，然后销毁 WebView。
 */
public class ScriptRunner {

    public interface Done {
        void onResult(Scripts.Out out, String raw);
    }

    /** 没有 WebView 实现时回调 null（调用方按「未使用脚本」处理） */
    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    public static void run(final Activity act, final String inputJson, final String userScript,
                           final Done done) {
        final Handler ui = new Handler(Looper.getMainLooper());
        if (userScript == null || userScript.trim().isEmpty()) {
            done.onResult(null, null);
            return;
        }
        final WebView[] holder = new WebView[1];
        final boolean[] finished = new boolean[1];
        ui.post(() -> {
            try {
                WebView wv = new WebView(act);
                holder[0] = wv;
                WebSettings s = wv.getSettings();
                s.setJavaScriptEnabled(true);
                s.setAllowFileAccess(false);
                s.setAllowContentAccess(false);
                s.setBlockNetworkLoads(true);   // 脚本只能算数据，不允许联网
                s.setCacheMode(WebSettings.LOAD_NO_CACHE);
                wv.setBackgroundColor(0x00000000);
                wv.setVisibility(android.view.View.INVISIBLE);
                ((ViewGroup) act.getWindow().getDecorView()).addView(wv,
                        new ViewGroup.LayoutParams(1, 1));

                // 结果回传通道
                wv.addJavascriptInterface(new Object() {
                    @JavascriptInterface
                    public void post(final String json) {
                        ui.post(() -> {
                            if (finished[0]) return;
                            finish(act, holder, done, json, null);
                        });
                    }
                }, "GwBridge");

                wv.setWebViewClient(new WebViewClient() {
                    @Override
                    public void onPageFinished(WebView view, String url) {
                        String js = Scripts.wrap(inputJson, userScript)
                                + ".then(function(r){GwBridge.post(r);})"
                                + ".catch(function(e){GwBridge.post(JSON.stringify({error:String(e)}))});";
                        view.evaluateJavascript(js, value -> {
                            // evaluateJavascript 也会直接给值（双保险）
                            if (finished[0]) return;
                            String v = normalize(value);
                            if (v != null) finish(act, holder, done, v, null);
                        });
                    }
                });
                wv.loadDataWithBaseURL("about:blank", "<html><body></body></html>", "text/html", "utf-8", null);

                // 兜底：3 秒没结果就当作「脚本没输出」，不阻塞同步流程
                ui.postDelayed(() -> {
                    if (finished[0]) return;
                    finish(act, holder, done, null, "脚本超时");
                }, 3000);
            } catch (Throwable t) {
                done.onResult(null, "脚本环境不可用：" + t.getClass().getSimpleName());
            }
        });
    }

    private static String normalize(String value) {
        if (value == null) return null;
        String v = value.trim();
        if (v.isEmpty() || "null".equals(v)) return null;
        // evaluateJavascript 返回的是 JSON 字符串字面量（带引号）
        if (v.length() > 1 && v.charAt(0) == '"' && v.charAt(v.length() - 1) == '"') {
            try {
                return new org.json.JSONArray("[" + v + "]").getString(0);
            } catch (Exception ignored) {
                return v.substring(1, v.length() - 1);
            }
        }
        return v;
    }

    private static void finish(final Activity act, final WebView[] holder, final Done done,
                               String raw, String err) {
        Scripts.Out out = Scripts.parse(raw);
        if (out.error == null && err != null) out.error = err;
        final WebView wv = holder[0];
        holder[0] = null;
        if (wv != null) {
            try {
                ViewGroup parent = (ViewGroup) wv.getParent();
                if (parent != null) parent.removeView(wv);
                wv.destroy();
            } catch (Throwable ignored) {}
        }
        done.onResult(out, raw);
    }
}
