package com.gw.app.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 按钮工厂：主按钮 / 次按钮 / 小标签按钮 */
public class Buttons {

    public static TextView primary(Context c, String text) {
        return make(c, text, 0xFFFFFFFF, U.ACCENT, U.ACCENT2, 14, 44);
    }

    public static TextView normal(Context c, String text) {
        return make(c, text, U.TEXT, 0xFF1C2740, 0xFF223050, 14, 44);
    }

    public static TextView ghost(Context c, String text) {
        TextView t = U.tv(c, text, 13, U.TEXT2);
        t.setGravity(Gravity.CENTER);
        t.setPadding(U.dp(c, 12), U.dp(c, 8), U.dp(c, 12), U.dp(c, 8));
        return t;
    }

    /** 半透明小胶囊（带颜色） */
    public static TextView small(Context c, String text, int color) {
        TextView t = U.tv(c, text, 12, color);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        int ph = U.dp(c, 11), pv = U.dp(c, 5);
        t.setPadding(ph, pv, ph, pv);
        GradientDrawable bg = U.rr(U.alpha(color, 0.14f), 14, c);
        bg.setStroke(U.dp(c, 1), U.alpha(color, 0.45f));
        t.setBackground(bg);
        t.setClickable(true);
        return t;
    }

    public static TextView smallSolid(Context c, String text, int color) {
        TextView t = U.tv(c, text, 12, 0xFF08111E);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        int ph = U.dp(c, 11), pv = U.dp(c, 5);
        t.setPadding(ph, pv, ph, pv);
        t.setBackground(U.rr(color, 14, c));
        t.setClickable(true);
        return t;
    }

    private static TextView make(Context c, String text, int fg, int bg1, int bg2, int sp, int heightDp) {
        TextView t = U.tv(c, text, sp, fg);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        android.graphics.drawable.StateListDrawable sd = new android.graphics.drawable.StateListDrawable();
        sd.addState(new int[]{android.R.attr.state_pressed}, U.grad(U.adjust(bg1, 0.8f), U.adjust(bg2, 0.8f), 13, c));
        sd.addState(new int[]{}, U.grad(bg1, bg2, 13, c));
        t.setBackground(sd);
        t.setMinHeight(U.dp(c, heightDp));
        t.setPadding(U.dp(c, 14), U.dp(c, 8), U.dp(c, 14), U.dp(c, 8));
        t.setClickable(true);
        return t;
    }

    /** 底部操作条：多个按钮等分 */
    public static LinearLayout bar(Context c, View... views) {
        LinearLayout r = U.row(c);
        for (int i = 0; i < views.length; i++) {
            LinearLayout.LayoutParams p = U.lp(0, U.dp(c, 44), 1f);
            if (i > 0) p.leftMargin = U.dp(c, 8);
            r.addView(views[i], p);
        }
        return r;
    }
}
