package com.gw.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.gw.app.R;

/** 统一 Material 3 风格对话框 */
public class DialogX {

    public interface Callback {
        void run(String text);
    }

    private static void style(AlertDialog d, Activity a) {
        Window w = d.getWindow();
        if (w == null) return;
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(U.CARD);
        bg.setCornerRadius(U.dp(a, 24));
        w.setBackgroundDrawable(bg);
        WindowManager.LayoutParams lp = w.getAttributes();
        lp.width = (int) (a.getResources().getDisplayMetrics().widthPixels * 0.94);
        w.setAttributes(lp);
        tint(d, DialogInterface.BUTTON_POSITIVE, U.PRIMARY);
        tint(d, DialogInterface.BUTTON_NEGATIVE, U.TEXT2);
        tint(d, DialogInterface.BUTTON_NEUTRAL, U.OK);
        TextView title = d.findViewById(android.R.id.title);
        if (title != null) {
            title.setTextColor(U.TEXT);
            title.setTextSize(17);
            title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            title.setPadding(U.dp(a, 22), U.dp(a, 20), U.dp(a, 22), U.dp(a, 4));
        }
    }

    private static void tint(AlertDialog d, int which, int color) {
        try {
            Button b = d.getButton(which);
            if (b != null) {
                b.setTextColor(color);
                b.setAllCaps(false);
                b.setTextSize(13.5f);
                b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            }
        } catch (Exception ignored) {}
    }

    public static AlertDialog message(Activity a, String title, String msg, String okText) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = U.dp(a, 22);
        box.setPadding(p, p, p, U.dp(a, 6));
        TextView t = U.tv(a, msg, 13.5f, U.TEXT2);
        t.setLineSpacing(U.dp(a, 4), 1f);
        box.addView(t);
        AlertDialog d = new AlertDialog.Builder(a).setTitle(title).setView(box).create();
        d.setButton(DialogInterface.BUTTON_POSITIVE, okText == null ? "知道了" : okText,
                (DialogInterface.OnClickListener) null);
        d.setOnShowListener(x -> style(d, a));
        d.show();
        return d;
    }

    public static AlertDialog confirm(Activity a, String title, String msg, String okText, Runnable onOk) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = U.dp(a, 22);
        box.setPadding(p, p, p, U.dp(a, 6));
        if (msg != null) {
            TextView t = U.tv(a, msg, 13.5f, U.TEXT2);
            t.setLineSpacing(U.dp(a, 4), 1f);
            box.addView(t);
        }
        AlertDialog d = new AlertDialog.Builder(a).setTitle(title).setView(box).create();
        d.setButton(DialogInterface.BUTTON_POSITIVE, okText == null ? "确定" : okText, (dlg, w) -> onOk.run());
        d.setButton(DialogInterface.BUTTON_NEGATIVE, "取消", (DialogInterface.OnClickListener) null);
        d.setOnShowListener(x -> style(d, a));
        d.show();
        return d;
    }

    public static EditText field(Activity a, String hint, String value, boolean multi) {
        EditText et = new EditText(a);
        et.setHint(hint);
        et.setText(value == null ? "" : value);
        et.setTextColor(U.TEXT);
        et.setHintTextColor(U.TEXT3);
        et.setTextSize(13.5f);
        et.setBackgroundResource(R.drawable.bg_input);
        // 有内边距背景时要补足够的默认间距，否则文字会贴在边框上被裁
        et.setPadding(U.dp(a, 14), U.dp(a, 14), U.dp(a, 14), U.dp(a, 14));
        et.setGravity(Gravity.CENTER_VERTICAL);
        et.setMinHeight(U.dp(a, 48));
        if (multi) {
            et.setSingleLine(false);
            et.setMinLines(4);
            et.setGravity(Gravity.TOP | Gravity.START);
            et.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                    | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        } else {
            et.setSingleLine(true);
            et.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                    | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        }
        return et;
    }

    public static void input(Activity a, String title, String hint, String value, boolean password,
                             boolean multi, Callback cb) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = U.dp(a, 22);
        box.setPadding(p, p, p, U.dp(a, 6));
        final EditText et = field(a, hint, value, multi);
        if (password) et.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(et);
        AlertDialog d = new AlertDialog.Builder(a).setTitle(title).setView(box).create();
        d.setButton(DialogInterface.BUTTON_POSITIVE, "确定", (dlg, w) -> cb.run(et.getText().toString()));
        d.setButton(DialogInterface.BUTTON_NEGATIVE, "取消", (DialogInterface.OnClickListener) null);
        d.setOnShowListener(x -> style(d, a));
        d.show();
    }

    public static AlertDialog custom(Activity a, String title, View content, String okText,
                                     DialogInterface.OnClickListener onOk, String neutralText,
                                     DialogInterface.OnClickListener onNeutral) {
        AlertDialog d = new AlertDialog.Builder(a).setTitle(title).setView(content).create();
        if (onOk != null) d.setButton(DialogInterface.BUTTON_POSITIVE, okText == null ? "确定" : okText, onOk);
        if (onNeutral != null) d.setButton(DialogInterface.BUTTON_NEUTRAL, neutralText, onNeutral);
        d.setButton(DialogInterface.BUTTON_NEGATIVE, "关闭", (DialogInterface.OnClickListener) null);
        d.setOnShowListener(x -> style(d, a));
        d.show();
        return d;
    }

    /**
     * 长文本面板（导出结果 / 日志）：M3 风格，复制 + 存文件。
     */
    public static AlertDialog textBox(final Activity a, String title, final String content,
                                      String copyLabel, final View.OnClickListener onSave) {
        View v = LayoutInflater.from(a).inflate(R.layout.sheet_text, null, false);
        ((TextView) v.findViewById(R.id.tv_body)).setText(content);
        v.findViewById(R.id.tv_meta).setVisibility(View.GONE);
        View copy = v.findViewById(R.id.btn_copy_all);
        ((TextView) copy).setText(copyLabel == null ? "复制全部" : copyLabel);
        copy.setOnClickListener(x -> U.copy(a, content, "已复制 " + content.length() + " 字符"));
        View save = v.findViewById(R.id.btn_save_file);
        if (onSave == null) {
            save.setVisibility(View.GONE);
        } else {
            save.setOnClickListener(onSave);
        }
        return custom(a, title, v, null, null, null, null);
    }
}
