package com.gw.app;

import android.content.Context;
import android.os.Build;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 崩溃兜底：写日志到私有目录，可在设置里一键复制/分享 */
public class Crash {

    private static File logFile;

    public static void install(final Context ctx) {
        logFile = new File(ctx.getFilesDir(), "crash.log");
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try { append(ctx, t, e); } catch (Throwable ignored) {}
            if (prev != null) prev.uncaughtException(t, e);
        });
    }

    private static void append(Context ctx, Thread t, Throwable e) {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        pw.println("==== " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(new Date()) + " ====");
        pw.println("设备: " + Build.MANUFACTURER + " " + Build.MODEL + " / Android " + Build.VERSION.RELEASE
                + " (API " + Build.VERSION.SDK_INT + ")");
        pw.println("线程: " + (t == null ? "-" : t.getName()));
        e.printStackTrace(pw);
        pw.println();
        pw.flush();
        try {
            // 日志上限 32KB：超过就重建成上次的尾部内容，避免长期使用后无限增长
            if (logFile.length() > 32 * 1024) {
                String keep = read();
                java.io.FileOutputStream out = new java.io.FileOutputStream(logFile, false);
                out.write(keep.getBytes("UTF-8"));
                out.close();
            }
            java.io.FileOutputStream out = new java.io.FileOutputStream(logFile, true);
            out.write(sw.toString().getBytes("UTF-8"));
            out.close();
        } catch (Exception ignored) {}
    }

    public static String read() {
        try {
            if (logFile == null || !logFile.exists()) return "";
            byte[] b = new byte[(int) logFile.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(logFile);
            int off = 0;
            while (off < b.length) {
                int r = in.read(b, off, b.length - off);
                if (r < 0) break;
                off += r;
            }
            in.close();
            String s = new String(b, "UTF-8");
            // 只保留最近 8000 字符
            return s.length() > 8000 ? s.substring(s.length() - 8000) : s;
        } catch (Exception e) {
            return "";
        }
    }

    public static void clear() {
        try { if (logFile != null && logFile.exists()) logFile.delete(); } catch (Exception ignored) {}
    }

    public static String deviceInfo() {
        return "网关密钥管家 " + BuildConfig.VERSION_NAME + "\n"
                + Build.MANUFACTURER + " " + Build.MODEL + " · Android " + Build.VERSION.RELEASE
                + " (API " + Build.VERSION.SDK_INT + ")";
    }
}
