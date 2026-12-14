package com.gw.app.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.gw.app.R;

/**
 * Material 3 风格弹层：
 *   Sheet  底部弹层（drag handle / 标题 / 内容 / 吸底按钮，内容超高时滚动）
 *   Dialog 对话框（标题 / 正文 / 操作按钮）
 *   Menu   行操作菜单（图标 + 标题 + 说明）
 *
 * 全部自绘，不使用系统 AlertDialog，避免出现原生灰白弹窗。
 */
public class M3 {

    /** 最近一次 dialog / sheet，供「确定后关闭」等场景使用 */
    public static class LastDialog {
        private static final java.util.ArrayList<Dialog> STACK = new java.util.ArrayList<>();

        public static void push(Dialog d) {
            STACK.add(d);
            d.setOnDismissListener(x -> STACK.remove(d));
        }

        public static Dialog get() {
            for (int i = STACK.size() - 1; i >= 0; i--) {
                Dialog d = STACK.get(i);
                if (d != null && d.isShowing()) return d;
            }
            return null;
        }

        public static void dismissAll() {
            for (int i = STACK.size() - 1; i >= 0; i--) {
                Dialog d = STACK.get(i);
                if (d != null && d.isShowing()) d.dismiss();
            }
            STACK.clear();
        }
    }

    /** M3.dialog() 最近创建的主按钮，供调用方改成带校验的提交 */
    public static TextView lastPrimary;

    /* ======================= 底部弹层 ======================= */

    public static class Sheet {
        public final Dialog dialog;
        public final Activity activity;
        private final LinearLayout content;
        private final LinearLayout footer;
        private final ScrollView scroll;
        private View backstop;
        private boolean canceledOnTouch = true;
        /** scrollBody 已经自己限过高度，autoHeight 不要再二次撑高 */
        private boolean bodyLimited = false;
        private int maxBodyHeight = 0;

        private Sheet(Activity a) {
            activity = a;
            dialog = new Dialog(a, R.style.Theme_Sheet);
            FrameLayout root = new FrameLayout(a);
            root.setLayoutParams(new ViewGroup.LayoutParams(-1, -1));

            LinearLayout wrap = U.col(a);
            wrap.setBackgroundResource(R.drawable.bg_sheet);
            wrap.setPadding(0, U.dp(a, 6), 0, 0);
            wrap.setElevation(U.dp(a, 8));

            // drag handle
            View handle = new View(a);
            int hw = U.dp(a, 32), hh = U.dp(a, 4);
            GradientDrawable hb = U.rr(0xFF3A424E, 3, a);
            handle.setBackground(hb);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(hw, hh);
            hlp.topMargin = U.dp(a, 8);
            hlp.bottomMargin = U.dp(a, 14);
            hlp.gravity = Gravity.CENTER_HORIZONTAL;
            wrap.addView(handle, hlp);

            scroll = new ScrollView(a);
            scroll.setFillViewport(false);
            scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
            scroll.setClipToPadding(false);
            content = U.col(a);
            content.setPadding(U.dp(a, 20), 0, U.dp(a, 20), U.dp(a, 8));
            scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
            wrap.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

            footer = U.row(a);
            footer.setPadding(U.dp(a, 20), U.dp(a, 8), U.dp(a, 20),
                    U.dp(a, 12) + navBarInset(a));
            footer.setVisibility(View.GONE);
            wrap.addView(footer, new LinearLayout.LayoutParams(-1, -2));

            // 顶部空白 = 「外部」，点一下收起。
            // 先铺背板再放弹层，避免背板盖住弹层内容（原来点弹层上方空白没反应就是层级问题）
            backstop = new View(a);
            backstop.setOnClickListener(v -> { if (canceledOnTouch) dismiss(); });
            root.addView(backstop, new FrameLayout.LayoutParams(-1, -1));

            FrameLayout.LayoutParams wlp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
            root.addView(wrap, wlp);

            dialog.setContentView(root);

            Window w = dialog.getWindow();
            if (w != null) {
                w.setLayout(-1, -1);
                w.setBackgroundDrawable(new ColorDrawable(0x00000000));
                w.setDimAmount(0.6f);
                w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                w.setWindowAnimations(R.style.Anim_Sheet);
                w.setGravity(Gravity.BOTTOM);
            }
        }

        public static Sheet build(Activity a) {
            return new Sheet(a);
        }

