package com.gw.app;

import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 并发引擎：
 *  - 一个 32 线程池 + OkHttp 连接池复用（HTTP/2 时同域名共享一条连接）
 *  - 可配置并发数（信号量）
 *  - 支持手动停止、边测边刷新 UI
 */
public class Engine {

    public interface Listener {
        void onKey(Model.Key k);                      // 单个密钥结果
        void onPing(Model.Ping p);                    // 单个模型结果
        void onProgress(int done, int total);         // 进度
        void onFinish(Summary s);                     // 结束
    }

    public static class Summary {
        public int total, ok, warn, bad, cancelled;
        public long ms;
    }

    private static ExecutorService pool;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean running = new AtomicBoolean(false);
    private static final AtomicBoolean cancel = new AtomicBoolean(false);

    public static boolean isRunning() { return running.get(); }
    public static void cancel() { cancel.set(true); Net.cancelAll(); }

    public static synchronized ExecutorService pool() {
        if (pool == null) pool = Executors.newFixedThreadPool(48);
        return pool;
    }

    private static void main(Runnable r) { MAIN.post(r); }

    /* ================= 密钥批量探活 ================= */

    public static void probeKeys(final Model.Store store, final List<Model.Key> keys,
                                 final Model.Settings s, final boolean deep, final Listener l) {
        if (running.getAndSet(true)) return;
        cancel.set(false);
        final long t0 = System.currentTimeMillis();
        final int total = keys.size();
        final AtomicInteger done = new AtomicInteger();
        final Summary sum = new Summary();
        sum.total = total;
        final Semaphore sem = new Semaphore(Math.max(1, s.concurrency));

        for (final Model.Key k : keys) {
            pool().execute(new Runnable() {
                public void run() {
                    boolean acquired = false;
                    try {
                        if (cancel.get()) return;
                        sem.acquire();
                        acquired = true;
                        if (cancel.get()) return;
                        Model.Provider p = store.provider(k.providerId);
                        if (p == null) return;
                        Model.Key res = Net.probe(p, k, s, deep);
                        synchronized (store) { copyInto(k, res); }
                        synchronized (sum) {
                            if (k.status == Model.Key.ST_OK) sum.ok++;
                            else if (k.status == Model.Key.ST_WARN) sum.warn++;
                            else sum.bad++;
                        }
                        final Model.Key out = k;
                        if (l != null) main(() -> l.onKey(out));
                    } catch (InterruptedException ignored) {
                    } finally {
                        if (acquired) sem.release();
                        final int d = done.incrementAndGet();
                        if (l != null) main(() -> l.onProgress(d, total));
                    }
                }
            });
        }
        // 结束检测
        pool().execute(new Runnable() {
            public void run() {
                while (done.get() < total) {
                    try { Thread.sleep(60); } catch (InterruptedException ignored) {}
                }
                running.set(false);
                sum.cancelled = cancel.get() ? 1 : 0;
                sum.ms = System.currentTimeMillis() - t0;
                if (l != null) main(() -> l.onFinish(sum));
            }
        });
    }

    private static void copyInto(Model.Key dst, Model.Key src) {
        dst.status = src.status;
        dst.http = src.http;
        dst.latency = src.latency;
        dst.message = src.message;
        dst.models = src.models;
        dst.checkedAt = src.checkedAt;
    }

    /* ================= 模型测速 ================= */

