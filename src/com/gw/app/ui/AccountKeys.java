package com.gw.app.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.gw.app.App;
import com.gw.app.MainActivity;
import com.gw.app.Model;
import com.gw.app.R;

import java.util.List;

/**
 * 「某个账号下的密钥」独立界面。
 *
 * 账号同步来的密钥不再混进首页「密钥」列表（那里只显示手动导入的），
 * 而是从账号卡片点「查看密钥」进入这个独立页面，按账号隔离。
 */
public class AccountKeys {

    public static void show(final Activity act, final Model.Account a) {
        final List<Model.Key> keys = App.store.keysOf(providerIdOf(a));

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);

        // 概要：余额 / 额度
        LinearLayout sum = new LinearLayout(act);
        sum.setOrientation(LinearLayout.HORIZONTAL);
        sum.setPadding(0, 0, 0, U.dp(act, 6));
        int ok = 0;
        double quota = 0, used = 0;
        for (Model.Key k : keys) {
            if (k.status == Model.Key.ST_OK) ok++;
            if (k.quota > 0) { quota += k.quota; used += Math.max(0, k.quotaUsed); }
        }
        sum.addView(cell(act, "可用 / 全部", ok + " / " + keys.size(), U.OK), weight(act));
        if (quota > 0) {
            double left = quota - used;
            sum.addView(cell(act, "剩余额度", money(left) + " / " + money(quota),
                    left <= 0 ? U.BAD : U.PRIMARY), weight(act, true));
        }
        if (a.balance >= 0) {
            sum.addView(cell(act, "账户余额", money(a.balance), U.OK), weight(act, true));
        }
        box.addView(sum);

        ScrollView sc = new ScrollView(act);
        sc.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout rows = new LinearLayout(act);
        rows.setOrientation(LinearLayout.VERTICAL);
        sc.addView(rows);
        box.addView(sc);

        if (keys.isEmpty()) {
            TextView t = U.tv(act, "这个账号还没有同步到密钥，先在账号卡片点「保存并同步」", 12f, U.TEXT3);
            t.setPadding(0, U.dp(act, 14), 0, 0);
            rows.addView(t);
        }
        for (Model.Key k : keys) {
            rows.addView(keyRow(act, k), spacer(act));
        }

