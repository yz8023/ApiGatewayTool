package com.gw.app.ui;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.gw.app.Fmt;
import com.gw.app.Model;

import java.util.List;

/**
 * 账号页 / 账号密钥页共用的「数据统计 + 密钥清单」小组件。
 *
 * 设计要点：
 * 1. 数字统一走 {@link #tok}/{@link #money}/{@link #dur}，不会出现 0 或负数误导用户，
 *    没取到就显示「—」（不是 $0）。
 * 2. 额度 <= 0 一律当「不限量」显示，过期时间为空 / -1 / 0 一律当「永久」。
 * 3. 账号下的密钥在这里单独成块（标题写明「与密钥页分开」），不和手动导入的混在一起。
 */
public final class Metrics {

    private Metrics() {}

    /* ================== 格式化（纯逻辑在 com.gw.app.Fmt） ================== */

    public static String tok(long v) { return Fmt.tok(v); }
    public static String money(double v) { return Fmt.money(v); }
    public static String dur(double ms) { return Fmt.dur(ms); }
    public static String day(String raw) { return Fmt.day(raw); }
    public static String dateOnly(String raw) { return Fmt.dateOnly(raw); }
    public static String quota(Model.Key k) { return Fmt.quota(k); }

    /* ================== 组件 ================== */

    /** 一个数据格：标签 / 大数字 / 小字补充 */
    public static View box(Activity a, String label, String value, String sub, int color) {
        LinearLayout b = new LinearLayout(a);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setBackground(U.rr(U.CARD2, 10, a));
        b.setPadding(U.dp(a, 10), U.dp(a, 8), U.dp(a, 10), U.dp(a, 8));

        TextView l = U.tv(a, label, 10f, U.faintText());
        l.setMaxLines(1);
        b.addView(l);

        TextView v = U.bold(a, value, 15f, color);
        v.setMaxLines(1);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        if (sub != null && !sub.isEmpty()) {
            TextView s = U.tv(a, sub, 9.5f, U.faintText());
            s.setMaxLines(1);
            s.setEllipsize(android.text.TextUtils.TruncateAt.END);
            b.addView(s);
        }
        return b;
    }

    /** 两列网格；每对元素一行，gap 8dp */
    public static LinearLayout grid(Activity a, View[] cells) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < cells.length; i += 2) {
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            if (i > 0) {
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = U.dp(a, 8);
                row.setLayoutParams(rlp);
            }
            LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            row.addView(cells[i], lp1);
            if (i + 1 < cells.length) {
                LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp2.leftMargin = U.dp(a, 8);
                row.addView(cells[i + 1], lp2);
            } else {
                View filler = new View(a);
                row.addView(filler, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            col.addView(row);
        }
        return col;
    }

    /** 一块统计区：标题 + 副标题（右侧状态）+ 网格 */
    public static LinearLayout section(Activity a, String title, String sub, View grid) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(U.rr(U.CARD, 12, a));
        box.setPadding(U.dp(a, 12), U.dp(a, 11), U.dp(a, 12), U.dp(a, 12));

        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView t2 = U.bold(a, title, 12.5f, U.TEXT);
        t2.setMaxLines(1);
        head.addView(t2, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (sub != null && !sub.isEmpty()) {
            TextView s = U.tv(a, sub, 9.5f, U.faintText());
            s.setMaxLines(1);
            s.setEllipsize(android.text.TextUtils.TruncateAt.END);
            s.setGravity(Gravity.END);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            slp.leftMargin = U.dp(a, 8);
            head.addView(s, slp);
        }
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = U.dp(a, 9);
        box.addView(head, hlp);
        box.addView(grid);
        return box;
    }

    /**
     * 账号下密钥的紧凑行：备注/短key · 额度（不限量）· 状态 · 创建/过期 一行行排开。
     */
    public static View keyRow(Activity a, Model.Key k, boolean last) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, U.dp(a, 7), 0, U.dp(a, last ? 3 : 7));

        LinearLayout top = new LinearLayout(a);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        String title = k.note != null && !k.note.isEmpty() ? k.note : k.shortValue();
        TextView name = U.bold(a, title, 12f, k.enabled ? U.TEXT : U.faintText());
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp.rightMargin = U.dp(a, 8);
        top.addView(name, nlp);

        boolean unl = k.unlimited || k.quota <= 0;
        double left = k.quota - Math.max(0, k.quotaUsed);
        TextView chip = U.tv(a, unl ? "不限量" : (left <= 0 ? "额度用尽" : left >= 0 ? money(left) : "—"),
                10f, unl ? U.PRIMARY : (left <= 0 ? U.BAD : U.OK));
        chip.setMaxLines(1);
        top.addView(chip);
        row.addView(top);

        // 创建时间缺失时显示「—」（不能把「没有创建时间」写成「永久」）
        String created = dateOnly(k.createdAt);
        if ("永久".equals(created)) created = "—";
        TextView sub = U.tv(a, "额度 " + quota(k) + " · 创建 " + created
                + " · 到期 " + dateOnly(k.expiresAt), 10.5f, U.faintText());
        sub.setMaxLines(2);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(sub);

        if (!last) {
            View div = new View(a);
            div.setBackgroundColor(0xFF232932);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, U.dp(a, 1));
            dlp.topMargin = U.dp(a, 8);
            row.addView(div, dlp);
        }
        return row;
    }

    /** 一组密钥清单（有序、带空状态） */
    public static View keyList(Activity a, List<Model.Key> keys) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        if (keys.isEmpty()) {
            box.addView(U.tv(a, "还没有同步到密钥，点「保存并同步」后自动出现", 11f, U.faintText()));
            return box;
        }
        for (int i = 0; i < keys.size(); i++) {
            box.addView(keyRow(a, keys.get(i), i == keys.size() - 1));
        }
        return box;
    }

    /** 该账号密钥的额度小计：有固定额度就显示剩余/总额，全是无上限就显示「N 个不限量」 */
    public static String quotaSummary(List<Model.Key> keys) {
        double quota = 0, used = 0;
        int unl = 0;
        for (Model.Key k : keys) {
            if (k.unlimited || k.quota <= 0) { unl++; continue; }
            quota += k.quota;
            used += Math.max(0, k.quotaUsed);
        }
        StringBuilder sb = new StringBuilder();
        if (quota > 0) sb.append(money(Math.max(0, quota - used))).append(" / ").append(money(quota));
        if (unl > 0) {
            if (sb.length() > 0) sb.append(" ＋ ");
            sb.append(unl).append(" 个不限量");
        }
        return sb.length() == 0 ? "—" : sb.toString();
    }

    /** 是否有固定额度（用于决定「另有 N 个不限量」这行小字要不要出现） */
    public static boolean hasFixedQuota(List<Model.Key> keys) {
        for (Model.Key k : keys) if (!k.unlimited && k.quota > 0) return true;
        return false;
    }
}
