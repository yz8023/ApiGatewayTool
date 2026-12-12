package com.gw.app.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** UI 小工具：颜色、dp、圆角背景、文字、复制 */
public class U {

    /* 配色：深色 + 蓝紫渐变 */
    public static final int BG = 0xFF0F1216;
    public static final int CARD = 0xFF161A20;
    public static final int CARD2 = 0xFF1B2027;
    public static final int STROKE = 0xFF2C333D;
    public static final int TEXT = 0xFFE6EAF0;
    public static final int TEXT2 = 0xFFA8B3C1;
    public static final int TEXT3 = 0xFF6C7684;
    public static final int PRIMARY = 0xFF9FC2FF;
    public static final int ACCENT = 0xFF9FC2FF;
    public static final int ACCENT2 = 0xFF1D3A66;
    public static final int OK = 0xFF7FD8A8;
    public static final int WARN = 0xFFF3C56B;
    public static final int BAD = 0xFFFFB4AB;
    public static final int OK_BG = 0xFF15372A;
    public static final int WARN_BG = 0xFF332A14;
    public static final int BAD_BG = 0xFF3D1F1E;

    /** M3 深色 tokent 之外，给弹层用的两档 */
    public static final int SURFACE_2 = 0xFF232932;
    public static final int SURFACE_3 = 0xFF2B323D;
    public static final int OUTLINE = 0xFF2C333D;
    public static final int SCRIM = 0x99000000;
    public static final int TAB_BG = 0xFF1D232B;

    /** 分区标题（M3 label-large，字距放大） */
    public static TextView section(Context c, String text) {
        TextView t = tv(c, text, 11, TEXT2);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLetterSpacing(0.06f);
        return t;
    }

    /** 分组容器：圆角 + 描边，内部放若干行 */
    public static LinearLayout group(Context c) {
        LinearLayout l = col(c);
        GradientDrawable d = rr(CARD2, 18, c);
        d.setStroke(dp(c, 1), OUTLINE);
        l.setBackground(d);
        l.setClipToOutline(true);
        return l;
    }

    public static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    public static GradientDrawable rr(int color, float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    public static GradientDrawable rr(int color, float radiusDp, int strokeColor, Context c) {
        GradientDrawable d = rr(color, radiusDp, c);
        d.setStroke(dp(c, 1), strokeColor);
        return d;
    }

    /** 渐变色块（品牌色） */
    public static GradientDrawable grad(int c1, int c2, float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{c1, c2});
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    public static TextView tv(Context c, String text, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setLineSpacing(dp(c, 2), 1f);
        return t;
    }

    public static TextView bold(Context c, String text, float sp, int color) {
        TextView t = tv(c, text, sp, color);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    public static TextView mono(Context c, String text, float sp, int color) {
        TextView t = tv(c, text, sp, color);
        t.setTypeface(Typeface.MONOSPACE);
        return t;
    }

    public static TextView chip(Context c, String text, int fg, int bg) {
        TextView t = tv(c, text, 11, fg);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        int ph = dp(c, 8), pv = dp(c, 3);
        t.setPadding(ph, pv, ph, pv);
        t.setBackground(rr(bg, 20, c));
        t.setSingleLine(true);
        return t;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    public static LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    public static LinearLayout.LayoutParams lpm(Context c, int w, int h, int topMarginDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = dp(c, topMarginDp);
        return p;
    }

    public static LinearLayout.LayoutParams match() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    public static void margins(View v, Context c, float l, float t, float r, float b) {
        ViewGroup.LayoutParams p = v.getLayoutParams();
        if (p instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams m = (ViewGroup.MarginLayoutParams) p;
            m.leftMargin = dp(c, l);
            m.topMargin = dp(c, t);
            m.rightMargin = dp(c, r);
            m.bottomMargin = dp(c, b);
            v.setLayoutParams(m);
        }
    }

    public static void copy(Context c, String text, String toast) {
        ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("text", text));
            toast(c, toast == null ? "已复制到剪贴板" : toast);
        }
    }

    public static void toast(Context c, String msg) {
        Toast.makeText(c, msg, Toast.LENGTH_SHORT).show();
    }

    public static String ellipsize(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    public static String fmtMs(long ms) {
        if (ms <= 0) return "-";
        if (ms < 1000) return ms + "ms";
        return String.format(java.util.Locale.CHINA, "%.1fs", ms / 1000.0);
    }

    public static String statusText(int st) {
        switch (st) {
            case com.gw.app.Model.Key.ST_OK: return "可用";
            case com.gw.app.Model.Key.ST_WARN: return "受限";
            case com.gw.app.Model.Key.ST_BAD: return "不可用";
            case com.gw.app.Model.Key.ST_RUNNING: return "检测中";
            default: return "未检测";
        }
    }

    public static int statusColor(int st) {
        switch (st) {
            case com.gw.app.Model.Key.ST_OK: return OK;
            case com.gw.app.Model.Key.ST_WARN: return WARN;
            case com.gw.app.Model.Key.ST_BAD: return BAD;
            case com.gw.app.Model.Key.ST_RUNNING: return ACCENT;
            default: return TEXT3;
        }
    }

    public static int statusBg(int st) {
        switch (st) {
            case com.gw.app.Model.Key.ST_OK: return OK_BG;
            case com.gw.app.Model.Key.ST_WARN: return WARN_BG;
            case com.gw.app.Model.Key.ST_BAD: return BAD_BG;
            case com.gw.app.Model.Key.ST_RUNNING: return 0xFF1D3A66;
            default: return 0xFF232932;
        }
    }

    /** 可点击背景：圆角 + 按下变暗（无需 ripple 资源） */
    public static void pressedBg(View v, Context c, int color, float radius) {
        GradientDrawable normal = rr(color, radius, c);
        GradientDrawable pressed = rr(adjust(color, 1.25f), radius, c);
        StateListDrawable sd = new StateListDrawable();
        sd.addState(new int[]{android.R.attr.state_pressed}, pressed);
        sd.addState(new int[]{}, normal);
        v.setBackground(sd);
    }

    public static int adjust(int color, float mul) {
        int a = Color.alpha(color);
        int r = Math.min(255, (int) (Color.red(color) * mul));
        int g = Math.min(255, (int) (Color.green(color) * mul));
        int b = Math.min(255, (int) (Color.blue(color) * mul));
        return Color.argb(a, r, g, b);
    }

    public static int alpha(int color, float a) {
        int aa = (int) (255 * a);
        return Color.argb(aa, Color.red(color), Color.green(color), Color.blue(color));
    }
}
