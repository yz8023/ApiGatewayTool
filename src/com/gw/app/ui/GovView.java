package com.gw.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.gw.app.App;
import com.gw.app.Fmt;
import com.gw.app.FmtExt;
import com.gw.app.MainActivity;
import com.gw.app.Model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * v2.16 治理页（All-in 风格的「用量治理 + 站点额度 + 签到」）：
 *   1. 用量水位卡（Token / 请求 / 成本 + 水位进度）
 *   2. 每日签到卡（连续天数 / 今天已签到）
 *   3. 主密钥健康与故障切换（推荐备用密钥）
 *   4. 站点额度明细（按账号）
 *   5. 请求量与 Token 热力图（最近 14 天）
 *   6. 密钥健康 + 脱敏预览
 *
 * 所有取数都是纯函数（FmtExt / Model.Store），便于 CoreTests 覆盖。
 */
public final class GovView {

    private GovView() {}

    /* ================== 数据汇总（纯逻辑，可单测） ================== */

    public static long totalTokens() { return GovLogic.totalTokens(); }

    public static long totalRequests() {
        long s = 0;
        for (Model.Account a : App.store.accounts) if (a.statOk && a.statRequests > 0) s += a.statRequests;
        return s;
    }

    public static double totalCost() {
        double s = 0;
        for (Model.Account a : App.store.accounts) if (a.statOk && a.statTotalCost > 0) s += a.statTotalCost;
        return s;
    }

    /** 用量水位：按总 Token 与本地上限比较 */
    public static int tokenLevel() {
        return FmtExt.usageLevel(totalTokens(), App.store.settings.usageLimit, App.store.settings.usageWarn);
    }

    /** 按账号余额升序的副本（额度快用尽的排前面） */
    public static List<Model.Account> byBalanceAsc() {
        List<Model.Account> l = new ArrayList<>(App.store.accounts);
        Collections.sort(l, new Comparator<Model.Account>() {
            @Override public int compare(Model.Account x, Model.Account y) {
                double bx = x.balance < 0 ? Double.MAX_VALUE : x.balance;
                double by = y.balance < 0 ? Double.MAX_VALUE : y.balance;
                return Double.compare(bx, by);
            }
        });
        return l;
    }

    /** 推荐备用密钥：延迟最低且可用的（排除指定密钥） */
    public static Model.Key recommendFallback(String excludeKeyId) {
        return FmtExt.nextCandidate(new ArrayList<>(App.store.keys), excludeKeyId);
    }

    /** 健康分布 [ok, warn, bad, unknown] */
    public static int[] health() {
        int[] c = new int[4];
        for (Model.Key k : App.store.keys) {
            if (k.status == Model.Key.ST_OK) c[0]++;
            else if (k.status == Model.Key.ST_WARN) c[1]++;
            else if (k.status == Model.Key.ST_BAD) c[2]++;
            else c[3]++;
        }
        return c;
    }

    /** 最近 14 天按天聚合的用量（没有明细数据时用余额走势条数近似） */
    public static Map<String, Integer> dailyCounts(int days) {
        Map<String, Integer> m = new LinkedHashMap<>();
        long day = 86_400_000L;
        long now = System.currentTimeMillis();
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("MM-dd", java.util.Locale.CHINA);
        for (int i = days - 1; i >= 0; i--) m.put(f.format(new java.util.Date(now - i * day)), 0);
        for (Model.BalancePoint bp : App.store.history) {
            String d = f.format(new java.util.Date(bp.at));
            Integer c = m.get(d);
            if (c != null) m.put(d, c + 1);
        }
        return m;
    }

    /* ================== 智能诊断（实现见 GovLogic，便于单测） ================== */

