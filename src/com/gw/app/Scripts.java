package com.gw.app;

import org.json.JSONObject;

/**
 * 账号级 JS 脚本注入。
 *
 * 站点接口五花八门，有些站点返回值要再加工、或者密钥列表要调私有接口才拿得到。
 * 这里允许给每个账号配一段 JS（也可以给所有账号用一段共用脚本）：
 *
 *   输入：window.__gw = { origin, email, password, token, keys:[{id,name,key,status,group_id}] }
 *   输出：在脚本末尾把结果写回 window.__gwOut = { keys:[...], balance: 12.3, quota: 20, quotaUsed: 7.5 }
 *        （也可以返回一个数组 / 对象，App 会尽量解析）
 *
 * 脚本在本机 WebView 沙箱里跑，不联网、不影响站点；没有 WebView 时直接跳过，
 * 功能不会因为脚本而丢失（内置解析照常工作）。
 */
public class Scripts {

    /** 共用脚本对所有账号生效；account.script 优先 */
    public static String effective(Model.Account a, Model.Store store) {
        String per = a == null || a.script == null ? "" : a.script.trim();
        if (!per.isEmpty()) return per;
        String shared = store == null || store.settings == null ? "" : store.settings.sharedScript;
        return shared == null ? "" : shared.trim();
    }

    /** 脚本输入：把站点原始数据塞进 window.__gw */
    public static String inputJson(Model.Account a, String keysJson) {
        JSONObject o = new JSONObject();
        try {
            o.put("origin", a == null ? "" : a.origin());
            o.put("email", a == null ? "" : a.email);
            o.put("password", a == null ? "" : a.password);
            o.put("token", a == null || a.token == null ? "" : a.token);
            o.put("keys", keysJson == null || keysJson.isEmpty() ? new org.json.JSONArray() : new org.json.JSONArray(keysJson));
            o.put("balance", a == null ? -1 : a.balance);
            o.put("quota", a == null ? -1 : a.quotaLimit);
            o.put("quotaUsed", a == null ? -1 : a.quotaUsed);
        } catch (Exception ignored) {}
        return o.toString();
    }

    /** 包一层：注入 window.__gw，跑用户脚本，最后把 window.__gwOut 序列化出来 */
    public static String wrap(String inputJson, String userScript) {
        return "(function(){window.__gw=" + inputJson + ";"
                + "window.__gwOut=null;"
                + "try{"
                + (userScript == null ? "" : userScript) + "\n"
                + "if(window.__gwOut===null||window.__gwOut===undefined){"
                + "  window.__gwOut = (typeof result!=='undefined')?result:(typeof __gwResult!=='undefined'?__gwResult:window.__gw);"
                + "}"
                + "}catch(e){window.__gwOut={error:String(e&&e.message||e)};}"
                + "return JSON.stringify(window.__gwOut);})()";
    }

    /** 脚本执行结果：可改的余额/额度 + 可选替换的密钥数组 */
    public static class Out {
        public double balance = Double.NaN;
        public double quota = Double.NaN;
        public double quotaUsed = Double.NaN;
        public String keysJson = null;   // 非空则用它替换本次同步的密钥
        public String error = null;
    }

    /** 解析脚本返回值（容错：数组 = 密钥；对象 = 上面那些字段） */
    public static Out parse(String json) {
        Out out = new Out();
        if (json == null || json.trim().isEmpty()) return out;
        String t = json.trim();
        try {
            if (t.startsWith("[")) {
                out.keysJson = t;
                return out;
            }
            JSONObject o = new JSONObject(t);
            if (o.has("error")) out.error = o.optString("error", "脚本执行失败");
            out.balance = SiteSync.num(o, "balance");
            out.quota = SiteSync.num(o, "quota");
            out.quotaUsed = SiteSync.num(o, "quotaUsed");
            if (o.optJSONArray("keys") != null) out.keysJson = o.optJSONArray("keys").toString();
        } catch (Exception e) {
            out.error = "脚本返回值不是合法 JSON";
        }
        return out;
    }
}
