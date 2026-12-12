package com.gw.app;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.ConnectionPool;
import okhttp3.Dispatcher;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

import org.json.JSONArray;
import org.json.JSONObject;

/** 所有网络请求；OkHttp 连接池 + HTTP/2 多路复用，比 fetch 快很多 */
public class Net {

    public static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    private static OkHttpClient shared;

    public static synchronized OkHttpClient client() {
        if (shared == null) {
            Dispatcher d = new Dispatcher();
            d.setMaxRequests(128);
            d.setMaxRequestsPerHost(128);
            shared = new OkHttpClient.Builder()
                    .dispatcher(d)
                    .connectionPool(new ConnectionPool(32, 5, TimeUnit.MINUTES))
                    .retryOnConnectionFailure(true)
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(60, TimeUnit.SECONDS)
                    .writeTimeout(30, TimeUnit.SECONDS)
                    .followRedirects(true)
                    .build();
        }
        return shared;
    }

    /** 取消所有正在进行的请求 */
    public static void cancelAll() {
        try {
            client().dispatcher().cancelAll();
        } catch (Exception ignored) {}
    }

    /**
     * 复用同一个 client（共享连接池 / 连接复用），单次超时用 call.timeout() 控制。
     * 之前每个请求都 newBuilder().build() 一次，白白丢掉连接复用、还增加 GC 压力。
     */
    private static Call newCall(Request req, int timeoutSec) {
        Call call = client().newCall(req);
        call.timeout().timeout((timeoutSec + 3) * 1000L, TimeUnit.MILLISECONDS);
        return call;
    }

    private static Request.Builder base(String url, String key, String ua) {
        return new Request.Builder()
                .url(url)
                .header("Authorization", "Bearer " + (key == null ? "" : key.trim()))
                .header("x-api-key", key == null ? "" : key.trim())
                .header("anthropic-version", "2023-06-01")
                .header("Accept", "application/json")
                .header("User-Agent", ua == null ? "ApiGatewayTool/2.0" : ua);
    }

    /** 通用请求（用于站点账号登录/抓取），返回状态码 + 响应体 */
    public static class Res {
        public int http;
        public String body = "";
        public String error;
    }

    public static Res send(String url, String method, String jsonBody, String bearer, int timeoutSec) {
        Res out = new Res();
        try {
            Request.Builder b = new Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .header("User-Agent", "GatewayKeyManager/" + BuildConfig.VERSION_NAME);
            if (bearer != null && !bearer.isEmpty())
                b.header("Authorization", "Bearer " + bearer);
            if ("POST".equals(method) || "PUT".equals(method)) {
                b.method(method, RequestBody.create(JSON, jsonBody == null ? "{}" : jsonBody));
            } else if ("DELETE".equals(method)) {
                b.delete();
            } else {
                b.get();
            }
            try (Response resp = newCall(b.build(), timeoutSec).execute()) {
                out.http = resp.code();
                out.body = bodyString(resp);
            }
        } catch (Exception e) {
            out.http = 0;
            out.body = "";
            out.error = e.getMessage();
        }
        return out;
    }

    public static String join(String url, String path) {
        String u = url == null ? "" : url.trim().replaceAll("/+$", "");
        if (!path.startsWith("/")) path = "/" + path;
        return u + path;
    }

    /* ---------------- 探测一个密钥 ---------------- */