    public static final int ACT_NONE = GovLogic.ACT_NONE;
    public static final int ACT_PROBE = GovLogic.ACT_PROBE;
    public static final int ACT_FETCH_MODELS = GovLogic.ACT_FETCH_MODELS;
    public static final int ACT_PULL_ACCOUNTS = GovLogic.ACT_PULL_ACCOUNTS;
    public static final int ACT_CHECKIN = GovLogic.ACT_CHECKIN;
    public static final int ACT_SWITCH_KEY = GovLogic.ACT_SWITCH_KEY;
    public static final int ACT_SET_LIMIT = GovLogic.ACT_SET_LIMIT;

    public static class Tip extends GovLogic.Tip {
        public Tip(int level, String title, String action, int code) {
            super(level, title, action, code);
        }
    }

    public static int healthScore() { return GovLogic.healthScore(); }
    public static String healthText() { return GovLogic.healthText(); }
    public static int healthColor() { return GovLogic.healthColor(); }
    public static List<GovLogic.Tip> tips() { return GovLogic.tips(); }
    public static Model.Key bestKey() { return GovLogic.bestKey(); }

    /* ================== 视图 ================== */

    public interface Act {
        /** 执行一条智能建议（见 ACT_* 常量） */
        void runTip(int code);
        void openCheckin();
        void openFallback();
        void openGateway();
        void openMask();
        void openUsageLimit();
    }

    public static void fill(MainActivity host, LinearLayout list, Act cb) {
        Context c = host;

        list.addView(healthCard(c, cb), U.lpm(c, -1, -2, 8));

        list.addView(U.section(c, "用量治理"), pad(c, 14, 16));
        list.addView(usageCard(c, cb), U.lpm(c, -1, -2, 8));

        list.addView(U.section(c, "每日签到"), pad(c, 14, 16));
        list.addView(checkinCard(c, cb), U.lpm(c, -1, -2, 8));

        list.addView(U.section(c, "故障切换"), pad(c, 14, 16));
        list.addView(fallbackCard(c, cb), U.lpm(c, -1, -2, 8));

        list.addView(U.section(c, "站点额度"), pad(c, 14, 16));
        list.addView(quotaCard(c), U.lpm(c, -1, -2, 8));

        list.addView(U.section(c, "最近 14 天活跃"), pad(c, 14, 16));
        list.addView(heatCard(c), U.lpm(c, -1, -2, 8));

        list.addView(U.section(c, "隐私与输出"), pad(c, 14, 16));
        list.addView(maskCard(c, cb), U.lpm(c, -1, -2, 8));

        list.addView(U.tv(c, "\u00b7 治理页只做统计与提醒，不会修改站点上的任何设置\n"
                + "\u00b7 脱敏规则只作用于本机复制 / 导出的文本\n"
                + "\u00b7 签到按账号独立执行，结果会写回账号卡片", 11.5f, U.faintText()), pad(c, 16, 14));
    }

    /** 密钥的显示名（备注优先，其次站点 + 短标识） */
    public static String keyLabel(Model.Key k) {
        if (k == null) return "\u2014";
        if (k.note != null && !k.note.trim().isEmpty()) return k.note.trim();
        Model.Provider p = k.providerId == null ? null : App.store.provider(k.providerId);
        if (p != null && p.name != null && !p.name.isEmpty()) return p.name;
        return FmtExt.shortId(k);
    }

