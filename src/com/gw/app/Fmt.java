package com.gw.app;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 数字 / 金额 / 耗时 / 时间的展示格式（纯逻辑，无 Android 依赖，可直接单测）。
 *
 * 统一原则：拿不到的数据显示「—」，绝不用 0 冒充；
 * 额度 <= 0 视为「不限量」，过期时间空 / -1 / 0 视为「永久」。
 */
public final class Fmt {

    private Fmt() {}

    /** 265500000 → 265.50M ；1200 → 1.20K ；-1 → — */
    public static String tok(long v) {
        if (v < 0) return "\u2014";
        if (v < 1000) return String.valueOf(v);
        double d;
        String unit;
        if (v >= 1_000_000_000L) { d = v / 1_000_000_000d; unit = "B"; }
        else if (v >= 1_000_000L) { d = v / 1_000_000d; unit = "M"; }
        else { d = v / 1000d; unit = "K"; }
        return String.format(Locale.US, "%.2f", d) + unit;
    }

    /** 1.2345 → $1.2345 ；12.5 → $12.5 ；负数（未获取）→ — */
    public static String money(double v) {
        if (v < 0) return "\u2014";
        String t = String.format(Locale.US, v >= 100 ? "%.2f" : "%.4f", v);
        while (t.endsWith("0")) t = t.substring(0, t.length() - 1);
        if (t.endsWith(".")) t = t.substring(0, t.length() - 1);
        return "$" + t;
    }

    /** 820 → 820ms ；1280 → 1.28s */
    public static String dur(double ms) {
        if (ms < 0) return "\u2014";
        if (ms < 1000) return Math.round(ms) + "ms";
        return String.format(Locale.US, "%.2fs", ms / 1000d);
    }

    /** ISO / 日期 / 时间戳 → 可读时间；空、-1、0 → 永久 */
    public static String day(String raw) {
        if (raw == null) return "\u6c38\u4e45";
        String s = raw.trim();
        if (s.isEmpty() || "-1".equals(s) || "0".equals(s) || "null".equalsIgnoreCase(s)) {
            return "\u6c38\u4e45";
        }
        if (s.length() >= 16 && s.charAt(4) == '-' && s.charAt(10) == 'T') {
            return s.substring(0, 10) + " " + s.substring(11, 16);
        }
        if (s.length() == 10 && s.charAt(4) == '-') return s;
        if (s.matches("\\d{10,13}")) {
            try {
                long ts = Long.parseLong(s);
                if (s.length() == 10) ts *= 1000L;
                return new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(ts));
            } catch (Exception ignored) {}
        }
        return s;
    }

    /** 只要日期部分（密钥行里省宽度，避免换行）*/
    public static String dateOnly(String raw) {
        String d = day(raw);
        if ("\u6c38\u4e45".equals(d)) return d;
        // MM-dd HH:mm / yyyy-MM-dd ...
        if (d.length() >= 10 && d.startsWith("20")) return d.substring(0, 10);
        return d;
    }

    /** 单个密钥的额度描述，含「不限量」 */
    public static String quota(Model.Key k) {
        if (k == null) return "\u2014";
        if (k.unlimited || k.quota <= 0) {
            return k.quotaUsed > 0
                    ? "\u4e0d\u9650\u91cf\uff08\u5df2\u7528 " + money(k.quotaUsed) + "\uff09"
                    : "\u4e0d\u9650\u91cf";
        }
        double left = k.quota - Math.max(0, k.quotaUsed);
        String s = money(left) + " / " + money(k.quota);
        if (k.quotaUsed > 0) s += " \u00b7 \u5df2\u7528 " + money(k.quotaUsed);
        return s;
    }
}