    public static Model.Key probe(Model.Provider p, Model.Key k, Model.Settings s, boolean deep) {
        long t0 = System.currentTimeMillis();
        k.checkedAt = t0;
        k.status = Model.Key.ST_RUNNING;
        k.message = "";
        k.models = 0;
        try {
            if (s.probeModelsEndpoint) {
                Request req = base(join(p.url, "/models"), k.value, s.userAgent).get().build();
                try (Response resp = newCall(req, s.timeoutSec).execute()) {
                    int code = resp.code();
                    String body = bodyString(resp);
                    k.http = code;
                    k.latency = System.currentTimeMillis() - t0;
                    if (code == 200) {
                        List<String> list = parseModelList(body);
                        k.models = list.size();
                        k.status = Model.Key.ST_OK;
                        k.message = list.isEmpty() ? "连接正常" : ("模型 " + list.size() + " 个");
                        if (deep && !list.isEmpty()) {
                            Model.Ping pg = testModel(p, k, list.get(0), s, 1);
                            if (pg.status != Model.Key.ST_OK) {
                                k.status = Model.Key.ST_WARN;
                                k.message = "/models 正常，但对话失败：" + pg.reason;
                            }
                        }
                        return k;
                    }
                    if (code == 401 || code == 403) {
                        if (isCloudflare(body, resp)) {
                            k.status = Model.Key.ST_WARN;
                            k.message = "被 Cloudflare 人机验证拦截";
                        } else {
                            k.status = Model.Key.ST_BAD;
                            k.message = "认证失败（Key 无效或无权限）";
                        }
                        return k;
                    }
                    if (code == 429) {
                        k.status = Model.Key.ST_WARN;
                        k.message = "限流 / 额度不足 (429)";
                        return k;
                    }
                    if (code == 404) {
                        // 该网关没有 /models，尝试对话探测
                        k.status = Model.Key.ST_WARN;
                        k.message = "/models 不存在，深检中";
                        Model.Ping pg = testModel(p, k, "gpt-4o-mini", s, 1);
                        k.latency = System.currentTimeMillis() - t0;
                        if (pg.status == Model.Key.ST_OK) {
                            k.status = Model.Key.ST_OK;
                            k.message = "对话可用（无 /models）";
                        } else {
                            k.status = pg.status;
                            k.message = pg.reason;
                        }
                        return k;
                    }
                    k.status = code >= 500 ? Model.Key.ST_WARN : Model.Key.ST_BAD;
                    k.message = "HTTP " + code + shortErr(body);
                    return k;
                }
            } else {
                Model.Ping pg = testModel(p, k, "gpt-4o-mini", s, 1);
                k.http = pg.http;
                k.latency = System.currentTimeMillis() - t0;
                k.status = pg.status;
                k.message = pg.reason;
                return k;
            }
        } catch (java.net.SocketTimeoutException e) {
            k.latency = System.currentTimeMillis() - t0;
            k.status = Model.Key.ST_BAD;
            k.message = "超时 >" + s.timeoutSec + "s";
        } catch (IOException e) {
            k.latency = System.currentTimeMillis() - t0;
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            k.status = Model.Key.ST_BAD;
            if (msg.contains("Canceled") || msg.contains("canceled")) k.message = "已取消";
            else if (msg.contains("Unable to resolve host") || msg.contains("UnknownHost")) k.message = "域名解析失败";
            else if (msg.contains("SSL") || msg.contains("Trust")) k.message = "TLS 证书错误";
            else if (msg.contains("Connection refused")) k.message = "连接被拒绝";
            else k.message = msg.length() > 90 ? msg.substring(0, 90) : msg;
        } catch (Exception e) {
            k.latency = System.currentTimeMillis() - t0;
            k.status = Model.Key.ST_BAD;
            k.message = String.valueOf(e.getMessage());
        }
        return k;
    }

    /* ---------------- 获取模型列表 ---------------- */

    public static List<String> listModels(Model.Provider p, String key, Model.Settings s) throws IOException {
        Request req = base(join(p.url, "/models"), key, s.userAgent).get().build();
        try (Response resp = newCall(req, Math.max(10, s.timeoutSec)).execute()) {
            String body = bodyString(resp);
            if (!resp.isSuccessful()) {
                throw new IOException("HTTP " + resp.code() + shortErr(body));
            }
            return parseModelList(body);
        }
    }