    private static LinearLayout.LayoutParams pad(Context c, int l, int t) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = U.dp(c, l);
        lp.topMargin = U.dp(c, t);
        return lp;
    }

    private static LinearLayout card(Context c) {
        LinearLayout g = U.group(c);
        g.setBackgroundResource(com.gw.app.R.drawable.bg_card);
        g.setPadding(U.dp(c, 16), U.dp(c, 14), U.dp(c, 16), U.dp(c, 14));
        return g;
    }

    private static LinearLayout titleRow(Context c, String title, String right) {
        LinearLayout r = U.row(c);
        r.addView(U.bold(c, title, 13.5f, U.TEXT), U.lp(0, -2, 1f));
        if (right != null && !right.isEmpty()) {
            TextView t = U.tv(c, right, 11f, U.faintText());
            t.setGravity(Gravity.END);
            r.addView(t, U.lp(0, -2, 1f));
        }
        return r;
    }

    /* -------- 智能诊断 / 健康评分 -------- */
    private static View healthCard(Context c, final Act cb) {
        LinearLayout card = card(c);
        int score = healthScore();
        int color = healthColor();

        LinearLayout head = U.row(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(U.bold(c, "智能诊断", 13.5f, U.TEXT), U.lp(0, -2, 1f));
        head.addView(U.chip(c, score + " 分 · " + healthText(), color,
                score >= 85 ? U.OK_BG : (score >= 65 ? U.ACCENT2 : (score >= 40 ? U.WARN_BG : U.BAD_BG))));
        card.addView(head);

        // 评分条
        View bar = new WaterBar(c, score / 100f, color);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, U.dp(c, 6));
        blp.topMargin = U.dp(c, 10);
        card.addView(bar, blp);

        List<GovLogic.Tip> tips = tips();
        for (final GovLogic.Tip tip : tips) {
            LinearLayout row = U.col(c);
            row.setPadding(0, U.dp(c, 10), 0, 0);
            LinearLayout line = U.row(c);
            line.setGravity(Gravity.TOP);
            TextView dot = U.tv(c, "\u25cf", 10f,
                    tip.level >= 3 ? U.BAD : (tip.level == 2 ? U.WARN : (tip.level == 1 ? U.PRIMARY : U.OK)));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(U.dp(c, 14), -2);
            dlp.topMargin = U.dp(c, 2);
            line.addView(dot, dlp);
            TextView txt = U.tv(c, tip.title, 11.5f, tip.level >= 2 ? U.TEXT : U.TEXT2);
            txt.setLineSpacing(U.dp(c, 2), 1f);
            line.addView(txt, U.lp(0, -2, 1f));
            row.addView(line);
            if (tip.action != null && !tip.action.isEmpty()) {
                TextView act = U.tv(c, tip.action + " \u203a", 11.5f, U.PRIMARY);
                act.setClickable(true);
                act.setPadding(U.dp(c, 14), U.dp(c, 5), 0, U.dp(c, 2));
                act.setOnClickListener(v -> cb.runTip(tip.code));
                row.addView(act);
            }
            card.addView(row);
        }
        return card;
    }

    /* -------- 用量水位 -------- */
    private static View usageCard(Context c, Act cb) {
        LinearLayout card = card(c);
        card.addView(titleRow(c, "用量治理", "本机统计"));

        long tok = totalTokens(), req = totalRequests();
        double cost = totalCost();
        long limit = App.store.settings.usageLimit;

        LinearLayout grid = new LinearLayout(c);
        grid.setOrientation(LinearLayout.HORIZONTAL);
        grid.setWeightSum(2f);
        grid.addView(cell(c, "总 Token", Fmt.tok(tok), U.TEXT, limit <= 0 ? "未设上限" : "上限 " + Fmt.tok(limit)),
                new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(0, -2, 1f);
        gl.leftMargin = U.dp(c, 8);
        grid.addView(cell(c, "总请求", req < 0 ? "\u2014" : String.valueOf(req), U.TEXT,
                "平均 " + (req > 0 ? Fmt.tok(tok / Math.max(1, req)) : "\u2014") + "/次"), gl);
        card.addView(grid, U.lpm(c, -1, -2, 10));

        LinearLayout grid2 = new LinearLayout(c);
        grid2.setOrientation(LinearLayout.HORIZONTAL);
        grid2.setWeightSum(2f);
        double cp1k = FmtExt.costPer1k(cost, tok);
        grid2.addView(cell(c, "累计消费", cost <= 0 ? "\u2014" : "$" + trim(cost), U.OK, "全部账号"),
                new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams gl2 = new LinearLayout.LayoutParams(0, -2, 1f);
        gl2.leftMargin = U.dp(c, 8);
        grid2.addView(cell(c, "每千 Token", cp1k < 0 ? "\u2014" : "$" + two(cp1k), U.TEXT2, "成本 / 1K"),
                gl2);
        card.addView(grid2, U.lpm(c, -1, -2, 8));

        // 水位进度条
        int level = tokenLevel();
        int barColor = level == 2 ? U.BAD : (level == 1 ? U.WARN : U.PRIMARY);
        card.addView(U.tv(c, limit <= 0 ? "未设用量上限 · 点下面设置"
                        : FmtExt.usageText(tok, limit),
                limit <= 0 ? 11.5f : 12.5f, level == 0 ? U.faintText() : barColor),
                U.lpm(c, -1, -2, 12));
        View bar = new WaterBar(c, limit <= 0 ? 0 : (float) Math.min(1.0, tok / (double) limit), barColor);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, U.dp(c, 8));
        blp.topMargin = U.dp(c, 8);
        card.addView(bar, blp);
        if (level == 2) {
            card.addView(U.tv(c, "已超过本地上限，建议切换账号或提高上限", 11.5f, U.BAD), U.lpm(c, -1, -2, 8));
        } else if (level == 1) {
            card.addView(U.tv(c, "用量已接近上限（" + (int) (App.store.settings.usageWarn * 100) + "%）",
                    11.5f, U.WARN), U.lpm(c, -1, -2, 8));
        }
        card.addView(linkRow(c, "设置用量上限", cb::openUsageLimit), U.lpm(c, -1, -2, 12));
        return card;
    }

    /* -------- 签到 -------- */
    private static View checkinCard(Context c, Act cb) {
        LinearLayout card = card(c);
        int on = 0, done = 0;
        String best = "\u2014";
        int bestN = 0;
        for (Model.Account a : App.store.accounts) {
            if (!a.checkin) continue;
            on++;
            if (FmtExt.checkedToday(a.checkinDay)) done++;
            if (a.checkinStreak > bestN) { bestN = a.checkinStreak; best = a.label() + " " + bestN + " 天"; }
        }
        card.addView(titleRow(c, "每日签到", on == 0 ? "未启用" : done + " / " + on + " 已签到"));

        LinearLayout grid = new LinearLayout(c);
        grid.setOrientation(LinearLayout.HORIZONTAL);
        grid.setWeightSum(2f);
        grid.addView(cell(c, "今日已签到", done + " / " + on, done > 0 ? U.OK : U.TEXT, "启用的账号"),
                new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(0, -2, 1f);
        gl.leftMargin = U.dp(c, 8);
        grid.addView(cell(c, "最长连续", bestN > 0 ? bestN + " 天" : "\u2014",
                bestN > 0 ? U.WARN : U.faintText(), bestN > 0 ? best : "还没有记录"), gl);
        card.addView(grid, U.lpm(c, -1, -2, 10));

        for (Model.Account a : App.store.accounts) {
            if (!a.checkin) continue;
            LinearLayout r = U.row(c);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.addView(U.tv(c, a.label(), 12f, U.TEXT2), U.lp(0, -2, 1f));
            boolean ok = FmtExt.checkedToday(a.checkinDay);
            TextView chip = U.chip(c, ok ? "已签到" : "未签到",
                    ok ? U.OK : U.WARN, ok ? U.OK_BG : U.WARN_BG);
            r.addView(chip);
            if (a.checkinStreak > 0) {
                TextView s = U.tv(c, " " + a.checkinStreak + " 天", 11f, U.faintText());
                r.addView(s);
            }
            card.addView(r, U.lpm(c, -1, -2, 10));
            if (a.checkinStatus != null && !a.checkinStatus.isEmpty()) {
                card.addView(U.tv(c, a.checkinStatus, 11f, U.faintText()), U.lpm(c, -1, -2, 2));
            }
            card.addView(divider(c));
        }
        card.addView(linkRow(c, "签到设置与一键签到", cb::openCheckin), U.lpm(c, -1, -2, 10));
        return card;
    }

    /* -------- 故障切换 -------- */
    private static View fallbackCard(Context c, Act cb) {
        LinearLayout card = card(c);
        int[] h = health();
        card.addView(titleRow(c, "主密钥健康", "自动切换" + (App.store.settings.autoFallback ? "已开" : "已关")));

        LinearLayout r = U.row(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.addView(chipSpace(c, dotChip(c, "可用 " + h[0], U.OK, U.OK_BG), 0));
        r.addView(chipSpace(c, dotChip(c, "警告 " + h[1], U.WARN, U.WARN_BG), 6));
        r.addView(chipSpace(c, dotChip(c, "失败 " + h[2], U.BAD, U.BAD_BG), 6));
        r.addView(chipSpace(c, dotChip(c, "未测 " + h[3], U.TEXT2, U.CARD2), 6));
        card.addView(r, U.lpm(c, -1, -2, 10));

        Model.Key main = null;
        for (Model.Key k : App.store.keys) {
            if (k.status == Model.Key.ST_OK && (main == null || k.latency < main.latency)) main = k;
        }
        if (main == null) {
            card.addView(U.tv(c, "还没有可用主密钥，先检测一次", 11.5f, U.faintText()), U.lpm(c, -1, -2, 10));
        } else {
            Model.Key fb = recommendFallback(main.id);
            card.addView(U.tv(c, "主 " + keyLabel(main) + " \u00b7 " + FmtExt.shortId(main)
                    + " \u00b7 " + U.fmtMs(main.latency), 11.5f, U.TEXT2), U.lpm(c, -1, -2, 10));
            card.addView(U.tv(c, FmtExt.fallbackNote(main, fb), 11.5f,
                    fb == null ? U.BAD : U.OK), U.lpm(c, -1, -2, 4));
            if (fb != null) {
                card.addView(U.tv(c, "备用 " + keyLabel(fb) + " \u00b7 延迟 " + U.fmtMs(fb.latency)
                        + (fb.models > 0 ? " \u00b7 " + fb.models + " 模型" : ""), 11.5f, U.faintText()),
                        U.lpm(c, -1, -2, 4));
            }
        }
        card.addView(linkRow(c, "切换规则与开关", cb::openFallback), U.lpm(c, -1, -2, 12));
        return card;
    }

    /* -------- 站点额度 -------- */
    private static View quotaCard(Context c) {
        LinearLayout card = card(c);
        List<Model.Account> l = byBalanceAsc();
        double total = App.store.totalBalance();
        card.addView(titleRow(c, "站点额度", "余额合计 " + (total <= 0 ? "\u2014" : "$" + trim(total))));
        if (l.isEmpty()) {
            card.addView(U.tv(c, "还没有账号", 11.5f, U.faintText()), U.lpm(c, -1, -2, 10));
            return card;
        }
        for (Model.Account a : l) {
            LinearLayout r = U.row(c);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.addView(U.tv(c, a.label(), 12f, U.TEXT2), U.lp(0, -2, 1f));
            String bal = a.balance < 0 ? "\u2014" : "$" + trim(a.balance);
            boolean low = App.store.settings.lowBalance > 0 && a.balance >= 0
                    && a.balance < App.store.settings.lowBalance;
            r.addView(U.bold(c, bal, 12f, a.balance < 0 ? U.faintText() : (low ? U.BAD : U.OK)));
            card.addView(r, U.lpm(c, -1, -2, 9));
            // 额度条（有总额度才画）
            if (a.quotaLimit > 0) {
                float f = (float) Math.max(0, Math.min(1.0, a.quotaUsed / a.quotaLimit));
                View bar = new WaterBar(c, f, f > 0.85 ? U.BAD : U.PRIMARY);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, U.dp(c, 5));
                blp.topMargin = U.dp(c, 5);
                card.addView(bar, blp);
                card.addView(U.tv(c, "已用 " + trim(a.quotaUsed) + " / " + trim(a.quotaLimit), 11f, U.faintText()),
                        U.lpm(c, -1, -2, 3));
            }
        }
        return card;
    }

    /* -------- 热力图 -------- */
    private static View heatCard(Context c) {
        LinearLayout card = card(c);
        Map<String, Integer> d = dailyCounts(14);
        card.addView(titleRow(c, "活跃热力", "按天"));

        LinearLayout heat = new LinearLayout(c);
        heat.setOrientation(LinearLayout.HORIZONTAL);
        heat.setGravity(Gravity.CENTER_VERTICAL);
        int max = 1;
        for (Integer v : d.values()) max = Math.max(max, v);
        final int maxV = max;
        List<String> keys = new ArrayList<>(d.keySet());
        if (keys.isEmpty()) keys.add("\u2014");
        for (int i = 0; i < keys.size(); i++) {
            Integer vv = d.get(keys.get(i));
            int v = vv == null ? 0 : vv;
            View cellView = new HeatCell(c, v == 0 ? 0 : Math.max(0.25f, v / (float) maxV));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, U.dp(c, 34), 1f);
            lp.rightMargin = U.dp(c, 3);
            heat.addView(cellView, lp);
        }
        card.addView(heat, U.lpm(c, -1, -2, 12));

        LinearLayout legend = U.row(c);
        legend.setGravity(Gravity.CENTER_VERTICAL);
        legend.addView(U.tv(c, keys.isEmpty() ? "" : keys.get(0), 10f, U.faintText()));
        legend.addView(spacer(c), U.lp(0, -2, 1f));
        legend.addView(U.tv(c, keys.isEmpty() ? "" : keys.get(keys.size() - 1), 10f, U.faintText()));
        card.addView(legend, U.lpm(c, -1, -2, 6));

        int total = 0;
        for (Integer v : d.values()) total += v;
        card.addView(U.tv(c, "共 " + total + " 条记录 \u00b7 每次同步 / 拉取余额都会记一条", 11f, U.faintText()),
                U.lpm(c, -1, -2, 6));
        return card;
    }

    /* -------- 脱敏 -------- */
    private static View maskCard(Context c, Act cb) {
        LinearLayout card = card(c);
        long mask = App.store.maskMask();
        int on = 0;
        for (int i = 0; i < FmtExt.RULE_NAMES.length; i++) if (FmtExt.ruleOn(mask, i)) on++;
        card.addView(titleRow(c, "隐私脱敏", on + " / " + FmtExt.RULE_NAMES.length + " 条启用"));

        String sample = "Authorization: Bearer sk-abcdefghijklmnop1234\n"
                + "账号 bal@keyruo.com \u00b7 密钥 sk-9f8e7d6c5b4a3210zyxw\n"
                + "备注：客户 A 的测试号";
        String masked = App.store.maskText(sample);
        TextView pv = U.mono(c, masked, 11f, U.TEXT2);
        pv.setPadding(U.dp(c, 10), U.dp(c, 10), U.dp(c, 10), U.dp(c, 10));
        pv.setBackground(U.rr(U.CARD2, 10, c));
        pv.setLineSpacing(U.dp(c, 2), 1f);
        card.addView(pv, U.lpm(c, -1, -2, 10));

        LinearLayout chips = U.row(c);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < FmtExt.RULE_NAMES.length; i++) {
            final int idx = i;
            boolean onRule = FmtExt.ruleOn(mask, i);
            TextView chip = U.chip(c, FmtExt.RULE_NAMES[i], onRule ? U.PRIMARY : U.faintText(),
                    onRule ? U.ACCENT2 : U.CARD2);
            chip.setClickable(true);
            chip.setOnClickListener(v -> {
                App.store.settings.maskRules = FmtExt.toggleRule(App.store.maskMask(), idx);
                App.saveAsync();
                cb.openMask();          // 重新打开（刷新预览）
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = U.dp(c, 6);
            lp.topMargin = U.dp(c, 8);
            chips.addView(chip, lp);
        }
        card.addView(chips);
        card.addView(linkRow(c, "自定义正则与替换文本", cb::openMask), U.lpm(c, -1, -2, 12));
        return card;
    }

    /* -------- 小部件 -------- */

    private static LinearLayout cell(Context c, String label, String value, int color, String sub) {
        LinearLayout box = U.col(c);
        box.setPadding(U.dp(c, 12), U.dp(c, 11), U.dp(c, 12), U.dp(c, 11));
        box.setBackground(U.rr(U.CARD2, 12, c));
        box.addView(U.tv(c, label, 11f, U.faintText()));
        box.addView(U.bold(c, value, 16f, color), U.lpm(c, -1, -2, 4));
        box.addView(U.tv(c, sub, 10.5f, U.faintText()), U.lpm(c, -1, -2, 3));
        return box;
    }

    private static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(U.STROKE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, U.dp(c, 0.6f)));
        lp.topMargin = U.dp(c, 10);
        v.setLayoutParams(lp);
        return v;
    }

    private static View spacer(Context c) {
        return new View(c);
    }

    /** 给 chip 包一层左边距（等价于 chip 之间的 6dp 间距） */
    private static View chipSpace(Context c, View chip, int dp) {
        LinearLayout box = U.row(c);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = U.dp(c, dp);
        box.addView(chip, lp);
        return box;
    }

    private static TextView dotChip(Context c, String text, int fg, int bg) {
        return U.chip(c, text, fg, bg);
    }

    /** 「什么什么 ›」的可点文本行 */
    static TextView linkRow(Context c, String text, Runnable r) {
        TextView t = U.tv(c, text + " \u203a", 12f, U.PRIMARY);
        t.setClickable(true);
        t.setPadding(U.dp(c, 2), U.dp(c, 6), U.dp(c, 2), U.dp(c, 6));
        t.setOnClickListener(v -> r.run());
        return t;
    }

    private static String two(double v) {
        return String.format(java.util.Locale.US, "%.2f", v);
    }

    private static String trim(double v) {
        if (v >= 1000) return String.format(java.util.Locale.US, "%.0f", v);
        if (v >= 100) return String.format(java.util.Locale.US, "%.1f", v);
        if (Math.abs(v - Math.rint(v)) < 0.005) return String.format(java.util.Locale.US, "%.0f", v);
        return String.format(java.util.Locale.US, "%.2f", v);
    }

    /* ================== 自绘小图 ================== */

    /** 水位条：底槽 + 填充（按比例），不依赖 XML drawable */
    public static class WaterBar extends View {
        private final float ratio;
        private final int color;
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        public WaterBar(Context c, float ratio, int color) {
            super(c);
            this.ratio = Math.max(0, Math.min(1, ratio));
            this.color = color;
            bg.setColor(U.CARD2);
            fg.setColor(color);
        }

        @Override protected void onDraw(Canvas cv) {
            float h = getHeight(), w = getWidth(), rad = h / 2f;
            r.set(0, 0, w, h);
            cv.drawRoundRect(r, rad, rad, bg);
            if (ratio > 0.02f) {
                r.set(0, 0, Math.max(h, w * ratio), h);
                cv.drawRoundRect(r, rad, rad, fg);
            }
        }
    }

    /** 热力格：0 = 空，越大越亮 */
    public static class HeatCell extends View {
        private final float level;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        public HeatCell(Context c, float level) {
            super(c);
            this.level = Math.max(0, Math.min(1, level));
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            r.set(0, 0, w, h);
            int col = level <= 0 ? U.CARD2 : U.alpha(U.PRIMARY, 0.18f + 0.72f * level);
            p.setColor(col);
            cv.drawRoundRect(r, h * 0.28f, h * 0.28f, p);
        }
    }
}
