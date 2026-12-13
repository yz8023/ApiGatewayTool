package com.gw.app;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 全局状态 + 持久化（JSON 文件，异步写） */
public class App extends Application {

    /** 从脚本输入 JSON 里取 token（页面模式预置登录态用） */
    public static String tokenOfPublic(String inputJson) {
        try {
            return new org.json.JSONObject(inputJson == null ? "{}" : inputJson).optString("token", "");
        } catch (Exception e) { return ""; }
    }

    /** 从脚本输入 JSON 里取邮箱 */
    public static String emailOfPublic(String inputJson) {
        try {
            return new org.json.JSONObject(inputJson == null ? "{}" : inputJson).optString("email", "");
        } catch (Exception e) { return ""; }
    }

    private static App inst;
    // 注意：绝不能写成 `new Model.Store()`。Robolectric 会为每个测试方法新建
    // Application 实例，静态字段却跨测试复用，把 store 重新赋值会让持旧引用的
    // 测试代码与 UI 操作到两个不同对象（v2.6 排查过这个坑）。
    public static final Model.Store store = new Model.Store();
    private static File dataFile;
    private static volatile boolean dirty = false;

    @Override
    public void onCreate() {
        super.onCreate();
        inst = this;
        Crash.install(this);
        // 主线程未捕获异常：记录后仍然走系统默认流程（保证可诊断）
        final Thread.UncaughtExceptionHandler sys = Thread.getDefaultUncaughtExceptionHandler();
        dataFile = new File(getFilesDir(), "store.json");
        load();
        applyTheme();
        // 清理上次异常退出留下的临时文件
        try {
            File t = new File(dataFile.getAbsolutePath() + ".bak");
            if (t.exists()) t.delete();
        } catch (Exception ignored) {}
        // 自动定期保存
        new Thread(() -> {
            while (true) {
                try { Thread.sleep(4000); } catch (InterruptedException e) { return; }
                if (dirty) save();
            }
        }, "auto-save").start();
    }

    /**
     * 把 store.settings 里的外观设置套到全局调色板（U.*）上。
     * themeMode: 0 跟随系统 / 1 深色 / 2 浅色
     */
    /** 上次套用的外观，用来判断要不要重建 Activity */
    private static int lastMode = -1, lastColor = -1;

    /** @return true = 外观确实变了（调用方需要重建界面让 XML 资源也换过来） */
    public static boolean applyTheme() {
        int mode = store.settings.themeMode;
        boolean light = mode == 2;
        if (mode == 0) {
            try {
                int night = ctx().getResources().getConfiguration().uiMode
                        & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
                light = night != android.content.res.Configuration.UI_MODE_NIGHT_YES;
            } catch (Throwable ignored) {}
        }
        com.gw.app.ui.U.applyPalette(light, store.settings.themeColor);
        boolean changed = mode != lastMode || store.settings.themeColor != lastColor;
        lastMode = mode;
        lastColor = store.settings.themeColor;
        // 让 Android 重新解析 @color（values 与 values-night 两套资源）
        try {
            android.content.res.Configuration cfg = new android.content.res.Configuration(
                    ctx().getResources().getConfiguration());
            cfg.uiMode = (cfg.uiMode & ~android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    | (light ? android.content.res.Configuration.UI_MODE_NIGHT_NO
                             : android.content.res.Configuration.UI_MODE_NIGHT_YES);
            ctx().getResources().updateConfiguration(cfg, ctx().getResources().getDisplayMetrics());
        } catch (Throwable ignored) {}
        return changed;
    }

    public static App get() { return inst; }
    public static Context ctx() { return inst; }

    public static synchronized void load() {
        try {
            File src = dataFile;
            if (!src.exists()) {
                File t = new File(dataFile.getAbsolutePath() + ".tmp");
                if (t.exists()) src = t;
            }
            if (!src.exists()) return;
            String json = read(src);
            Model.Store s = Model.Store.parse(json);
            store.providers.clear(); store.providers.addAll(s.providers);
            store.accounts.clear(); store.accounts.addAll(s.accounts);
            store.keys.clear(); store.keys.addAll(s.keys);
            store.models.clear(); store.models.putAll(s.models);
            store.pings.clear(); store.pings.addAll(s.pings);
            store.settings = s.settings;
            store.invalidate();
            // 恢复时把 RUNNING 状态复位
            for (Model.Key k : store.keys) if (k.status == Model.Key.ST_RUNNING) k.status = Model.Key.ST_UNKNOWN;
        } catch (Exception ignored) {}
    }

    public static void markDirty() { dirty = true; }

    public static synchronized void save() {
        dirty = false;
        try {
            String json = store.toJsonString();
            File tmp = new File(dataFile.getAbsolutePath() + ".tmp");
            write(tmp, json);
            // 原子替换：先 fsync 再 rename，避免「删了旧的还没换新的」窗口里进程被杀导致数据全丢
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(tmp, true)) {
                fos.getFD().sync();
            }
            if (!tmp.renameTo(dataFile)) {
                // rename 在某些分区上会失败，退回「备份-覆盖」
                File bak = new File(dataFile.getAbsolutePath() + ".bak");
                if (dataFile.exists() && dataFile.renameTo(bak)) {
                    if (!tmp.renameTo(dataFile)) {
                        bak.renameTo(dataFile);
                        return;
                    }
                    bak.delete();
                }
            }
        } catch (Exception ignored) {}
    }

    /** 单线程串行写盘 + 合并请求：短时间多次调用只写一次，避免线程爆炸 */
    private static final java.util.concurrent.ExecutorService SAVER =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private static volatile boolean saveQueued = false;

    public static void saveAsync() {
        dirty = true;
        if (saveQueued) return;
        saveQueued = true;
        SAVER.execute(() -> {
            saveQueued = false;
            save();
        });
    }

    static String read(File f) throws Exception {
        byte[] buf = new byte[(int) f.length()];
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        try {
            int off = 0;
            while (off < buf.length) {
                int r = in.read(buf, off, buf.length - off);
                if (r < 0) break;
                off += r;
            }
        } finally { in.close(); }
        return new String(buf, "UTF-8");
    }

    static void write(File f, String s) throws Exception {
        java.io.FileOutputStream out = new java.io.FileOutputStream(f);
        try { out.write(s.getBytes("UTF-8")); out.flush(); } finally { out.close(); }
    }

    /* ------------- 便捷查询 ------------- */

    public static String uid(String prefix) {
        return prefix + System.currentTimeMillis() + "-" + (int) (Math.random() * 9999);
    }

    public static List<Model.Provider> providers() { return store.providers; }

    public static Model.Provider provider(String id) { return store.provider(id); }

    public static int okKeys(String providerId) {
        int n = 0;
        for (Model.Key k : store.keys) if (k.providerId.equals(providerId) && k.status == Model.Key.ST_OK) n++;
        return n;
    }

    public static String ts(long t) {
        if (t <= 0) return "-";
        return new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(t));
    }
}
