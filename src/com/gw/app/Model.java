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
    /** 一个站点的登录账号（同一站点可挂多个账号，各自同步各自的密钥） */
    /** 余额快照：每次同步/一键拉取取到余额就记一条，用来画走势图 */
    public static class BalancePoint {
        public String accountId = "";
        public long at;
        public double balance = -1;      // 账户余额
        public double quotaLimit = -1;   // 总额度
        public double quotaUsed = -1;

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("a", accountId); o.put("t", at);
                o.put("b", balance); o.put("ql", quotaLimit); o.put("qu", quotaUsed);
            } catch (Exception ignored) {}
            return o;
        }

        public static BalancePoint from(JSONObject o) {
            BalancePoint b = new BalancePoint();
            if (o == null) return b;
            b.accountId = o.optString("a", "");
            b.at = o.optLong("t", 0);
            b.balance = o.optDouble("b", -1);
            b.quotaLimit = o.optDouble("ql", -1);
            b.quotaUsed = o.optDouble("qu", -1);
            return b;
        }
    }

    public static class Account {
        public String id;
        public String base;          // https://keyruo.com
        public String email;
        /** 账号「设置」页的「高级」段是否展开（脚本 / 走势折叠在里面） */
        public boolean advancedOpen = true;
        public String password = ""; // 本机保存，便于一键刷新
        public String token;
        public long tokenAt;
        public long syncedAt;
        public int keyCount;
        public String lastError = "";
        /** 账号备注（自己起的名，例如「主力号」「客户 A」），显示在账号卡片标题 */
        public String note = "";
        /** 账号卡片是否展开（就地编辑区）。收起时只显示备注/邮箱/余额/可用密钥数 */
        public boolean expanded = false;
        /** 账号卡片展开后的小页签：0 概览 / 1 密钥 / 2 统计 / 3 设置 */
        public transient int tab = 0;
        /** 这个账号专用的 JS 脚本（留空则用设置里的共用脚本） */
        public String script = "";
        /** 脚本来源文件名（从文件导入时记录，方便确认装的是哪个脚本） */
        public String scriptFile = "";
        /** 上次脚本执行日志（最多 60 行）与结果，用来判断「到底成没成功」 */
        public String scriptLog = "";
        public String scriptStatus = "";   // 例如「成功 · 14 条日志 · 11:20」或「脚本异常：…」
        public long scriptAt = 0;
        /** 应用启动 / 打开时自动拉取同步（只对这一���账号生效） */
        public boolean autoSync = true;
        /**
         * 常驻登录（默认开）：令牌过期就用本机密码静默续上，App 在跑就一直保持在线，
         * 不需要「还剩几分钟」也不会掉登录。关掉后只在手动同步时登录。
         */
        public boolean stayLoggedIn = true;
        /** 站点下发的 refresh_token（用于静默续期，没有就回退密码登录） */
        public String refreshToken = "";
        /** 站点余额（USD），-1 表示站点没返回 */
        public double balance = -1;
        /** 账户总额度与已用（部分站点有），-1 表示没有 */
        public double quotaLimit = -1;
        public double quotaUsed = -1;
        /** 余额/额度最近一次读取时间 */
        public long balAt = 0;

        // ---------- 每日签到（部分站点有） ----------
        /** 是否把这个账号纳入「一键签到」 */
        public boolean checkin = false;
        /** 签到接口路径（留空用站点默认 /api/checkin） */
        public String checkinPath = "";
        /** 最近一次签到成功的日期 yyyy-MM-dd */
        public String checkinDay = "";
        /** 连续签到天数 */
        public int checkinStreak = 0;
        /** 最近一次签到结果（成功 / 今天已签到 / 失败原因） */
        public String checkinStatus = "";
        public long checkinAt = 0;

        // ---------- 站点用量统计（来自 /api/v1/usage/stats） ----------
        public long statTotalTokens = -1;      // 总 Token
        public long statInTokens = -1;         // 输入
        public long statOutTokens = -1;        // 输出
        public long statCacheTokens = -1;      // 缓存（创建 + 读取）
        public long statRequests = -1;         // 总请求数
        public double statTotalCost = -1;      // 总消费
        public double statTodayCost = -1;      // 今日消费
        public double statAvgLatency = -1;     // 平均耗时（毫秒）
        public long statAt = 0;                // 统计读取时间
        public boolean statUnlimited = false;  // 站点返回的额度是「不限量」
        /** 统计是否已从站点取到（false 时界面显示「未获取」，不显示 0） */
        public boolean statOk = false;
        /** 上次抓统计失败的原因（显示在界面，方便判断是站点没接口还是登录态问题） */
        public String statError = "";
        /** 统计来源（内置接口 / 内置统计抓取脚本 · 接口路径），显示用 */
        public String statBy = "";

        // ---------- 站点统计抓取脚本（接口因站点而异时用）----------
        public String statScript = "";       // 空 = 用内置抓取脚本
        public String statScriptName = "";
        public String statScriptStatus = "";
        public long statScriptAt = 0;
        public String statLog = "";

        public Account() {}
        public Account(String id, String base, String email) {
            this.id = id; this.base = base; this.email = email;
        }

        /**
         * 令牌有效期。站点 access_token 一般半小时，这里按 20 分钟主动续期，
         * 续期是全自动的（用本机保存的密码静默重新登录），用户不需要管「还剩几分」。
         */
        public static final long TTL = 20 * 60 * 1000L;

        /** 这个账号此刻是否已登录（只判断它自己的令牌，跟别的账号无关） */
        public boolean loggedIn() {
            return token != null && !token.isEmpty()
                    && System.currentTimeMillis() - tokenAt < TTL;
        }

        /** 已登录还剩多少分钟（未登录返回 0） */
        public int minutesLeft() {
            if (token == null || token.isEmpty()) return 0;
            long left = TTL - (System.currentTimeMillis() - tokenAt);
            return left <= 0 ? 0 : (int) (left / 60000L);
        }

        /** 清掉本账号的登录态（不影响其他账号的令牌） */
        public void logout() {
            token = "";
            tokenAt = 0;
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id); o.put("base", base); o.put("email", email);
                o.put("password", password == null ? "" : password);
                o.put("token", token == null ? "" : token);
                o.put("tokenAt", tokenAt); o.put("syncedAt", syncedAt);
                o.put("keyCount", keyCount);
                o.put("lastError", lastError == null ? "" : lastError);
                o.put("note", note == null ? "" : note);
                o.put("script", script == null ? "" : script);
                o.put("scriptFile", scriptFile == null ? "" : scriptFile);
                o.put("scriptLog", scriptLog == null ? "" : scriptLog);
                o.put("scriptStatus", scriptStatus == null ? "" : scriptStatus);
                o.put("scriptAt", scriptAt);
                o.put("autoSync", autoSync);
                o.put("stayLoggedIn", stayLoggedIn);
                o.put("refreshToken", refreshToken == null ? "" : refreshToken);
                o.put("expanded", expanded);
                o.put("balance", balance);
                o.put("quotaLimit", quotaLimit);
                o.put("quotaUsed", quotaUsed);
                o.put("balAt", balAt);
                o.put("checkin", checkin);
                o.put("checkinPath", checkinPath == null ? "" : checkinPath);
                o.put("checkinDay", checkinDay == null ? "" : checkinDay);
                o.put("checkinStreak", checkinStreak);
                o.put("checkinStatus", checkinStatus == null ? "" : checkinStatus);
                o.put("checkinAt", checkinAt);
                o.put("statTotalTokens", statTotalTokens);
                o.put("statInTokens", statInTokens);
                o.put("statOutTokens", statOutTokens);
                o.put("statCacheTokens", statCacheTokens);
                o.put("statRequests", statRequests);
                o.put("statTotalCost", statTotalCost);
                o.put("statTodayCost", statTodayCost);
                o.put("statAvgLatency", statAvgLatency);
                o.put("statAt", statAt);
                o.put("statUnlimited", statUnlimited);
                o.put("statOk", statOk);
                o.put("statError", statError == null ? "" : statError);
                o.put("statBy", statBy == null ? "" : statBy);
                o.put("statScript", statScript == null ? "" : statScript);
                o.put("statScriptName", statScriptName == null ? "" : statScriptName);
                o.put("statScriptStatus", statScriptStatus == null ? "" : statScriptStatus);
                o.put("statScriptAt", statScriptAt);
                o.put("statLog", statLog == null ? "" : statLog);
            } catch (Exception ignored) {}
            return o;
        }

        public static Account from(JSONObject o) {
            Account a = new Account();
            a.id = o.optString("id", "");
            a.base = o.optString("base", "");
            a.email = o.optString("email", "");
            a.password = o.optString("password", "");
            a.token = o.optString("token", "");
            a.tokenAt = o.optLong("tokenAt", 0);
            a.syncedAt = o.optLong("syncedAt", 0);
            a.keyCount = o.optInt("keyCount", 0);
            a.lastError = o.optString("lastError", "");
            a.note = o.optString("note", "");
            a.script = o.optString("script", "");
            a.scriptFile = o.optString("scriptFile", "");
            a.scriptLog = o.optString("scriptLog", "");
            a.scriptStatus = o.optString("scriptStatus", "");
            a.scriptAt = o.optLong("scriptAt", 0);
            a.autoSync = o.optBoolean("autoSync", true);
            a.stayLoggedIn = o.optBoolean("stayLoggedIn", true);
            a.refreshToken = o.optString("refreshToken", "");
            a.expanded = o.optBoolean("expanded", false);
            a.balance = o.optDouble("balance", -1);
            a.quotaLimit = o.optDouble("quotaLimit", -1);
            a.quotaUsed = o.optDouble("quotaUsed", -1);
            a.balAt = o.optLong("balAt", 0);
            a.checkin = o.optBoolean("checkin", false);
            a.checkinPath = o.optString("checkinPath", "");
            a.checkinDay = o.optString("checkinDay", "");
            a.checkinStreak = o.optInt("checkinStreak", 0);
            a.checkinStatus = o.optString("checkinStatus", "");
            a.checkinAt = o.optLong("checkinAt", 0);
            a.statTotalTokens = o.optLong("statTotalTokens", -1);
            a.statInTokens = o.optLong("statInTokens", -1);
            a.statOutTokens = o.optLong("statOutTokens", -1);
            a.statCacheTokens = o.optLong("statCacheTokens", -1);
            a.statRequests = o.optLong("statRequests", -1);
            a.statTotalCost = o.optDouble("statTotalCost", -1);
            a.statTodayCost = o.optDouble("statTodayCost", -1);
            a.statAvgLatency = o.optDouble("statAvgLatency", -1);
            a.statAt = o.optLong("statAt", 0);
            a.statUnlimited = o.optBoolean("statUnlimited", false);
            a.statOk = o.optBoolean("statOk", false);
            a.statError = o.optString("statError", "");
            a.statBy = o.optString("statBy", "");
            a.statScript = o.optString("statScript", "");
            a.statScriptName = o.optString("statScriptName", "");
            a.statScriptStatus = o.optString("statScriptStatus", "");
            a.statScriptAt = o.optLong("statScriptAt", 0);
            a.statLog = o.optString("statLog", "");
            return a;
        }

        /** 登录网站用的根地址 */
        public String origin() {
            String b = base == null ? "" : base.trim();
            b = b.replaceAll("/+$", "");
            if (b.isEmpty()) return "https://keyruo.com";
            if (!b.startsWith("http")) b = "https://" + b;
            return b.replaceAll("/api/v1$", "");
        }

        public String label() {
            String host = origin().replaceFirst("^https?://", "");
            if (note != null && !note.isEmpty()) return note;
            return email == null || email.isEmpty() ? host : email + " · " + host;
        }
    }

    /**
     * v2.16 模型路由组：把一个逻辑模型名（如 gpt-5.5）映射到多个候选密钥，
     * 客户端只用组名，主密钥失败时自动换下一个（All-in 的「虚拟模型组 + 故障切换」）。
     */
    public static class RouteGroup {
        public String id;
        public String name;              // 组名（客户端里用的模型名）
        public List<String> keyIds = new ArrayList<>();
        public boolean enabled = true;
        public long hit = 0;             // 命中次数（本地统计）
        public long failover = 0;        // 切换次数
        public String lastNote = "";

        public RouteGroup() {}
        public RouteGroup(String id, String name) { this.id = id; this.name = name; }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id); o.put("name", name); o.put("enabled", enabled);
                JSONArray a = new JSONArray();
                if (keyIds != null) for (String k : keyIds) a.put(k);
                o.put("keyIds", a);
                o.put("hit", hit); o.put("failover", failover);
                o.put("lastNote", lastNote == null ? "" : lastNote);
            } catch (Exception ignored) {}
            return o;
        }

        public static RouteGroup from(JSONObject o) {
            RouteGroup g = new RouteGroup();
            g.id = o.optString("id", "");
            g.name = o.optString("name", "");
            g.enabled = o.optBoolean("enabled", true);
            g.hit = o.optLong("hit", 0);
            g.failover = o.optLong("failover", 0);
            g.lastNote = o.optString("lastNote", "");
            JSONArray a = o.optJSONArray("keyIds");
            if (a != null) for (int i = 0; i < a.length(); i++) g.keyIds.add(a.optString(i, ""));
            return g;
        }
    }

    public static class Provider {
        public String id;          // 稳定 id
        public String accountId;   // 来自哪个登录账号（可空）
        public String name;        // 显示名
        public String url;         // https://host/v1
        public long createdAt;
        public String apiMode = "";  // 自动探测出可用协议: chat / responses / anthropic
        /** 同一网关地址的自动归类组（host 相同即同组） */
        public String hostGroup = "";
        /** true = 手动导入/新增的网关；false = 由站点账号同步生成（两类在界面上分开显示） */
        public boolean imported = true;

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
                o.put("accountId", accountId == null ? "" : accountId);
                o.put("hostGroup", hostGroup == null ? "" : hostGroup);
                o.put("imported", imported);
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
            p.accountId = o.optString("accountId", "");
            if (p.accountId == null || p.accountId.isEmpty()) p.accountId = null;
            p.hostGroup = o.optString("hostGroup", "");
            p.imported = o.optBoolean("imported", true);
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

        /** 统一入口：enable/disable 都走这里，检测和导出读的都是同一个字段 */
        public void setEnabled(boolean on) { enabled = on; }

        public boolean isEnabled() { return enabled; }


        // 最近一次检测
        public int status = ST_UNKNOWN;
        public int http;              // HTTP 状态码
        public long latency;          // ms
        public String message = "";   // 失败原因 / 摘要
        public int models = 0;        // /models 返回数量
        public long checkedAt = 0;
        public String remoteId;       // 站点上的密钥 id（同步用）
        public String groupName;      // 站点分组名
        public String remoteStatus;   // active / quota_exhausted / expired ...
        public double quota = -1;      // 站点上的总额度（USD），-1 = 不限/未知
        public double quotaUsed = -1;  // 已用额度
        public double todayCost = -1;  // 今日花费
        public double totalCost = -1;  // 累计花费
        public String expiresAt = "";   // 过期时间（原样，空 = 永久）
        public String createdAt = "";    // 创建时间（原样）
        public boolean unlimited = false; // 站点标注的额度不限量

        public double balance = -1;   // 若网关提供余额
        public String balanceText = "";

        public static final int ST_UNKNOWN = 0;
        public static final int ST_OK = 1;
        public static final int ST_WARN = 2;  // 可用但受限(额度/限流)
        public static final int ST_BAD = 3;
        public static final int ST_RUNNING = 4;

        /** 这个密钥正在被「一键测速全部」跑到哪个模型（空 = 没在跑） */
        public transient String runningModel = "";
        /** 这一轮批量测速里，已经测完 / 一共要测多少个模型 */
        public transient int sweepDone = 0, sweepTotal = 0;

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
                o.put("note", note == null ? "" : note);
                o.put("enabled", enabled);
                o.put("status", status); o.put("http", http); o.put("latency", latency);
                o.put("message", message == null ? "" : message); o.put("models", models);
                o.put("checkedAt", checkedAt); o.put("remoteId", remoteId == null ? "" : remoteId);
                o.put("groupName", groupName == null ? "" : groupName);
                o.put("remoteStatus", remoteStatus == null ? "" : remoteStatus);
                o.put("quota", quota);
                o.put("quotaUsed", quotaUsed);
                o.put("todayCost", todayCost);
                o.put("totalCost", totalCost);
                o.put("expiresAt", expiresAt == null ? "" : expiresAt);
                o.put("createdAt", createdAt == null ? "" : createdAt);
                o.put("unlimited", unlimited);
                o.put("balance", balance);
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
            k.remoteId = o.optString("remoteId", "");
            k.groupName = o.optString("groupName", "");
            k.remoteStatus = o.optString("remoteStatus", "");
            k.quota = o.optDouble("quota", -1);
            k.quotaUsed = o.optDouble("quotaUsed", -1);
            k.todayCost = o.optDouble("todayCost", -1);
            k.totalCost = o.optDouble("totalCost", -1);
            k.expiresAt = o.optString("expiresAt", "");
            k.createdAt = o.optString("createdAt", "");
            k.unlimited = o.optBoolean("unlimited", false);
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
        /** 导出时按测速结果排序（可用在前、延迟低的在前） */
        public boolean exportSortBySpeed = false;
        /** 导出纯文本 / Markdown 时按网关分组（组间加标题） */
        public boolean exportGroupByProvider = false;
        public String userAgent = "Mozilla/5.0 (Linux; Android 14) ApiGatewayTool/2.0";
        /** 外观：0 = 跟随系统，1 = 强制深色，2 = 强制浅色 */
        public int themeMode = 0;
        /** 主题色下标（0 星蓝 / 1 薰紫 / 2 青碧 / 3 珊瑚） */
        public int themeColor = 0;
        /** 低余额提醒阈值（<=0 表示关闭） */
        public double lowBalance = 0;
        /** 脱敏规则掩码（bit i = 第 i 条规则） */
        public long maskRules = -1;      // -1 = 用默认（前 3 条）
        public String maskRegex = "";    // 自定义正则
        public String maskReplace = "***";
        /** 用法用量水位：超过 limit 提示，达到 warnRatio 提示 */
        public long usageLimit = 0;
        public double usageWarn = 0.8;
        /** 故障切换：主密钥失败时自动推荐 / 记住备用密钥 */
        public boolean autoFallback = true;
        /** 本地网关服务（客户端接入）端口与口令 */
        public int gatewayPort = 3425;
        public String gatewayToken = "";
        /** 所有账号共用的 JS 脚本（账号自己的脚本优先） */
        public String sharedScript = "";
        public String sharedScriptFile = "";

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("concurrency", concurrency);
                o.put("exportSortBySpeed", exportSortBySpeed);
                o.put("exportGroupByProvider", exportGroupByProvider);
                o.put("timeoutSec", timeoutSec);
                o.put("retries", retries);
                o.put("probeModels", probeModelsEndpoint);
                o.put("autoProbe", autoProbeOnImport);
                o.put("userAgent", userAgent);
                o.put("themeMode", themeMode);
                o.put("themeColor", themeColor);
                o.put("lowBalance", lowBalance);
                o.put("maskRules", maskRules);
                o.put("maskRegex", maskRegex == null ? "" : maskRegex);
                o.put("maskReplace", maskReplace == null ? "***" : maskReplace);
                o.put("usageLimit", usageLimit);
                o.put("usageWarn", usageWarn);
                o.put("autoFallback", autoFallback);
                o.put("gatewayPort", gatewayPort);
                o.put("gatewayToken", gatewayToken == null ? "" : gatewayToken);
                o.put("sharedScript", sharedScript == null ? "" : sharedScript);
                o.put("sharedScriptFile", sharedScriptFile == null ? "" : sharedScriptFile);
            } catch (Exception ignored) {}
            return o;
        }

        public static Settings from(JSONObject o) {
            Settings s = new Settings();
            if (o == null) return s;
            s.themeMode = Math.max(0, Math.min(2, o.optInt("themeMode", 0)));
            s.themeColor = Math.max(0, Math.min(3, o.optInt("themeColor", 0)));
            s.lowBalance = o.optDouble("lowBalance", 0);
            s.maskRules = o.has("maskRules") ? o.optLong("maskRules", FmtExt.DEFAULT_MASK) : -1;
            s.maskRegex = o.optString("maskRegex", "");
            s.maskReplace = o.optString("maskReplace", "***");
            s.usageLimit = o.optLong("usageLimit", 0);
            s.usageWarn = o.optDouble("usageWarn", 0.8);
            s.autoFallback = o.optBoolean("autoFallback", true);
            s.gatewayPort = Math.max(1024, Math.min(65535, o.optInt("gatewayPort", 3425)));
            s.gatewayToken = o.optString("gatewayToken", "");
            s.concurrency = Math.max(1, Math.min(64, o.optInt("concurrency", 8)));
            s.exportSortBySpeed = o.optBoolean("exportSortBySpeed", false);
            s.exportGroupByProvider = o.optBoolean("exportGroupByProvider", false);
            s.timeoutSec = Math.max(1, Math.min(180, o.optInt("timeoutSec", 6)));
            s.retries = Math.max(0, Math.min(5, o.optInt("retries", 0)));
            s.probeModelsEndpoint = o.optBoolean("probeModels", true);
            s.autoProbeOnImport = o.optBoolean("autoProbe", true);
            s.userAgent = o.optString("userAgent", s.userAgent);
            s.sharedScript = o.optString("sharedScript", "");
            s.sharedScriptFile = o.optString("sharedScriptFile", "");
            return s;
        }
    }

    /** 数据库根 */
    public static class Store {
        public List<Provider> providers = new ArrayList<>();
        public List<Account> accounts = new ArrayList<>();
        public KeyList keys = new KeyList();

        /** 会记录结构变更次数的密钥列表（供 keysOf 判断缓存是否过期） */
        public static class KeyList extends ArrayList<Key> {
            private transient int ver = 0;

            public int version() { return ver; }

            @Override public boolean add(Key k) { ver++; return super.add(k); }
            @Override public void add(int i, Key k) { ver++; super.add(i, k); }
            @Override public boolean remove(Object o) { boolean r = super.remove(o); if (r) ver++; return r; }
            @Override public Key remove(int i) { ver++; return super.remove(i); }
            @Override public void clear() { ver++; super.clear(); }
            @Override public Key set(int i, Key k) { ver++; return super.set(i, k); }
            @Override public boolean addAll(java.util.Collection<? extends Key> c) { ver++; return super.addAll(c); }
            @Override public boolean removeAll(java.util.Collection<?> c) { ver++; return super.removeAll(c); }
            @Override public boolean retainAll(java.util.Collection<?> c) { ver++; return super.retainAll(c); }
        }
        public Map<String, List<String>> models = new LinkedHashMap<>();  // providerId -> 模型列表
        public List<Ping> pings = new ArrayList<>();                      // 最近测速(仅保留当前 provider/model)
        /** 模型路由组（v2.16） */
        public List<RouteGroup> groups = new ArrayList<>();
        /** 余额走势（每个账号每 5 分钟最多记一条，最多保留 240 条/账号） */
        public List<BalancePoint> history = new ArrayList<>();
        public Settings settings = new Settings();

        /** 用当前密钥自动生成路由组（每个手动网关一组），已经有组时不重复生成 */
        public int seedGroups() {
            if (!groups.isEmpty()) return 0;
            int n = 0;
            for (Provider p : providers) {
                List<Key> ks = keysOf(p.id);
                if (ks.isEmpty()) continue;
                RouteGroup g = new RouteGroup("rg_" + p.id, p.name == null ? "组" : p.name);
                for (Key k : ks) if (k.enabled && k.status != Key.ST_BAD) g.keyIds.add(k.id);
                if (g.keyIds.isEmpty()) continue;
                groups.add(g);
                n++;
            }
            return n;
        }

        public RouteGroup group(String id) {
            for (RouteGroup g : groups) if (g.id != null && g.id.equals(id)) return g;
            return null;
        }

        /** 组里可用的密钥（按配置顺序，跳过停用 / 已知失败） */
        public List<Key> groupKeys(RouteGroup g) {
            List<Key> l = new ArrayList<>();
            if (g == null) return l;
            for (String kid : g.keyIds) {
                Key k = key(kid);
                if (k == null || !k.enabled || k.status == Key.ST_BAD) continue;
                l.add(k);
            }
            return l;
        }

        /** 组的主密钥（第一个可用）；全不可用返回 null */
        public Key groupPrimary(RouteGroup g) {
            List<Key> l = groupKeys(g);
            return l.isEmpty() ? null : l.get(0);
        }

        /** 生效中的脱敏规则掩码（-1 时回落默认） */
        public long maskMask() {
            return settings.maskRules < 0 ? FmtExt.DEFAULT_MASK : settings.maskRules;
        }

        /** 脱敏一段文本 */
        public String maskText(String s) {
            return FmtExt.preview(s, maskMask(), settings.maskRegex, settings.maskReplace);
        }

        /** 全部账号的余额合计（没取到余额的不计） */
        public double totalBalance() {
            double sum = 0;
            for (Account a : accounts) if (a.balance >= 0) sum += a.balance;
            return sum;
        }

        /** 今天还有哪些账号没签到 */
        public int pendingCheckins() {
            int n = 0;
            for (Account a : accounts) if (a.checkin && !FmtExt.checkedToday(a.checkinDay)) n++;
            return n;
        }

        /** 记一条余额快照（同账号 5 分钟内不重复记，超过 240 条丢最早的） */
        public void recordBalance(Account a) {
            if (a == null || a.balance < 0) return;
            long now = System.currentTimeMillis();
            BalancePoint last = null;
            for (int i = history.size() - 1; i >= 0; i--) {
                BalancePoint b = history.get(i);
                if (a.id.equals(b.accountId)) { last = b; break; }
            }
            if (last != null && now - last.at < 5 * 60 * 1000L
                    && Math.abs(last.balance - a.balance) < 0.0001
                    && Math.abs(last.quotaLimit - a.quotaLimit) < 0.0001) return;
            BalancePoint p = new BalancePoint();
            p.accountId = a.id;
            p.at = now;
            p.balance = a.balance;
            p.quotaLimit = a.quotaLimit;
            p.quotaUsed = a.quotaUsed;
            history.add(p);
            int n = 0;
            for (BalancePoint b : history) if (a.id.equals(b.accountId)) n++;
            while (n > 240) {
                for (int i = 0; i < history.size(); i++) {
                    if (a.id.equals(history.get(i).accountId)) { history.remove(i); n--; break; }
                }
            }
        }

        /** 某账号的余额历史（按时间升序） */
        public List<BalancePoint> historyOf(String accountId) {
            List<BalancePoint> out = new ArrayList<>();
            for (BalancePoint b : history) if (b.accountId.equals(accountId)) out.add(b);
            out.sort((x, y) -> Long.compare(x.at, y.at));
            return out;
        }

        public Key key(String id) {
            if (id == null) return null;
            for (Key k : keys) if (id.equals(k.id)) return k;
            return null;
        }

        public Account account(String id) {
            for (Account a : accounts) if (a.id.equals(id)) return a;
            return null;
        }

        public Provider provider(String id) {
            for (Provider p : providers) if (p.id.equals(id)) return p;
            return null;
        }

        /** 按 providerId 建索引，避免每次渲染都全表扫描（密钥上千时这里是热点） */
        private transient java.util.Map<String, List<Key>> keyIndex;
        private transient int keyIndexVer = -1;

        /** 数据变动后调用（可选；带版本号的列表会自动感知结构变化） */
        public void invalidate() { keyIndex = null; }

        /* ================= 数据一致性 ================= */

        /** 孤儿密钥：所属网关已经不存在的 */
        public List<Key> orphanKeys() {
            List<Key> out = new ArrayList<>();
            for (Key k : keys) {
                boolean alive = false;
                for (Provider p : providers) if (p.id.equals(k.providerId)) { alive = true; break; }
                if (!alive) out.add(k);
            }
            return out;
        }

        /** 孤儿测速记录：密钥已删，或密钥所属的网关已删 */
        public List<Ping> orphanPings() {
            List<Ping> out = new ArrayList<>();
            for (Ping pg : pings) {
                boolean alive = false;
                for (Key k : keys) {
                    if (k.id == null || !k.id.equals(pg.keyId)) continue;
                    if (hasProvider(k.providerId)) { alive = true; break; }
                }
                if (!alive) out.add(pg);
            }
            return out;
        }

        public boolean hasProvider(String id) {
            if (id == null) return false;
            for (Provider p : providers) if (p != null && id.equals(p.id)) return true;
            return false;
        }

        /** 孤儿模型缓存：网关已经不存在的 */
        public List<String> orphanModelProviders() {
            List<String> out = new ArrayList<>();
            for (String pid : models.keySet()) {
                boolean alive = false;
                for (Provider p : providers) if (p.id.equals(pid)) { alive = true; break; }
                if (!alive) out.add(pid);
            }
            return out;
        }

        /** 孤儿账号网关：网关指向的账号已被删除 */
        public List<Provider> orphanAccountProviders() {
            List<Provider> out = new ArrayList<>();
            for (Provider p : providers) {
                if (p.accountId == null || p.accountId.isEmpty()) continue;
                boolean alive = false;
                for (Account a : accounts) if (a.id.equals(p.accountId)) { alive = true; break; }
                if (!alive) out.add(p);
            }
            return out;
        }

        /** 孤儿余额走势：账号已删除，走势点还留着（会让治理页的走势图多出空账号） */
        public List<BalancePoint> orphanHistory() {
            List<BalancePoint> out = new ArrayList<>();
            for (BalancePoint bp : history) {
                boolean alive = false;
                for (Account a : accounts) if (a.id != null && a.id.equals(bp.accountId)) { alive = true; break; }
                if (!alive) out.add(bp);
            }
            return out;
        }

        /**
         * 路由组里的失效引用：组里挂着不存在的密钥 id，
         * 或挂着的密钥本身就在待清理名单里（清理时会跟着走）。
         * 这些引用会让路由组统计里的「可用数」对不上实际。
         */
        public List<String[]> orphanGroupRefs() {
            java.util.HashSet<String> live = liveKeyIds();
            List<String[]> out = new ArrayList<>();
            for (RouteGroup g : groups) {
                if (g.keyIds == null) continue;
                for (String kid : g.keyIds) if (kid == null || !live.contains(kid)) out.add(new String[]{g.id, kid});
            }
            return out;
        }

        /** 会被清掉的密钥 id：所属网关已删，或网关指向的账号已删 */
        public java.util.HashSet<String> deadKeyIds() {
            java.util.HashSet<String> out = new java.util.HashSet<>();
            java.util.HashSet<String> deadProv = new java.util.HashSet<>();
            for (Provider p : orphanAccountProviders()) deadProv.add(p.id);
            for (Key k : keys) {
                if (k == null) continue;
                if (k.providerId == null || !hasProvider(k.providerId) || deadProv.contains(k.providerId))
                    out.add(k.id);
            }
            return out;
        }

        /** 清理后仍然存在的密钥 id：引用判定一律以此为准 */
        public java.util.HashSet<String> liveKeyIds() {
            java.util.HashSet<String> dead = deadKeyIds();
            java.util.HashSet<String> out = new java.util.HashSet<>();
            for (Key k : keys) if (k != null && k.id != null && !dead.contains(k.id)) out.add(k.id);
            return out;
        }

        /**
         * 体检一次会清掉多少条。口径和 sanitize() 完全一致：
         * 孤儿测速 + 孤儿组引用 + 孤儿密钥 + 孤儿模型缓存 + 孤儿走势 + 失效账号网关（含名下密钥与模型缓存）。
         */
        public int orphanTotal() {
            java.util.HashSet<String> dead = deadKeyIds();
            java.util.HashSet<String> live = liveKeyIds();
            int n = dead.size();
            for (Ping pg : pings) if (pg.keyId == null || !live.contains(pg.keyId)) n++;
            for (RouteGroup g : groups) {
                if (g.keyIds == null) continue;
                for (String kid : g.keyIds) if (kid == null || !live.contains(kid)) n++;
            }
            java.util.HashSet<String> deadProv = new java.util.HashSet<>();
            for (Provider p : orphanAccountProviders()) deadProv.add(p.id);
            for (String pid : models.keySet()) {
                if (!hasProvider(pid) || deadProv.contains(pid)) n++;
            }
            n += orphanHistory().size();
            n += deadProv.size();
            return n;
        }

        /** 一次性清掉所有孤儿数据，返回清掉的条数（与 orphanTotal() 对齐） */
        public int sanitize() {
            int n = 0;
            // 先把「谁会被删」一次性算清楚，再动数据：反过来的话，刚删掉的密钥
            // 会留下没人认领的测速记录，组里的引用也会变成新的孤儿。
            java.util.HashSet<String> dead = deadKeyIds();
            java.util.HashSet<String> live = liveKeyIds();
            java.util.HashSet<String> deadProv = new java.util.HashSet<>();
            for (Provider p : orphanAccountProviders()) deadProv.add(p.id);

            List<Ping> deadPings = new ArrayList<>();
            for (Ping pg : pings) if (pg.keyId == null || !live.contains(pg.keyId)) deadPings.add(pg);
            if (!deadPings.isEmpty()) { pings.removeAll(deadPings); n += deadPings.size(); }

            for (RouteGroup g : groups) {
                if (g.keyIds == null) continue;
                List<String> keep = new ArrayList<>();
                for (String kid : g.keyIds) {
                    // 删掉两类：待清理的密钥、以及本来就不存在的 id
                    if (kid == null || !live.contains(kid)) n++; else keep.add(kid);
                }
                if (keep.size() != g.keyIds.size()) g.keyIds = keep;
            }

            List<Key> deadKeys = new ArrayList<>();
            for (Key k : keys) if (k != null && dead.contains(k.id)) deadKeys.add(k);
            if (!deadKeys.isEmpty()) { keys.removeAll(deadKeys); n += deadKeys.size(); }

            List<BalancePoint> ok5 = orphanHistory();
            if (!ok5.isEmpty()) { history.removeAll(ok5); n += ok5.size(); }

            List<String> deadModelProv = new ArrayList<>();
            for (String pid : models.keySet()) if (!hasProvider(pid) || deadProv.contains(pid)) deadModelProv.add(pid);
            for (String pid : deadModelProv) { models.remove(pid); n++; }

            List<Provider> ok4 = orphanAccountProviders();
            if (!ok4.isEmpty()) { providers.removeAll(ok4); n += ok4.size(); }

            invalidate();
            return n;
        }

        public List<Key> keysOf(String providerId) {
            // 版本号 = 列表结构变更次数。只比 size 会踩坑：clear() 后重新填回同样多
            // 的密钥时长度不变，索引不会失效，界面就会拿着旧对象渲染（v2.6 排查过）。
            if (keyIndex == null || keyIndexVer != keys.version()) {
                keyIndexVer = keys.version();
                java.util.Map<String, List<Key>> m = new java.util.HashMap<>();
                for (Key k : keys) {
                    List<Key> l = m.get(k.providerId);
                    if (l == null) { l = new ArrayList<>(4); m.put(k.providerId, l); }
                    l.add(k);
                }
                keyIndex = m;
            }
            List<Key> l = keyIndex.get(providerId);
            return l == null ? new ArrayList<Key>() : l;
        }

        /** 各状态计数（一次遍历） */
        public int[] counts() {
            int[] c = new int[5];   // 0 全部 1 OK 2 WARN 3 BAD 4 UNKNOWN
            for (Key k : keys) {
                c[0]++;
                if (k.status == Key.ST_OK) c[1]++;
                else if (k.status == Key.ST_WARN) c[2]++;
                else if (k.status == Key.ST_BAD) c[3]++;
                else c[4]++;
            }
            return c;
        }

        public String toJsonString() {
            JSONObject o = new JSONObject();
            try {
                JSONArray pa = new JSONArray();
                for (Provider p : providers) pa.put(p.toJson());
                JSONArray aa = new JSONArray();
                for (Account a : accounts) aa.put(a.toJson());
                o.put("accounts", aa);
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
                JSONArray hi = new JSONArray();
                for (BalancePoint b : history) hi.put(b.toJson());
                o.put("history", hi);
                JSONArray ga = new JSONArray();
                for (RouteGroup g : groups) ga.put(g.toJson());
                o.put("groups", ga);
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
                JSONArray aa = o.optJSONArray("accounts");
                if (aa != null) for (int i = 0; i < aa.length(); i++) s.accounts.add(Account.from(aa.getJSONObject(i)));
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
                JSONArray hia = o.optJSONArray("history");
                if (hia != null) for (int i = 0; i < hia.length(); i++) s.history.add(BalancePoint.from(hia.getJSONObject(i)));
                JSONArray pi = o.optJSONArray("pings");
                if (pi != null) for (int i = 0; i < pi.length(); i++) s.pings.add(Ping.from(pi.getJSONObject(i)));
                JSONArray ga = o.optJSONArray("groups");
                if (ga != null) for (int i = 0; i < ga.length(); i++) s.groups.add(RouteGroup.from(ga.getJSONObject(i)));
                s.settings = Settings.from(o.optJSONObject("settings"));
            } catch (Exception ignored) {}
            return s;
        }
    }
}