        /**
         * 把弹层总高度压到屏幕的 92% 以内：内容多时中间滚动，
         * 底部按钮永远在屏幕里（Robolectric 里就靠 maxBodyHeight 限制 body）。
         */
        public Sheet limitHeight() {
            try {
                int h = activity.getResources().getDisplayMetrics().heightPixels;
                int max = (int) (h * 0.92f);
                Window w = dialog.getWindow();
                if (w != null) w.setLayout(-1, max);
                maxBodyHeight = (int) (h * 0.66f);
            } catch (Throwable ignored) {}
            return this;
        }

        public Sheet title(String text) {
            TextView t = U.bold(activity, text, 19, U.TEXT);
            t.setLetterSpacing(0f);
            content.addView(t, U.lpm(activity, -1, -2, 0));
            return this;
        }

        public Sheet subtitle(String text) {
            TextView t = U.tv(activity, text, 12.5f, U.faintText());
            t.setLineSpacing(U.dp(activity, 3), 1f);
            content.addView(t, U.lpm(activity, -1, -2, 6));
            return this;
        }

        public Sheet body(View v) {
            content.addView(v, U.lpm(activity, -1, -2, 12));
            return this;
        }

        /** 可滚动的 body（内容多时避免把底部按钮挤出屏幕） */
        public Sheet scrollBody(View v) {
            android.widget.ScrollView sc = new android.widget.ScrollView(activity);
            sc.setVerticalScrollBarEnabled(false);
            sc.addView(v, new LinearLayout.LayoutParams(-1, -2));
            // 限高，保证底部按钮始终可见（内容多的弹层必须用这个）
            int h = maxBodyHeight > 0 ? maxBodyHeight : U.dp(activity, 340);
            // 内容矮时只占内容高度，避免弹层下方出现大片空白
            int w = activity.getResources().getDisplayMetrics().widthPixels - U.dp(activity, 40);
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int want = v.getMeasuredHeight();
            if (want > 0) h = Math.min(h, want + U.dp(activity, 2));
            content.addView(sc, U.lpm(activity, -1, h, 12));
            bodyLimited = true;
            return this;
        }

        public Sheet section(String label) {
            content.addView(U.section(activity, label), U.lpm(activity, -1, -2, 18));
            return this;
        }

        public Sheet spacer(int dp) {
            View v = new View(activity);
            v.setLayoutParams(new LinearLayout.LayoutParams(1, U.dp(activity, dp)));
            content.addView(v);
            return this;
        }

        /** 吸底按钮：第一个是主按钮，其余为文字按钮 */
        /** 只追加内容，不改变底部按钮 */
        public Sheet addBody(View v) {
            content.addView(v, U.lpm(activity, -1, -2, 12));
            return this;
        }

        /**
         * 底部按钮：主按钮在右、次按钮在左（与动作语义一致）。
         * 页面里另有自定义主按钮时，传 primary="" 只显示一个次按钮（关闭）。
         */
        public Sheet actions(String primary, Runnable onPrimary, String secondary, Runnable onSecondary) {
            footer.removeAllViews();
            if (primary == null || primary.isEmpty()) {
                footer.setVisibility(View.VISIBLE);
                TextView only = U.bold(activity, secondary == null || secondary.isEmpty() ? "关闭" : secondary,
                        13.5f, U.TEXT2);
                only.setGravity(Gravity.CENTER);
                only.setBackgroundResource(R.drawable.bg_btn_ghost);
                only.setOnClickListener(v -> {
                    if (onSecondary != null) onSecondary.run();
                    else dismiss();
                });
                footer.addView(only, U.lp(-1, U.dp(activity, 48), 0f));
                return this;
            }
            footer.setVisibility(View.VISIBLE);
            boolean hasSec = secondary != null;
            if (hasSec) {
                TextView sec = U.bold(activity, secondary, 13.5f, U.TEXT2);
                sec.setGravity(Gravity.CENTER);
                sec.setBackgroundResource(R.drawable.bg_btn_ghost);
                sec.setOnClickListener(v -> {
                    if (onSecondary != null) onSecondary.run();
                    else dismiss();
                });
                footer.addView(sec, U.lp(0, U.dp(activity, 48), 1f));
            }
            TextView pri = U.bold(activity, primary, 13.5f, U.onPrimary());
            pri.setGravity(Gravity.CENTER);
            pri.setBackgroundResource(R.drawable.bg_filled);
            pri.setOnClickListener(v -> { if (onPrimary != null) onPrimary.run(); });
            LinearLayout.LayoutParams plp = U.lp(0, U.dp(activity, 48), hasSec ? 1.3f : 1f);
            if (hasSec) plp.leftMargin = U.dp(activity, 10);
            footer.addView(pri, plp);
            return this;
        }

