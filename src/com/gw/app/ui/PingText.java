package com.gw.app.ui;

import com.gw.app.Model;

/**
 * 「为什么失败」的纯逻辑文案（不依赖 Android，方便纯 JVM 单测）。
 *
 * 用户要求：测速要显示**具体原因**，不能只有一个「不可用」。
 * 这里把 Net 层返回的英文/半结构化 reason 归纳成一句人话 + 一句「下一步怎么办」。
 */
public final class PingText {

    private PingText() {}

    /* ================= v2.23：一键「测一遍自动清理」 ================= */

    /** 测速摘要按原因归类：原因 -> 数量（按数量从多到少），用于「为什么全都不行」 */
    public static java.util.LinkedHashMap<String, Integer> reasonHistogram(
            java.util.List<Model.Ping> pings, int status) {
        java.util.Map<String, Integer> count = new java.util.HashMap<>();
        if (pings != null) {
            for (Model.Ping p : pings) {
                if (p == null || p.status != status) continue;
                count.merge(shortReason(p), 1, Integer::sum);
            }
        }
        java.util.List<java.util.Map.Entry<String, Integer>> list = new java.util.ArrayList<>(count.entrySet());
        list.sort((a, b) -> b.getValue() - a.getValue());
        java.util.LinkedHashMap<String, Integer> out = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<String, Integer> e : list) out.put(e.getKey(), e.getValue());
        return out;
    }

    /** 失败原因分布的一句话：`密钥无效 3 · 超时 2 · 限流 1` */
    public static String histogramText(java.util.Map<String, Integer> hist) {
        if (hist == null || hist.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (java.util.Map.Entry<String, Integer> e : hist.entrySet()) {
            if (n++ >= 3) { sb.append(" …"); break; }
            if (sb.length() > 0) sb.append(" · ");
            sb.append(e.getKey()).append(' ').append(e.getValue());
        }
        return sb.toString();
    }

    /** 测速 + 清理的收尾结论（清理前给用户看的那句） */
    public static String autoCleanSummary(int tested, int ok, int warn, int bad,
                                          java.util.Map<String, Integer> hist) {
        StringBuilder sb = new StringBuilder();
        sb.append("测了 ").append(tested).append(" 把：可用 ").append(ok);
        if (warn > 0) sb.append(" · 受限 ").append(warn);
        sb.append(" · 失效 ").append(bad);
        String h = histogramText(hist);
        if (bad > 0 && !h.isEmpty()) sb.append("\n原因：").append(h);
        return sb.toString();
    }

    /** 一句人话结论（列表行右侧用，必须短） */
    public static String shortReason(Model.Ping p) {
        if (p == null) return "未测";
        if (p.status == Model.Key.ST_OK) return "可用";
        String r = p.reason == null ? "" : p.reason.trim();
        if (r.isEmpty()) return p.status == Model.Key.ST_WARN ? "受限" : "失败";

        String low = r.toLowerCase();
        if (has(low, "超时", "timeout", "timed out")) return "超时";
        if (has(low, "鉴权", "401", "403", "unauthorized", "invalid api key", "invalid_api_key")) return "密钥无效";
        if (has(low, "429", "限流", "rate limit", "too many")) return "限流";
        if (has(low, "余额", "额度", "quota", "insufficient", "balance")) return "额度不足";
        if (has(low, "模型不存在", "model not", "does not exist", "not supported", "无可用")) return "模型不可用";
        if (has(low, "域名解析", "unable to resolve", "dns")) return "域名解析失败";
        if (has(low, "anthropic", "messages 接口", "responses")) return "接口协议不符";
        if (has(low, "已取消", "canceled", "cancelled")) return "已取消";
        if (has(low, "上游错误", " 5", "500", "502", "503", "504")) return "上游故障";
        if (has(low, "请求无效", "400")) return "请求被拒";
        if (has(low, "ssl", "certificate", "handshake")) return "证书/握手失败";
        if (has(low, "refused", "connect")) return "连不上";
        return r.length() > 14 ? r.substring(0, 14) : r;
    }

    /** 展开行里显示的完整原因（原始信息 + 一句解释） */
    public static String detail(Model.Ping p) {
        if (p == null) return "";
        String r = p.reason == null ? "" : p.reason.trim();
        StringBuilder sb = new StringBuilder();
        String hint = hint(p);
        if (!hint.isEmpty()) sb.append(hint);
        if (!r.isEmpty()) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(r);
        }
        if (p.http > 0) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append("HTTP ").append(p.http);
        }
        return sb.toString();
    }

    /** 下一步怎么办（一句话建议，空 = 没什么可说的） */
    public static String hint(Model.Ping p) {
        if (p == null) return "";
        String r = p.reason == null ? "" : p.reason.toLowerCase();
        if (p.status == Model.Key.ST_OK) return "";
        if (has(r, "超时", "timeout")) return "网关太慢，稍后重试或换个模型";
        if (has(r, "鉴权", "401", "403", "invalid api key", "invalid_api_key")) return "去站点看看这把密钥是不是被删了";
        if (has(r, "429", "限流", "rate limit")) return "被限流了，等一两分钟再测";
        if (has(r, "余额", "额度", "quota", "insufficient", "balance")) return "余额不够，充值或换一把密钥";
        if (has(r, "模型不存在", "model not", "does not exist", "not supported", "无可用")) return "这个密钥没有这个模型，点「重新拉取」看最新列表";
        if (has(r, "域名解析", "unable to resolve", "dns")) return "地址写错了或网络不通";
        if (has(r, "anthropic", "messages 接口", "responses")) return "网关只支持另一种协议，换同组其它模型试试";
        if (has(r, "已取消", "canceled", "cancelled")) return "";
        if (has(r, "上游错误", "500", "502", "503", "504")) return "是网关那边的问题，过会儿再测";
        if (has(r, "请求被拒", "400")) return "多半是这个密钥不支持该模型";
        if (has(r, "证书", "ssl", "certificate")) return "网关证书有问题，谨慎使用";
        if (has(r, "连不上", "refused", "connect")) return "网关连不上，检查地址和网络";
        return "";
    }

    /** 一轮测速之后的总结（含失败分类计数） */
    public static String summary(int ok, int warn, int bad, int timeout) {
        StringBuilder sb = new StringBuilder("可用 ").append(ok);
        if (warn > 0) sb.append(" · 受限 ").append(warn);
        if (bad > 0) sb.append(" · 失败 ").append(bad);
        if (timeout > 0) sb.append("（其中超时 ").append(timeout).append("）");
        return sb.toString();
    }

    private static boolean has(String s, String... words) {
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }
}
