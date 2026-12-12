package com.gw.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 站点账号同步：用邮箱/密码登录站点，抓取该账号下的全部 API Key（含备注/分组/状态），
 * 自动归档成「一个账号 = 一个网关」。同一站点可挂多个账号，互不覆盖。
 *
 * 以 keyruo.com 的接口为准（同源 One API 系面板基本通用）：
 *   POST {origin}/api/v1/auth/login   {email,password}      -> {data:{access_token,...}}
 *   GET  {origin}/api/v1/keys?page=1&page_size=100          -> {data:{items:[...]}}
 *   GET  {origin}/api/v1/groups/available                   -> 分组 id -> 名称
 * 密钥调用地址固定为 {origin}/v1（兼容 OpenAI / Anthropic 两种协议）。
 */
public class SiteSync {

    private static final int PAGE_SIZE = 100;
    private static final int MAX_PAGES = 30;

    /** 同步结果 */
    public static class Result {
        public boolean ok;
        public String error = "";
        public int total;
        public int added;
        public int updated;
        public int removed;
        public String providerId;

        public String summary() {
            if (!ok) return "同步失败：" + error;
            StringBuilder sb = new StringBuilder();
            sb.append("同步完成 · 新增 ").append(added);
            if (updated > 0) sb.append(" · 更新 ").append(updated);
            if (removed > 0) sb.append(" · 移除 ").append(removed);
            sb.append(" · 合计 ").append(total);
            return sb.toString();
        }
    }

    /* ==================== 登录 ==================== */

    public static String login(Model.Account acc) throws Exception {
        // 先清掉本账号旧令牌：登录失败时它就停在「未登录」，不会被误当成已登录
        acc.logout();
        String body = new JSONObject()
                .put("email", acc.email == null ? "" : acc.email.trim())
                .put("password", acc.password == null ? "" : acc.password)
                .toString();
        Net.Res r = Net.send(acc.origin() + "/api/v1/auth/login", "POST", body, null, 20);
        JSONObject o = parseObj(r.body);
        if (o == null) throw new Exception(r.http == 0 ? "无法连接站点" : "HTTP " + r.http);
        boolean okCode = o.optInt("code", 0) == 0;
        JSONObject data = o.optJSONObject("data");
        if (!okCode && data == null) {
            String msg = o.optString("message", "");
            if (msg.isEmpty()) msg = "登录失败（HTTP " + r.http + "）";
            throw new Exception(msg);
        }
        if (data == null) throw new Exception("站点返回格式异常");
        String token = data.optString("access_token", "");
        if (token.isEmpty()) token = data.optString("token", "");
        if (token.isEmpty()) {
            if (data.optBoolean("requires_2fa", false))
                throw new Exception("该账号开了两步验证，请先在网站上关闭再同步");
            throw new Exception("没有拿到访问令牌");
        }
        acc.token = token;
        acc.tokenAt = System.currentTimeMillis();
        acc.lastError = "";
        return token;
    }

    /** 强制重新登录某个账号：只作废它自己的令牌，其他账号的登录态原样保留 */
    public static String relogin(Model.Account acc) throws Exception {
        acc.logout();
        return login(acc);
    }

    private static String ensureToken(Model.Account acc) throws Exception {
        boolean stale = !acc.loggedIn();
        if (stale) {
            if (acc.password == null || acc.password.isEmpty())
                throw new Exception("请先填写这个账号的登录密码");
            return login(acc);
        }
        return acc.token;
    }

    /* ==================== 拉取密钥 ==================== */

    public static class RemoteKey {
        public String id = "";
        public String name = "";
        public String key = "";
        public String groupId = "";
        public String groupName = "";
        public String status = "";
    }

