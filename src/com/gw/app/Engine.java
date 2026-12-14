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
    public static void cancel() {
        cancel.set(true);
        Net.cancelAll();
        fireFinish();   // 立刻收尾，不必等所有在途请求超时
    }

    private static int poolSize = 6;

    /** 线程数跟随「并发」设置，避免固定 48 线程白吃内存（每线程栈 ~1MB） */
    public static synchronized ExecutorService pool() {
        if (pool == null) pool = Executors.newFixedThreadPool(Math.max(1, Math.min(48, poolSize)));
        return pool;
    }

    public static synchronized void configure(int concurrency) {
        int want = Math.max(1, Math.min(48, concurrency));
        if (want == poolSize && pool != null) return;
        poolSize = want;
        if (pool != null) pool.shutdown();
        pool = Executors.newFixedThreadPool(want);
    }

    /** 每个批次注册的收尾动作，done 达到 total 时只执行一次 */
    private static volatile Runnable finishHook;
    private static final AtomicBoolean finished = new AtomicBoolean(false);

    private static void main(Runnable r) { MAIN.post(r); }

    /* ================= 密钥批量探活 ================= */

    public static void probeKeys(final Model.Store store, final List<Model.Key> keys,
                                 final Model.Settings s, final boolean deep, final Listener l) {
        if (running.getAndSet(true)) return;
        cancel.set(false);
        final long t0 = System.currentTimeMillis();
        final int total = keys.size();
        final AtomicInteger done = new AtomicInteger();
        configure(s.concurrency);   // 线程池大小跟随「并发」设置
        final Summary sum = new Summary();
        sum.total = total;
        finished.set(false);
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
                        if (d >= total) fireFinish();
                    }
                }
            });
        }
        // 收尾：由最后一个完成的任务触发（不占用线程忙等）
        finishHook = new Runnable() {
            public void run() {
                running.set(false);
                sum.cancelled = cancel.get() ? 1 : 0;
                sum.ms = System.currentTimeMillis() - t0;
                if (l != null) main(() -> l.onFinish(sum));
            }
        };
    }

    private static void fireFinish() {
        if (!finished.compareAndSet(false, true)) return;
        Runnable h = finishHook;
        if (h != null) h.run();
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
        configure(s.concurrency);
        final Summary sum = new Summary();
        sum.total = total;
        final AtomicInteger done = new AtomicInteger();
        final AtomicInteger ok = new AtomicInteger(), warn = new AtomicInteger(), bad = new AtomicInteger();
        finished.set(false);
        finishHook = new Runnable() {
            public void run() {
                running.set(false);
                sum.ok = ok.get(); sum.warn = warn.get(); sum.bad = bad.get();
                sum.cancelled = cancel.get() ? 1 : 0;
                sum.ms = System.currentTimeMillis() - t0;
                if (l != null) main(() -> l.onFinish(sum));
            }
        };
        final Semaphore sem = new Semaphore(Math.max(1, s.concurrency));
        final Model.Key best = pickBest(keys);
        // 同一个密钥上真正的在途请求数也要限住：模型多时 s.concurrency 会把同一把密钥打到限流，
        // 结果一堆 429 互相拖慢。这里按密钥再过一道闸，默认每把密钥最多 4 个在途。
        final java.util.concurrent.ConcurrentHashMap<String, Semaphore> perKey =
                new java.util.concurrent.ConcurrentHashMap<>();
        final int perKeyCap = Math.max(1, Math.min(6, s.concurrency));

        for (final String model : todo) {
            pool().execute(new Runnable() {
                public void run() {
                    boolean acquired = false;
                    try {
                        if (cancel.get()) return;
                        sem.acquire();
                        acquired = true;
                        if (best == null) return;
                        Semaphore gate = perKey.get(best.id);
                        if (gate == null) {
                            perKey.putIfAbsent(best.id, new Semaphore(perKeyCap));
                            gate = perKey.get(best.id);
                        }
                        Model.Ping p;
                        gate.acquire();
                        try {
                            p = Net.testModel(provider, best, model, s, 4);
                        } finally {
                            gate.release();
                        }
                        int tries = s.retries;
                        while (p.status != Model.Key.ST_OK && tries-- > 0 && !cancel.get()) {
                            // 被限流 / 网关 5xx 时先退避再重试，硬冲只会更慢
                            if (p.http == 429 || p.http >= 500) {
                                try { Thread.sleep(250L * (s.retries - tries)); }
                                catch (InterruptedException ignore) { return; }
                            }
                            gate.acquire();
                            try {
                                p = Net.testModel(provider, best, model, s, 4);
                            } finally {
                                gate.release();
                            }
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
                        if (d >= total) fireFinish();
                    }
                }
            });
        }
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

        // 快速路径：取前 3 个健康密钥并发拉取，谁先成功就用谁的列表。
        // 常见场景是首选密钥凭据过期/限流，串行要等 3 次超时（最长 3×timeout），
        // 并发只需一次超时的时间。
        int probeN = Math.min(3, ordered.size());
        final java.util.concurrent.atomic.AtomicReference<List<String>> win =
                new java.util.concurrent.atomic.AtomicReference<>();
        final java.util.concurrent.atomic.AtomicReference<Model.Key> winKey =
                new java.util.concurrent.atomic.AtomicReference<>();
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(probeN);
        for (int i = 0; i < probeN; i++) {
            final Model.Key k = ordered.get(i);
            if (!k.enabled) { latch.countDown(); continue; }
            pool().execute(() -> {
                try {
                    if (win.get() != null || cancel.get()) return;
                    List<String> list = Net.listModels(p, k.value, s);
                    if (list != null && !list.isEmpty() && win.compareAndSet(null, list)) winKey.set(k);
                } catch (Exception ignored) {
                } finally { latch.countDown(); }
            });
        }
        try { latch.await(Math.max(10, s.timeoutSec) + 5, java.util.concurrent.TimeUnit.SECONDS); }
        catch (InterruptedException ignored) {}
        if (win.get() != null) {
            out.models = win.get();
            Model.Key k = winKey.get();
            out.usedKeyId = k == null ? null : k.id;
            return out;
        }

        // 回退：串行逐个试（快速路径全失败时才会走到这里）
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
