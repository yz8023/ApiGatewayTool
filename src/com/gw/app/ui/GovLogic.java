package com.gw.app.ui;

import com.gw.app.App;
import com.gw.app.Model;

import java.util.ArrayList;
import java.util.List;

/**
 * 智能诊断的纯逻辑部分（不依赖任何 Android 类，方便纯 JVM 单测）：
 * 健康评分、最优密钥、下一步建议。界面只负责把这些渲染出来。
 */
public final class GovLogic {

    private GovLogic() {}


    /** 一条建议：严重度 0 正常 / 1 提示 / 2 警告 / 3 危险 */
    /**
     * 余额相对上一次快照的变化：返回 {差值, 上一次的值}。
     * 没有两条以上记录时返回 null（界面就不显示变动）。
     */
    public static double[] balanceDelta(String accountId) {
        java.util.List<Model.BalancePoint> hist = App.store.historyOf(accountId);
        if (hist == null || hist.size() < 2) return null;
        Model.BalancePoint last = hist.get(hist.size() - 1);
        Model.BalancePoint prev = hist.get(hist.size() - 2);
        if (last.balance < 0 || prev.balance < 0) return null;
        return new double[]{last.balance - prev.balance, prev.balance};
    }

    /** 变动文案：↑$1.20 / ↓$0.30 / 无变化（空串 = 没数据） */
    public static String deltaText(double[] delta) {
        if (delta == null) return "";
        double d = delta[0];
        if (Math.abs(d) < 0.005) return "余额无变化";
        return (d > 0 ? "↑ " : "↓ ") + String.format(java.util.Locale.US, "%.2f", Math.abs(d));
    }

    /** 所有账号的 Token 合计（统计没取到的账号不计） */
    public static long totalTokens() {
        long s = 0;
        for (Model.Account a : App.store.accounts) {
            if (a.statOk && a.statTotalTokens > 0) s += a.statTotalTokens;
        }
        return s;
    }

    /** 密钥的显示名（备注优先，其次站点名，再退回短标识） */
    static String keyLabel(Model.Key k) {
        if (k == null) return "\u2014";
        if (k.note != null && !k.note.trim().isEmpty()) return k.note.trim();
        Model.Provider p = k.providerId == null ? null : App.store.provider(k.providerId);
        if (p != null && p.name != null && !p.name.isEmpty()) return p.name;
        return com.gw.app.FmtExt.shortId(k);
    }

    public static class Tip {
        public final int level;
        public final String title;
        public final String action;     // 按钮文案，空 = 不可点
        public final int code;          // 动作标识

        public Tip(int level, String title, String action, int code) {
            this.level = level; this.title = title; this.action = action; this.code = code;
        }
    }

    public static final int ACT_NONE = 0;
    public static final int ACT_PROBE = 1;
    public static final int ACT_FETCH_MODELS = 2;
    public static final int ACT_PULL_ACCOUNTS = 3;
    public static final int ACT_CHECKIN = 4;
    public static final int ACT_SWITCH_KEY = 5;
    public static final int ACT_SET_LIMIT = 6;

    /**
     * 健康评分（0–100）：由「可用密钥比例 / 是否拉过模型 / 余额是否偏低 / 账号是否同步过」加权。
     * 分值只用来给一句话结论，不参与任何请求。
     */
    public static int healthScore() {
        int score = 100;
        int total = App.store.keys.size();
        int ok = 0;
        for (Model.Key k : App.store.keys) if (k.status == Model.Key.ST_OK) ok++;
        if (total == 0) score -= 45;
        else score -= (int) (55.0 * (total - ok) / total);

        int noModels = 0, providers = 0;
        for (Model.Provider p : App.store.providers) {
            providers++;
            List<String> m = App.store.models.get(p.id);
            if (m == null || m.isEmpty()) noModels++;
        }
        if (providers > 0) score -= (int) (20.0 * noModels / providers);

        if (!App.store.accounts.isEmpty()) {
            int synced = 0;
            for (Model.Account a : App.store.accounts) if (a.syncedAt > 0) synced++;
            score -= (int) (15.0 * (App.store.accounts.size() - synced) / App.store.accounts.size());
        }
        int low = 0;
        for (Model.Account a : App.store.accounts) {
            if (App.store.settings.lowBalance > 0 && a.balance >= 0
                    && a.balance < App.store.settings.lowBalance) low++;
        }
        score -= Math.min(15, low * 8);
        return Math.max(0, Math.min(100, score));
    }

