package com.gw.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 数据模型 & 存储格式 */
public class Model {

    /** 一个网关配置 = 名称 + base_url + 一个或多个密钥(账号) */
    public static class Provider {
        public String id;          // 稳定 id
        public String name;        // 显示名
        public String url;         // https://host/v1
        public long createdAt;
        public String apiMode = "";  // 自动探测出可用协议: chat / responses / anthropic
        /** 同一网关地址的自动归类组（host 相同即同组） */
        public String hostGroup = "";

        public Provider() {}

        public Provider(String id, String name, String url) {
            this.id = id;
            this.name = name;
            this.url = url;
            this.createdAt = System.currentTimeMillis();
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("name", name);
                o.put("url", url);
                o.put("createdAt", createdAt);
                o.put("apiMode", apiMode == null ? "" : apiMode);
                o.put("hostGroup", hostGroup == null ? "" : hostGroup);
            } catch (Exception ignored) {}
            return o;
        }

        public static Provider from(JSONObject o) {
            Provider p = new Provider();
            p.id = o.optString("id", "p" + System.nanoTime());
            p.name = o.optString("name", "未命名");
            p.url = o.optString("url", "");
            p.createdAt = o.optLong("createdAt", System.currentTimeMillis());
            p.apiMode = o.optString("apiMode", "");
            p.hostGroup = o.optString("hostGroup", "");
            return p;
        }
    }

    /** 一条密钥 + 它的检测结果 */
    public static class Key {
        public String id;
        public String providerId;
        public String value;
        public String note;           // 备注
        public boolean enabled = true;

        // 最近一次检测
        public int status = ST_UNKNOWN;
        public int http;              // HTTP 状态码
        public long latency;          // ms
        public String message = "";   // 失败原因 / 摘要
        public int models = 0;        // /models 返回数量
        public long checkedAt = 0;
        public double balance = -1;   // 若网关提供余额
        public String balanceText = "";

        public static final int ST_UNKNOWN = 0;
        public static final int ST_OK = 1;
        public static final int ST_WARN = 2;  // 可用但受限(额度/限流)
        public static final int ST_BAD = 3;
        public static final int ST_RUNNING = 4;

        public Key() {}

        public Key(String id, String providerId, String value) {
            this.id = id;
            this.providerId = providerId;
            this.value = value;
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id); o.put("providerId", providerId); o.put("value", value);
                o.put("note", note == null ? "" : note); o.put("enabled", enabled);
                o.put("status", status); o.put("http", http); o.put("latency", latency);
                o.put("message", message == null ? "" : message); o.put("models", models);
                o.put("checkedAt", checkedAt); o.put("balance", balance);
                o.put("balanceText", balanceText == null ? "" : balanceText);
            } catch (Exception ignored) {}
            return o;
        }

        public static Key from(JSONObject o) {
            Key k = new Key();
            k.id = o.optString("id", "k" + System.nanoTime());
            k.providerId = o.optString("providerId", "");
            k.value = o.optString("value", "");
            k.note = o.optString("note", "");
            k.enabled = o.optBoolean("enabled", true);
            k.status = o.optInt("status", ST_UNKNOWN);
            k.http = o.optInt("http", 0);
            k.latency = o.optLong("latency", 0);
            k.message = o.optString("message", "");
            k.models = o.optInt("models", 0);
            k.checkedAt = o.optLong("checkedAt", 0);
            k.balance = o.optDouble("balance", -1);
            k.balanceText = o.optString("balanceText", "");
            return k;
        }

        public String shortValue() {
            String v = value == null ? "" : value;
            if (v.length() <= 22) return v;
            return v.substring(0, 12) + "…" + v.substring(v.length() - 6);
        }
    }

    /** 单个模型的测速结果 */
    public static class Ping {
        public String providerId, model, keyId;
        public int status;   // Key.ST_*
        public long latency;
        public String reason = "";
        public int http;
        public long at;
        public boolean protocolMismatch;   // 仅内部使用

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("p", providerId); o.put("m", model); o.put("k", keyId);
                o.put("s", status); o.put("l", latency); o.put("r", reason); o.put("h", http); o.put("t", at);
            } catch (Exception ignored) {}
            return o;
        }

        public static Ping from(JSONObject o) {
            Ping p = new Ping();
            p.providerId = o.optString("p", "");
            p.model = o.optString("m", "");
            p.keyId = o.optString("k", "");
            p.status = o.optInt("s", 0);
            p.latency = o.optLong("l", 0);
            p.reason = o.optString("r", "");
            p.http = o.optInt("h", 0);
            p.at = o.optLong("t", 0);
            return p;
        }
    }

    /** 全局设置 */
    public static class Settings {
        public int concurrency = 8;
        public int timeoutSec = 6;
        public int retries = 0;
        public boolean probeModelsEndpoint = true;
        public boolean autoProbeOnImport = true;
        public boolean exportOnlyOk = false;
        public String userAgent = "Mozilla/5.0 (Linux; Android 14) ApiGatewayTool/2.0";

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("concurrency", concurrency);
                o.put("timeoutSec", timeoutSec);
                o.put("retries", retries);
                o.put("probeModels", probeModelsEndpoint);
                o.put("autoProbe", autoProbeOnImport);
                o.put("userAgent", userAgent);
            } catch (Exception ignored) {}
            return o;
        }

        public static Settings from(JSONObject o) {
            Settings s = new Settings();
            if (o == null) return s;
            s.concurrency = Math.max(1, Math.min(64, o.optInt("concurrency", 8)));
            s.timeoutSec = Math.max(1, Math.min(180, o.optInt("timeoutSec", 6)));
            s.retries = Math.max(0, Math.min(5, o.optInt("retries", 0)));
            s.probeModelsEndpoint = o.optBoolean("probeModels", true);
            s.autoProbeOnImport = o.optBoolean("autoProbe", true);
            s.userAgent = o.optString("userAgent", s.userAgent);
            return s;
        }
    }

    /** 数据库根 */
    public static class Store {
        public List<Provider> providers = new ArrayList<>();
        public List<Key> keys = new ArrayList<>();
        public Map<String, List<String>> models = new LinkedHashMap<>();  // providerId -> 模型列表
        public List<Ping> pings = new ArrayList<>();                      // 最近测速(仅保留当前 provider/model)
        public Settings settings = new Settings();

        public Provider provider(String id) {
            for (Provider p : providers) if (p.id.equals(id)) return p;
            return null;
        }

        public List<Key> keysOf(String providerId) {
            List<Key> out = new ArrayList<>();
            for (Key k : keys) if (k.providerId.equals(providerId)) out.add(k);
            return out;
        }

        public String toJsonString() {
            JSONObject o = new JSONObject();
            try {
                JSONArray pa = new JSONArray();
                for (Provider p : providers) pa.put(p.toJson());
                JSONArray ka = new JSONArray();
                for (Key k : keys) ka.put(k.toJson());
                JSONObject ma = new JSONObject();
                for (Map.Entry<String, List<String>> e : models.entrySet()) {
                    ma.put(e.getKey(), new JSONArray(e.getValue()));
                }
                JSONArray pi = new JSONArray();
                for (Ping p : pings) pi.put(p.toJson());
                o.put("v", 2);
                o.put("providers", pa);
                o.put("keys", ka);
                o.put("models", ma);
                o.put("pings", pi);
                o.put("settings", settings.toJson());
            } catch (Exception ignored) {}
            return o.toString();
        }

        public static Store parse(String json) {
            Store s = new Store();
            if (json == null || json.trim().isEmpty()) return s;
            try {
                JSONObject o = new JSONObject(json);
                JSONArray pa = o.optJSONArray("providers");
                if (pa != null) for (int i = 0; i < pa.length(); i++) s.providers.add(Provider.from(pa.getJSONObject(i)));
                JSONArray ka = o.optJSONArray("keys");
                if (ka != null) for (int i = 0; i < ka.length(); i++) s.keys.add(Key.from(ka.getJSONObject(i)));
                JSONObject ma = o.optJSONObject("models");
                if (ma != null) {
                    java.util.Iterator<String> it = ma.keys();
                    while (it.hasNext()) {
                        String k = it.next();
                        JSONArray arr = ma.optJSONArray(k);
                        List<String> list = new ArrayList<>();
                        if (arr != null) for (int i = 0; i < arr.length(); i++) list.add(arr.optString(i));
                        s.models.put(k, list);
                    }
                }
                JSONArray pi = o.optJSONArray("pings");
                if (pi != null) for (int i = 0; i < pi.length(); i++) s.pings.add(Ping.from(pi.getJSONObject(i)));
                s.settings = Settings.from(o.optJSONObject("settings"));
            } catch (Exception ignored) {}
            return s;
        }
    }
}
