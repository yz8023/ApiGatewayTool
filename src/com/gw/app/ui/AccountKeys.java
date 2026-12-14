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
        int ok = 0, unl = 0;
        double quota = 0, used = 0;
        for (Model.Key k : keys) {
            if (k.status == Model.Key.ST_OK) ok++;
            if (k.unlimited || k.quota <= 0) unl++;
            else { quota += k.quota; used += Math.max(0, k.quotaUsed); }
        }
        sum.addView(cell(act, "可用 / 全部", ok + " / " + keys.size(), U.OK,
                keys.size() == 0 ? "还没有密钥" : "本地同步结果"), weight(act));
        if (quota > 0) {
            double left = quota - used;
            sum.addView(cell(act, "剩余额度",
                    Metrics.money(left) + " / " + Metrics.money(quota),
                    left <= 0 ? U.BAD : U.PRIMARY,
                    unl > 0 ? "另有 " + unl + " 个不限量" : null), weight(act, true));
        } else if (unl > 0) {
            sum.addView(cell(act, "额度", unl + " 个不限量", U.PRIMARY, "无上限"), weight(act, true));
        }
        if (a.balance >= 0) {
            sum.addView(cell(act, "账户余额", Metrics.money(a.balance), U.OK,
                    a.balAt > 0 ? App.ts(a.balAt) + " 读取" : null), weight(act, true));
        }
        box.addView(sum);

        ScrollView sc = new ScrollView(act);
        sc.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout rows = new LinearLayout(act);
        rows.setOrientation(LinearLayout.VERTICAL);
        sc.addView(rows);
        box.addView(sc);

        if (keys.isEmpty()) {
            TextView t = U.tv(act, "这个账号还没有同步到密钥，先在账号卡片点「保存并同步」", 12f, U.faintText());
            t.setPadding(0, U.dp(act, 14), 0, 0);
            rows.addView(t);
        }
        for (int i = 0; i < keys.size(); i++) {
            View row = Metrics.keyRow(act, keys.get(i), i == keys.size() - 1);
            LinearLayout wrap = new LinearLayout(act);
            wrap.setOrientation(LinearLayout.VERTICAL);
            wrap.setBackgroundResource(R.drawable.bg_key_row);
            wrap.setPadding(U.dp(act, 12), U.dp(act, 4), U.dp(act, 12), U.dp(act, 4));
            wrap.addView(row);
            rows.addView(wrap, spacer(act));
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
        return cell(a, label, value, color, null);
    }

    /** 标签 / 数值 /（可选）小字补充：三栏对齐，长文案不再把数值挤下一行 */
    private static View cell(Activity a, String label, String value, int color, String sub) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView l = U.tv(a, label, 10.5f, U.faintText());
        l.setMaxLines(1);
        l.setEllipsize(android.text.TextUtils.TruncateAt.END);
        box.addView(l);
        TextView v = U.bold(a, value, 13f, color);
        v.setMaxLines(1);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        box.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        if (sub != null) {
            TextView s2 = U.tv(a, sub, 9.5f, U.faintText());
            s2.setMaxLines(1);
            s2.setEllipsize(android.text.TextUtils.TruncateAt.END);
            box.addView(s2);
        }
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
            if ("inactive".equalsIgnoreCase(remote)) return U.faintText();
            return U.BAD;
        }
        return status == Model.Key.ST_OK ? U.OK
                : status == Model.Key.ST_WARN ? U.WARN
                : status == Model.Key.ST_BAD ? U.BAD : U.faintText();
    }

    private static String money(double v) {
        if (v < 0) return "—";
        String t = String.format(java.util.Locale.US, "%.4f", v);
        while (t.endsWith("0")) t = t.substring(0, t.length() - 1);
        if (t.endsWith(".")) t = t.substring(0, t.length() - 1);
        return "$" + t;
    }
}
