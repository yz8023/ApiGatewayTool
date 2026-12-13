package com.gw.app;

/**
 * v2.16 新增的纯文本工具：
 *  - 脱敏（Mask）：sk-xxx / Bearer / 邮箱 / 长串 的自定义正则规则
 *  - 签到（Checkin）：签到状态与结果判定
 *  - 故障切换（Fallback）：主密钥失败后按顺序挑下一个候选
 * 全部是纯函数，方便纯 JVM 单测覆盖。
 */
public final class FmtExt {

    private FmtExt() {}

    public static final String[] RULE_NAMES = {
            "OpenAI 风格密钥", "Bearer 令牌", "邮箱地址", "长串十六进制", "手机号"
    };

    /** 规则 id → 正则。顺序与 RULE_NAMES 一致，可在设置里逐条开关。 */
    public static String[] rulePatterns() {
        return new String[]{
                "sk-[A-Za-z0-9_\\-]{12,}",
                "(?i)bearer\\s+[A-Za-z0-9._\\-]{12,}",
                "[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}",
                "\\b[0-9a-fA-F]{32,}\\b",
                "(?<!\\d)1[3-9]\\d{9}(?!\\d)"
        };
    }

    public static String[] ruleRepl() {
        return new String[]{"sk-****", "Bearer ****", "***@***", "****", "1**********"};
    }

    /** 规则掩码：bit i = 启用第 i 条 */
    public static boolean ruleOn(long mask, int i) {
        return i >= 0 && i < 32 && (mask & (1L << i)) != 0;
    }

    public static long toggleRule(long mask, int i) {
        return ruleOn(mask, i) ? (mask & ~(1L << i)) : (mask | (1L << i));
    }

    /** 默认开启前 3 条（密钥 / Bearer / 邮箱） */
    public static final long DEFAULT_MASK = 0b111L;

    /** 按启用的规则做脱敏；mask 为 0 时原样返回 */
    public static String mask(String src, long mask) {
        if (src == null || src.isEmpty() || mask == 0) return src == null ? "" : src;
        String out = src;
        String[] pats = rulePatterns();
        String[] reps = ruleRepl();
        for (int i = 0; i < pats.length; i++) {
            if (!ruleOn(mask, i)) continue;
            try {
                out = out.replaceAll(pats[i], reps[i]);
            } catch (Exception ignored) {}
        }
        return out;
    }

    /** 自定义正则（用户填的），非法正则返回原串并在 ok=false 时告知 */
    public static boolean validRegex(String re) {
        if (re == null || re.trim().isEmpty()) return false;
        try {
            java.util.regex.Pattern.compile(re);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static String applyCustom(String src, String re, String rep) {
        if (src == null || src.isEmpty() || !validRegex(re)) return src == null ? "" : src;
        try {
            return src.replaceAll(re, rep == null ? "***" : rep);
        } catch (Exception e) {
            return src;
        }
    }

    /** 脱敏预览：截前 3 行，用于设置页即时看效果 */
    public static String preview(String src, long mask, String customRe, String customRep) {
        String s = mask(src, mask);
        if (validRegex(customRe)) s = applyCustom(s, customRe, customRep);
        return s;
    }

    /* ================== 签到 ================== */

    /** 今天的日期串（yyyy-MM-dd），签到去重按天 */
    public static String today() {
        return new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
                .format(new java.util.Date());
    }

    public static boolean checkedToday(String lastDay) {
        return today().equals(lastDay == null ? "" : lastDay.trim());
    }

    /** 连续天数：昨天签过 → +1，否则重置为 1（同一天再点不变） */
    public static int nextStreak(int streak, String lastDay) {
        if (checkedToday(lastDay)) return Math.max(1, streak);
        String y = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
                .format(new java.util.Date(System.currentTimeMillis() - 86_400_000L));
        return y.equals(lastDay == null ? "" : lastDay.trim()) ? Math.max(0, streak) + 1 : 1;
    }

    /** 签到结果判定：返回 [是否成功, 说明] */
    public static Object[] judgeCheckin(int http, String body) {
        String b = body == null ? "" : body;
        boolean already = b.contains("\u5df2\u7b7e\u5230") || b.toLowerCase().contains("already")
                || b.contains("\u4eca\u65e5\u5df2");
        boolean ok = http >= 200 && http < 300 && !b.startsWith("!") && !already;
        if (http == 0) return new Object[]{false, "\u8fde\u4e0d\u4e0a\u7ad9\u70b9"};
        if (already) return new Object[]{true, "\u4eca\u5929\u5df2\u7b7e\u5230"};
        if (ok) return new Object[]{true, "\u7b7e\u5230\u6210\u529f"};
        String msg = http >= 400 ? "\u7ad9\u70b9\u8fd4\u56de HTTP " + http : "\u7b7e\u5230\u672a\u751f\u6548";
        return new Object[]{false, msg};
    }

    /* ================== 故障切换 ================== */

    /** 主密钥失败时的下一个候选：跳过当前、跳过不可用，按延迟升序；没有则返回 null */
    public static Model.Key nextCandidate(java.util.List<Model.Key> keys, String failedId) {
        if (keys == null || keys.isEmpty()) return null;
        Model.Key best = null;
        for (Model.Key k : keys) {
            if (k.id.equals(failedId)) continue;
            if (!k.enabled) continue;
            if (k.status == Model.Key.ST_BAD) continue;
            if (best == null) { best = k; continue; }
            long a = k.latency > 0 ? k.latency : Long.MAX_VALUE;
            long b = best.latency > 0 ? best.latency : Long.MAX_VALUE;
            if (a < b) best = k;
        }
        return best;
    }

    /** 切换说明文案 */
    public static String fallbackNote(Model.Key from, Model.Key to) {
        if (to == null) return "\u6ca1\u6709\u53ef\u5207\u6362\u7684\u5907\u7528\u5bc6\u94a5";
        String f = from == null ? "\u4e3b\u5bc6\u94a5" : shortId(from);
        return f + " \u5931\u8d25 \u2192 \u5df2\u5207\u5230 " + shortId(to);
    }

    /** 密钥短标识：sk-ab…yz */
    public static String shortId(Model.Key k) {
        if (k == null) return "\u2014";
        String v = k.value == null ? "" : k.value;
        if (v.length() <= 8) return v.isEmpty() ? k.id : v;
        return v.substring(0, 5) + "\u2026" + v.substring(v.length() - 3);
    }

    /* ================== 用量治理 ================== */

    /** 每 Token 成本（USD / 1K tokens），成本或 token 为 0 时返回 -1 */
    public static double costPer1k(double cost, long tokens) {
        if (tokens <= 0 || cost <= 0) return -1;
        return cost / (tokens / 1000.0);
    }

    /** 用量水位：0 = 正常，1 = 注意（>= warn），2 = 超限（>= limit）；limit<=0 关闭 */
    public static int usageLevel(long used, long limit, double warnRatio) {
        if (limit <= 0) return 0;
        double r = Math.max(0.1, Math.min(1.0, warnRatio));
        if (used >= limit) return 2;
        if (used >= limit * r) return 1;
        return 0;
    }

    public static String usageText(long used, long limit) {
        if (limit <= 0) return Fmt.tok(used) + " \u00b7 \u672a\u8bbe\u4e0a\u9650";
        int pct = (int) Math.min(999, used * 100.0 / limit);
        return Fmt.tok(used) + " / " + Fmt.tok(limit) + " \u00b7 " + pct + "%";
    }
}