    public static List<String> parseModelList(String body) {
        List<String> out = new ArrayList<>();
        try {
            JSONObject o = new JSONObject(body);
            JSONArray arr = o.optJSONArray("data");
            if (arr == null) arr = o.optJSONArray("models");
            if (arr == null && o.has("data")) return out;
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    Object it = arr.opt(i);
                    if (it instanceof String) out.add((String) it);
                    else if (it instanceof JSONObject) {
                        JSONObject m = (JSONObject) it;
                        String id = m.optString("id", m.optString("name", ""));
                        if (!id.isEmpty()) out.add(id);
                    }
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    /* ---------------- 单模型测速（自动适配协议） ---------------- */

    public static final String MODE_AUTO = "";
    public static final String MODE_CHAT = "chat";
    public static final String MODE_RESPONSES = "responses";
    public static final String MODE_ANTHROPIC = "anthropic";

    public static Model.Ping testModel(Model.Provider p, Model.Key k, String model, Model.Settings s, int maxTokens) {
        Model.Ping r = new Model.Ping();
        r.providerId = p.id;
        r.keyId = k.id;
        r.model = model;
        r.at = System.currentTimeMillis();

        String mode = p.apiMode == null ? MODE_AUTO : p.apiMode;
        java.util.List<String> order = new java.util.ArrayList<>();
        if (MODE_CHAT.equals(mode)) order.add(MODE_CHAT);
        else if (MODE_RESPONSES.equals(mode)) order.add(MODE_RESPONSES);
        else if (MODE_ANTHROPIC.equals(mode)) order.add(MODE_ANTHROPIC);
        else { order.add(MODE_CHAT); order.add(MODE_RESPONSES); order.add(MODE_ANTHROPIC); }

        long t0 = System.currentTimeMillis();
        for (String m : order) {
            Model.Ping pr = attempt(p, k, model, s, maxTokens, m, t0);
            if (pr.status == Model.Key.ST_OK) {
                p.apiMode = m;   // 记住可用协议
                return pr;
            }
            // 只有「协议不匹配」才换下一个协议；其它错误（限流/鉴权/模型不存在）直接返回
            if (!pr.protocolMismatch) return pr;
            r = pr;
        }
        return r;
    }

    private static Model.Ping attempt(Model.Provider p, Model.Key k, String model, Model.Settings s,
                                      int maxTokens, String mode, long t0) {
        Model.Ping r = new Model.Ping();
        r.providerId = p.id;
        r.keyId = k.id;
        r.model = model;
        r.at = System.currentTimeMillis();
        try {
            Request req;
            if (MODE_ANTHROPIC.equals(mode)) {
                JSONObject body = new JSONObject();
                body.put("model", model);
                body.put("max_tokens", maxTokens);
                JSONArray msgs = new JSONArray();
                JSONObject m = new JSONObject();
                m.put("role", "user");
                m.put("content", "hi");
                msgs.put(m);
                body.put("messages", msgs);
                String base = p.url.replaceAll("/v1$", "");
                req = base(join(base, "/v1/messages"), k.value, s.userAgent)
                        .post(RequestBody.create(JSON, body.toString())).build();
            } else if (MODE_RESPONSES.equals(mode)) {
                JSONObject body = new JSONObject();
                body.put("model", model);
                body.put("input", "hi");
                body.put("max_output_tokens", Math.max(16, maxTokens));
                body.put("stream", false);
                req = base(join(p.url, "/responses"), k.value, s.userAgent)
                        .post(RequestBody.create(JSON, body.toString())).build();
            } else {
                JSONObject body = new JSONObject();
                body.put("model", model);
                JSONArray msgs = new JSONArray();
                JSONObject m = new JSONObject();
                m.put("role", "user");
                m.put("content", "hi");
                msgs.put(m);
                body.put("messages", msgs);
                body.put("max_tokens", maxTokens);
                body.put("stream", false);
                req = base(join(p.url, "/chat/completions"), k.value, s.userAgent)
                        .post(RequestBody.create(JSON, body.toString())).build();
            }
            try (Response resp = newCall(req, s.timeoutSec).execute()) {
                String text = bodyString(resp);
                r.latency = System.currentTimeMillis() - t0;
                r.http = resp.code();
                if (resp.isSuccessful()) {
                    r.status = Model.Key.ST_OK;
                    r.reason = MODE_ANTHROPIC.equals(mode) ? extractAnthropicContent(text) : extractContent(text);
                    return r;
                }
                String lower = text == null ? "" : text.toLowerCase();
                boolean hintResponses = lower.contains("/responses") || lower.contains("responses api")
                        || lower.contains("wire_api") || lower.contains("use the responses");
                if (resp.code() == 400 || resp.code() == 404 || resp.code() == 405) {
                    if (hintResponses && !MODE_RESPONSES.equals(mode)) {
                        r.status = Model.Key.ST_WARN;
                        r.protocolMismatch = true;
                        r.reason = "该网关需使用 " + (lower.contains("messages") ? "Anthropic Messages" : "Responses") + " 接口";
                        return r;
                    }
                    if ((lower.contains("/v1/messages") || lower.contains("anthropic messages"))
                            && !MODE_ANTHROPIC.equals(mode)) {
                        r.status = Model.Key.ST_WARN;
                        r.protocolMismatch = true;
                        r.reason = "该网关需使用 Anthropic Messages 接口";
                        return r;
                    }
                    r.status = Model.Key.ST_BAD;
                    boolean noModel = resp.code() == 404 || lower.contains("model not") || lower.contains("does not exist")
                            || lower.contains("not supported") || lower.contains("无可用") || lower.contains("模型不");
                    r.reason = (noModel ? "模型不存在/不可用" : "请求无效") + " (" + resp.code() + ")" + shortErr(text);
                    return r;
                }
                if (resp.code() == 401 || resp.code() == 403) {
                    r.status = Model.Key.ST_BAD;
                    r.reason = "鉴权失败 (" + resp.code() + ")" + shortErr(text);
                    return r;
                }
                if (resp.code() == 429) {
                    r.status = Model.Key.ST_WARN;
                    r.reason = "限流/额度不足 (429)";
                    return r;
                }
                if (resp.code() >= 500) {
                    r.status = Model.Key.ST_WARN;
                    r.reason = "上游错误 " + resp.code() + shortErr(text);
                    return r;
                }
                r.status = Model.Key.ST_BAD;
                r.reason = "HTTP " + resp.code() + shortErr(text);
                return r;
            }
        } catch (java.net.SocketTimeoutException e) {
            r.latency = System.currentTimeMillis() - t0;
            r.status = Model.Key.ST_BAD;
            r.reason = "超时 >" + s.timeoutSec + "s";
        } catch (IOException e) {
            r.latency = System.currentTimeMillis() - t0;
            r.status = Model.Key.ST_BAD;
            String msg = e.getMessage() == null ? "" : e.getMessage();
            r.reason = msg.contains("Canceled") || msg.contains("canceled") ? "已取消"
                    : msg.contains("Unable to resolve host") ? "域名解析失败"
                    : msg.length() > 70 ? msg.substring(0, 70) : msg;
        } catch (Exception e) {
            r.latency = System.currentTimeMillis() - t0;
            r.status = Model.Key.ST_BAD;
            r.reason = String.valueOf(e.getMessage());
        }
        return r;
    }

    private static String extractAnthropicContent(String body) {
        try {
            JSONObject o = new JSONObject(body);
            JSONArray c = o.optJSONArray("content");
            if (c != null && c.length() > 0) {
                JSONObject c0 = c.optJSONObject(0);
                if (c0 != null) return c0.optString("text", "");
            }
        } catch (Exception ignored) {}
        return "";
    }

    private static String extractContent(String body) {
        try {
            JSONObject o = new JSONObject(body);
            // Responses API
            String ot = o.optString("output_text", "");
            if (!ot.isEmpty()) return ot.length() > 40 ? ot.substring(0, 40) : ot;
            JSONArray output = o.optJSONArray("output");
            if (output != null && output.length() > 0) {
                for (int i = 0; i < output.length(); i++) {
                    JSONObject item = output.optJSONObject(i);
                    if (item == null) continue;
                    JSONArray content = item.optJSONArray("content");
                    if (content == null) continue;
                    for (int j = 0; j < content.length(); j++) {
                        JSONObject cc = content.optJSONObject(j);
                        if (cc == null) continue;
                        String t = cc.optString("text", "");
                        if (!t.isEmpty()) return t.length() > 40 ? t.substring(0, 40) : t;
                    }
                }
            }
            JSONArray ch = o.optJSONArray("choices");
            if (ch != null && ch.length() > 0) {
                JSONObject c0 = ch.optJSONObject(0);
                if (c0 != null) {
                    JSONObject msg = c0.optJSONObject("message");
                    if (msg != null) {
                        String s = msg.optString("content", "");
                        if (s.isEmpty()) s = msg.optString("reasoning_content", "");
                        if (!s.isEmpty()) return s.length() > 40 ? s.substring(0, 40) : s;
                    }
                    String t = c0.optString("text", "");
                    if (!t.isEmpty()) return t;
                }
            }
            JSONObject err = o.optJSONObject("error");
            if (err != null) {
                String m = err.optString("message", "");
                return m.length() > 60 ? m.substring(0, 60) : m;
            }
        } catch (Exception ignored) {}
        return "";
    }

    private static boolean isCloudflare(String body, Response resp) {
        String ct = resp.header("Content-Type", "");
        String b = body == null ? "" : body.toLowerCase();
        boolean html = ct != null && ct.contains("html");
        return b.contains("just a moment") || b.contains("cf-chl") || b.contains("challenge-platform")
                || b.contains("<title>attention required") || (html && !b.trim().startsWith("{"));
    }

    public static String shortErr(String body) {
        if (body == null || body.isEmpty()) return "";
        try {
            JSONObject o = new JSONObject(body);
            JSONObject err = o.optJSONObject("error");
            String msg = err != null ? err.optString("message", "") : o.optString("message", o.optString("msg", ""));
            if (!msg.isEmpty()) return " · " + (msg.length() > 70 ? msg.substring(0, 70) : msg);
        } catch (Exception ignored) {}
        String t = body.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
        if (t.isEmpty()) return "";
        return " · " + (t.length() > 70 ? t.substring(0, 70) + "…" : t);
    }

    private static String bodyString(Response resp) {
        try {
            ResponseBody b = resp.body();
            return b == null ? "" : b.string();
        } catch (Exception e) {
            return "";
        }
    }
}
