package com.gw.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** 统一的对话框样式（深色圆角），带输入框 / 按钮组 / 输出框 */
public class DialogX {

    public interface Callback {
        void run(String text);
    }

    private static AlertDialog base(Activity a, String title) {
        AlertDialog.Builder b = new AlertDialog.Builder(a);
        if (title != null) b.setTitle(title);
        return b.create();
    }

    private static void style(AlertDialog d, Context c) {
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(U.rr(U.CARD, 20, c));
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.width = (int) (c.getResources().getDisplayMetrics().widthPixels * 0.92);
            w.setAttributes(lp);
        }
    }

    private static void tintButton(AlertDialog d, int which, int color) {
        try {
            android.widget.Button b = d.getButton(which);
            if (b != null) b.setTextColor(color);
        } catch (Exception ignored) {}
    }

    public static AlertDialog message(Activity a, String title, String msg, String okText) {
        LinearLayout box = U.col(a);
        int p = U.dp(a, 20);
        box.setPadding(p, p, p, U.dp(a, 8));
        TextView t = U.tv(a, msg, 14, U.TEXT2);
        t.setLineSpacing(U.dp(a, 4), 1f);
        box.addView(t);
        AlertDialog d = base(a, null);
        d.setView(box);
        d.setButton(DialogInterface.BUTTON_POSITIVE, okText == null ? "知道了" : okText, (DialogInterface.OnClickListener) null);
        d.setOnShowListener(x -> {
            style(d, a);
            tintButton(d, DialogInterface.BUTTON_POSITIVE, U.ACCENT);
            TextView tv = d.findViewById(android.R.id.title);
            if (tv != null) tv.setTextColor(U.TEXT);
        });
        d.show();
        return d;
    }

    public static AlertDialog confirm(Activity a, String title, String msg, String okText, Runnable onOk) {
        LinearLayout box = U.col(a);
        int p = U.dp(a, 20);
        box.setPadding(p, p, p, U.dp(a, 8));
        if (msg != null) box.addView(U.tv(a, msg, 14, U.TEXT2));
        AlertDialog d = base(a, title);
        d.setView(box);
        d.setButton(DialogInterface.BUTTON_POSITIVE, okText == null ? "确定" : okText, (dlg, w) -> onOk.run());
        d.setButton(DialogInterface.BUTTON_NEGATIVE, "取消", (DialogInterface.OnClickListener) null);
        d.setOnShowListener(x -> {
            style(d, a);
            tintButton(d, DialogInterface.BUTTON_POSITIVE, U.ACCENT);
            tintButton(d, DialogInterface.BUTTON_NEGATIVE, U.TEXT3);
            TextView tv = d.findViewById(android.R.id.title);
            if (tv != null) tv.setTextColor(U.TEXT);
        });
        d.show();
        return d;
    }

    /** 单行输入 */
    public static void input(Activity a, String title, String hint, String value, boolean password,
                             boolean multi, Callback cb) {
        LinearLayout box = U.col(a);
        int p = U.dp(a, 20);
        box.setPadding(p, p, p, U.dp(a, 8));
        EditText et = new EditText(a);
        et.setHint(hint);
        et.setText(value == null ? "" : value);
        et.setTextColor(U.TEXT);
        et.setHintTextColor(U.TEXT3);
        et.setTextSize(14);
        et.setBackground(U.rr(U.CARD2, 12, U.STROKE, a));
        et.setPadding(U.dp(a, 12), U.dp(a, 10), U.dp(a, 12), U.dp(a, 10));
        if (password) et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        else et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        if (multi) {
            et.setSingleLine(false);
            et.setMinLines(6);
            et.setGravity(Gravity.TOP | Gravity.START);
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        }
        box.addView(et);
        AlertDialog d = base(a, title);
        d.setView(box);
        d.setButton(DialogInterface.BUTTON_POSITIVE, "确定", (dlg, w) -> cb.run(et.getText().toString()));
        d.setButton(DialogInterface.BUTTON_NEGATIVE, "取消", (DialogInterface.OnClickListener) null);
        d.setOnShowListener(x -> {
            style(d, a);
            tintButton(d, DialogInterface.BUTTON_POSITIVE, U.ACCENT);
            tintButton(d, DialogInterface.BUTTON_NEGATIVE, U.TEXT3);
            TextView tv = d.findViewById(android.R.id.title);
            if (tv != null) tv.setTextColor(U.TEXT);
        });
        d.show();
    }

    /** 自定义视图对话框 */
    public static AlertDialog custom(Activity a, String title, View content, String okText,
                                     DialogInterface.OnClickListener onOk, String neutralText,
                                     DialogInterface.OnClickListener onNeutral) {
        AlertDialog d = base(a, title);
        d.setView(content);
        if (onOk != null) d.setButton(DialogInterface.BUTTON_POSITIVE, okText == null ? "确定" : okText, onOk);
        if (onNeutral != null) d.setButton(DialogInterface.BUTTON_NEUTRAL, neutralText, onNeutral);
        d.setButton(DialogInterface.BUTTON_NEGATIVE, "关闭", (DialogInterface.OnClickListener) null);
        d.setOnShowListener(x -> {
            style(d, a);
            tintButton(d, DialogInterface.BUTTON_POSITIVE, U.ACCENT);
            tintButton(d, DialogInterface.BUTTON_NEGATIVE, U.TEXT3);
            tintButton(d, DialogInterface.BUTTON_NEUTRAL, U.OK);
            TextView tv = d.findViewById(android.R.id.title);
            if (tv != null) { tv.setTextColor(U.TEXT); tv.setTextSize(16); tv.setPadding(U.dp(a,20), U.dp(a,18), U.dp(a,20), U.dp(a,6)); }
        });
        d.show();
        return d;
    }

    /** 多行文本 + 复制 +（可选）导入 */
    public static AlertDialog textBox(Activity a, String title, String content, String copyLabel,
                                      View.OnClickListener onImport) {
        LinearLayout box = U.col(a);
        int p = U.dp(a, 16);
        box.setPadding(p, p, p, p);
        LinearLayout btnRow = U.row(a);
        btnRow.setGravity(Gravity.END);
        if (onImport != null) {
            TextView imp = Buttons.small(a, "存成文件", U.ACCENT);
            imp.setOnClickListener(onImport);
            btnRow.addView(imp, U.lpm(a, -2, -2, 0));
        }
        TextView cp = Buttons.small(a, copyLabel == null ? "复制全部" : copyLabel, U.OK);
        cp.setOnClickListener(v -> U.copy(a, content, "已复制全部内容"));
        LinearLayout.LayoutParams l = U.lp(-2, -2);
        l.leftMargin = U.dp(a, 8);
        btnRow.addView(cp, l);
        box.addView(btnRow);

        ScrollView sv = new ScrollView(a);
        TextView t = U.mono(a, content, 12, U.TEXT);
        t.setTextIsSelectable(true);
        t.setPadding(U.dp(a, 12), U.dp(a, 12), U.dp(a, 12), U.dp(a, 12));
        t.setBackground(U.rr(U.CARD2, 12, U.STROKE, a));
        sv.addView(t);
        LinearLayout.LayoutParams sl = U.lpm(a, -1, U.dp(a, 380), 10);
        box.addView(sv, sl);

        AlertDialog d = base(a, title);
        d.setView(box);
        d.setButton(DialogInterface.BUTTON_NEUTRAL, "关闭", (DialogInterface.OnClickListener) null);
        d.setOnShowListener(x -> {
            style(d, a);
            tintButton(d, DialogInterface.BUTTON_NEUTRAL, U.TEXT3);
            TextView tv = d.findViewById(android.R.id.title);
            if (tv != null) tv.setTextColor(U.TEXT);
        });
        d.show();
        return d;
    }
}
