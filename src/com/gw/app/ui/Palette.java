package com.gw.app.ui;

/**
 * 纯逻辑调色板（不依赖任何 Android 类，方便纯 JVM 单测）。
 * U.java 的所有颜色字段都从这里取初值，切换主题时调 {@link #apply}。
 */
public final class Palette {

    private Palette() {}

    public static final String[] THEME_NAMES = {"\u661f\u84dd", "\u85b0\u7d2b", "\u9752\u78a7", "\u73ca\u745a"};
    /** 深色主题用的亮主色 */
    public static final int[] THEME_COLORS = {0xFF9FC2FF, 0xFFC7B3FF, 0xFF7FE0D4, 0xFFFFB59C};
    /** 浅色主题用的深主色（保证白字可读，不用乘法压暗以免发灰） */
    public static final int[] THEME_DARK = {0xFF1F5FC4, 0xFF5B3FB0, 0xFF0B776C, 0xFFAE4630};

    public static boolean LIGHT;

    public static int BG, CARD, CARD2, STROKE, TEXT, TEXT2, TEXT3, PRIMARY, ACCENT, ACCENT2,
            OK, WARN, BAD, OK_BG, WARN_BG, BAD_BG, SURFACE_2, SURFACE_3, OUTLINE, SCRIM, TAB_BG;

    static { apply(false, 0); }

    /** 浅色主题下「次次要点」的文字色：比 TEXT3 再深一档，白底约 5.1 对比度 */
    public static int faintText() { return LIGHT ? 0xFF5C6674 : TEXT3; }

    public static void apply(boolean light, int theme) {
        LIGHT = light;
        int accent = THEME_COLORS[Math.max(0, Math.min(THEME_COLORS.length - 1, theme))];
        PRIMARY = light ? THEME_DARK[Math.max(0, Math.min(THEME_DARK.length - 1, theme))] : accent;
        ACCENT = PRIMARY;
        if (light) {
            BG = 0xFFF7F9FC; CARD = 0xFFFFFFFF; CARD2 = 0xFFF1F4F8; STROKE = 0xFFDDE3EB;
            // TEXT3 原来是 0xFF8B96A6（白底对比度约 2.9，偏灰看不清），提到 0xFF6B7684（约 4.6）
            TEXT = 0xFF1A2028; TEXT2 = 0xFF4C5666; TEXT3 = 0xFF6B7684;
            ACCENT2 = 0xFFE3EDFF;
            OK = 0xFF1E8E5A; WARN = 0xFF9A6B12; BAD = 0xFFC0392B;
            OK_BG = 0xFFE4F5EC; WARN_BG = 0xFFFBF0D8; BAD_BG = 0xFFFBE4E1;
            SURFACE_2 = 0xFFEDF1F6; SURFACE_3 = 0xFFE3E9F1; OUTLINE = 0xFFDDE3EB;
            SCRIM = 0x66000000; TAB_BG = 0xFFEDF1F6;
        } else {
            BG = 0xFF0F1216; CARD = 0xFF161A20; CARD2 = 0xFF1B2027; STROKE = 0xFF2C333D;
            TEXT = 0xFFE6EAF0; TEXT2 = 0xFFA8B3C1; TEXT3 = 0xFF6C7684;
            ACCENT2 = mix(accent, 0xFF10141A, 0.72f);
            OK = 0xFF7FD8A8; WARN = 0xFFF3C56B; BAD = 0xFFFFB4AB;
            OK_BG = 0xFF15372A; WARN_BG = 0xFF332A14; BAD_BG = 0xFF3D1F1E;
            SURFACE_2 = 0xFF232932; SURFACE_3 = 0xFF2B323D; OUTLINE = 0xFF2C333D;
            SCRIM = 0x99000000; TAB_BG = 0xFF1D232B;
        }
    }

    /** 主色上的文字色 */
    public static int onPrimary() { return LIGHT ? 0xFFFFFFFF : 0xFF10141A; }

    public static int mix(int a, int b, float f) {
        float g = Math.max(0f, Math.min(1f, f));
        int aa = (int) (((a >>> 24) & 0xFF) * (1 - g) + ((b >>> 24) & 0xFF) * g);
        int rr = (int) (((a >> 16) & 0xFF) * (1 - g) + ((b >> 16) & 0xFF) * g);
        int gg = (int) (((a >> 8) & 0xFF) * (1 - g) + ((b >> 8) & 0xFF) * g);
        int bb = (int) ((a & 0xFF) * (1 - g) + (b & 0xFF) * g);
        return (aa << 24) | (rr << 16) | (gg << 8) | bb;
    }

    public static int darken(int color, float mul) {
        return mix(color, 0xFF000000, 1f - Math.max(0f, Math.min(1f, mul)));
    }

    /** 相对亮度（0 黑，1 白），测试用来确认浅色主色确实更深 */
    public static double luminance(int color) {
        double r = ((color >> 16) & 0xFF) / 255.0;
        double g = ((color >> 8) & 0xFF) / 255.0;
        double b = (color & 0xFF) / 255.0;
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }
}
