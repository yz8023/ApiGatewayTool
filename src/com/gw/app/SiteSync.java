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
        String rt = data.optString("refresh_token", "");
        if (!rt.isEmpty()) acc.refreshToken = rt;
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
        if (!stale) return acc.token;

        // 常驻登录：先试 refresh（不消耗密码、也不触发风控），失败再回退密码登录
        if (acc.stayLoggedIn && acc.token != null && !acc.token.isEmpty()) {
            try {
                String t = refresh(acc);
                if (t != null && !t.isEmpty()) return t;
            } catch (Exception ignored) {}
        }
        if (acc.password == null || acc.password.isEmpty())
            throw new Exception("请先填写这个账号的登录密码");
        return login(acc);
    }

    /**
     * 用 refresh_token 静默续期（常驻登录的核心）。
     * 站点支持就续，不支持返回 null，由调用方回退密码登录。
     */
    public static String refresh(Model.Account acc) throws Exception {
        String body = "{\"refresh_token\":\"" + (acc.refreshToken == null ? "" : acc.refreshToken) + "\"}";
        if (acc.refreshToken == null || acc.refreshToken.isEmpty()) return null;
        Net.Res r = Net.send(acc.origin() + "/api/v1/auth/refresh", "POST", body, acc.token, 20);
        JSONObject o = parseObj(r.body);
        if (o == null) return null;
        JSONObject data = o.optJSONObject("data");
        String t = data == null ? "" : data.optString("access_token", "");
        if (t.isEmpty()) return null;
        acc.token = t;
        acc.tokenAt = System.currentTimeMillis();
        String rt = data.optString("refresh_token", "");
        if (!rt.isEmpty()) acc.refreshToken = rt;
        return t;
    }

    /* ==================== 拉取密钥 ==================== */

    public static class RemoteKey {
        public String id = "";
        public String name = "";
        public String key = "";
        public String groupId = "";
        public String groupName = "";
        public String status = "";
        public double quota = -1;       // 总额度
        public double quotaUsed = -1;   // 已用
        public double todayCost = -1;
        public double totalCost = -1;
        public String expiresAt = "";
        public String createdAt = "";
        public boolean unlimited = false;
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
                k.quota = num(it, "quota");
                k.quotaUsed = num(it, "quota_used");
                k.expiresAt = it.optString("expires_at", "");
                k.createdAt = it.optString("created_at", it.optString("createdAt", ""));
                // quota <= 0 表示站点没给上限 = 不限量（不能显示成 0）
                k.unlimited = k.quota <= 0;
                JSONObject st = it.optJSONObject("stats");
                if (st == null) st = it.optJSONObject("usage_stats");
                if (st != null) {
                    k.todayCost = num(st, "today_actual_cost");
                    k.totalCost = num(st, "total_actual_cost");
                }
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

    /** JSON 里的数字可能是字符串、整数、null，统一成 double（缺省 -1） */
    static double num(JSONObject o, String key) {
        if (o == null) return -1;
        Object v = o.opt(key);
        if (v == null || v == JSONObject.NULL) return -1;
        if (v instanceof Number) return ((Number) v).doubleValue();
        try { return Double.parseDouble(String.valueOf(v).trim()); } catch (Exception e) { return -1; }
    }

    /* ==================== 账号余额 / 额度 ==================== */

    /**
     * 读取账号余额与额度。站点不提供时返回 false，界面显示「站点未提供」。
     * 依次尝试：/user/profile（余额）、/user/platform-quotas、/user/dedicated-balance、
     * /user/che（签到/福利余额）。
     */
    public static boolean fetchBalance(Model.Account acc) {
        boolean got = false;
        try {
            String t = ensureToken(acc);
            Net.Res r = Net.send(acc.origin() + "/api/v1/user/profile", "GET", null, t, 20);
            JSONObject o = parseObj(r.body);
            JSONObject d = o == null ? null : o.optJSONObject("data");
            if (d == null && o != null) d = o;      // 有的实现直接把字段放顶层
            if (d != null) {
                double b = num(d, "balance");
                if (b < 0) b = num(d, "dedicated_balance");
                if (b >= 0) { acc.balance = b; got = true; }
                double q = num(d, "quota");
                if (q >= 0) acc.quotaLimit = q;
                double qu = num(d, "quota_used");
                if (qu >= 0) acc.quotaUsed = qu;
            }
        } catch (Exception ignored) {}
        if (acc.balance < 0) {
            try {
                String t = ensureToken(acc);
                Net.Res r = Net.send(acc.origin() + "/api/v1/user/dedicated-balance", "GET", null, t, 20);
                JSONObject o = parseObj(r.body);
                JSONObject d = o == null ? null : o.optJSONObject("data");
                double b = num(d, "balance");
                if (b >= 0) { acc.balance = b; got = true; }
            } catch (Exception ignored) {}
        }
        if (acc.balance < 0) {
            try {
                String t = ensureToken(acc);
                Net.Res r = Net.send(acc.origin() + "/api/v1/user/platform-quotas", "GET", null, t, 20);
                JSONObject o = parseObj(r.body);
                Object d = o == null ? null : o.opt("data");
                if (d instanceof JSONArray) {
                    double sum = 0; boolean any = false;
                    JSONArray arr = (JSONArray) d;
                    for (int i = 0; i < arr.length(); i++) {
                        double b = num(arr.optJSONObject(i), "balance");
                        if (b >= 0) { sum += b; any = true; }
                    }
                    if (any) { acc.balance = sum; got = true; }
                }
            } catch (Exception ignored) {}
        }
        if (got) acc.balAt = System.currentTimeMillis();
        return got;
    }

    /**
     * 每日签到：按账号配置的路径 POST 一次，结果写回账号。
     * 默认 /api/checkin（sub.omniai.cc 等站点的形式），可在账号卡片里改成自己的路径。
     */
    public static boolean checkin(Model.Account acc) {
        String path = acc.checkinPath == null || acc.checkinPath.trim().isEmpty()
                ? "/api/checkin" : acc.checkinPath.trim();
        if (!path.startsWith("/")) path = "/" + path;
        acc.checkinAt = System.currentTimeMillis();
        try {
            String t = ensureToken(acc);
            Net.Res r = Net.send(acc.origin() + path, "POST", "{}", t, 20);
            Object[] j = com.gw.app.FmtExt.judgeCheckin(r.http, r.body);
            boolean ok = (Boolean) j[0];
            acc.checkinStatus = String.valueOf(j[1]);
            if (ok) {
                acc.checkinStreak = com.gw.app.FmtExt.nextStreak(acc.checkinStreak, acc.checkinDay);
                acc.checkinDay = com.gw.app.FmtExt.today();
            }
            return ok;
        } catch (Exception e) {
            acc.checkinStatus = "签到异常：" + (e.getMessage() == null ? "未知" : e.getMessage());
            return false;
        }
    }

    /**
     * 读取账号的用量统计。
     *
     * 站点前端的真实调用是 `GET /api/v1/usage/dashboard/stats`（**不带参数**），
     * 备用的 `/usage/stats` 才吃 period / start_date / end_date。
     * 这里按「最可能成功」的顺序都试一遍，失败时把最后一次的失败原因写进
     * {@link Model.Account#statError}，界面上直接显示出来，而不是默默显示「未获取」。
     */
    public static boolean fetchUsageStats(Model.Account acc) {
        String[][] tries = {
                {"/api/v1/usage/dashboard/stats", ""},
                {"/api/v1/usage/stats", "?period=all"},
                {"/api/v1/usage/stats", ""},
                {"/api/v1/usage/stats", "?start_date=2020-01-01&end_date=2099-12-31"},
        };
        String last = "";
        for (String[] t : tries) {
            try {
                String tok = ensureToken(acc);
                String url = acc.origin() + t[0] + t[1];
                Net.Res r = Net.send(url, "GET", null, tok, 25);
                if (r == null) { last = "无响应"; continue; }
                if (r.http == 404 || r.http == 405) { last = "站点没有 " + t[0] + "（" + r.http + "）"; continue; }
                if (r.http == 401 || r.http == 403) { last = "登录态被拒（" + r.http + "）"; continue; }
                JSONObject o = parseObj(r.body);
                if (o == null) { last = "返回的不是 JSON（" + r.http + "）"; continue; }
                Object inner = o.opt("data") == null ? o : o.opt("data");
                if (applyUsageAny(inner, acc)) {
                    acc.statError = "";
                    acc.statBy = "内置接口 · " + t[0];
                    return true;
                }
                last = "站点未返回统计字段（" + r.http + "）";
            } catch (Exception e) {
                last = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : "：" + e.getMessage());
            }
        }
        acc.statOk = false;
        acc.statError = last.isEmpty() ? "站点未提供统计" : last;
        return false;
    }

    /**
     * 统计可能在 data（对象）、data.stats、data.data 里，逐层试；
     * 也兼容返回数组（取第一条）的情况。
     */
    static boolean applyUsageAny(Object inner, Model.Account acc) {
        return applyUsageDeep(inner, acc, 0);
    }

    private static boolean applyUsageDeep(Object inner, Model.Account acc, int depth) {
        if (inner == null || depth > 3) return false;
        if (inner instanceof JSONObject) {
            JSONObject d = (JSONObject) inner;
            if (applyUsage(d, acc)) return true;
            String[] subs = {"stats", "data", "summary", "usage", "overview", "total", "result"};
            for (String k : subs) {
                Object sub = d.opt(k);
                if (sub != null && !(sub instanceof String)
                        && applyUsageDeep(sub, acc, depth + 1)) return true;
            }
            return false;
        }
        if (inner instanceof JSONArray) {
            JSONArray arr = (JSONArray) inner;
            for (int i = 0; i < arr.length(); i++) {
                if (applyUsageDeep(arr.opt(i), acc, depth + 1)) return true;
            }
        }
        return false;
    }

    /** 把一段统计 JSON 写进账号；任一字段可用就算成功 */
    static boolean applyUsage(JSONObject d, Model.Account acc) {
        if (d == null) return false;
        boolean any = false;
        long total = nzL((long) num(d, "total_tokens"), (long) num(d, "totalTokens"));
        long in = nzL((long) num(d, "total_input_tokens"), (long) num(d, "input_tokens"));
        long out = nzL((long) num(d, "total_output_tokens"), (long) num(d, "output_tokens"));
        long cacheCreate = nzL((long) num(d, "total_cache_creation_tokens"), (long) num(d, "cache_creation_tokens"));
        long cacheRead = nzL((long) num(d, "total_cache_read_tokens"), (long) num(d, "cache_read_tokens"));
        long requests = nzL((long) num(d, "total_requests"), (long) num(d, "request_count"));
        double cost = nzD(num(d, "total_actual_cost"), num(d, "total_cost"));
        double today = nzD(num(d, "today_actual_cost"), num(d, "today_cost"));
        double lat = nzD(num(d, "average_duration_ms"), num(d, "avg_latency_ms"));
        lat = nzD(lat, num(d, "avg_latency"));

        if (total >= 0) { acc.statTotalTokens = total; any = true; }
        if (in >= 0) { acc.statInTokens = in; any = true; }
        if (out >= 0) { acc.statOutTokens = out; any = true; }
        long cache = Math.max(0, cacheCreate) + Math.max(0, cacheRead);
        if (cache > 0) { acc.statCacheTokens = cache; any = true; }
        else if (cacheCreate >= 0 || cacheRead >= 0) { acc.statCacheTokens = 0; }
        if (requests >= 0) { acc.statRequests = requests; any = true; }
        if (cost >= 0) { acc.statTotalCost = cost; any = true; }
        if (today >= 0) { acc.statTodayCost = today; any = true; }
        if (lat >= 0) { acc.statAvgLatency = lat; any = true; }
        if (any) {
            acc.statAt = System.currentTimeMillis();
            acc.statOk = true;
            acc.statError = "";
            acc.statBy = "内置接口";
        }
        return any;
    }

    /** 优先取有值的那个（第二个可能是不存在的 -1） */
    private static long nzL(long a, long b) { return a >= 0 ? a : b; }
    private static double nzD(double a, double b) { return a >= 0 ? a : b; }

    /** 读某个密钥在站点上的额度（/keys/{id}），返回是否拿到 */
    public static boolean fetchKeyQuota(Model.Account acc, RemoteKey rk) {
        if (rk.id == null || rk.id.isEmpty()) return false;
        try {
            String t = ensureToken(acc);
            Net.Res r = Net.send(acc.origin() + "/api/v1/keys/" + rk.id, "GET", null, t, 20);
            JSONObject o = parseObj(r.body);
            JSONObject d = o == null ? null : o.optJSONObject("data");
            if (d == null) return false;
            double q = num(d, "quota");
            rk.quota = q;
            rk.unlimited = q <= 0;
            double qu = num(d, "quota_used");
            if (qu >= 0) rk.quotaUsed = qu;
            rk.expiresAt = d.optString("expires_at", "");
            rk.createdAt = d.optString("created_at", d.optString("createdAt", ""));
            JSONObject st = d.optJSONObject("stats");
            if (st != null) {
                rk.todayCost = num(st, "today_actual_cost");
                rk.totalCost = num(st, "total_actual_cost");
            }
            return q >= 0 || qu >= 0;
        } catch (Exception ignored) { return false; }
    }

    private static JSONObject parseObj(String body) {
        if (body == null || body.trim().isEmpty()) return null;
        try { return new JSONObject(body); } catch (Exception e) { return null; }
    }

    /* ==================== 合并进本地 ==================== */

    /** 抓取原始数据（不合并），供脚本加工后再走 merge */
    public static List<RemoteKey> fetchForScript(Model.Account acc) throws Exception {
        return fetchKeys(acc);
    }

    /** 把脚本加工后的 JSON 数组转成 RemoteKey 列表 */
    public static List<RemoteKey> parseRemoteKeys(String json) {
        List<RemoteKey> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.optJSONObject(i);
                if (it == null) continue;
                RemoteKey k = new RemoteKey();
                k.id = it.optString("id", "");
                k.name = it.optString("name", it.optString("note", ""));
                k.key = it.optString("key", it.optString("value", ""));
                Object g = it.opt("group_id");
                k.groupId = g == null || g == JSONObject.NULL ? "" : String.valueOf(g);
                k.groupName = it.optString("group_name", it.optString("groupName", ""));
                k.status = it.optString("status", "");
                k.quota = num(it, "quota");
                k.quotaUsed = num(it, "quota_used");
                k.todayCost = num(it, "today_actual_cost");
                k.totalCost = num(it, "total_actual_cost");
                k.expiresAt = it.optString("expires_at", "");
                if (!k.key.isEmpty()) out.add(k);
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** 合并一组远程密钥（脚本路径用） */
    public static Result mergeOnly(Model.Store store, Model.Account acc, List<RemoteKey> remote) {
        Map<String, String> groups = fetchGroups(acc);
        return merge(store, acc, remote, groups);
    }

    public static Result sync(Model.Store store, Model.Account acc) {
        Result res = new Result();
        try {
            List<RemoteKey> remote = fetchKeys(acc);
            Map<String, String> groups = fetchGroups(acc);
            Result r = merge(store, acc, remote, groups);
            // 账号余额与用量统计顺带刷新（站点不支持就保持「未获取」）
            fetchBalance(acc);
            fetchUsageStats(acc);
            return r;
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
                p.imported = false;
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
                    k.quota = rk.quota; k.quotaUsed = rk.quotaUsed;
                    k.createdAt = rk.createdAt; k.unlimited = rk.unlimited;
                    k.todayCost = rk.todayCost; k.totalCost = rk.totalCost;
                    k.expiresAt = rk.expiresAt;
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
                    if (rk.quota >= 0 && rk.quota != k.quota) { k.quota = rk.quota; changed = true; }
                    if (rk.unlimited != k.unlimited) { k.unlimited = rk.unlimited; changed = true; }
                    if (rk.createdAt != null && !rk.createdAt.isEmpty()
                            && !rk.createdAt.equals(k.createdAt)) { k.createdAt = rk.createdAt; changed = true; }
                    if (rk.quotaUsed >= 0 && rk.quotaUsed != k.quotaUsed) { k.quotaUsed = rk.quotaUsed; changed = true; }
                    if (rk.todayCost >= 0 && rk.todayCost != k.todayCost) { k.todayCost = rk.todayCost; changed = true; }
                    if (rk.totalCost >= 0 && rk.totalCost != k.totalCost) { k.totalCost = rk.totalCost; changed = true; }
                    if (rk.expiresAt != null && !rk.expiresAt.isEmpty()
                            && !rk.expiresAt.equals(k.expiresAt)) { k.expiresAt = rk.expiresAt; changed = true; }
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