    public static List<RemoteKey> fetchKeys(Model.Account acc) throws Exception {
        String token = ensureToken(acc);
        List<RemoteKey> out = new ArrayList<>();
        for (int page = 1; page <= MAX_PAGES; page++) {
            String url = acc.origin() + "/api/v1/keys?page=" + page + "&page_size=" + PAGE_SIZE;
            Net.Res r = Net.send(url, "GET", null, token, 25);
            if (r.http == 401 || r.http == 403) throw new Exception("登录状态已失效，请重新输入密码");
            JSONObject o = parseObj(r.body);
            if (o == null) throw new Exception(r.http == 0 ? "无法连接站点" : "HTTP " + r.http);
            JSONObject data = o.optJSONObject("data");
            JSONArray items = data == null ? null : data.optJSONArray("items");
            if (items == null) items = o.optJSONArray("items");
            if (items == null) {
                if (r.http >= 400) throw new Exception("HTTP " + r.http + " " + o.optString("message", ""));
                break;
            }
            for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.optJSONObject(i);
                if (it == null) continue;
                RemoteKey k = new RemoteKey();
                k.id = it.optString("id", "");
                k.name = it.optString("name", "");
                k.key = it.optString("key", "");
                Object g = it.opt("group_id");
                k.groupId = g == null || g == JSONObject.NULL ? "" : String.valueOf(g);
                k.groupName = it.optString("group_name", "");
                k.status = it.optString("status", "");
                if (k.key.isEmpty()) continue;
                out.add(k);
            }
            int total = data == null ? 0 : data.optInt("total", 0);
            if (items.length() < PAGE_SIZE || (total > 0 && out.size() >= total)) break;
        }
        return out;
    }

    public static Map<String, String> fetchGroups(Model.Account acc) {
        Map<String, String> m = new LinkedHashMap<>();
        try {
            Net.Res r = Net.send(acc.origin() + "/api/v1/groups/available", "GET", null, acc.token, 15);
            JSONObject o = parseObj(r.body);
            if (o == null) return m;
            Object data = o.opt("data");
            JSONArray arr = data instanceof JSONArray ? (JSONArray) data
                    : (data instanceof JSONObject ? ((JSONObject) data).optJSONArray("items") : null);
            if (arr == null) return m;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject g = arr.optJSONObject(i);
                if (g == null) continue;
                m.put(String.valueOf(g.opt("id")), g.optString("name", ""));
            }
        } catch (Exception ignored) {}
        return m;
    }

    private static JSONObject parseObj(String body) {
        if (body == null || body.trim().isEmpty()) return null;
        try { return new JSONObject(body); } catch (Exception e) { return null; }
    }

    /* ==================== 合并进本地 ==================== */

    public static Result sync(Model.Store store, Model.Account acc) {
        Result res = new Result();
        try {
            List<RemoteKey> remote = fetchKeys(acc);
            Map<String, String> groups = fetchGroups(acc);
            return merge(store, acc, remote, groups);
        } catch (Exception e) {
            res.ok = false;
            res.error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            acc.lastError = res.error;
            return res;
        }
    }

    /** 把站点返回的密钥合并进本地（纯逻辑，便于单测） */
    public static Result merge(Model.Store store, Model.Account acc,
                               List<RemoteKey> remote, Map<String, String> groups) {
        Result res = new Result();
        {
            Model.Provider p = null;
            for (Model.Provider x : store.providers) {
                if (acc.id.equals(x.accountId)) { p = x; break; }
            }
            if (p == null) {
                p = new Model.Provider(App.uid("p"), defaultName(acc), acc.origin() + "/v1");
                p.accountId = acc.id;
                p.hostGroup = SmartParser.hostOf(p.url);
                store.providers.add(0, p);
            }
            res.providerId = p.id;

            Map<String, Model.Key> byRemote = new LinkedHashMap<>();
            Map<String, Model.Key> byValue = new LinkedHashMap<>();
            for (Model.Key k : store.keysOf(p.id)) {
                if (k.remoteId != null && !k.remoteId.isEmpty()) byRemote.put(k.remoteId, k);
                byValue.put(k.value, k);
            }

            Map<String, Model.Key> seen = new LinkedHashMap<>();
            for (RemoteKey rk : remote) {
                Model.Key k = rk.id.isEmpty() ? null : byRemote.get(rk.id);
                if (k == null) k = byValue.get(rk.key);
                String group = groups.get(rk.groupId);
                if (group == null || group.isEmpty()) group = rk.groupName;
                if (k == null) {
                    k = new Model.Key(App.uid("k"), p.id, rk.key);
                    k.remoteId = rk.id;
                    k.note = rk.name;
                    k.groupName = group;
                    k.remoteStatus = rk.status;
                    k.enabled = !"inactive".equalsIgnoreCase(rk.status);
                    store.keys.add(k);
                    res.added++;
                } else {
                    boolean changed = false;
                    if (!rk.name.equals(k.note)) { k.note = rk.name; changed = true; }
                    if (!rk.id.equals(k.remoteId)) { k.remoteId = rk.id; changed = true; }
                    if (group != null && !group.equals(k.groupName)) { k.groupName = group; changed = true; }
                    if (!rk.status.equals(k.remoteStatus)) {
                        k.remoteStatus = rk.status;
                        if ("inactive".equalsIgnoreCase(rk.status)) k.enabled = false;
                        changed = true;
                    }
                    if (changed) res.updated++;
                }
                seen.put(k.id, k);
            }

            List<Model.Key> gone = new ArrayList<>();
            for (Model.Key k : store.keysOf(p.id)) {
                boolean fromSync = k.remoteId != null && !k.remoteId.isEmpty();
                if (fromSync && !seen.containsKey(k.id)) gone.add(k);
            }
            if (!gone.isEmpty()) {
                store.keys.removeAll(gone);
                res.removed = gone.size();
            }

            store.invalidate();
            acc.keyCount = remote.size();
            acc.syncedAt = System.currentTimeMillis();
            acc.lastError = "";
            res.total = remote.size();
            res.ok = true;
        }
        return res;
    }

    static String defaultName(Model.Account acc) {
        String host = SmartParser.hostOf(acc.origin() + "/v1");
        String mail = acc.email == null ? "" : acc.email;
        int at = mail.indexOf('@');
        String who = at > 0 ? mail.substring(0, at) : mail;
        if (host.isEmpty()) host = "keyruo";
        return who.isEmpty() ? host : host + " · " + who;
    }
}