        M3.Sheet sheet = M3.Sheet.build(act)
                .title(a.email == null || a.email.isEmpty()
                        ? a.origin().replaceFirst("^https?://", "") : a.email)
                .subtitle("账号密钥 · 与手动导入的密钥分开管理")
                .body(box);
        sheet.actions("关闭", sheet::dismiss, "", null);
        sheet.show();
    }

    private static String providerIdOf(Model.Account a) {
        for (Model.Provider p : App.store.providers)
            if (a.id.equals(p.accountId)) return p.id;
        return "";
    }

    private static View cell(Activity a, String label, String value, int color) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView l = U.tv(a, label, 10.5f, U.TEXT3);
        box.addView(l);
        TextView v = U.bold(a, value, 13f, color);
        v.setMaxLines(1);
        box.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return box;
    }

    private static LinearLayout.LayoutParams weight(Activity a) {
        return weight(a, false);
    }

    private static LinearLayout.LayoutParams weight(Activity a, boolean gap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = U.dp(a, gap ? 10 : 0);
        return lp;
    }

    private static LinearLayout.LayoutParams spacer(Activity a) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = U.dp(a, 8);
        return lp;
    }

    /** 一行密钥：备注 / 分组 / 额度 / 状态 */
    private static View keyRow(final Activity act, final Model.Key k) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackgroundResource(R.drawable.bg_key_row);
        row.setPadding(U.dp(act, 12), U.dp(act, 10), U.dp(act, 12), U.dp(act, 10));

        LinearLayout top = new LinearLayout(act);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(top);

        String title = k.note != null && !k.note.isEmpty() ? k.note : k.shortValue();
        TextView name = U.bold(act, title, 12.5f, k.enabled ? U.TEXT : U.TEXT3);
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        String st = k.remoteStatus == null || k.remoteStatus.isEmpty() ? "" : k.remoteStatus;
        TextView chip = U.tv(act, stLabel(st, k.status), 10.5f, stColor(st, k.status));
        chip.setMaxLines(1);
        top.addView(chip);

        // 额度：已用 / 总额
        StringBuilder sub = new StringBuilder();
        if (k.quota > 0) {
            double left = k.quota - Math.max(0, k.quotaUsed);
            sub.append("额度 ").append(money(left)).append(" / ").append(money(k.quota));
            if (k.quotaUsed >= 0) sub.append("（已用 ").append(money(k.quotaUsed)).append("）");
        } else if (k.quotaUsed >= 0) {
            sub.append("已用 ").append(money(k.quotaUsed));
        }
        if (k.todayCost >= 0) {
            if (sub.length() > 0) sub.append(" · ");
            sub.append("今日 ").append(money(k.todayCost));
        }
        if (k.totalCost >= 0) {
            if (sub.length() > 0) sub.append(" · ");
            sub.append("累计 ").append(money(k.totalCost));
        }
        if (k.groupName != null && !k.groupName.isEmpty()) {
            if (sub.length() > 0) sub.append(" · ");
            sub.append(k.groupName);
        }
        if (!k.enabled) {
            if (sub.length() > 0) sub.append(" · ");
            sub.append("已在本机停用");
        }
        TextView subTv = U.tv(act, sub.length() == 0 ? k.shortValue() : sub.toString(), 11f, U.TEXT3);
        subTv.setMaxLines(1);
        subTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(subTv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // 额度进度条（有总额度时）
        if (k.quota > 0) {
            LinearLayout track = new LinearLayout(act);
            track.setBackgroundResource(R.drawable.bg_progress);
            int pct = (int) Math.max(0, Math.min(100, Math.round(
                    Math.max(0, k.quotaUsed) / k.quota * 100)));
            View fill = new View(act);
            fill.setBackgroundResource(R.drawable.bg_filled);
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(0, U.dp(act, 4), Math.max(1, pct));
            LinearLayout.LayoutParams rest = new LinearLayout.LayoutParams(0, U.dp(act, 4), Math.max(1, 100 - pct));
            track.addView(fill, flp);
            View spacer = new View(act);
            track.addView(spacer, rest);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, U.dp(act, 4));
            tlp.topMargin = U.dp(act, 8);
            row.addView(track, tlp);
        }
        return row;
    }

    private static String stLabel(String remote, int status) {
        if (remote != null && !remote.isEmpty()) {
            if ("active".equalsIgnoreCase(remote)) return "可用";
            if ("inactive".equalsIgnoreCase(remote)) return "已停用";
            if ("quota_exhausted".equalsIgnoreCase(remote)) return "额度用尽";
            if ("expired".equalsIgnoreCase(remote)) return "已过期";
            return remote;
        }
        return status == Model.Key.ST_OK ? "可用"
                : status == Model.Key.ST_WARN ? "受限"
                : status == Model.Key.ST_BAD ? "不可用" : "未检测";
    }

    private static int stColor(String remote, int status) {
        if (remote != null && !remote.isEmpty()) {
            if ("active".equalsIgnoreCase(remote)) return U.OK;
            if ("inactive".equalsIgnoreCase(remote)) return U.TEXT3;
            return U.BAD;
        }
        return status == Model.Key.ST_OK ? U.OK
                : status == Model.Key.ST_WARN ? U.WARN
                : status == Model.Key.ST_BAD ? U.BAD : U.TEXT3;
    }

    private static String money(double v) {
        if (v < 0) return "—";
        String t = String.format(java.util.Locale.US, "%.4f", v);
        while (t.endsWith("0")) t = t.substring(0, t.length() - 1);
        if (t.endsWith(".")) t = t.substring(0, t.length() - 1);
        return "$" + t;
    }
}
