package com.gw.app.ui;

import com.gw.app.Model;
import java.util.List;

/**
 * 供单元测试使用的纯逻辑入口（Metrics 依赖 Android 的 View，测试 JVM 里不能初始化）。
 * 只是把 Metrics 里的纯计算转出来，避免逻辑重复。
 */
public final class MetricsHelper {
    private MetricsHelper() {}

    public static String quotaSummary(List<Model.Key> keys) {
        double quota = 0, used = 0;
        int unl = 0;
        for (Model.Key k : keys) {
            if (k.unlimited || k.quota <= 0) { unl++; continue; }
            quota += k.quota;
            used += Math.max(0, k.quotaUsed);
        }
        StringBuilder sb = new StringBuilder();
        if (quota > 0) sb.append(com.gw.app.Fmt.money(Math.max(0, quota - used)))
                .append(" / ").append(com.gw.app.Fmt.money(quota));
        if (unl > 0) {
            if (sb.length() > 0) sb.append(" ＋ ");
            sb.append(unl).append(" 个不限量");
        }
        return sb.length() == 0 ? "—" : sb.toString();
    }

    public static boolean hasFixedQuota(List<Model.Key> keys) {
        for (Model.Key k : keys) if (!k.unlimited && k.quota > 0) return true;
        return false;
    }
}
