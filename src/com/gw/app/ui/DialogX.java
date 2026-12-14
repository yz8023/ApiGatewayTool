package com.gw.app.ui;

import android.app.Activity;
import android.app.Dialog;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.gw.app.R;

/**
 * 输入类弹窗：全部基于 M3 自绘对话框，不使用系统 AlertDialog。
 */
public class DialogX {

    public interface Callback {
        void run(String text);
    }

    /** M3 风格输入框（filled field：深色底 + 描边 + 圆角） */
    /** 密码输入框：单行 + 圆点遮罩 */
    public static EditText password(Activity a, String hint, String value) {
        EditText et = field(a, hint, value, false);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        et.setSingleLine(true);
        return et;
    }

    public static EditText field(Activity a, String hint, String value, boolean multi) {
        EditText et = new EditText(a);
        et.setHint(hint);
        et.setText(value == null ? "" : value);
        et.setTextColor(U.TEXT);
        et.setHintTextColor(U.faintText());
        et.setTextSize(13.5f);
        et.setBackgroundResource(R.drawable.bg_input);
        et.setPadding(U.dp(a, 14), U.dp(a, 13), U.dp(a, 14), U.dp(a, 13));
        et.setGravity(multi ? (Gravity.TOP | Gravity.START) : Gravity.CENTER_VERTICAL);
        et.setMinHeight(U.dp(a, multi ? 108 : 50));
        if (multi) {
            et.setSingleLine(false);
            et.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        } else {
            et.setSingleLine(true);
            et.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        }
        et.setSelectAllOnFocus(false);
        return et;
    }

    public interface OnText {
        /** @return true 表示校验通过、关闭弹窗 */
        boolean onText(String text);
    }

    /**
     * 输入对话框：校验不通过时保持打开并提示，避免"点了确定什么都没发生"。
     */
    public static Dialog ask(Activity a, String title, String hint, String value,
                             boolean multi, boolean numeric, final OnText cb) {
        final EditText et = field(a, hint, value, multi);
        if (numeric) et.setInputType(InputType.TYPE_CLASS_NUMBER);
        // 先拿到 d，再把主按钮改成「校验通过才关」
        final boolean[] passed = {false};
        Dialog d = M3.dialog(a, title, et, "确定", () -> passed[0] = true,
                "取消", null, false);
        TextView ok = M3.lastPrimary;
        if (ok != null) {
            ok.setOnClickListener(v -> {
                passed[0] = cb.onText(et.getText().toString());
                if (passed[0]) {
                    Dialog top = M3.LastDialog.get();
                    if (top != null) top.dismiss();
                }
            });
        }
        d.show();
        et.requestFocus();
        return d;
    }

    public static void input(Activity a, String title, String hint, String value,
                            boolean password, boolean multi, final Callback cb) {
        final EditText et = field(a, hint, value, multi);
        if (password) et.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        M3.Sheet.build(a)
                .title(title)
                .body(et)
                .actions("确定", () -> {
                    cb.run(et.getText().toString());
                    M3.LastDialog.dismissAll();
                }, "取消", () -> M3.LastDialog.dismissAll())
                .show();
    }

    public static Dialog message(Activity a, String title, String msg, String ok) {
        return M3.message(a, title, msg, ok);
    }

    public static Dialog confirm(Activity a, String title, String msg, String okText, Runnable onOk) {
        return M3.confirm(a, title, msg, okText, onOk);
    }

    /** 长文本预览（导出结果 / 日志）：等宽 + 复制 + 可选存文件 */
    public static Dialog textBox(final Activity a, String title, final String content,
                                 String copyLabel, final View.OnClickListener onSave) {
        TextView tv = U.mono(a, content, 11.5f, U.TEXT);
        tv.setTextIsSelectable(true);
        android.widget.ScrollView sv = new android.widget.ScrollView(a);
        sv.setBackground(U.rr(U.BG, 14, U.OUTLINE, a));
        sv.setPadding(U.dp(a, 12), U.dp(a, 12), U.dp(a, 12), U.dp(a, 12));
        sv.addView(tv, new android.widget.ScrollView.LayoutParams(-1, -2));
        android.widget.FrameLayout holder = new android.widget.FrameLayout(a);
        holder.addView(sv, new android.widget.FrameLayout.LayoutParams(-1, U.dp(a, 240)));

        M3.Sheet s = M3.Sheet.build(a).title(title)
                .subtitle(content.length() + " 字符")
                .body(holder);
        s.actions(copyLabel == null ? "复制全部" : copyLabel,
                () -> U.copy(a, content, "已复制 " + content.length() + " 字符"),
                onSave == null ? null : "存成文件", onSave == null ? null : () -> onSave.onClick(null));
        s.show();
        return s.dialog;
    }
}