        public Sheet noTouchDismiss() {
            canceledOnTouch = false;
            dialog.setCanceledOnTouchOutside(false);
            return this;
        }

        public void show() {
            autoHeight();
            dialog.setCanceledOnTouchOutside(canceledOnTouch);
            LastDialog.push(dialog);
            dialog.show();
        }

        /** 内容矮时弹层跟着内容走；内容高时最多占屏幕 74%，内部滚动 */
        private void autoHeight() {
            if (bodyLimited) return;
            int w = activity.getResources().getDisplayMetrics().widthPixels
                    - U.dp(activity, 40);
            int maxH = (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.74f);
            content.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int contentH = content.getMeasuredHeight();
            int footerH = footer.getVisibility() == View.VISIBLE ? U.dp(activity, 68) : 0;
            int chrome = U.dp(activity, 32); // handle + 间距
            int want = Math.min(contentH + footerH + chrome, maxH);
            LinearLayout.LayoutParams lp2 = (LinearLayout.LayoutParams) scroll.getLayoutParams();
            lp2.height = Math.max(U.dp(activity, 40), want - footerH - chrome);
            lp2.weight = 0f;
            scroll.setLayoutParams(lp2);
        }

        public void dismiss() {
            if (dialog.isShowing()) dialog.dismiss();
        }
    }

    /* ======================= 对话框 ======================= */

    public static Dialog dialog(Activity a, String title, View body,
                                String primary, Runnable onPrimary,
                                String secondary, Runnable onSecondary,
                                boolean danger) {
        Dialog d = new Dialog(a, R.style.Theme_Dialog);
        LinearLayout wrap = U.col(a);
        wrap.setBackgroundResource(R.drawable.bg_dialog);
        wrap.setPadding(U.dp(a, 24), U.dp(a, 22), U.dp(a, 16), U.dp(a, 12));

        if (title != null) {
            TextView t = U.bold(a, title, 18, danger ? U.BAD : U.TEXT);
            wrap.addView(t, U.lpm(a, -1, -2, 0));
        }
        if (body != null) {
            wrap.addView(body, U.lpm(a, -1, -2, title == null ? 0 : 12));
        }

        LinearLayout bar = U.row(a);
        bar.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        bar.setPadding(0, U.dp(a, 10), 0, 0);

        if (secondary != null) {
            TextView sec = U.bold(a, secondary, 13.5f, U.TEXT2);
            sec.setGravity(Gravity.CENTER);
            sec.setPadding(U.dp(a, 14), 0, U.dp(a, 14), 0);
            sec.setBackgroundResource(R.drawable.bg_btn_ghost);
            sec.setOnClickListener(v -> { d.dismiss(); if (onSecondary != null) onSecondary.run(); });
            bar.addView(sec, U.lp(-2, U.dp(a, 44)));
        }
        TextView pri = U.bold(a, primary, 13.5f, danger ? U.BAD : U.PRIMARY);
        pri.setGravity(Gravity.CENTER);
        pri.setPadding(U.dp(a, 16), 0, U.dp(a, 16), 0);
        pri.setBackgroundResource(R.drawable.bg_btn_ghost);
        lastPrimary = pri;
        pri.setOnClickListener(v -> { d.dismiss(); if (onPrimary != null) onPrimary.run(); });
        LinearLayout.LayoutParams plp = U.lp(-2, U.dp(a, 44));
        if (secondary != null) plp.leftMargin = U.dp(a, 4);
        bar.addView(pri, plp);

        wrap.addView(bar, U.lp(-1, -2));

        FrameLayout root = new FrameLayout(a);
        root.setPadding(U.dp(a, 20), U.dp(a, 24), U.dp(a, 20), U.dp(a, 24));
        FrameLayout.LayoutParams wlp = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        wrap.setElevation(U.dp(a, 8));
        root.setOnClickListener(v -> d.dismiss());     // 点四周留白收起
        wrap.setClickable(true);                        // 点卡片本体不收起
        root.addView(wrap, wlp);
        d.setContentView(root);

        LastDialog.push(d);
        Window w = d.getWindow();
        if (w != null) {
            w.setLayout(-1, -1);
            w.setBackgroundDrawable(new ColorDrawable(0x00000000));
            w.setDimAmount(0.62f);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setWindowAnimations(R.style.Anim_Dialog);
        }
        return d;
    }

    public static Dialog message(Activity a, String title, String msg, String ok) {
        TextView t = U.tv(a, msg, 13, U.TEXT2);
        t.setLineSpacing(U.dp(a, 4), 1f);
        t.setTextIsSelectable(true);
        ScrollView sv = new ScrollView(a);
        sv.addView(t, new ScrollView.LayoutParams(-1, -2));
        Dialog d = dialog(a, title, sv, ok == null ? "好" : ok, null, null, null, false);
        d.show();
        return d;
    }

