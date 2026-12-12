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

    private static App inst;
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
        // 自动定期保存
        new Thread(() -> {
            while (true) {
                try { Thread.sleep(4000); } catch (InterruptedException e) { return; }
                if (dirty) save();
            }
        }, "auto-save").start();
    }

    public static App get() { return inst; }
    public static Context ctx() { return inst; }

    public static synchronized void load() {
        try {
            if (!dataFile.exists()) return;
            String json = read(dataFile);
            Model.Store s = Model.Store.parse(json);
            store.providers.clear(); store.providers.addAll(s.providers);
            store.keys.clear(); store.keys.addAll(s.keys);
            store.models.clear(); store.models.putAll(s.models);
            store.pings.clear(); store.pings.addAll(s.pings);
            store.settings = s.settings;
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
            if (dataFile.exists()) dataFile.delete();
            tmp.renameTo(dataFile);
        } catch (Exception ignored) {}
    }

    public static void saveAsync() {
        dirty = true;
        new Thread(App::save, "save-now").start();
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