    public static void testModels(final Model.Store store, final Model.Provider provider,
                                  final List<Model.Key> keys, final List<String> models,
                                  final Model.Settings s, final Listener l) {
        if (running.getAndSet(true)) return;
        cancel.set(false);
        final long t0 = System.currentTimeMillis();
        // 任务 = 模型 × 可用密钥，但有限制：每个模型只用一个最健康的密钥，除非要求全测
        final List<String> todo = new ArrayList<>(models);
        final int total = todo.size();
        final Summary sum = new Summary();
        sum.total = total;
        final AtomicInteger done = new AtomicInteger();
        final AtomicInteger ok = new AtomicInteger(), warn = new AtomicInteger(), bad = new AtomicInteger();
        final Semaphore sem = new Semaphore(Math.max(1, s.concurrency));
        final Model.Key best = pickBest(keys);

        for (final String model : todo) {
            pool().execute(new Runnable() {
                public void run() {
                    boolean acquired = false;
                    try {
                        if (cancel.get()) return;
                        sem.acquire();
                        acquired = true;
                        if (best == null) return;
                        Model.Ping p = Net.testModel(provider, best, model, s, 4);
                        int tries = s.retries;
                        while (p.status != Model.Key.ST_OK && tries-- > 0 && !cancel.get()) {
                            p = Net.testModel(provider, best, model, s, 4);
                        }
                        synchronized (store) {
                            java.util.Iterator<Model.Ping> it = store.pings.iterator();
                            while (it.hasNext()) {
                                Model.Ping x = it.next();
                                if (x.providerId.equals(provider.id) && x.model.equals(model)) it.remove();
                            }
                            store.pings.add(p);
                        }
                        if (p.status == Model.Key.ST_OK) ok.incrementAndGet();
                        else if (p.status == Model.Key.ST_WARN) warn.incrementAndGet();
                        else bad.incrementAndGet();
                        final Model.Ping out = p;
                        if (l != null) main(() -> l.onPing(out));
                    } catch (InterruptedException ignored) {
                    } finally {
                        if (acquired) sem.release();
                        final int d = done.incrementAndGet();
                        if (l != null) main(() -> l.onProgress(d, total));
                    }
                }
            });
        }
        pool().execute(new Runnable() {
            public void run() {
                while (done.get() < total) {
                    try { Thread.sleep(60); } catch (InterruptedException ignored) {}
                }
                running.set(false);
                sum.ok = ok.get(); sum.warn = warn.get(); sum.bad = bad.get();
                sum.cancelled = cancel.get() ? 1 : 0;
                sum.ms = System.currentTimeMillis() - t0;
                if (l != null) main(() -> l.onFinish(sum));
            }
        });
    }

    /** 挑出最健康的密钥：优先 OK 且延迟低 */
    public static Model.Key pickBest(List<Model.Key> keys) {
        Model.Key best = null;
        for (Model.Key k : keys) {
            if (!k.enabled) continue;
            if (k.status == Model.Key.ST_BAD) continue;
            if (best == null) { best = k; continue; }
            if (rank(k) > rank(best)) best = k;
        }
        if (best == null) for (Model.Key k : keys) if (k.enabled) { best = k; break; }
        return best;
    }

    private static int rank(Model.Key k) {
        int base = k.status == Model.Key.ST_OK ? 1000 : k.status == Model.Key.ST_UNKNOWN ? 500 : 100;
        int speed = k.latency <= 0 ? 0 : (int) Math.max(0, 400 - Math.min(400, k.latency / 20));
        return base + speed;
    }

    /* ================= 拉取模型列表（自动挑能用的密钥） ================= */

    public static class ListResult {
        public List<String> models = new ArrayList<>();
        public String usedKeyId;
        public String error;
    }

    public static ListResult fetchModels(final Model.Store store, final Model.Provider p,
                                         final List<Model.Key> keys, final Model.Settings s) {
        ListResult out = new ListResult();
        List<Model.Key> ordered = new ArrayList<>(keys);
        java.util.Collections.sort(ordered, (a, b) -> Integer.compare(rank(b), rank(a)));
        for (Model.Key k : ordered) {
            if (!k.enabled) continue;
            try {
                List<String> list = Net.listModels(p, k.value, s);
                if (!list.isEmpty()) {
                    out.models = list;
                    out.usedKeyId = k.id;
                    return out;
                }
                out.error = "返回空列表";
            } catch (Exception e) {
                out.error = e.getMessage();
            }
            if (cancel.get()) break;
        }
        return out;
    }
}