    public static Dialog confirm(Activity a, String title, String msg, String okText, Runnable onOk) {
        TextView t = U.tv(a, msg, 13, U.TEXT2);
        t.setLineSpacing(U.dp(a, 4), 1f);
        Dialog d = dialog(a, title, t, okText, onOk, "取消", null, false);
        d.show();
        return d;
    }

    public static Dialog danger(Activity a, String title, String msg, String okText, Runnable onOk) {
        TextView t = U.tv(a, msg, 13, U.TEXT2);
        t.setLineSpacing(U.dp(a, 4), 1f);
        Dialog d = dialog(a, title, t, okText, onOk, "取消", null, true);
        d.show();
        return d;
    }

    /* ======================= 行菜单 ======================= */

    public static class MenuItem {
        public final String label;
        public final int icon;
        public final boolean danger;
        public final String desc;

        public MenuItem(String label, int icon, String desc, boolean danger) {
            this.label = label;
            this.icon = icon;
            this.desc = desc;
            this.danger = danger;
        }
    }

    public static MenuItem divider() {
        return new MenuItem(null, 0, null, false);
    }

    public static MenuItem item(String label, int icon) {
        return new MenuItem(label, icon, null, false);
    }

    public static MenuItem item(String label, int icon, String desc, boolean danger) {
        return new MenuItem(label, icon, desc, danger);
    }

    /** 底部弹层式操作菜单：图标 + 主标题 + 说明 + 勾选状态 */
    public static Sheet menu(Activity a, String title, MenuItem[] items, String checked,
                             int[] indexOut, final OnPick onPick) {
        Sheet s = Sheet.build(a).title(title);
        LinearLayout box = U.col(a);
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            final MenuItem it = items[i];
            if (it.label == null) {
                View div = new View(a);
                div.setBackgroundColor(0xFF232A33);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, 1);
                dlp.topMargin = U.dp(a, 4);
                dlp.bottomMargin = U.dp(a, 4);
                box.addView(div, dlp);
                continue;
            }
            View row = LayoutInflater.from(a).inflate(R.layout.item_menu_row, box, false);
            ImageView icon = row.findViewById(R.id.img_icon);
            if (it.icon == 0) icon.setVisibility(View.GONE);
            else {
                icon.setImageResource(it.icon);
                icon.setImageTintList(android.content.res.ColorStateList.valueOf(
                        it.danger ? U.BAD : U.TEXT2));
            }
            TextView label = row.findViewById(R.id.tv_label);
            label.setText(it.label);
            label.setTextColor(it.danger ? U.BAD : U.TEXT);
            TextView desc = row.findViewById(R.id.tv_desc);
            if (it.desc == null || it.desc.isEmpty()) desc.setVisibility(View.GONE);
            else desc.setText(it.desc);
            View check = row.findViewById(R.id.img_check);
            boolean isChecked = checked != null && checked.equals(it.label);
            check.setVisibility(isChecked ? View.VISIBLE : View.GONE);
            row.setOnClickListener(v -> {
                s.dismiss();
                if (onPick != null) onPick.onPick(idx);
            });
            box.addView(row);
        }
        s.body(box);
        return s;
    }

    public interface OnPick {
        void onPick(int index);
    }

    /** 单选列表（协议选择等） */
    public static Sheet singleChoice(Activity a, String title, String[] options, int selected,
                                     final OnPick onPick) {
        Sheet s = Sheet.build(a).title(title);
        LinearLayout box = U.col(a);
        for (int i = 0; i < options.length; i++) {
            final int idx = i;
            View row = LayoutInflater.from(a).inflate(R.layout.item_choice_row, box, false);
            ((TextView) row.findViewById(R.id.tv_label)).setText(options[i]);
            row.findViewById(R.id.img_check).setVisibility(i == selected ? View.VISIBLE : View.GONE);
            row.setOnClickListener(v -> {
                s.dismiss();
                if (onPick != null) onPick.onPick(idx);
            });
            box.addView(row);
        }
        s.body(box);
        return s;
    }

    /* ======================= 小工具 ======================= */

    public static int navBarInset(Activity a) {
        // 无 androidx 依赖时用资源判断，至少保证手势条区域留白
        int id = a.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        if (id > 0) {
            int h = a.getResources().getDimensionPixelSize(id);
            return Math.min(h, U.dp(a, 24));
        }
        return U.dp(a, 8);
    }
}