    public static String healthText() {
        int s = healthScore();
        if (s >= 85) return "状态很好";
        if (s >= 65) return "基本可用";
        if (s >= 40) return "需要处理";
        return "问题较多";
    }

    public static int healthColor() {
        int s = healthScore();
        return s >= 85 ? 0xFF7FD8A8 : (s >= 65 ? 0xFF9FC2FF : (s >= 40 ? 0xFFF3C56B : 0xFFFFB4AB));
    }

    /** 智能建议：按「最该做的一件事」排序，最多 4 条 */
    public static List<Tip> tips() {
        List<Tip> out = new ArrayList<>();
        int total = App.store.keys.size();
        int ok = 0, bad = 0, unknown = 0;
        for (Model.Key k : App.store.keys) {
            if (k.status == Model.Key.ST_OK) ok++;
            else if (k.status == Model.Key.ST_BAD) bad++;
            else if (k.status == Model.Key.ST_UNKNOWN) unknown++;
        }

        if (total == 0) {
            out.add(new Tip(2, "还没有密钥 · 点右下角「导入」把网关地址和密钥粘进来，或先在账号页登录站点自动抓取", "", ACT_NONE));
            return out;
        }
        if (unknown > 0) {
            out.add(new Tip(1, unknown + " 个密钥还没测过 · 现在测一遍，就能知道哪些能直接用", "一键测试", ACT_PROBE));
        }
        if (bad > 0 && ok == 0) {
            out.add(new Tip(3, "所有密钥都不可用 · 先看失败原因（账号可能是余额不足或密钥被删）", "", ACT_NONE));
        } else if (bad > 0) {
            Model.Key good = bestKey();
            out.add(new Tip(2, bad + " 个密钥已失效 · 建议改用「" + (good == null ? "可用密钥" : keyLabel(good))
                    + "」", good == null ? "" : "用它测速", ACT_SWITCH_KEY));
        }

        int noModels = 0;
        for (Model.Provider p : App.store.providers) {
            List<String> m = App.store.models.get(p.id);
            if (m == null || m.isEmpty()) noModels++;
        }
        if (noModels > 0) {
            out.add(new Tip(1, noModels + " 个网关还没有模型列表 · 拉到列表后可以一键测速", "去模型页", ACT_FETCH_MODELS));
        }

        for (Model.Account a : App.store.accounts) {
            if (a.syncedAt == 0) {
                out.add(new Tip(1, "账号「" + a.label() + "」还没同步过 · 同步一次就能拿到密钥、余额和统计",
                        "拉取账号", ACT_PULL_ACCOUNTS));
                break;
            }
        }
        int pending = App.store.pendingCheckins();
        if (pending > 0) {
            out.add(new Tip(1, pending + " 个账号今天还没签到", "去签到", ACT_CHECKIN));
        }
        double tb = App.store.totalBalance();
        if (tb > 0 && App.store.settings.usageLimit > 0) {
            long tok = totalTokens();
            if (tok >= App.store.settings.usageLimit) {
                out.add(new Tip(3, "Token 已超过本地上限 · 继续用可能产生额外费用", "改上限", ACT_SET_LIMIT));
            }
        }
        if (out.isEmpty()) {
            out.add(new Tip(0, "一切正常 · " + ok + " 个密钥可用，余额 $"
                    + String.format(java.util.Locale.US, "%.2f", tb) + "，可以放心使用", "", ACT_NONE));
        }
        return out;
    }

    /** 最优密钥：可用 + 延迟最低（没有可用返回 null） */
    public static Model.Key bestKey() {
        Model.Key best = null;
        for (Model.Key k : App.store.keys) {
            if (k.status != Model.Key.ST_OK || !k.enabled) continue;
            if (best == null) { best = k; continue; }
            long a = k.latency > 0 ? k.latency : Long.MAX_VALUE;
            long b = best.latency > 0 ? best.latency : Long.MAX_VALUE;
            if (a < b) best = k;
        }
        return best;
    }

}
