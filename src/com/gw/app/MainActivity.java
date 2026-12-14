package com.gw.app;

import android.app.Activity;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.gw.app.ui.AccountKeys;
import com.gw.app.ui.PingText;
import com.gw.app.ui.SourceText;
import com.gw.app.ui.DialogX;
import com.gw.app.ui.GovView;
import com.gw.app.ui.ImportSheet;
import com.gw.app.ui.M3;
import com.gw.app.ui.Metrics;
import com.gw.app.ui.ModelList;
import com.gw.app.ui.ScriptRunner;
import com.gw.app.ui.ShareKit;
import com.gw.app.ui.ToolsSheet;
import com.gw.app.ui.U;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Material 3 结构：
 *   TopAppBar(帮助/标题/导出/设置/更多)
 *   分段控制器：密钥 ↔ 模型
 *   筛选 Chip 行 + 显示密钥 + 排序
 *   列表（按域名分组）
 *   Extended FAB「导入」
 *   NavigationBar：密钥 / 模型 / 导出 / 设置
 */
public class MainActivity extends Activity {

    private static final int TAB_KEYS = 0;
    private static final int TAB_MODELS = 1;

    /* 底部导航 = 4 个页面 */
    private static final int PAGE_KEYS = 0;
    private static final int PAGE_MODELS = 1;
    private static final int PAGE_EXPORT = 2;
    private static final int PAGE_ACCOUNTS = 4;
    private static final int PAGE_SETTINGS = 3;
    private static final int PAGE_GOV = 5;    // 治理页（从设置页进入）

    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean renderPending = false;
    private long lastRender = 0;

    private LinearLayout list;
    private ScrollView scroll;
    private TextView tvSummary;
    private ProgressBar progress;
    private View runPanel;
    private TextView tvRunTitle, tvRunCount;
    private TextView[] chips;
    private ImageView btnReveal;

    private int page = PAGE_KEYS;
    private int tab = TAB_KEYS;
    private int filter = 0;          // 0 全部 1 可用 2 受限 3 不可用 4 未检测
    private boolean reveal = false;
    private int sort = 0;            // 见 SORT_NAMES
    private static final String[] SORT_NAMES = {
            "默认排序（按可用率）", "按延迟排序", "按名称排序",
            "按剩余额度排序", "按密钥数量排序"};
    private String expandedId = null;
    private boolean busy = false;
    private boolean autoSyncedOnce = false;
    private long lastKeepAlive = 0;

    private static final int REQ_OPEN = 1001;
    private static final int REQ_SAVE = 1002;
    private static final int REQ_SCRIPT = 1003;
    private static final int REQ_STAT_SCRIPT = 1004;
    private static final int REQ_RESTORE = 1005;
    /** 正在等待「统计脚本」文件的账号 */
    private Model.Account pendingStatsAccount = null;
    /** 从文件导入脚本时的目标账号（null = 共用脚本） */
    private Model.Account pendingScriptTarget = null;
    private M3.Sheet activeScriptSheet = null;
    private String pendingSaveName, pendingSaveBody;

    @Override
    protected void onCreate(Bundle b) {
        // 必须在 super.onCreate 之前定 uiMode，否则资源解析出来的是旧的一��
        pinUiMode();
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        if (b != null) page = b.getInt("page", PAGE_KEYS);
        bind();
        applyThemeToWindow();   // 深/浅 + 主题色要在第一帧就生效（顶栏图标、底栏）
        updateNav();
        updateChrome();
        render();
        handleIntent(getIntent());
        healAccountProviders();
        autoSyncOnStart();
    }

    /** 把资源配置固定成「应用内选的深/浅」，让 XML 的 @color 与代码里的调色板一致 */
    private void pinUiMode() {
        int mode = App.store.settings.themeMode;
        boolean light;
        if (mode == 2) light = true;
        else if (mode == 1) light = false;
        else return;      // 跟随系统：不动系统配置
        try {
            android.content.res.Configuration cfg = new android.content.res.Configuration(
                    getResources().getConfiguration());
            cfg.uiMode = (cfg.uiMode & ~android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    | (light ? android.content.res.Configuration.UI_MODE_NIGHT_NO
                             : android.content.res.Configuration.UI_MODE_NIGHT_YES);
            getResources().updateConfiguration(cfg, getResources().getDisplayMetrics());
        } catch (Throwable ignored) {}
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("page", page);
    }

    /**
     * 常驻在线保活：把开了「常驻在线」、令牌快到期的账号静默续期。
     * 每 10 分钟检查一次，只在 App 前台跑，不常驻后台、不耗电。
     */
    private void keepAlive() {
        final long now = System.currentTimeMillis();
        if (now - lastKeepAlive < 10 * 60 * 1000L) return;
        lastKeepAlive = now;
        for (final Model.Account a : new ArrayList<>(App.store.accounts)) {
            if (!a.stayLoggedIn) continue;
            if (a.email == null || a.email.trim().isEmpty()) continue;
            if (a.password == null || a.password.isEmpty()) continue;
            if (a.loggedIn() && now - a.tokenAt < Model.Account.TTL * 3 / 4) continue;
            new Thread(() -> {
                try {
                    if (SiteSync.refresh(a) == null) SiteSync.login(a);
                    App.saveAsync();
                    ui.post(() -> { lastStructKey = null; render(); });
                } catch (Exception e) {
                    a.lastError = e.getMessage();
                    App.saveAsync();
                    ui.post(() -> { lastStructKey = null; render(); });
                }
            }, "keep-alive").start();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        keepAlive();
    }

    /** App 启动时对开启了「自动拉取」的账号静默同步一次（每次启动最多一次） */
    private void autoSyncOnStart() {
        if (autoSyncedOnce) return;
        autoSyncedOnce = true;
        if (App.store.accounts.isEmpty()) return;
        ui.postDelayed(() -> {
            int n = 0;
            for (Model.Account a : new ArrayList<>(App.store.accounts)) {
                if (!a.autoSync) continue;
                if (a.email == null || a.email.trim().isEmpty()) continue;
                if (a.password == null || a.password.isEmpty()) continue;
                n++;
                // 串行排队，避免同时登录同一站点被限流
                final long delay = 500L * n;
                ui.postDelayed(() -> syncAccount(a, false), delay);
            }
            if (n > 0) U.toast(this, "自动拉取：" + n + " 个账号开始同步");
        }, 1200);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    /* ================== 绑定 ================== */

    private void bind() {
        list = findViewById(R.id.list);
        // 保留 XML 的左右 16dp 内边距（否则卡片会顶到屏幕边缘、看起来像错位），
        // 只在底部留出悬浮按钮的高度，避免最后一行被挡住。
        list.setClipToPadding(false);
        list.setPadding(list.getPaddingLeft(), list.getPaddingTop(),
                list.getPaddingRight(), U.dp(this, 84));
        scroll = findViewById(R.id.scroll);
        tvSummary = findViewById(R.id.tv_summary);
        progress = findViewById(R.id.progress);
        runPanel = findViewById(R.id.run_panel);
        tvRunTitle = findViewById(R.id.tv_run_title);
        tvRunCount = findViewById(R.id.tv_run_count);
        btnReveal = findViewById(R.id.btn_reveal);

        chips = new TextView[]{findViewById(R.id.chip_all), findViewById(R.id.chip_ok),
                findViewById(R.id.chip_warn), findViewById(R.id.chip_bad), findViewById(R.id.chip_untested)};
        for (int i = 0; i < chips.length; i++) {
            final int idx = i;
            chips[i].setOnClickListener(v -> setFilter(idx));
        }

        findViewById(R.id.fab).setOnClickListener(v -> openImport());
        findViewById(R.id.fab).setOnLongClickListener(v -> { openFilePicker(); return true; });


        findViewById(R.id.btn_help).setOnClickListener(v -> showHelp());
        findViewById(R.id.btn_more).setOnClickListener(v -> showOverflow());
        findViewById(R.id.btn_stop).setOnClickListener(v -> { if (busy) Engine.cancel(); });
        findViewById(R.id.btn_sort).setOnClickListener(v -> sortSheet());

        btnReveal.setOnClickListener(v -> {
            reveal = !reveal;
            btnReveal.setImageResource(reveal ? R.drawable.ic_visibility : R.drawable.ic_visibility_off);
            btnReveal.setImageTintList(android.content.res.ColorStateList.valueOf(reveal ? U.PRIMARY : U.TEXT2));
            render();
        });

        tvSummary.setOnClickListener(v -> {
            if (page == PAGE_KEYS || page == PAGE_MODELS) probeAll(false);
        });
        tvSummary.setOnLongClickListener(v -> { showBatchActions(); return true; });
        bindNav(R.id.nav_keys, () -> setPage(PAGE_KEYS));
        bindNav(R.id.nav_accounts, () -> setPage(PAGE_ACCOUNTS));
        bindNav(R.id.nav_models, () -> setPage(PAGE_MODELS));
        bindNav(R.id.nav_export, () -> setPage(PAGE_EXPORT));
        bindNav(R.id.nav_settings, () -> setPage(PAGE_SETTINGS));
    }

    /* ================== 页面切换 ================== */

    private void setPage(int p) {
        page = p;
        if (p == PAGE_KEYS) tab = TAB_KEYS;
        if (p == PAGE_MODELS) tab = TAB_MODELS;
        if (p != PAGE_KEYS && filter != 0) {
            filter = 0;
        }
        updateNav();
        updateChrome();
        render();
        scroll.smoothScrollTo(0, 0);
    }

    /** 底部导航选中态 */
    private void updateNav() {
        int[] items = {R.id.nav_keys, R.id.nav_accounts, R.id.nav_models, R.id.nav_export, R.id.nav_settings};
        int[] icons = {R.id.ic_nav_keys, R.id.ic_nav_accounts, R.id.ic_nav_models,
                R.id.ic_nav_export, R.id.ic_nav_settings};
        int[] labels = {R.id.tx_nav_keys, R.id.tx_nav_accounts, R.id.tx_nav_models,
                R.id.tx_nav_export, R.id.tx_nav_settings};
        int cur = page == PAGE_ACCOUNTS ? 1 : (page == PAGE_KEYS ? 0 : (page == PAGE_MODELS ? 2
                : (page == PAGE_EXPORT ? 3 : 4)));
        for (int i = 0; i < items.length; i++) {
            boolean on = i == cur;
            View v = findViewById(items[i]);
            v.setBackgroundResource(on ? R.drawable.bg_nav_selected : R.drawable.bg_nav_item);
            ImageView ic = findViewById(icons[i]);
            ic.setImageTintList(android.content.res.ColorStateList.valueOf(on ? U.PRIMARY : U.TEXT2));
            TextView tx = findViewById(labels[i]);
            tx.setTextColor(on ? U.PRIMARY : U.TEXT2);
            tx.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
    }

    /** 顶栏标题 / 副标题、分段控制器、筛选行随页面变化 */
    private void updateChrome() {
        TextView title = findViewById(R.id.tv_title);
        View filterRow = findViewById(R.id.filter_row);
        View fab = findViewById(R.id.fab);
        boolean data = page == PAGE_KEYS || page == PAGE_MODELS;
        findViewById(R.id.btn_reveal).setVisibility(data ? View.VISIBLE : View.GONE);
        findViewById(R.id.btn_sort).setVisibility(data ? View.VISIBLE : View.GONE);

        switch (page) {
            case PAGE_KEYS:
                title.setText("密钥");
                filterRow.setVisibility(View.VISIBLE);
                fab.setVisibility(View.VISIBLE);
                ((TextView) fab).setText(" 导入");
                break;
            case PAGE_MODELS:
                title.setText("模型");
                filterRow.setVisibility(View.GONE);
                fab.setVisibility(View.VISIBLE);
                ((TextView) fab).setText(" 导入");
                break;
            case PAGE_ACCOUNTS:
                title.setText("账号");
                filterRow.setVisibility(View.GONE);
                // 账号页不挂悬浮按钮：页内「再加一个账号」就在列表里，不挡任何卡片
                fab.setVisibility(View.GONE);
                break;
            case PAGE_EXPORT:
                title.setText("导出");
                filterRow.setVisibility(View.GONE);
                fab.setVisibility(View.GONE);
                break;
            default:
                title.setText("设置");
                filterRow.setVisibility(View.GONE);
                fab.setVisibility(View.GONE);
                break;
        }
    }

    private void bindNav(int id, Runnable action) {
        findViewById(id).setOnClickListener(v -> action.run());
    }


    private void setFilter(int f) {
        filter = f;
        for (int i = 0; i < chips.length; i++) {
            boolean on = i == f;
            chips[i].setBackgroundResource(on ? R.drawable.bg_filled : R.drawable.bg_outlined);
            chips[i].setTextColor(on ? U.onPrimary() : U.TEXT2);
            chips[i].setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
        render();
    }

    /** 打开导入面板（账号页的浮动按钮是「加账号」，其它页是导入密钥） */
    private void openImport() {
        if (page == PAGE_ACCOUNTS) { addAccountInline(); return; }
        ImportSheet.show(this, readClipboard(), (p, k) -> {
            render();
            if (App.store.settings.autoProbeOnImport) probeAll(false);
        });
    }

    /** 引导卡「去导入」用：不依赖当前页，直接开导入面板 */
    private void openClipboardImport() { openImport(); }

    private void cycleSort() {
        sort = (sort + 1) % SORT_NAMES.length;
        U.toast(this, SORT_NAMES[sort]);
        render();
    }

    /** 排序：弹层直选（比「点一下切一个、点五下才回到原位」直观） */
    private void sortSheet() {
        LinearLayout body = U.col(this);
        body.setPadding(U.dp(this, 12), U.dp(this, 4), U.dp(this, 12), U.dp(this, 8));
        String[] hints = {"可用率高的在前", "测速延迟低的在前", "按网关名字母序",
                "剩余额度多的在前", "密钥多的网关在前"};
        for (int i = 0; i < SORT_NAMES.length; i++) {
            final int idx = i;
            boolean on = sort == i;
            LinearLayout row = U.row(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(U.rr(on ? U.ACCENT2 : 0x00000000, 10, this));
            row.setPadding(U.dp(this, 12), U.dp(this, 11), U.dp(this, 12), U.dp(this, 11));
            row.setClickable(true);
            LinearLayout mid = U.col(this);
            mid.addView(U.bold(this, SORT_NAMES[i], 12.5f, on ? U.PRIMARY : U.TEXT));
            mid.addView(U.tv(this, hints[i], 10.5f, U.faintText()));
            row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));
            if (on) row.addView(U.bold(this, "\u2713", 13f, U.PRIMARY));
            row.setOnClickListener(v -> {
                sort = idx;
                M3.LastDialog.dismissAll();
                U.toast(this, SORT_NAMES[idx]);
                lastStructKey = null;
                render();
            });
            body.addView(row, U.lpm(this, -1, -2, 3));
        }
        M3.Sheet.build(this).title("排序方式").subtitle("当前：" + SORT_NAMES[sort])
                .scrollBody(body).actions(null, null, "关闭", null).show();
    }

    private String readClipboard() {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
            CharSequence s = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
            if (s != null && s.length() > 20) return s.toString();
        }
        return "";
    }

    private void handleIntent(Intent it) {
        if (it == null) return;
        if (Intent.ACTION_SEND.equals(it.getAction()) && "text/plain".equals(it.getType())) {
            String txt = it.getStringExtra(Intent.EXTRA_TEXT);
            if (txt != null && !txt.trim().isEmpty()) {
                ImportSheet.show(this, txt, (p, k) -> { render(); probeAll(false); });
            }
        }
    }

    /* ================== 文件 ================== */

    public void openFilePicker() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try { startActivityForResult(i, REQ_OPEN); }
        catch (Exception e) { U.toast(this, "没有可用的文件选择器"); }
    }

    public void saveToFile(String name, String body) {
        pendingSaveName = name;
        pendingSaveBody = body;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(name.endsWith(".json") ? "application/json" : "text/plain");
        i.putExtra(Intent.EXTRA_TITLE, name);
        try { startActivityForResult(i, REQ_SAVE); }
        catch (Exception e) { U.copy(this, body, "无法保存，已复制到剪贴板"); }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        if (req == REQ_SCRIPT) {
            try {
                java.io.InputStream in2 = getContentResolver().openInputStream(data.getData());
                java.io.ByteArrayOutputStream bo2 = new java.io.ByteArrayOutputStream();
                byte[] b2 = new byte[8192];
                int n2;
                while ((n2 = in2.read(b2)) > 0) bo2.write(b2, 0, n2);
                in2.close();
                final String js = bo2.toString("UTF-8");
                String name = "script.js";
                android.database.Cursor cu = getContentResolver().query(data.getData(), null, null, null, null);
                if (cu != null) {
                    if (cu.moveToFirst()) {
                        int idx = cu.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                        if (idx >= 0) name = cu.getString(idx);
                    }
                    cu.close();
                }
                final String fileName = name;
                if (pendingScriptTarget != null) {
                    Model.Account target = pendingScriptTarget;
                    target.script = js;
                    target.scriptFile = fileName;
                    target.scriptStatus = "";
                    target.scriptLog = "";
                    target.scriptAt = 0;
                    App.saveAsync();
                    lastStructKey = null;
                    render();
                    U.toast(this, "已导入 " + fileName + "（" + js.length() + " 字符），点「试运行」看效果");
                } else {
                    App.store.settings.sharedScript = js;
                    App.store.settings.sharedScriptFile = fileName;
                    App.saveAsync();
                    lastStructKey = null;
                    render();
                    U.toast(this, "已导入共用脚本 " + fileName + "（" + js.length() + " 字符）");
                }
            } catch (Exception e) {
                U.toast(this, "读取脚本失败：" + e.getMessage());
            }
            return;
        }
        if (req == REQ_STAT_SCRIPT) {
            if (pendingStatsAccount == null) return;
            try {
                java.io.InputStream in3 = getContentResolver().openInputStream(data.getData());
                java.io.ByteArrayOutputStream bo3 = new java.io.ByteArrayOutputStream();
                byte[] b3 = new byte[8192];
                int n3;
                while ((n3 = in3.read(b3)) > 0) bo3.write(b3, 0, n3);
                in3.close();
                String js = bo3.toString("UTF-8");
                String name = "stats.js";
                android.database.Cursor cu = getContentResolver().query(data.getData(), null, null, null, null);
                if (cu != null) {
                    if (cu.moveToFirst()) {
                        int idx = cu.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                        if (idx >= 0) name = cu.getString(idx);
                    }
                    cu.close();
                }
                Model.Account a = pendingStatsAccount;
                a.statScript = js;
                a.statScriptName = name;
                a.statScriptStatus = "";
                a.statScriptAt = 0;
                App.saveAsync();
                lastStructKey = null;
                render();
                U.toast(this, "已导入统计脚本 " + name + "（" + js.length() + " 字符）");
            } catch (Exception e) {
                U.toast(this, "读取脚本失败：" + e.getMessage());
            } finally {
                pendingStatsAccount = null;
            }
            return;
        }
        if (req == REQ_RESTORE) {
            try {
                java.io.InputStream in = getContentResolver().openInputStream(data.getData());
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                in.close();
                restoreFromJson(bo.toString("UTF-8"));
            } catch (Exception e) {
                U.toast(this, "读取备份失败：" + e.getMessage());
            }
            return;
        }
        if (req == REQ_OPEN) {
            try {
                java.io.InputStream in = getContentResolver().openInputStream(data.getData());
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                in.close();
                final String text = bo.toString("UTF-8");
                ImportSheet.show(this, text, (pp, kk) -> {
                    render();
                    if (App.store.settings.autoProbeOnImport) probeAll(false);
                });
            } catch (Exception e) {
                U.toast(this, "读取失败：" + e.getMessage());
            }
        } else if (req == REQ_SAVE) {
            try {
                java.io.OutputStream out = getContentResolver().openOutputStream(data.getData());
                out.write(pendingSaveBody.getBytes("UTF-8"));
                out.flush();
                out.close();
                U.toast(this, "已保存文件");
            } catch (Exception e) {
                U.toast(this, "保存失败：" + e.getMessage());
            }
        }
    }

    /* ================== 渲染 ================== */

    /** 检测结果回填：只刷新那一张卡片（不重建整棵列表） */
    private void refreshForKey(final Model.Key k) {
        final String pid = k.providerId;
        ui.post(() -> {
            lastRender = System.currentTimeMillis();
            if (page != PAGE_KEYS && page != PAGE_MODELS) return;
            if (filter != 0) {
                // 当前有筛选：卡片可能因此出现/消失，走完整渲染（但已有节流）
                renderSoon();
                return;
            }
            View card = cardCache.get(pid);
            if (card == null || card.getParent() == null) { renderSoon(); return; }
            Model.Provider p = App.store.provider(pid);
            if (p == null) return;
            List<Model.Key> ks = App.store.keysOf(pid);
            int ok = 0;
            for (Model.Key x : ks) if (x.status == Model.Key.ST_OK) ok++;
            ((TextView) card.findViewById(R.id.tv_stat_ok)).setText(String.valueOf(ok));
            ((TextView) card.findViewById(R.id.tv_stat_ok)).setTextColor(ok > 0 ? U.OK : U.BAD);
            ((TextView) card.findViewById(R.id.tv_stat_total)).setText(
                    "/" + ks.size() + " · " + models(pid).size() + " 模型");
            LinearLayout body = card.findViewById(R.id.body);
            if (body.getVisibility() == View.VISIBLE && tab == TAB_KEYS) refreshKeyRows(body, p, ks);
            updateSummary();
        });
    }

    /** 模型测速结果回填：同一张卡片内更新 */
    private void refreshModelCard(final String pid) {
        ui.post(() -> {
            lastRender = System.currentTimeMillis();
            if (page != PAGE_MODELS) return;
            View card = cardCache.get(pid);
            if (card == null || card.getParent() == null) return;
            Model.Provider p = App.store.provider(pid);
            if (p == null) return;
            LinearLayout body = card.findViewById(R.id.body);
            if (body.getVisibility() == View.VISIBLE) refreshModelRows(body, p);
        });
    }

    /** 只更新顶栏汇总，不碰列表 */
    private void updateSummary() {
        int[] c = App.store.counts();
        int modelsN = 0;
        for (List<String> l : App.store.models.values()) modelsN += l.size();
        tvSummary.setText(App.store.providers.size() + " 个网关 · " + c[1] + "/" + c[0]
                + " 密钥可用" + (modelsN > 0 ? " · " + modelsN + " 模型" : ""));
    }

    private void renderSoon() {
        if (renderPending) return;
        renderPending = true;
        long delay = Math.max(0, 200 - (System.currentTimeMillis() - lastRender));
        ui.postDelayed(() -> { renderPending = false; lastRender = System.currentTimeMillis(); render(); }, delay);
    }

    private void render() {
        try {
            doRender();
        } catch (Throwable e) {
            list.removeAllViews();
            TextView t = U.tv(this, "界面渲染出错：" + e.getClass().getSimpleName()
                    + "\n可在「设置 → 诊断日志」里复制信息反馈。", 12.5f, U.BAD);
            t.setPadding(U.dp(this, 8), U.dp(this, 24), U.dp(this, 8), U.dp(this, 16));
            list.addView(t);
        }
    }

    /* ================== 模型页：并列密钥列表（v2.14） ================== */
    private final ModelList.Search mSearch = new ModelList.Search();
    private String openKeyId = null;      // 展开的密钥
    private String focusKeyId = null;     // 搜索跳转要滚到的密钥
    /** 模型页勾选的密钥（空 = 没开勾选模式，一键测速全部全部密钥） */
    public final java.util.LinkedHashSet<String> picked = new java.util.LinkedHashSet<>();
    private boolean pickMode = false;     // 勾选模式（点卡片头勾选而不是展开）
    private boolean sweeping = false;     // 正在「一键测速全部」
    /** 上一轮整轮测速的战绩：模型数 / 耗时 / 请求数（直接算「每秒几个」） */
    private int lastSweepTotal = 0;
    private long lastSweepMs = 0;
    private int lastSweepOk = 0;
    /** 整轮测速进度：第几把 / 共几把 / 当前模型名（用于实时面板） */
    private int sweepIdx = 0, sweepTargets = 0;
    private String sweepCurrentModel = "";
    /** 当前这把密钥开始测的时间（估剩余时间用） */
    private long sweepKeyStart = 0;
    /** 账号页：是否展开「完整统计 / 余额走势」（默认收起，页面更清爽） */
    private boolean accountsMore = false;
    private int scrollToList = -1;        // 渲染后滚动到该子项
    /** 密钥页批量模式：勾选的密钥 id */
    public final java.util.LinkedHashSet<String> keyPick = new java.util.LinkedHashSet<>();
    private boolean keyPickMode = false;  // 是否进入批量模式
    /** 密钥页搜索词（空 = 不筛选） */
    public String keyQuery = "";
    /** 导出页的「只导这些密钥」范围（空 = 按网关 + 可用筛选） */
    public final java.util.LinkedHashSet<String> exportPick = new java.util.LinkedHashSet<>();
    /** 账号页：被折叠起来的站点（记住折叠状态，账号多时不至于翻很久） */
    public final java.util.LinkedHashSet<String> foldedSites = new java.util.LinkedHashSet<>();

    /** 点密钥 → 跳到模型页并自动展开、可一键测速 */
    public void openKeyInModels(Model.Provider p, Model.Key k) {
        if (k == null) return;
        openKeyId = k.id;
        focusKeyId = k.id;
        mSearch.q = "";
        mSearch.hits.clear();
        mSearch.hitIndex = 0;
        setPage(PAGE_MODELS);
        lastStructKey = null;
        render();
    }

    /** 从模型页触发：检测这一条密钥 */
    public void probeKeyFromModels(ModelList.Item it) {
        probeSingle(it.provider, it.key);
    }

    /** 模型页：用指定密钥从这个网关拉取模型列表（可在展开区里直接点） */
    public void fetchModelsForKey(ModelList.Item it, Runnable after) {
        final Model.Provider p = it.provider;
        ModelList.fetchingKeyId = it.key.id;
        lastStructKey = null;
        render();
        List<Model.Key> one = java.util.Collections.singletonList(it.key);
        U.toast(this, "正在用 " + it.key.shortValue() + " 拉取模型列表…");
        new Thread(() -> {
            Engine.ListResult r = Engine.fetchModels(App.store, p, one, App.store.settings);
            ui.post(() -> {
                ModelList.fetchingKeyId = null;
                if (after != null) after.run();
                if (r.models == null || r.models.isEmpty()) {
                    U.toast(this, "拉取失败：" + (r.error == null ? "网关没有返回模型" : r.error));
                    lastStructKey = null;
                    render();
                    return;
                }
                App.store.models.put(p.id, r.models);
                App.saveAsync();
                lastStructKey = null;
                render();
                U.toast(this, "拉到 " + r.models.size() + " 个模型 · 点一下就能测");
            });
        }, "models-fetch").start();
    }

    /** 单模型点即测 */
    public void testOneModel(ModelList.Item it, String model) {
        List<String> one = new ArrayList<>();
        one.add(model);
        testModelsForKey(it.provider, it.key, one);
    }

    /** 用指定密钥测一组模型（点即测 / 一键测速） */
    private void testModelsForKey(final Model.Provider p, final Model.Key k, List<String> models) {
        if (models == null || models.isEmpty()) { U.toast(this, "这个网关还没有模型列表"); return; }
        U.toast(this, "开始测速：" + models.size() + " 个模型 · " + k.shortValue());
        Engine.testModels(App.store, p, java.util.Collections.singletonList(k), models,
                App.store.settings, new Engine.Listener() {
                    @Override public void onKey(Model.Key key) {}
                    @Override public void onPing(Model.Ping ping) {
                        App.saveAsync();
                        lastStructKey = null;
                        render();
                    }
                    @Override public void onProgress(int done, int total) {}
                    @Override public void onFinish(Engine.Summary sum) {
                        App.saveAsync();
                        lastStructKey = null;
                        render();
                        U.toast(MainActivity.this, "测速完成：可用 " + sum.ok + " / " + sum.total);
                    }
                });
    }

    /** 搜索框是否已经挂在列表里 */
    private boolean searchBarAttached = false;

    /** 清空列表但保留搜索框（搜索框里有输入焦点，不能跟着销毁） */
    private void removeListKeepSearch() {
        for (int i = list.getChildCount() - 1; i >= 0; i--) {
            if (searchBarAttached && i == 0 && list.getChildAt(i) == mSearch.barView) continue;
            list.removeViewAt(i);
        }
    }

    /**
     * 只重建「搜索结果区」（搜索框之外的部份）。
     * 这样打字时列表内容跟着变，但输入框一直是同一个 View，焦点和输入法都不动。
     */
    private void rebuildSearchResults() {
        removeListKeepSearch();
        fillModelsPage();
        lastStructKey = "models:" + mSearch.q + "|" + openKeyId + "|" + ModelList.fetchingKeyId + "|" + busy
                + "|" + App.store.providers.size() + "|" + App.store.keys.size()
                + "|" + App.store.pings.size() + "|" + modelStructKey();
    }

    /** 测速进行中的实时面板：总体进度条 + 当前密钥 + 当前模型 + 已完成/总数 */
    private View sweepProgressView() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, U.dp(this, 8), 0, 0);

        int doneAll = 0, totalAll = 0;
        for (ModelList.Item it : ModelList.items()) {
            if (it.key.sweepTotal > 0) {
                doneAll += it.key.sweepDone;
                totalAll += it.key.sweepTotal;
            }
        }
        String head = sweeping
                ? ("测速中 " + (sweepIdx + 1) + "/" + Math.max(1, sweepTargets) + " 把密钥")
                : "";
        TextView t = U.bold(this, head, 11.5f, U.PRIMARY);
        box.addView(t);
        TextView sub = U.tv(this, "本把进度 " + doneAll + "/" + totalAll
                + (sweepCurrentModel.isEmpty() ? "" : " · 正在测 " + sweepCurrentModel), 10.5f, U.faintText());
        sub.setPadding(0, U.dp(this, 3), 0, 0);
        box.addView(sub);

        ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(1000);
        pb.setProgress(totalAll == 0 ? 0 : (int) (1000f * doneAll / totalAll));
        pb.setProgressTintList(android.content.res.ColorStateList.valueOf(U.PRIMARY));
        box.addView(pb, U.lpm(this, -1, U.dp(this, 6), 6));

        // 预计剩余：按「已完成的平均耗时」估算，估不准就不显示（少于 2 个不出数）
        String eta = "";
        long used = System.currentTimeMillis() - sweepKeyStart;
        if (doneAll >= 2 && used > 500 && totalAll > doneAll) {
            double per = used / (double) doneAll;
            int left = (int) Math.round(per * (totalAll - doneAll) / 1000.0);
            eta = " · 本把预计还要 " + Math.max(1, left) + "s";
        }
        if (!eta.isEmpty()) box.addView(U.tv(this, eta.substring(3), 10f, U.faintText()));
        return box;
    }

    /**
     * 只重测「失败过的」模型：找出最近一次结果是失败的 (网关, 模型) 组合，
     * 按密钥分组重跑。比整轮全测快得多，失败的多半是限流/抖动，重测经常就好了。
     */
    private void retestFailedModels() {
        if (sweeping) { U.toast(this, "正在测速中，稍等一下"); return; }
        java.util.Map<String, java.util.List<String>> byKey = new LinkedHashMap<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Model.Ping pg : App.store.pings) {
            if (pg.status != Model.Key.ST_BAD) continue;
            if (pg.keyId == null || pg.model == null) continue;
            if (!seen.add(pg.providerId + "\u0000" + pg.model)) continue;
            List<String> l = byKey.get(pg.keyId);
            if (l == null) { l = new ArrayList<>(); byKey.put(pg.keyId, l); }
            l.add(pg.model);
        }
        if (byKey.isEmpty()) { U.toast(this, "没有失败过的模型，很干净"); return; }

        final List<ModelList.Item> targets = new ArrayList<>();
        for (ModelList.Item it : ModelList.items()) {
            if (byKey.containsKey(it.key.id)) {
                targets.add(it);
                it.key.sweepTotal = byKey.get(it.key.id).size();
                it.key.sweepDone = 0;
            }
        }
        if (targets.isEmpty()) { U.toast(this, "失败的模型对应的密钥已经不在了"); return; }
        sweeping = true;
        sweepTargets = targets.size();
        sweepIdx = 0;
        sweepCurrentModel = "";
        t0 = System.currentTimeMillis();
        lastSweepTotal = 0;
        lastSweepMs = 0;
        lastStructKey = null;
        render();
        ui.post(() -> retestNext(targets, byKey, 0, new int[]{0, 0, 0, 0}));
    }

    private void retestNext(final List<ModelList.Item> targets,
                            final java.util.Map<String, java.util.List<String>> byKey,
                            final int index, final int[] agg) {
        if (index >= targets.size()) {
            sweeping = false;
            sweepIdx = 0;
            sweepTargets = 0;
            sweepCurrentModel = "";
            lastSweepMs = Math.max(1, System.currentTimeMillis() - t0);
            lastSweepTotal = agg[0] + agg[1] + agg[2];
            lastSweepOk = agg[0];
            App.saveAsync();
            lastStructKey = null;
            render();
            U.toast(this, "重测完成：可用 " + agg[0] + " · 受限 " + agg[1] + " · 仍失败 " + agg[2]);
            return;
        }
        final ModelList.Item it = targets.get(index);
        sweepIdx = index;
        sweepCurrentModel = "";
        sweepKeyStart = System.currentTimeMillis();
        final List<String> ms = byKey.get(it.key.id);
        it.key.sweepTotal = ms.size();
        it.key.sweepDone = 0;
        lastStructKey = null;
        render();
        Engine.testModels(App.store, it.provider, java.util.Collections.singletonList(it.key), ms,
                App.store.settings, new Engine.Listener() {
                    @Override public void onKey(Model.Key key) {}
                    @Override public void onPing(Model.Ping ping) {
                        it.key.sweepDone++;
                        it.key.runningModel = ping.model == null ? "" : ping.model;
                        sweepCurrentModel = it.key.runningModel;
                        if (ping.status == Model.Key.ST_OK) agg[0]++;
                        else if (ping.status == Model.Key.ST_WARN) agg[1]++;
                        else agg[2]++;
                        App.saveAsync();
                        lastStructKey = null;
                        render();
                    }
                    @Override public void onProgress(int d, int t) {}
                    @Override public void onFinish(Engine.Summary sum) {
                        it.key.sweepTotal = 0;
                        it.key.sweepDone = 0;
                        it.key.runningModel = "";
                        App.saveAsync();
                        ui.postDelayed(() -> retestNext(targets, byKey, index + 1, agg), 120);
                    }
                });
    }

    /** 上一轮整轮测速的一行战绩文案（没测过就是空的） */
    private String lastSweepText() {
        if (lastSweepTotal == 0) {
            return "测完这里会显示这一轮的耗时和速度（每秒测几个）";
        }
        double sec = Math.max(0.1, lastSweepMs / 1000.0);
        String speed = String.format(java.util.Locale.US, "%.1f", lastSweepTotal / sec);
        return "上一轮：" + lastSweepTotal + " 个模型 · " + lastSweepOk + " 可用 · 耗时 "
                + String.format(java.util.Locale.US, "%.1f", sec) + "s · " + speed + " 个/秒";
    }

    /** 模型页的结构指纹（密钥状态/模型数/测速结果变化才重建） */
    private String modelStructKey() {
        StringBuilder sb = new StringBuilder();
        sb.append("bad=").append(badModels().size()).append('|');
        sb.append("sweep=").append(lastSweepTotal).append('/').append(lastSweepMs).append('|');
        for (Model.Provider p : App.store.providers) {
            sb.append(p.id).append(':').append(p.name).append(',');
            List<String> ms = App.store.models.get(p.id);
            sb.append(ms == null ? 0 : ms.size()).append(',');
            for (Model.Key k : App.store.keysOf(p.id)) {
                sb.append(k.id).append('=').append(k.status).append('/').append(k.latency).append(';');
            }
        }
        sb.append('|');
        for (Model.RouteGroup g : App.store.groups) {
            sb.append(g.id).append(':').append(g.name).append(g.enabled ? "+" : "-")
              .append(g.keyIds.size()).append(';');
        }
        sb.append('|');
        for (Model.Ping pg : App.store.pings) {
            sb.append(pg.providerId).append(':').append(pg.model).append('=')
              .append(pg.status).append('/').append(pg.latency).append(';');
        }
        return sb.toString();
    }

    /** 模型页：搜索命中列表 */
    private List<ModelList.Item> modelItems() {
        List<ModelList.Item> all = ModelList.items();
        if (mSearch.q == null || mSearch.q.trim().isEmpty()) return all;
        List<ModelList.Item> out = new ArrayList<>();
        for (ModelList.Item it : all) if (ModelList.keyMatches(it, mSearch.q)) out.add(it);
        return out;
    }

    private void refreshHits(List<ModelList.Item> hitItems) {
        mSearch.hits.clear();
        for (ModelList.Item it : hitItems) mSearch.hits.add(0);
        if (mSearch.hitIndex >= mSearch.hits.size()) mSearch.hitIndex = 0;
    }

    /** 不可用模型：某网关某模型在该网关所有可用密钥上都测不通（≥2 次判定） */
    private List<String[]> badModels() {
        List<String[]> out = new ArrayList<>();
        for (Model.Provider p : App.store.providers) {
            List<String> ms = ModelList.models(p.id);
            if (ms == null || ms.isEmpty()) continue;
            List<Model.Key> okKeys = new ArrayList<>();
            for (Model.Key k : App.store.keysOf(p.id)) if (k.enabled && k.status != Model.Key.ST_BAD) okKeys.add(k);
            if (okKeys.isEmpty()) continue;
            for (String m : ms) {
                int tested = 0, okc = 0;
                for (Model.Key k : okKeys) {
                    Model.Ping pg = ModelList.pingOf(p.id, m, k.id);
                    if (pg == null) continue;
                    tested++;
                    if (pg.status == Model.Key.ST_OK || pg.status == Model.Key.ST_WARN) okc++;
                }
                if (tested > 0 && okc == 0) out.add(new String[]{p.id, p.name, m});
            }
        }
        return out;
    }

    /** 取一份可修改的模型清单副本（外部来源的列表可能是只读的） */
    private List<String> mutableModels(String providerId) {
        List<String> cur = App.store.models.get(providerId);
        return cur == null ? new ArrayList<>() : new ArrayList<>(cur);
    }

    /** 从模型缓存里删掉若干模型名（复制后替换，不原地改） */
    private void dropModels(String providerId, java.util.Collection<String> drop) {
        if (drop == null || drop.isEmpty()) return;
        List<String> next = mutableModels(providerId);
        next.removeAll(drop);
        App.store.models.put(providerId, next);
    }

    /** 一键清理不可用模型：从模型缓存里删掉测不通的模型名（站点上的模型不动） */
    private void cleanBadModels() {
        final List<String[]> bad = badModels();
        if (bad.isEmpty()) {
            U.toast(this, sweeping ? "先测完再清理" : "没有测不通的模型，很干净");
            return;
        }
        StringBuilder who = new StringBuilder();
        int n = 0;
        for (String[] b : bad) {
            if (n++ >= 4) { who.append("…共 ").append(bad.size()).append(" 个"); break; }
            who.append("· ").append(b[1]).append(" / ").append(b[2]).append('\n');
        }
        M3.danger(this, "清理 " + bad.size() + " 个不可用模型？", who.toString()
                + "这些模型在所有可用密钥上都测不通。清理只从本机模型清单移除，"
                + "站点上的模型不受影响，需要时可以重新「拉取模型」。", "清理", () -> {
            java.util.Map<String, List<String>> rm = new java.util.LinkedHashMap<>();
            for (String[] b : bad) {
                List<String> cur = App.store.models.get(b[0]);
                if (cur == null) continue;
                List<String> drop = rm.get(b[0]);
                if (drop == null) { drop = new ArrayList<>(); rm.put(b[0], drop); }
                drop.add(b[2]);
            }
            for (java.util.Map.Entry<String, List<String>> e : rm.entrySet())
                dropModels(e.getKey(), e.getValue());
            // 顺手把被删模型的测速记录也清掉，名单不再有这些模型
            final java.util.Set<String> gone = new java.util.HashSet<>();
            for (String[] b : bad) gone.add(b[0] + "\u0000" + b[2]);
            App.store.pings.removeIf(pg -> gone.contains(pg.providerId + "\u0000" + pg.model));
            App.saveAsync();
            lastStructKey = null;
            render();
            U.toast(this, "已清理 " + bad.size() + " 个不可用模型");
        });
    }

    /** 批量测速控制条：一键测速全部 / 只测勾选的 / 全选 / 清空 */
    private View sweepBar(final List<ModelList.Item> all) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(U.rr(U.CARD, 12, this));
        box.setPadding(U.dp(this, 12), U.dp(this, 10), U.dp(this, 12), U.dp(this, 10));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        String t = sweeping ? "正在测速…" : "一键测速";
        head.addView(U.bold(this, t, 12.5f, U.TEXT), new LinearLayout.LayoutParams(0, -2, 1f));
        int withModels = 0;
        for (ModelList.Item it : all) if (!ModelList.models(it.provider.id).isEmpty()) withModels++;
        head.addView(U.tv(this, picked.size() > 0 ? "已勾选 " + picked.size() : withModels + " 个有模型",
                10.5f, picked.size() > 0 ? U.PRIMARY : U.faintText()));
        box.addView(head);

        TextView hint = U.tv(this, picked.isEmpty()
                ? "点一下「全部测速」把所有密钥的所有模型跑一遍；也可以先勾选几条再只测它们"
                : "只会测勾选的 " + picked.size() + " 条密钥，其他不动", 10.5f, U.faintText());
        hint.setPadding(0, U.dp(this, 4), 0, 0);
        box.addView(hint);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, U.dp(this, 9), 0, 0);
        row.setWeightSum(3.3f);

        TextView all3 = U.bold(this, sweeping ? "测速中…" : (picked.isEmpty() ? "全部测速" : "测勾选的"),
                12f, U.onPrimary());
        all3.setGravity(Gravity.CENTER);
        all3.setBackground(U.rr(sweeping ? U.CARD2 : U.PRIMARY, 10, this));
        all3.setTextColor(sweeping ? U.faintText() : U.onPrimary());
        all3.setPadding(0, U.dp(this, 9), 0, U.dp(this, 9));
        all3.setClickable(!sweeping);
        all3.setOnClickListener(v -> sweepModels(picked.isEmpty() ? null : new ArrayList<>(picked)));
        row.addView(all3, new LinearLayout.LayoutParams(0, -2, 1.2f));

        TextView selAll = U.tv(this, picked.isEmpty() ? "全选" : "清空", 11.5f, U.PRIMARY);
        selAll.setGravity(Gravity.CENTER);
        selAll.setBackground(U.rr(U.CARD2, 10, this));
        selAll.setPadding(0, U.dp(this, 9), 0, U.dp(this, 9));
        selAll.setClickable(true);
        selAll.setOnClickListener(v -> {
            picked.clear();
            if (pickMode && picked.isEmpty()) {
                for (ModelList.Item it : all) picked.add(it.key.id);
            }
            pickMode = !picked.isEmpty();
            lastStructKey = null;
            render();
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, -2, 0.8f);
        slp.leftMargin = U.dp(this, 8);
        row.addView(selAll, slp);

        TextView onlyBad = U.tv(this, "只测没测的", 11.5f, U.PRIMARY);
        onlyBad.setGravity(Gravity.CENTER);
        onlyBad.setBackground(U.rr(U.CARD2, 10, this));
        onlyBad.setPadding(0, U.dp(this, 9), 0, U.dp(this, 9));
        onlyBad.setClickable(true);
        onlyBad.setOnClickListener(v -> sweepModels(null, true));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, -2, 1f);
        blp.leftMargin = U.dp(this, 8);
        row.addView(onlyBad, blp);
        box.addView(row);

        if (sweeping) {
            box.addView(sweepProgressView());
        } else {
            // 上次整轮测速的战绩：耗时 / 速度
            TextView last = U.tv(this, lastSweepText(), 10.5f, U.faintText());
            last.setPadding(0, U.dp(this, 7), 0, 0);
            box.addView(last);
            // 失败原因分布：一眼看出是密钥问题还是网关问题
            java.util.Map<String, Integer> hist =
                    com.gw.app.ui.PingText.reasonHistogram(App.store.pings, Model.Key.ST_BAD);
            if (!hist.isEmpty()) {
                LinearLayout hr = U.row(this);
                hr.setGravity(Gravity.CENTER_VERTICAL);
                hr.setPadding(0, U.dp(this, 3), 0, 0);
                hr.addView(U.tv(this, "失败原因：" + com.gw.app.ui.PingText.histogramText(hist),
                        10.5f, U.BAD), new LinearLayout.LayoutParams(0, -2, 1f));
                TextView retest = U.bold(this, "只重测失败的", 10.5f, U.PRIMARY);
                retest.setPadding(U.dp(this, 8), U.dp(this, 3), 0, U.dp(this, 3));
                retest.setClickable(true);
                retest.setOnClickListener(v -> retestFailedModels());
                hr.addView(retest);
                box.addView(hr);
            }
        }
        return box;
    }

    /**
     * 一键测速全部（或只测勾选的 / 只测没测过的）。
     * 逐个密钥串行跑它的全部模型，实时更新卡片上的「测速中 3/12 · gpt-5.5」。
     */
    private void sweepModels(List<String> only) {
        sweepModels(only, false);
    }

    private void sweepModels(final List<String> only, final boolean untestedOnly) {
        if (sweeping) { U.toast(this, "正在测速中，稍等一下"); return; }
        final List<ModelList.Item> targets = new ArrayList<>();
        for (ModelList.Item it : ModelList.items()) {
            if (only != null && !only.contains(it.key.id)) continue;
            List<String> ms = ModelList.models(it.provider.id);
            if (ms.isEmpty()) continue;
            if (untestedOnly) {
                List<String> rest = new ArrayList<>();
                for (String m : ms) if (ModelList.pingOf(it.provider.id, m, it.key.id) == null) rest.add(m);
                if (rest.isEmpty()) continue;
            }
            targets.add(it);
        }
        if (targets.isEmpty()) { U.toast(this, "没有可测的密钥（先拉取模型）"); return; }

        sweeping = true;
        lastStructKey = null;
        render();
        final int[] agg = {0, 0, 0, 0};   // ok / warn / bad / timeout
        t0 = System.currentTimeMillis();
        lastSweepTotal = 0;
        lastSweepMs = 0;
        sweepTargets = targets.size();
        sweepIdx = 0;
        sweepCurrentModel = "";
        // 串行推进：一个密钥跑完再跑下一个
        ui.post(() -> sweepNext(targets, 0, agg));
    }

    /** 串行推进：每个密钥跑完再跑下一个，避免把网关打满 */
    private long t0 = 0;

    private void sweepNext(final List<ModelList.Item> targets, final int index, final int[] agg) {
        if (index >= targets.size()) {
            sweeping = false;
            sweepCurrentModel = "";
            sweepIdx = 0;
            sweepTargets = 0;
            lastSweepMs = Math.max(1, System.currentTimeMillis() - t0);
            lastSweepTotal = agg[0] + agg[1] + agg[2];
            lastSweepOk = agg[0];
            App.saveAsync();
            lastStructKey = null;
            render();
            U.toast(this, "全部测完：" + PingText.summary(agg[0], agg[1], agg[2], agg[3])
                    + " · " + lastSweepText());
            return;
        }
        final ModelList.Item it = targets.get(index);
        sweepIdx = index;
        sweepCurrentModel = "";
        sweepKeyStart = System.currentTimeMillis();
        final List<String> ms = ModelList.models(it.provider.id);
        it.key.sweepTotal = ms.size();
        it.key.sweepDone = 0;
        it.key.runningModel = "";
        lastStructKey = null;
        render();
        Engine.testModels(App.store, it.provider, java.util.Collections.singletonList(it.key), ms,
                App.store.settings, new Engine.Listener() {
                    @Override public void onKey(Model.Key key) {}
                    @Override public void onPing(Model.Ping ping) {
                        it.key.sweepDone++;
                        it.key.runningModel = ping.model == null ? "" : ping.model;
                        sweepCurrentModel = it.key.runningModel;
                        if (ping.status == Model.Key.ST_OK) agg[0]++;
                        else if (ping.status == Model.Key.ST_WARN) agg[1]++;
                        else {
                            agg[2]++;
                            if (ping.reason != null && ping.reason.contains("超时")) agg[3]++;
                        }
                        App.saveAsync();
                        lastStructKey = null;
                        render();
                    }
                    @Override public void onProgress(int d, int t) {}
                    @Override public void onFinish(Engine.Summary sum) {
                        it.key.sweepTotal = 0;
                        it.key.sweepDone = 0;
                        it.key.runningModel = "";
                        App.saveAsync();
                        ui.postDelayed(() -> sweepNext(targets, index + 1, agg), 150);
                    }
                });
    }

    /** 测试用：当前待清理的不可用密钥数 */
    public int unusableKeyCountForTest() { return cleanKeyCount(); }

    /** 测试用：打开数据体检面板 */
    public void openHealthCheckForTest() { healthCheckSheet(); }

    /** 测试用：当前残留条数 */
    public int orphanTotalForTest() {
        return App.store.orphanTotal();
    }

    /** 测试用：打开清空全部数据的确认框 */
    public void clearAllForTest() { clearEverythingConfirm(); }

    /** 测试用：执行一次数据体检清理 */
    public int sanitizeForTest() {
        int n = App.store.sanitize();
        App.saveAsync();
        lastStructKey = null;
        render();
        return n;
    }

    /** 测试用：打开某个站点的分组测速弹层 */
    public void openGroupProbeForTest() {
        LinkedHashMap<String, List<Model.Provider>> g = new LinkedHashMap<>();
        for (Model.Provider p : App.store.providers) {
            if (!isManualProvider(p)) continue;
            String host = (p.hostGroup == null || p.hostGroup.isEmpty()) ? SmartParser.hostOf(p.url) : p.hostGroup;
            g.computeIfAbsent(host, k -> new ArrayList<>()).add(p);
        }
        for (java.util.Map.Entry<String, List<Model.Provider>> e : g.entrySet()) {
            groupProbeSheet(e.getKey(), new ArrayList<>(e.getValue()));
            return;
        }
    }

    /** 测试用：不可用密钥里最旧的测速结论距今多久（小时，-1 = 从未测过） */
    public long staleHoursForTest() {
        long stale = 0;
        for (Model.Key k : unusableKeys()) {
            long age = k.checkedAt <= 0 ? Long.MAX_VALUE : System.currentTimeMillis() - k.checkedAt;
            if (age > stale) stale = age;
        }
        return stale == Long.MAX_VALUE ? -1 : stale / 3600_000L;
    }

    /** 测试用：打开清理确认框 */
    public void openCleanConfirmForTest() { cleanUnusableKeys(); }

    /** 测试用：打开排序弹层 */
    public void openSortSheetForTest() { sortSheet(); }

    /** 测试用：当前排序下标 */
    public int sortIndexForTest() { return sort; }

    /** 测试用：设置排序下标 */
    public void setSortForTest(int s) { sort = s; lastStructKey = null; render(); }

    /** 测试用：模拟一次拉取结果清单 */
    public void showPullResultsForTest(int ok, int fail) {
        List<String[]> rs = new ArrayList<>();
        for (int i = 0; i < ok; i++) rs.add(new String[]{"账号" + (i + 1) + "@site.com", "1", ""});
        for (int i = 0; i < fail; i++) rs.add(new String[]{"失败号" + (i + 1) + "@site.com", "0",
                "invalid email or password"});
        showPullResults(rs, false, ok, fail);
    }

    /** 测试用：首次引导卡是否存在 */
    public boolean firstRunVisibleForTest() { return firstRunCard() != null; }

    /** 测试用：搜索框计数文案 */
    public String searchCountForTest() {
        int total = 0, shown = 0;
        for (Model.Provider p : App.store.providers) {
            if (!isManualProvider(p)) continue;
            total++;
            if (matchesFilter(p) && providerMatchesQuery(p, keyQuery)) shown++;
        }
        if (total == 0) return "";
        return shown == total ? ("共 " + total) : (shown + "/" + total);
    }

    /** 测试用：打开帮助面板 */
    public void showHelpForTest() { showHelp(); }

    /** 测试用：打开账号卡长按面板（第一个账号） */
    public void openAccountQuickForTest() {
        if (App.store.accounts.isEmpty()) return;
        Model.Account a = App.store.accounts.get(0);
        Model.Provider p = null;
        for (Model.Provider pp : App.store.providers)
            if (a.id.equals(pp.accountId)) { p = pp; break; }
        accountQuickSheet(a, p == null ? "" : p.id);
    }

    /** 测试用：打开模型行长按面板（第一条） */
    public void openModelQuickForTest() {
        List<ModelList.Item> its = ModelList.items();
        if (!its.isEmpty()) modelQuickSheet(its.get(0));
    }

    /** 测试用：打开密钥行的长按快捷面板（取第一把密钥） */
    public void openKeyQuickForTest() {
        for (Model.Provider p : App.store.providers) {
            List<Model.Key> ks = App.store.keysOf(p.id);
            if (!ks.isEmpty()) { keyQuickSheet(p, ks.get(0)); return; }
        }
    }

    /** 测试用：设置导出排序开关 */
    public void setExportSortForTest(boolean on) {
        App.store.settings.exportSortBySpeed = on;
        lastStructKey = null;
        render();
    }

    /** 测试用：按当前导出范围生成排好序的行 */
    public List<Exporter.Row> exportRowsForTest() {
        List<Model.Provider> ps = new ArrayList<>(App.store.providers);
        java.util.HashSet<String> pickedValues = new java.util.HashSet<>();
        for (String id : exportPick) {
            Model.Key k = App.store.key(id);
            if (k != null) pickedValues.add(k.value);
        }
        List<Exporter.Row> rows = new ArrayList<>();
        for (Exporter.Row r0 : Exporter.rows(ps, App.store.keys,
                exportPick.isEmpty() && App.store.settings.exportOnlyOk, true)) {
            if (!exportPick.isEmpty() && !pickedValues.contains(r0.key)) continue;
            rows.add(r0);
        }
        if (App.store.settings.exportSortBySpeed) Exporter.sortBySpeed(rows);
        return rows;
    }

    /** 测试用：网关卡片原因标签文案 */
    public String reasonTagForTest(String providerId) {
        Model.Provider p = App.store.provider(providerId);
        if (p == null) return "";
        return worstReasonTag(App.store.keysOf(p.id));
    }

    /** 测试用：有问题的密钥数（非可用） */
    public int problemKeyCountForTest() {
        int n = 0;
        for (Model.Key k : App.store.keys) if (k.status != Model.Key.ST_OK) n++;
        return n;
    }

    /** 测试用：只重测失败的模型时会选中几把密钥 */
    public int retestFailedKeyCountForTest() {
        java.util.Set<String> keys = new java.util.HashSet<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Model.Ping pg : App.store.pings) {
            if (pg.status != Model.Key.ST_BAD) continue;
            if (pg.keyId == null || pg.model == null) continue;
            if (!seen.add(pg.providerId + "\u0000" + pg.model)) continue;
            keys.add(pg.keyId);
        }
        int n = 0;
        for (ModelList.Item it : ModelList.items()) if (keys.contains(it.key.id)) n++;
        return n;
    }

    /** 测试用：模拟「整轮测速进行中」的进度面板 */
    public void setSweepProgressForTest(int idx, int total, String model) {
        sweepKeyStart = System.currentTimeMillis();
        sweeping = true;
        sweepIdx = idx;
        sweepTargets = total;
        sweepCurrentModel = model == null ? "" : model;
        List<ModelList.Item> its = ModelList.items();
        if (!its.isEmpty()) {
            its.get(0).key.sweepTotal = 6;
            its.get(0).key.sweepDone = 2;
        }
        lastStructKey = null;
        render();
    }

    /** 测试用：结束模拟的测速进度 */
    public void clearSweepProgressForTest() {
        sweeping = false;
        sweepIdx = 0;
        sweepTargets = 0;
        sweepCurrentModel = "";
        for (ModelList.Item it : ModelList.items()) {
            it.key.sweepTotal = 0;
            it.key.sweepDone = 0;
        }
        lastSweepTotal = 9;
        lastSweepMs = 4200;
        lastSweepOk = 7;
        lastStructKey = null;
        render();
    }

    /** 测试用：导出页按当前范围会导出几把 */
    public int previewExportCountForTest() {
        java.util.LinkedHashSet<String> sel = new java.util.LinkedHashSet<>();
        for (Model.Provider p : App.store.providers) sel.add(p.id);
        return previewExportCount(sel);
    }

    /** 测试用：列出识别出的不可用模型 */
    public List<String[]> debugBadModels() {
        List<String[]> r = badModels();
        for (Model.Provider p : App.store.providers) {
            List<String> ms = ModelList.models(p.id);
            StringBuilder sb = new StringBuilder("p=" + p.id + " models=" + ms + " keysOk=");
            for (Model.Key k : App.store.keysOf(p.id))
                sb.append(k.id).append('(').append(k.status).append(',').append(k.enabled).append(") ");
            for (String m : ms) {
                StringBuilder row = new StringBuilder(" " + m + ":");
                for (Model.Key k : App.store.keysOf(p.id)) {
                    Model.Ping pg = ModelList.pingOf(p.id, m, k.id);
                    row.append(k.id).append('=').append(pg == null ? "none" : String.valueOf(pg.status)).append(',');
                }
                sb.append(row);
            }
            System.out.println("DBG3 " + sb);
        }
        return r;
    }

    /** 测试用：当前待清理的不可用模型数 */
    public int badModelCountForTest() { return badModels().size(); }

    /** 测试用：直接执行一次不可用密钥清理（跳过确认框） */
    public void cleanUnusableKeysForTest() {
        List<Model.Key> bad = unusableKeys();
        App.store.keys.removeAll(bad);
        App.store.invalidate();
        keyPick.clear();
        App.saveAsync();
        lastStructKey = null;
        render();
    }

    /** 测试用：直接执行一次不可用模型清理（跳过确认框） */
    public void cleanBadModelsForTest() {
        java.util.Map<String, List<String>> rm = new java.util.LinkedHashMap<>();
        for (String[] b : badModels()) {
            List<String> drop = rm.get(b[0]);
            if (drop == null) { drop = new ArrayList<>(); rm.put(b[0], drop); }
            drop.add(b[2]);
        }
        for (java.util.Map.Entry<String, List<String>> e : rm.entrySet())
            dropModels(e.getKey(), e.getValue());
        lastStructKey = null;
        render();
    }

    /** 测试用：设置密钥页搜索词 */
    public void searchKeysForTest(String q) { keyQuery = q == null ? "" : q; lastStructKey = null; render(); }

    /** 测试用：指定导出范围 */
    public void pickExportForTest(String[] ids) {
        exportPick.clear();
        for (String id : ids) exportPick.add(id);
        lastStructKey = null;
        render();
    }

    /** 测试用：打开「指定要导出的密钥」面板 */
    public void openExportScopeForTest() { exportScopeSheet(); }

    /** 测试用：清空导出范围 */
    public void clearExportPickForTest() { exportPick.clear(); lastStructKey = null; render(); }

    /** 测试用：直接生成导出内容（走和界面同一套筛选） */
    public String exportBodyForTest(String fmt) {
        List<Model.Provider> ps = new ArrayList<>(App.store.providers);
        java.util.HashSet<String> pickedValues = new java.util.HashSet<>();
        for (String id : exportPick) {
            Model.Key k = App.store.key(id);
            if (k != null) pickedValues.add(k.value);
        }
        List<Exporter.Row> rows = new ArrayList<>();
        for (Exporter.Row r0 : Exporter.rows(ps, App.store.keys, false, true)) {
            if (!exportPick.isEmpty() && !pickedValues.contains(r0.key)) continue;
            rows.add(r0);
        }
        return Exporter.build(fmt, rows);
    }

    /** 测试用：进入密钥批量勾选模式 */
    public void enterKeyPickForTest() { keyPickMode = true; lastStructKey = null; render(); }

    /** 测试用：退出批量模式 */
    public void exitKeyPickForTest() { keyPickMode = false; keyPick.clear(); lastStructKey = null; render(); }

    /** 测试用：勾选指定密钥 */
    public void pickKeysForTest(String[] ids) {
        keyPick.clear();
        for (String id : ids) keyPick.add(id);
        keyPickMode = true;
        lastStructKey = null;
        render();
    }

    /** 测试用：直接调批量动作 */
    public void bulkForTest(int action) { bulkKeys(action); }

    /** 测试用：折叠全部站点 */
    public void foldAllSitesForTest() {
        for (Model.Account a : App.store.accounts)
            foldedSites.add(a.origin().replaceFirst("^https?://", ""));
        lastStructKey = null;
        render();
    }

    /** 测试用：展开全部站点 */
    public void unfoldAllSitesForTest() { foldedSites.clear(); lastStructKey = null; render(); }

    /** 测试用：打开备份面板 */
    public void openBackupForTest() { backupSheet(); }

    /** 测试用：从 JSON 恢复（不经过文件选择器） */
    public void restoreFromJsonForTest(String json) { restoreFromJson(json); }

    /** 测试用：立即重绘（强制，不走结构指纹缓存） */
    public void renderNow() { lastStructKey = null; render(); }

    /** 测试用：展开账号页的「详细统计 / 余额走势」 */
    public void showMoreStatsForTest() { accountsMore = true; lastStructKey = null; render(); }

    /** 测试用：清空勾选并退出勾选模式 */
    public void clearPickedForTest() { picked.clear(); pickMode = false; lastStructKey = null; render(); }

    /** 测试用：切换页面（0 密钥 / 2 模型 / 4 账号 / 3 设置） */
    public void setPageForTest(int p) { setPage(p); }

    /** 模型页整体重绘 */
    private void fillModelsPage() {
        List<ModelList.Item> all = ModelList.items();
        final List<ModelList.Item> list2 = (mSearch.q != null && !mSearch.q.trim().isEmpty())
                ? modelItems() : all;

        // 搜索框固定放在列表第一个位置，且只创建一次（搜索时不重建，输入法不会被收起）
        View bar = ModelList.searchBar(this, mSearch, list2.size(), new ModelList.OnSearch() {
            @Override public void onQuery(String q) {
                if (q.equals(mSearch.q)) return;
                mSearch.q = q;
                mSearch.hitIndex = 0;
                rebuildSearchResults();
            }
            @Override public void onPrev() { jumpHit(-1); }
            @Override public void onNext() { jumpHit(1); }
        });
        // 只有还没挂上去时才挂；挂着就完全不动它（动了输入框就丢焦点）
        if (bar.getParent() == null) {
            list.addView(bar, 0, hpad(0, 10, 0, 10));
        }
        searchBarAttached = true;

        if (all.isEmpty()) {
            LinearLayout empty = U.group(this);
            empty.setPadding(U.dp(this, 16), U.dp(this, 26), U.dp(this, 16), U.dp(this, 26));
            empty.setGravity(Gravity.CENTER_HORIZONTAL);
            empty.addView(U.bold(this, "还没有密钥", 13f, U.TEXT2));
            empty.addView(U.tv(this, "导入或同步密钥后，这里会把所有密钥并列列出，点开就能测模型", 11.5f, U.faintText()),
                    hpad(0, 6, 0, 0));
            list.addView(empty, U.lpm(this, -1, -2, 10));
            return;
        }
        if (list2.isEmpty()) {
            list.addView(U.tv(this, "没有命中的密钥，换个关键词试试（支持备注 / 密钥片段 / 模型名）",
                    11.5f, U.faintText()), hpad(4, 10, 4, 10));
            return;
        }

        // ---------- 一键清理不可用模型（测出坏模型时才出现） ----------
        int badModelN = badModels().size();
        if (badModelN > 0) {
            LinearLayout cb = U.row(this);
            cb.setGravity(Gravity.CENTER_VERTICAL);
            cb.setBackground(U.rr(U.CARD, 12, this));
            cb.setPadding(U.dp(this, 13), U.dp(this, 9), U.dp(this, 10), U.dp(this, 9));
            cb.addView(U.tv(this, badModelN + " 个模型在所有可用密钥上都测不通", 11.5f, U.TEXT2),
                    new LinearLayout.LayoutParams(0, -2, 1f));
            TextView cbBtn = U.bold(this, "一键清理", 11.5f, U.BAD);
            cbBtn.setBackground(U.rr(U.CARD2, 9, this));
            cbBtn.setPadding(U.dp(this, 11), U.dp(this, 7), U.dp(this, 11), U.dp(this, 7));
            cbBtn.setClickable(true);
            cbBtn.setOnClickListener(v -> cleanBadModels());
            cb.addView(cbBtn);
            list.addView(cb, hpad(0, 6, 0, 6));
        }

        // ---------- 批量测速控制条：一键测速全部 / 勾选测 ----------
        list.addView(sweepBar(all), hpad(0, 4, 0, 6));

        // 汇总放在顶部：底部容易被右下角「导入」悬浮按钮压住
        int accN0 = 0;
        for (ModelList.Item it : all) if (it.fromAccount) accN0++;
        list.addView(U.tv(this, "共 " + all.size() + " 个密钥并列（手动 "
                + (all.size() - accN0) + " · 账号 " + accN0 + "）· 点开可拉取模型或测速",
                10.5f, U.faintText()), hpad(6, 0, 6, 8));

        int idx = 0;
        for (final ModelList.Item it : list2) {
            final boolean open = it.key.id.equals(openKeyId);
            final boolean isHit = list2.size() != all.size() || (mSearch.q != null && !mSearch.q.isEmpty());
            final boolean checked = picked.contains(it.key.id);
            View row = ModelList.row(this, it, open, mSearch.q, isHit, v -> {
                openKeyId = it.key.id.equals(openKeyId) ? null : it.key.id;
                lastStructKey = null;
                render();
            }, v -> testModelsForKey(it.provider, it.key, ModelList.models(it.provider.id)),
                    checked, v -> {
                if (checked) picked.remove(it.key.id); else picked.add(it.key.id);
                pickMode = true;
                lastStructKey = null;
                render();
            }, v -> { modelQuickSheet(it); return true; });
            if (it.key.id.equals(focusKeyId)) {
                scrollToList = idx;
                focusKeyId = null;
            }
            list.addView(row, U.lpm(this, -1, -2, 8));
            idx++;
        }

        // 模型路由组（虚拟模型名 + 故障切换）
        LinearLayout gcard = U.group(this);
        gcard.setBackgroundResource(R.drawable.bg_card);
        gcard.setPadding(U.dp(this, 14), U.dp(this, 12), U.dp(this, 14), U.dp(this, 12));
        LinearLayout gh = U.row(this);
        gh.setGravity(Gravity.CENTER_VERTICAL);
        gh.addView(U.bold(this, "模型路由组", 12.5f, U.TEXT), U.lp(0, -2, 1f));
        int gn = App.store.groups.size();
        gh.addView(U.chip(this, gn == 0 ? "未生成" : gn + " 组",
                gn == 0 ? U.TEXT2 : U.PRIMARY, gn == 0 ? U.CARD2 : U.ACCENT2));
        gcard.addView(gh);
        gcard.addView(U.tv(this, gn == 0
                        ? "把同名模型的多把密钥编成一组，主密钥失败时自动切到下一把"
                        : "同组主密钥失败即切换到下一把 · 客户端只填组名",
                11f, U.faintText()), U.lpm(this, -1, -2, 6));
        for (Model.RouteGroup g : App.store.groups) {
            if (!g.enabled) continue;
            LinearLayout gr = U.row(this);
            gr.setGravity(Gravity.CENTER_VERTICAL);
            gr.addView(U.mono(this, g.name, 11.5f, U.TEXT2), U.lp(0, -2, 1f));
            Model.Key gp = App.store.groupPrimary(g);
            int cand = App.store.groupKeys(g).size();
            gr.addView(U.tv(this, (gp == null ? "无可用" : "主 " + FmtExt.shortId(gp))
                    + " · " + cand + " 把", 10.5f, gp == null ? U.BAD : U.faintText()));
            gcard.addView(gr, U.lpm(this, -1, -2, 7));
        }
        TextView gbtn = U.tv(this, gn == 0 ? "生成路由组 ›" : "管理路由组 ›", 11.5f, U.PRIMARY);
        gbtn.setClickable(true);
        gbtn.setPadding(0, U.dp(this, 9), 0, 0);
        gbtn.setOnClickListener(v -> routeGroupsSheet());
        gcard.addView(gbtn);
        list.addView(gcard, U.lpm(this, -1, -2, 10));



        if (scrollToList >= 0) {
            final int target = scrollToList;
            scrollToList = -1;
            list.post(() -> {
                try {
                    View child = list.getChildAt(Math.min(target + 1, list.getChildCount() - 1));
                    if (child != null) {
                        android.view.ViewParent vp = list.getParent();
                        if (vp instanceof android.view.View) ((android.view.View) vp).scrollTo(0, child.getTop());
                    }
                } catch (Throwable ignored) {}
            });
        }
    }

    /** 搜索命中跳转：-1 上一个 / +1 下一个 */
    private void jumpHit(int dir) {
        List<ModelList.Item> hitItems = modelItems();
        if (hitItems.isEmpty()) { U.toast(this, "没有命中"); return; }
        int n = hitItems.size();
        mSearch.hitIndex = ((mSearch.hitIndex + dir) % n + n) % n;
        ModelList.Item it = hitItems.get(mSearch.hitIndex);
        openKeyId = it.key.id;
        focusKeyId = it.key.id;
        lastStructKey = null;
        render();
        U.toast(this, "第 " + (mSearch.hitIndex + 1) + " / " + n + " 个命中");
    }

    /**
     * 这个网关是否是「自己手动导入/新增」的（密钥页只认这种）。
     *
     * 账号同步出来的网关一律不算：accountId 非空，或者在旧版本同步时被标成 imported=false。
     * 更早的存档可能两个都没打上，启动时由 healAccountProviders() 按站点补 accountId。
     */
    private boolean isManualProvider(Model.Provider p) {
        if (p == null) return false;
        if (p.accountId != null && !p.accountId.isEmpty()) return false;
        return p.imported;
    }

    /**
     * 启动时修一遍历史数据：没有任何手动导入密钥的「空壳/纯同步网关」标回账号归属，
     * 避免老存档里同步出来的网关在密钥页冒充手动导入。
     */
    private void healAccountProviders() {
        boolean changed = false;
        for (Model.Provider p : App.store.providers) {
            if (p.accountId != null && !p.accountId.isEmpty()) continue;
            String host = SmartParser.hostOf(p.url);
            Model.Account owner = null;
            for (Model.Account a : App.store.accounts) {
                String ah = a.origin().replaceFirst("^https?://", "").replaceAll("/.*$", "");
                if (!ah.isEmpty() && ah.equalsIgnoreCase(host)) { owner = a; break; }
            }
            if (owner == null) continue;
            // 这个网关下的密钥全部是站点同步来的（remoteId 非空）→ 它其实是账号网关
            boolean allRemote = true;
            List<Model.Key> ks = App.store.keysOf(p.id);
            for (Model.Key k : ks) {
                if (k.remoteId == null || k.remoteId.isEmpty()) { allRemote = false; break; }
            }
            if (allRemote && !ks.isEmpty()) {
                p.accountId = owner.id;
                p.imported = false;
                changed = true;
            }
        }
        if (changed) App.saveAsync();
    }

    /** 当前列表结构指纹：变化才需要重建 View 树，否则只刷新文本/状态 */
    private String lastStructKey = null;

    /** 诊断计数：整表重建次数 / 增量刷新次数 */
    static int rebuildCount = 0, lightCount = 0;

    /** 状态圆点缓存：滚动/刷新时不再每帧 new GradientDrawable */
    private GradientDrawable[] dots;
    private int dotSizePx = -1;
    private int[] chipBg;

    private GradientDrawable dotFor(int st) {
        int ix = Math.min(4, Math.max(0, st));
        if (dots == null) dots = new GradientDrawable[5];
        if (dotSizePx < 0) dotSizePx = U.dp(this, 8);
        GradientDrawable d = dots[ix];
        if (d == null) {
            d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(U.statusColor(st));
            d.setSize(dotSizePx, dotSizePx);
            dots[ix] = d;
        }
        return d;
    }

    private int chipBgFor(int st) {
        if (chipBg == null) {
            chipBg = new int[5];
            chipBg[Model.Key.ST_UNKNOWN] = R.drawable.bg_chip_neutral;
            chipBg[Model.Key.ST_OK] = R.drawable.bg_chip_ok;
            chipBg[Model.Key.ST_WARN] = R.drawable.bg_chip_warn;
            chipBg[Model.Key.ST_BAD] = R.drawable.bg_chip_bad;
            chipBg[Model.Key.ST_RUNNING] = R.drawable.bg_chip_primary;
        }
        return chipBg[Math.min(4, Math.max(0, st))];
    }

    /** 已创建过的网关卡片（按 providerId 复用，避免每次筛选都重新 inflate） */
    private final java.util.HashMap<String, View> cardCache = new java.util.HashMap<>();

    private String structKey() {
        StringBuilder sb = new StringBuilder();
        sb.append(page).append('|').append(tab).append('|').append(filter).append('|')
          .append(sort).append('|').append(expandedId).append('|');
        // 智能提示的内容也要纳入指纹，否则提示变了列表却不重绘
        List<com.gw.app.ui.GovLogic.Tip> tips0 = GovView.tips();
        if (!tips0.isEmpty()) sb.append("tip:").append(tips0.get(0).title).append('|');
        // 账号卡片：展开态 + 当前页签 + 余额/错误都要进指纹，否则切页签不重绘
        for (Model.Account a : App.store.accounts) {
            sb.append("acc:").append(a.id).append(':').append(a.expanded ? 'o' : 'c')
              .append(':').append(a.tab).append(':').append(a.balance).append(':')
              .append(a.stayLoggedIn ? 'y' : 'n').append(a.autoSync ? 'y' : 'n')
              .append(':').append(a.lastError == null ? "" : a.lastError).append('|');
        }
        for (Model.Provider p : App.store.providers) {
            List<Model.Key> ks = App.store.keysOf(p.id);
            sb.append(p.id).append(':').append(p.name).append(',').append(p.url)
              .append(';').append(ks.size()).append(':');
            for (Model.Key k : ks) if (!k.enabled) sb.append(k.id).append(',');
            sb.append('|');
        }
        return sb.toString();
    }

    /** 展开卡片的内容是否已经填充（空 body 必须重建，否则会看到展开却没有行） */
    private String bodyFillKey() {
        if (expandedId == null) return "-";
        View card = cardCache.get(expandedId);
        if (card == null || card.getParent() == null) return "absent";
        LinearLayout body = card.findViewById(R.id.body);
        if (body == null) return "nobody";
        return (body.getVisibility() == View.VISIBLE ? "v" : "h") + body.getChildCount();
    }

    private void doRender() {
        int[] c = App.store.counts();
        int ok = c[1], warn = c[2], bad = c[3], untested = c[4], models = 0;
        for (List<String> l : App.store.models.values()) models += l.size();
        setBusyUi(busy);

        if (page == PAGE_EXPORT) {
            tvSummary.setText(Exporter.formats().size() + " 种格式 · 按用途分组，点一下即复制");
        } else if (page == PAGE_SETTINGS) {
            tvSummary.setText("并发 " + App.store.settings.concurrency + " · 超时 "
                    + App.store.settings.timeoutSec + "s");
        } else if (page == PAGE_ACCOUNTS) {
            tvSummary.setText(App.store.accounts.size() + " 个站点账号 · 登录后自动抓取密钥");
        } else if (page == PAGE_MODELS) {
            int accKeys = 0;
            for (Model.Provider p : App.store.providers)
                if (!isManualProvider(p)) accKeys += App.store.keysOf(p.id).size();
            int manKeys = App.store.keys.size() - accKeys;
            tvSummary.setText(App.store.keys.size() + " 个密钥并列 · 手动 " + manKeys
                    + " / 账号 " + accKeys);
            tvSummary.setContentDescription("模型页：全部密钥并列");
        } else {
            tvSummary.setContentDescription("点击检测全部密钥");
        int impProv = 0, impKeys = 0, impOk = 0;
        for (Model.Provider p : App.store.providers) {
            if (!isManualProvider(p)) continue;
            impProv++;
            for (Model.Key k : App.store.keysOf(p.id)) { impKeys++; if (k.status == Model.Key.ST_OK) impOk++; }
        }
        tvSummary.setText(impProv + " 个网关 · " + impOk + "/" + impKeys + " 密钥可用"
                    + (models > 0 ? " · " + models + " 模型" : ""));
        }

        if (page == PAGE_MODELS) {
            String mk = "models:" + mSearch.q + "|" + openKeyId + "|" + ModelList.fetchingKeyId + "|" + busy
                    + "|" + App.store.providers.size() + "|" + App.store.keys.size()
                    + "|" + App.store.pings.size() + "|" + modelStructKey();
            if (mk.equals(lastStructKey) && list.getChildCount() > 0) { lightRefresh(); return; }
            lastStructKey = mk;
            rebuildCount++;
            removeListKeepSearch();
            fillModelsPage();
            return;
        }

        if (page == PAGE_EXPORT || page == PAGE_SETTINGS || page == PAGE_ACCOUNTS
                || page == PAGE_GOV) {
            // 静态页：同一状态不重复重建
            String key = "page:" + page + (page == PAGE_ACCOUNTS
                    ? accountKey() + "|low:" + App.store.settings.lowBalance
                      + "|busy:" + pullAllBusy : "");
            if (key.equals(lastStructKey)) { lightRefresh(); return; }
            lastStructKey = key;
            rebuildCount++;
            list.removeAllViews();
            if (page == PAGE_EXPORT) fillExportPage();
            else if (page == PAGE_ACCOUNTS) fillAccountsPage();
            else if (page == PAGE_GOV) fillGovPage();
            else fillSettingsPage();
            return;
        }

        // 批量勾选模式：直接给一张扁平清单，不用先展开各个网关卡片
        if (keyPickMode) {
            String pk = "pick:|" + keyPick.size() + "|" + keyPick + "|" + busy
                    + "|" + App.store.keys.size() + "|" + App.store.providers.size();
            if (pk.equals(lastStructKey) && list.getChildCount() > 0) { lightRefresh(); return; }
            lastStructKey = pk;
            list.removeAllViews();
            list.addView(keysBulkBar(), U.lpm(this, -1, -2, 8));
            fillFlatKeyList();
            return;
        }

        // 数据页：结构没变（只是状态/延迟变了）就只更新已有 View，避免整树重建
        String sk = structKey() + "|" + (busy ? "b" : "-")
                + "|" + bodyFillKey();
        if (sk.equals(lastStructKey) && list.getChildCount() > 0) {
            lightRefresh();
            return;
        }
        lastStructKey = sk;

        // 清掉已删除网关的缓存卡片
        if (!cardCache.isEmpty()) {
            java.util.Iterator<String> it = cardCache.keySet().iterator();
            while (it.hasNext()) {
                String pid = it.next();
                if (App.store.provider(pid) == null) it.remove();
            }
        }

        LayoutInflater inf = LayoutInflater.from(this);

        if (App.store.providers.isEmpty()) {
            list.removeAllViews();
            list.addView(inf.inflate(R.layout.item_empty, list, false));
            return;
        }

        // 首屏智能提示：告诉你现在最该做什么（最优密钥 / 未测数量 / 失败数量）

        // 重建列表时保留已有卡片：先摘下来放一边，按下标顺序重新插入，
        // 这样能复用已测量好的 View，滚动时不会出现「整屏重建」的掉帧。
        for (int i = list.getChildCount() - 1; i >= 0; i--) {
            View row = list.getChildAt(i);
            if (row.findViewById(R.id.head) == null) list.removeViewAt(i);   // 标题/页脚/空状态每次重建
        }
        int insertAt = 0;

        // 按域名分组
        LinkedHashMap<String, List<Model.Provider>> groups = new LinkedHashMap<>();
        for (Model.Provider p : App.store.providers) {
            if (!isManualProvider(p)) continue;   // 账号同步的网关只在「账号」页，绝不混进密钥页
            String g = (p.hostGroup == null || p.hostGroup.isEmpty()) ? SmartParser.hostOf(p.url) : p.hostGroup;
            List<Model.Provider> l = groups.get(g);
            if (l == null) { l = new ArrayList<>(); groups.put(g, l); }
            l.add(p);
        }

        int shown = 0;
        list.addView(keysSearchBar(), Math.min(insertAt, list.getChildCount()));
        insertAt++;
        View firstRun = firstRunCard();
        if (firstRun != null && !keyPickMode) {
            list.addView(firstRun, Math.min(insertAt, list.getChildCount()));
            insertAt++;
        }
        final boolean guided = firstRun != null;
        if (cleanKeyCount() > 0 && !keyPickMode) {
            // 同样要插在 insertAt 处并让位，否则会被尾部清理当成残留删掉
            list.addView(cleanBanner(), Math.min(insertAt, list.getChildCount()));
            insertAt++;
        }
        View smart = guided ? null : smartBar();
        if (smart != null) {
            list.addView(smart, Math.min(insertAt, list.getChildCount()));
            insertAt++;
        }
        list.addView(keysBulkBar(), Math.min(insertAt, list.getChildCount()));
        insertAt++;
        int problemN = 0;
        for (Model.Key k : App.store.keys) if (k.status != Model.Key.ST_OK) problemN++;
        if (problemN > 0 && !guided) {
            // 只重测有问题的：全量测一轮太慢，绝大多数时候只有几把需要复核
            LinearLayout q = U.row(this);
            q.setGravity(Gravity.CENTER_VERTICAL);
            q.setPadding(U.dp(this, 4), 0, U.dp(this, 4), 0);
            q.addView(U.tv(this, problemN + " 把密钥没通过或没测过", 10.5f, U.faintText()),
                    new LinearLayout.LayoutParams(0, -2, 1f));
            TextView again = U.bold(this, "只重测这些", 11f, U.PRIMARY);
            again.setPadding(U.dp(this, 8), U.dp(this, 4), 0, U.dp(this, 4));
            again.setClickable(true);
            again.setOnClickListener(v -> reprobeProblemKeys());
            q.addView(again);
            list.addView(q, Math.min(insertAt, list.getChildCount()));
            insertAt++;
        }
        for (java.util.Map.Entry<String, List<Model.Provider>> e : groups.entrySet()) {
            List<Model.Provider> ps = new ArrayList<>(e.getValue());
            if (sort == 1) {
                java.util.Collections.sort(ps, (a, b2) -> Long.compare(avgLatency(a.id), avgLatency(b2.id)));
            } else if (sort == 2) {
                java.util.Collections.sort(ps, (a, b2) -> a.name.compareToIgnoreCase(b2.name));
            } else if (sort == 3) {
                // 剩余额度少的排前面：快用尽的先看见
                java.util.Collections.sort(ps, (a, b2) -> Double.compare(
                        remainingQuota(a.id), remainingQuota(b2.id)));
            } else if (sort == 4) {
                java.util.Collections.sort(ps, (a, b2) ->
                        App.store.keysOf(b2.id).size() - App.store.keysOf(a.id).size());
            }

            List<Model.Provider> visible = new ArrayList<>();
            for (Model.Provider p : ps)
                if (matchesFilter(p) && providerMatchesQuery(p, keyQuery)) visible.add(p);
            if (visible.isEmpty() && (filter != 0 || !keyQuery.isEmpty())) continue;

            if (groups.size() > 1) {
                View h = inf.inflate(R.layout.item_header, list, false);
                ((TextView) h.findViewById(R.id.tv_header)).setText(e.getKey().toUpperCase());
                TextView act = h.findViewById(R.id.tv_action);
                act.setText("全测");
                act.setOnClickListener(v -> groupProbeSheet(e.getKey(), new ArrayList<>(e.getValue())));
                    h.setLayoutParams(U.match());
                list.addView(h, insertAt++);
            }
            for (Model.Provider p : visible) {
                View card = providerCard(inf, p);
                // 已经在树里的视图必须先 detach 才能再 addView：
                // 直接 addView 一个已有父容器的 View 会触发 IllegalStateException（真机切排序时出现）。
                ViewParent vp = card.getParent();
                if (vp instanceof ViewGroup) ((ViewGroup) vp).removeView(card);
                list.addView(card, Math.min(insertAt, list.getChildCount()));
                insertAt++;
                shown++;
            }
        }

        if (shown == 0) {
            View h = inf.inflate(R.layout.item_header, list, false);
            ((TextView) h.findViewById(R.id.tv_header)).setText(
                    keyQuery.isEmpty() ? ("—— 没有符合筛选条件的网关 ——")
                            : ("—— 没有匹配「" + keyQuery + "」的网关 ——"));
            h.findViewById(R.id.tv_action).setVisibility(View.GONE);
            // 必须插在 insertAt 处：后面那段「清掉本轮没出现的旧卡片」会把尾部当残留删掉
            list.addView(h, Math.min(insertAt, list.getChildCount()));
            insertAt++;
        }

        // insertAt 之后的都是本轮没出现的旧卡片（被筛选或已删除）：移出树，缓存保留
        while (list.getChildCount() > insertAt) list.removeViewAt(list.getChildCount() - 1);
        refreshAllToggleTags();

        View footer = inf.inflate(R.layout.item_footer, list, false);
        footer.findViewById(R.id.btn_add_provider).setOnClickListener(v -> editProvider(null));
        // 底部留白由滚动容器统一提供（104dp），这里不再额外加
        list.addView(footer);
    }

    /**
     * 密钥页搜索条：按网关名 / 地址 / 备注 / 密钥片段筛网关卡片。
     * 输入是即时的，命中的网关卡片显示，没命中的整张隐藏。
     */
    private View keysSearchBar() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(U.rr(U.CARD, 12, this));
        box.setPadding(U.dp(this, 12), U.dp(this, 8), U.dp(this, 12), U.dp(this, 8));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(U.tv(this, "\u2315", 15f, U.faintText()));

        final EditText ed = DialogX.field(this, "搜索网关 / 地址 / 备注 / 密钥片段", keyQuery, false);
        ed.setSingleLine(true);
        ed.setTextSize(12f);
        ed.setMinHeight(U.dp(this, 34));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(0, -2, 1f);
        elp.leftMargin = U.dp(this, 6);
        row.addView(ed, elp);

        // 命中统计：让用户知道「是不是还有网关被筛掉了」
        int totalP = 0, shownP = 0;
        for (Model.Provider p : App.store.providers) {
            if (!isManualProvider(p)) continue;
            totalP++;
            if (matchesFilter(p) && providerMatchesQuery(p, keyQuery)) shownP++;
        }
        String cnt = totalP == 0 ? "" : (shownP == totalP ? ("共 " + totalP)
                : (shownP + "/" + totalP));
        final TextView count = U.tv(this, cnt, 10.5f,
                shownP == totalP ? U.faintText() : U.PRIMARY);
        count.setPadding(0, 0, U.dp(this, 4), 0);
        row.addView(count);
        final TextView clear = U.tv(this, "\u2715", 13f, U.faintText());
        clear.setPadding(U.dp(this, 8), U.dp(this, 2), U.dp(this, 4), U.dp(this, 2));
        clear.setVisibility(keyQuery.isEmpty() ? View.GONE : View.VISIBLE);
        clear.setOnClickListener(v -> {
            ed.setText("");
            keyQuery = "";
            lastStructKey = null;
            render();
        });
        row.addView(clear);
        box.addView(row);

        // 实时过滤：只在文字变化时重绘列表（输入框本身不重建，焦点不丢）
        ed.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) {
                String q = s == null ? "" : s.toString().trim();
                if (q.equals(keyQuery)) return;
                keyQuery = q;
                clear.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
                lastStructKey = null;
                render();
            }
        });
        return box;
    }

    /** 密钥页搜索：网关名 / 地址 / 任意密钥的备注或片段命中即算 */
    private boolean providerMatchesQuery(Model.Provider p, String q) {
        if (q == null || q.isEmpty()) return true;
        String s = q.toLowerCase(java.util.Locale.ROOT);
        if (p.name != null && p.name.toLowerCase(java.util.Locale.ROOT).contains(s)) return true;
        if (p.url != null && p.url.toLowerCase(java.util.Locale.ROOT).contains(s)) return true;
        for (Model.Key k : App.store.keysOf(p.id)) {
            if (k.note != null && k.note.toLowerCase(java.util.Locale.ROOT).contains(s)) return true;
            if (k.value != null && k.value.toLowerCase(java.util.Locale.ROOT).contains(s)) return true;
            if (k.groupName != null && k.groupName.toLowerCase(java.util.Locale.ROOT).contains(s)) return true;
        }
        return false;
    }

    /**
     * 密钥页的批量工具条：勾几把密钥，然后一次测速 / 启用 / 停用 / 删除 / 复制。
     * 不用长按、不用进菜单，直接在列表顶上操作。
     */
    /** 密钥页顶部的「一键清理」提示条：有不可用密钥时才出现，直接告诉你有几把 */
    private View cleanBanner() {
        final int n = cleanKeyCount();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBackground(U.rr(U.CARD, 12, this));
        box.setPadding(U.dp(this, 13), U.dp(this, 9), U.dp(this, 10), U.dp(this, 9));

        TextView txt = U.tv(this, n + " 把密钥已不可用 · 测不通 / 额度耗尽 / 过期", 11.5f, U.TEXT2);
        txt.setMaxLines(2);
        box.addView(txt, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView probeFirst = U.tv(this, "先测再清", 11f, U.TEXT2);
        probeFirst.setBackground(U.rr(U.CARD2, 9, this));
        probeFirst.setPadding(U.dp(this, 9), U.dp(this, 7), U.dp(this, 9), U.dp(this, 7));
        probeFirst.setClickable(true);
        probeFirst.setOnClickListener(v -> probeThenCleanKeys());
        box.addView(probeFirst);

        TextView btn = U.bold(this, "一键清理", 11.5f, U.BAD);
        btn.setBackground(U.rr(U.CARD2, 9, this));
        btn.setPadding(U.dp(this, 11), U.dp(this, 7), U.dp(this, 11), U.dp(this, 7));
        btn.setClickable(true);
        btn.setOnClickListener(v -> cleanUnusableKeys());
        LinearLayout.LayoutParams blp0 = new LinearLayout.LayoutParams(-2, -2);
        blp0.leftMargin = U.dp(this, 6);
        box.addView(btn, blp0);
        return box;
    }

    private View keysBulkBar() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(U.rr(U.CARD, 12, this));
        box.setPadding(U.dp(this, 12), U.dp(this, 10), U.dp(this, 12), U.dp(this, 10));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(U.bold(this, keyPickMode ? "批量操作" : "批量选择", 12.5f, U.TEXT),
                new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(U.tv(this, keyPick.isEmpty() ? "未选" : "已选 " + keyPick.size(),
                10.5f, keyPick.isEmpty() ? U.faintText() : U.PRIMARY));
        box.addView(head);
        if (keyPickMode) {
            box.addView(U.tv(this, "点每条密钥左侧的方框勾选；下面四个按钮直接作用在勾选的密钥上",
                    10.5f, U.faintText()), hpad(0, 4, 0, 0));
        }

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setWeightSum(4f);
        row.setPadding(0, U.dp(this, 9), 0, 0);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setWeightSum(4f);
        row2.setPadding(0, U.dp(this, 7), 0, 0);

        if (!keyPickMode) {
            row.setWeightSum(4.6f);
            TextView start = U.bold(this, "开始勾选", 12f, U.onPrimary());
            start.setGravity(Gravity.CENTER);
            start.setBackground(U.rr(U.PRIMARY, 10, this));
            start.setPadding(0, U.dp(this, 9), 0, U.dp(this, 9));
            start.setClickable(true);
            start.setOnClickListener(v -> {
                keyPickMode = true;
                lastStructKey = null;
                render();
            });
            start.setSingleLine(true);
            row.addView(start, new LinearLayout.LayoutParams(0, -2, 1.7f));
            TextView all = U.tv(this, "全选可用", 11.5f, U.PRIMARY);
            all.setSingleLine(true);
            all.setGravity(Gravity.CENTER);
            all.setBackground(U.rr(U.CARD2, 10, this));
            all.setPadding(0, U.dp(this, 9), 0, U.dp(this, 9));
            all.setClickable(true);
            all.setOnClickListener(v -> {
                keyPick.clear();
                for (Model.Provider p : App.store.providers) {
                    if (!isManualProvider(p)) continue;
                    for (Model.Key k : App.store.keysOf(p.id))
                        if (k.status == Model.Key.ST_OK) keyPick.add(k.id);
                }
                keyPickMode = true;
                lastStructKey = null;
                render();
                U.toast(this, "已选中 " + keyPick.size() + " 把可用密钥");
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1.4f);
            lp.leftMargin = U.dp(this, 8);
            row.addView(all, lp);
            TextView clean = U.tv(this, cleanKeyCount() == 0 ? "无不可用" : "清理 " + cleanKeyCount() + " 把",
                    11.5f, cleanKeyCount() == 0 ? U.faintText() : U.BAD);
            clean.setSingleLine(true);
            clean.setGravity(Gravity.CENTER);
            clean.setBackground(U.rr(U.CARD2, 10, this));
            clean.setPadding(0, U.dp(this, 9), 0, U.dp(this, 9));
            clean.setClickable(cleanKeyCount() > 0);
            clean.setOnClickListener(v -> cleanUnusableKeys());
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1.5f);
            clp.leftMargin = U.dp(this, 8);
            row.addView(clean, clp);
            TextView exit = U.tv(this, "退出勾选", 11.5f, U.TEXT2);
            exit.setGravity(Gravity.CENTER);
            exit.setBackground(U.rr(U.CARD2, 10, this));
            exit.setPadding(0, U.dp(this, 9), 0, U.dp(this, 9));
            exit.setClickable(true);
            exit.setVisibility(View.GONE);
            row.addView(exit, lp);
            box.addView(row);
            return box;
        }

        // 勾选模式：一排动作
        box.addView(row);
        box.addView(row2);
        TextView probe = bulkBtn("测速", U.onPrimary(), U.PRIMARY);
        probe.setOnClickListener(v -> bulkKeys(0));
        row.addView(probe, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView enable = bulkBtn("启用", U.PRIMARY, U.CARD2);
        enable.setOnClickListener(v -> bulkKeys(1));
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, -2, 1f);
        lp1.leftMargin = U.dp(this, 7);
        row.addView(enable, lp1);
        TextView disable = bulkBtn("停用", U.TEXT2, U.CARD2);
        disable.setOnClickListener(v -> bulkKeys(2));
        row.addView(disable, lp1);
        TextView clear = bulkBtn("清空", U.TEXT2, U.CARD2);
        clear.setOnClickListener(v -> { keyPick.clear(); lastStructKey = null; render(); });
        row.addView(clear, lp1);

        TextView copy = bulkBtn("复制全部密钥", U.PRIMARY, U.CARD2);
        copy.setOnClickListener(v -> bulkKeys(3));
        row2.addView(copy, new LinearLayout.LayoutParams(0, -2, 1.6f));
        TextView del = bulkBtn("删除", U.BAD, U.CARD2);
        del.setOnClickListener(v -> bulkKeys(4));
        row2.addView(del, lp1);
        TextView done = bulkBtn("完成", U.TEXT2, U.CARD2);
        done.setOnClickListener(v -> { keyPickMode = false; keyPick.clear(); lastStructKey = null; render(); });
        row2.addView(done, lp1);
        return box;
    }

    /** 批量模式下的扁平密钥清单：按网关分组标题 + 每行一个勾选框 */
    private void fillFlatKeyList() {
        int total = 0;
        for (Model.Provider p : App.store.providers) {
            if (!isManualProvider(p)) continue;
            List<Model.Key> ks = App.store.keysOf(p.id);
            if (ks.isEmpty()) continue;
            TextView h = U.tv(this, p.name + " · " + ks.size() + " 个", 10.5f, U.faintText());
            h.setLetterSpacing(0.05f);
            h.setPadding(U.dp(this, 6), U.dp(this, 10), U.dp(this, 6), U.dp(this, 4));
            list.addView(h);
            for (final Model.Key k : ks) {
                total++;
                final boolean picked = keyPick.contains(k.id);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(U.rr(picked ? U.ACCENT2 : U.CARD, 10,
                        picked ? U.PRIMARY : U.STROKE, this));
                row.setPadding(U.dp(this, 11), U.dp(this, 11), U.dp(this, 11), U.dp(this, 11));
                row.setClickable(true);
                row.setOnClickListener(v -> {
                    if (keyPick.contains(k.id)) keyPick.remove(k.id); else keyPick.add(k.id);
                    lastStructKey = null;
                    render();
                });

                TextView box = U.tv(this, picked ? "\u2713" : "", 12f,
                        picked ? U.onPrimary() : U.faintText());
                box.setGravity(Gravity.CENTER);
                box.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                box.setBackground(U.rr(picked ? U.PRIMARY : U.CARD2, 7,
                        picked ? U.PRIMARY : U.STROKE, this));
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        U.dp(this, 22), U.dp(this, 22));
                blp.rightMargin = U.dp(this, 10);
                row.addView(box, blp);

                LinearLayout mid = new LinearLayout(this);
                mid.setOrientation(LinearLayout.VERTICAL);
                TextView name = U.bold(this, k.note != null && !k.note.isEmpty()
                        ? k.note : k.shortValue(), 12f, U.TEXT);
                name.setMaxLines(1);
                name.setEllipsize(TextUtils.TruncateAt.END);
                mid.addView(name);
                mid.addView(U.tv(this, k.shortValue() + (k.enabled ? "" : " · 已停用"), 10f,
                        k.enabled ? U.faintText() : U.WARN));
                row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));

                row.addView(U.tv(this, U.statusText(k.status), 10f, U.statusColor(k.status)));
                list.addView(row, U.lpm(this, -1, -2, 6));
            }
        }
        if (total == 0) {
            list.addView(U.tv(this, "还没有手动导入的密钥，点右下「导入」加一批", 11.5f, U.faintText()),
                    U.lpm(this, -1, -2, 12));
        }
    }

    private TextView bulkBtn(String text, int color, int bg) {
        TextView t = U.bold(this, text, 11.5f, color);
        t.setGravity(Gravity.CENTER);
        t.setBackground(U.rr(bg, 10, this));
        t.setPadding(0, U.dp(this, 9), 0, U.dp(this, 9));
        t.setClickable(true);
        return t;
    }

    /** 批量动作：0 测速 / 1 启用 / 2 停用 / 3 复制 / 4 删除 */
    private void bulkKeys(int action) {
        if (keyPick.isEmpty()) { U.toast(this, "先勾选几把密钥"); return; }
        List<Model.Key> chosen = new ArrayList<>();
        for (String id : keyPick) {
            Model.Key k = App.store.key(id);
            if (k != null) chosen.add(k);
        }
        if (chosen.isEmpty()) { U.toast(this, "勾选的密钥已经不存在了"); return; }
        if (action == 0) {
            U.toast(this, "开始测速：" + chosen.size() + " 把密钥");
            Engine.probeKeys(App.store, chosen, App.store.settings, false, new Engine.Listener() {
                @Override public void onKey(Model.Key k) { App.saveAsync(); renderSoon(); }
                @Override public void onPing(Model.Ping p) {}
                @Override public void onProgress(int done, int total) {}
                @Override public void onFinish(Engine.Summary sum) {
                    App.saveAsync();
                    lastStructKey = null;
                    render();
                    U.toast(MainActivity.this, "测速完成：" + sum.ok + " 可用 / " + sum.total);
                }
            });
            return;
        }
        if (action == 1 || action == 2) {
            boolean on = action == 1;
            for (Model.Key k : chosen) k.setEnabled(on);
            App.saveAsync();
            lastStructKey = null;
            render();
            U.toast(this, (on ? "已启用 " : "已停用 ") + chosen.size() + " 把密钥");
            return;
        }
        if (action == 3) {
            StringBuilder sb = new StringBuilder();
            for (Model.Key k : chosen) {
                Model.Provider p = App.store.provider(k.providerId);
                sb.append(k.value)
                  .append(p == null || p.url == null ? "" : "  " + p.url)
                  .append('\n');
            }
            U.copy(this, sb.toString(), "已复制 " + chosen.size() + " 把密钥（含地址）");
            return;
        }
        // 删除：二次确认
        M3.danger(this, "删除 " + chosen.size() + " 把密钥？",
                "只从本机删除，不会动站点上的密钥。", "删除", () -> {
                    App.store.keys.removeAll(chosen);
                    App.store.invalidate();
                    keyPick.clear();
                    keyPickMode = false;
                    App.saveAsync();
                    lastStructKey = null;
                    render();
                    U.toast(this, "已删除");
                });
    }

    /** 待清理的不可用密钥（已停用的不算，避免误删用户主动关掉的） */
    private List<Model.Key> unusableKeys() {
        List<Model.Key> out = new ArrayList<>();
        for (Model.Key k : App.store.keys) if (isUnusable(k)) out.add(k);
        return out;
    }

    /**
     * 判断一把密钥是不是「不可用」：探测结论为不可用，或站点明确标记额度耗尽/过期。
     * 未检测（ST_UNKNOWN）不算——没测过不等于不能用。
     */
    private boolean isUnusable(Model.Key k) {
        if (!k.enabled) return false;
        if (k.status == Model.Key.ST_BAD) return true;
        String rs = k.remoteStatus == null ? "" : k.remoteStatus.toLowerCase(java.util.Locale.ROOT);
        return rs.contains("quota_exhausted") || rs.contains("expired") || rs.contains("disabled")
                || rs.contains("banned") || rs.contains("invalid");
    }

    private int cleanKeyCount() { return unusableKeys().size(); }

    /**
     * 「先测再清」：把所有密钥现测一遍，然后按最新结论算出不可用的，再让你确认清理。
     * 比直接信旧结论安全——旧结论可能是一个月前测的。
     */
    private void probeThenCleanKeys() {
        if (Engine.isRunning()) { U.toast(this, "已有任务在进行，稍等一下"); return; }
        final List<Model.Key> all = new ArrayList<>(App.store.keys);
        if (all.isEmpty()) { U.toast(this, "没有密钥可测"); return; }
        for (Model.Key k : all) k.status = Model.Key.ST_RUNNING;
        setBusy(true);
        tvRunTitle.setText("先测一遍，再清理");
        tvRunCount.setText("0/" + all.size());
        render();
        Engine.probeKeys(App.store, all, App.store.settings, false, new Engine.Listener() {
            @Override public void onKey(Model.Key k) { refreshForKey(k); }
            @Override public void onProgress(int done, int total) {
                ui.post(() -> {
                    progress.setProgress((int) (1000f * done / Math.max(1, total)));
                    tvRunCount.setText(done + "/" + total);
                });
            }
            @Override public void onPing(Model.Ping p) {}
            @Override public void onFinish(Engine.Summary sum) {
                App.saveAsync();
                final List<Model.Ping> pseudo = new ArrayList<>();
                for (Model.Key k : all) {
                    Model.Ping pp = new Model.Ping();
                    pp.status = k.status;
                    pp.reason = k.message;
                    pp.http = k.http;
                    pseudo.add(pp);
                }
                final int bad = unusableKeys().size();
                final String text = com.gw.app.ui.PingText.autoCleanSummary(
                        sum.total, sum.ok, sum.warn, sum.bad,
                        com.gw.app.ui.PingText.reasonHistogram(pseudo, Model.Key.ST_BAD));
                ui.post(() -> {
                    setBusy(false);
                    lastStructKey = null;
                    render();
                    if (unusableKeys().isEmpty()) {
                        U.toast(MainActivity.this, "测完：没有不可用的密钥，不用清理");
                        return;
                    }
                    M3.danger(MainActivity.this, "清理 " + unusableKeys().size() + " 把不可用密钥？",
                            text + "\n只从本机删除，不会动站点上的密钥。", "清理", () -> {
                                List<Model.Key> gone = unusableKeys();
                                App.store.keys.removeAll(gone);
                                App.store.invalidate();
                                keyPick.clear();
                                App.store.pings.removeIf(pg -> !hasKey(pg.keyId));
                                App.saveAsync();
                                lastStructKey = null;
                                render();
                                U.toast(MainActivity.this, "已清理 " + gone.size() + " 把");
                            });
                });
            }
        });
    }

    /** 一键清理不可用密钥：先说清楚删几把、哪些，确认后才删（只删本机记录） */
    private void cleanUnusableKeys() {
        final List<Model.Key> bad = unusableKeys();
        if (bad.isEmpty()) { U.toast(this, "没有不可用的密钥，很干净"); return; }
        StringBuilder who = new StringBuilder();
        int n = 0;
        for (Model.Key k : bad) {
            if (n++ >= 3) { who.append("…共 ").append(bad.size()).append(" 把"); break; }
            Model.Provider p = App.store.provider(k.providerId);
            who.append("· ").append(p == null ? "未知网关" : p.name).append(' ')
               .append(FmtExt.shortId(k)).append('\n');
        }
        long stale = 0;
        for (Model.Key k : bad) {
            long age = k.checkedAt <= 0 ? Long.MAX_VALUE : System.currentTimeMillis() - k.checkedAt;
            if (age > stale) stale = age;
        }
        String staleTip = stale == Long.MAX_VALUE ? "\n注意：其中有密钥从未测过，建议先「先测再清」。\n"
                : (stale > 24 * 3600_000L
                ? "\n注意：最近一次结论已经是 " + (stale / 3600_000L) + " 小时前，建议先「先测再清」。\n"
                : "");
        M3.danger(this, "清理 " + bad.size() + " 把不可用密钥？", staleTip + who.toString()
                + "这些密钥测出来的结论是不可用（或站点标记额度耗尽 / 过期）。"
                + "\n只从本机删除，不会动站点上的密钥。", "清理", () -> {
            App.store.keys.removeAll(bad);
            App.store.invalidate();
            keyPick.removeAll(collectIds(bad));
            App.store.pings.removeIf(pg -> !hasKey(pg.keyId));
            App.saveAsync();
            lastStructKey = null;
            render();
            U.toast(this, "已清理 " + bad.size() + " 把不可用密钥");
        });
    }

    private static List<String> collectIds(List<Model.Key> ks) {
        List<String> out = new ArrayList<>();
        for (Model.Key k : ks) out.add(k.id);
        return out;
    }

    private boolean hasKey(String keyId) { return App.store.key(keyId) != null; }

    /**
     * 卡片被复用到另一个网关后，点击回调里捕获的 id 会过期：统一用 tag 标记当前归属，
     * 保证「点表头展开 / 收起」永远作用于屏幕上这张卡片对应的网关。
     */
    private void refreshAllToggleTags() {
        for (int i = 0; i < list.getChildCount(); i++) {
            final View c = list.getChildAt(i);
            final View head = c.findViewById(R.id.head);
            if (head == null) continue;
            Object tag = head.getTag(R.id.tag_provider);
            if (tag == null) continue;
            final String pid = String.valueOf(tag);
            View.OnClickListener toggle = v -> {
                if (App.store.provider(pid) == null) return;
                expandedId = pid.equals(expandedId) ? null : pid;
                collapseNow(c);
                render();
            };
            head.setOnClickListener(toggle);
            View ex = c.findViewById(R.id.btn_expand);
            if (ex != null) ex.setOnClickListener(toggle);
        }
    }

    /** https://sub.omniai.cc/v1 → sub.omniai.cc/v1 */
    private String shortUrl(String url) {
        if (url == null) return "";
        String u = url.replaceFirst("^https?://", "");
        return u.endsWith("/") ? u.substring(0, u.length() - 1) : u;
    }

    private boolean matchesFilter(Model.Provider p) {
        if (filter == 0) return true;
        List<Model.Key> ks = App.store.keysOf(p.id);
        for (Model.Key k : ks) {
            if (filter == 1 && k.status == Model.Key.ST_OK) return true;
            if (filter == 2 && k.status == Model.Key.ST_WARN) return true;
            if (filter == 3 && k.status == Model.Key.ST_BAD) return true;
            if (filter == 4 && k.status == Model.Key.ST_UNKNOWN) return true;
        }
        return filter == 4 && ks.isEmpty();
    }

    /** 该网关下所有限额度密钥的剩余额度合计（没有额度返回 Double.MAX_VALUE，排到最后） */
    private double remainingQuota(String providerId) {
        double left = 0;
        boolean any = false;
        for (Model.Key k : App.store.keysOf(providerId)) {
            if (k.quota > 0) { left += Math.max(0, k.quota - Math.max(0, k.quotaUsed)); any = true; }
        }
        return any ? left : Double.MAX_VALUE;
    }

    private long avgLatency(String providerId) {
        long sum = 0;
        int n = 0;
        for (Model.Key k : App.store.keysOf(providerId)) {
            if (k.status == Model.Key.ST_OK && k.latency > 0) { sum += k.latency; n++; }
        }
        return n == 0 ? Long.MAX_VALUE : sum / n;
    }



    /* ================== 增量刷新（结构不变时） ================== */

    /**
     * 只更新已有 View 的文本/颜色，不重建 View 树。
     * 检测过程中每来一个结果就调用一次，避免整列表重建导致的卡顿。
     */
    private void lightRefresh() {
        lightCount++;
        if (page == PAGE_EXPORT || page == PAGE_SETTINGS || page == PAGE_ACCOUNTS) return;
        if (page == PAGE_MODELS) { lastStructKey = null; render(); return; }
        for (int i = 0; i < list.getChildCount(); i++) {
            View card = list.getChildAt(i);
            View head = card.findViewById(R.id.head);
            if (head == null) continue;
            String pid = (String) head.getTag(R.id.tag_provider);
            Model.Provider p = pid == null ? null : App.store.provider(pid);
            if (p == null) continue;
            List<Model.Key> ks = App.store.keysOf(p.id);

            int ok = 0;
            for (Model.Key k : ks) if (k.status == Model.Key.ST_OK) ok++;
            ((TextView) card.findViewById(R.id.tv_stat_ok)).setText(String.valueOf(ok));
            ((TextView) card.findViewById(R.id.tv_stat_ok)).setTextColor(ok > 0 ? U.OK : U.BAD);
            ((TextView) card.findViewById(R.id.tv_stat_total)).setText(
                    "/" + ks.size() + " · " + models(p.id).size() + " 模型");

            LinearLayout body = card.findViewById(R.id.body);
            if (body.getVisibility() != View.VISIBLE) continue;
            if (tab == TAB_KEYS) refreshKeyRows(body, p, ks);
            else refreshModelRows(body, p);
        }
    }

    private void refreshKeyRows(LinearLayout body, Model.Provider p, List<Model.Key> ks) {
        for (int j = 0; j < body.getChildCount(); j++) {
            View row = body.getChildAt(j);
            String kid = (String) row.getTag(R.id.tag_key);
            if (kid == null) continue;
            Model.Key k = null;
            for (Model.Key x : ks) if (x.id.equals(kid)) { k = x; break; }
            if (k == null) continue;
            updateKeyRow(row, p, k);
        }
    }

    private void refreshModelRows(LinearLayout body, Model.Provider p) {
        for (int j = 0; j < body.getChildCount(); j++) {
            View row = body.getChildAt(j);
            String model = (String) row.getTag(R.id.tag_model);
            if (model != null) updateModelRow(row, p, model);
        }
    }

    /* ================== 导出页 ================== */

    private void fillExportPage() {
        LayoutInflater inf = LayoutInflater.from(this);

        // ---------- 模板页也能一键测试（你要的「模板页一键测密钥」）----------
        LinearLayout testCard = U.group(this);
        testCard.setBackgroundResource(R.drawable.bg_card);
        testCard.setPadding(U.dp(this, 16), U.dp(this, 13), U.dp(this, 16), U.dp(this, 13));
        LinearLayout th = U.row(this);
        th.setGravity(Gravity.CENTER_VERTICAL);
        th.addView(U.bold(this, "导出前先测一遍", 13.5f, U.TEXT), U.lp(0, -2, 1f));
        int[] c0 = App.store.counts();
        th.addView(U.chip(this, c0[1] + " 可用 / " + App.store.keys.size(),
                c0[1] > 0 ? U.OK : U.faintText(), c0[1] > 0 ? U.OK_BG : U.CARD2));
        testCard.addView(th);
        testCard.addView(U.tv(this, "把所有密钥并行测一遍（只探活，不消耗额度），测完可用状态的密钥才会被导出。",
                11f, U.faintText()), U.lpm(this, -1, -2, 6));

        LinearLayout trow = U.row(this);
        trow.setWeightSum(2f);
        TextView testAll = U.bold(this, busy ? "测试中…" : "一键测试全部密钥", 12.5f, U.onPrimary());
        testAll.setGravity(Gravity.CENTER);
        testAll.setBackground(U.rr(U.PRIMARY, 12, this));
        testAll.setPadding(0, U.dp(this, 11), 0, U.dp(this, 11));
        testAll.setClickable(true);
        testAll.setOnClickListener(v -> probeAll(false));
        trow.addView(testAll, new LinearLayout.LayoutParams(0, -2, 1.25f));

        TextView testBad = U.tv(this, "只测未测的", 12f, U.PRIMARY);
        testBad.setGravity(Gravity.CENTER);
        testBad.setBackground(U.rr(U.CARD2, 12, this));
        testBad.setPadding(0, U.dp(this, 11), 0, U.dp(this, 11));
        testBad.setClickable(true);
        testBad.setOnClickListener(v -> probeAll(true));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        tlp.leftMargin = U.dp(this, 8);
        trow.addView(testBad, tlp);
        testCard.addView(trow, U.lpm(this, -1, -2, 10));

        TextView jump = U.tv(this, "看每个密钥的测速结果 ›", 11.5f, U.PRIMARY);
        jump.setClickable(true);
        jump.setPadding(0, U.dp(this, 9), 0, 0);
        jump.setOnClickListener(v -> setPage(PAGE_MODELS));
        testCard.addView(jump);
        list.addView(testCard, U.lpm(this, -1, -2, 8));

        LinearLayout card = U.col(this);
        card.setBackgroundResource(R.drawable.bg_card);
        card.setPadding(U.dp(this, 16), U.dp(this, 14), U.dp(this, 16), U.dp(this, 8));

        card.addView(U.bold(this, "导出模板", 13, U.TEXT));
        card.addView(U.tv(this, "选一个模板 → 复制 → 粘到对应客户端里就能用", 11f, U.faintText()),
                U.lpm(this, -1, -2, 4));
        final LinkedHashSet<String> selected = new LinkedHashSet<>();
        if (App.store.providers.isEmpty()) {
            card.addView(U.tv(this, "还没有网关，先在「密钥」页导入", 12, U.faintText()),
                    U.lpm(this, -1, -2, 8));
        }
        if (!App.store.providers.isEmpty()) card.addView(prefRow("只导出「可用」的密钥", App.store.settings.exportOnlyOk,
                (btn, on) -> App.store.settings.exportOnlyOk = on));
        for (final Model.Provider p : App.store.providers) {
            selected.add(p.id);
            int okN = 0;
            for (Model.Key k : App.store.keys)
                if (k.providerId.equals(p.id) && k.status == Model.Key.ST_OK) okN++;
            String label = p.name;
            String sub = okN + "/" + App.store.keysOf(p.id).size() + " 个密钥可用";
            card.addView(prefRowWithSub(label, sub, true, (btn, on) -> {
                if (on) selected.add(p.id); else selected.remove(p.id);
            }));
        }
        list.addView(card, U.lpm(this, -1, -2, 4));

        // ---------- 导出范围：默认按上面的网关，也可以只导指定几把 ----------
        LinearLayout scope = U.group(this);
        scope.setBackgroundResource(R.drawable.bg_card);
        scope.setPadding(U.dp(this, 16), U.dp(this, 13), U.dp(this, 16), U.dp(this, 13));
        LinearLayout sh2 = U.row(this);
        sh2.setGravity(Gravity.CENTER_VERTICAL);
        sh2.addView(U.bold(this, "导出范围", 13, U.TEXT), U.lp(0, -2, 1f));
        sh2.addView(U.chip(this, exportPick.isEmpty() ? "全部（按上面勾选）" : "指定 " + exportPick.size() + " 把",
                exportPick.isEmpty() ? U.faintText() : U.PRIMARY,
                exportPick.isEmpty() ? U.CARD2 : U.ACCENT2));
        scope.addView(sh2);
        scope.addView(U.tv(this, exportPick.isEmpty()
                        ? "现在会导出上面勾选网关里的密钥；想只导特定几把，点下面指定。"
                        : "只导出你指定的 " + exportPick.size() + " 把密钥，其余忽略。",
                11f, U.faintText()), U.lpm(this, -1, -2, 5));
        LinearLayout srow = U.row(this);
        srow.setWeightSum(2f);
        TextView pickBtn = U.bold(this, "指定要导出的密钥", 12f, U.PRIMARY);
        pickBtn.setGravity(Gravity.CENTER);
        pickBtn.setBackground(U.rr(U.CARD2, 10, this));
        pickBtn.setPadding(0, U.dp(this, 10), 0, U.dp(this, 10));
        pickBtn.setClickable(true);
        pickBtn.setOnClickListener(v -> exportScopeSheet());
        srow.addView(pickBtn, new LinearLayout.LayoutParams(0, -2, 1.3f));
        TextView reset = U.tv(this, "恢复为全部", 12f, U.faintText());
        reset.setGravity(Gravity.CENTER);
        reset.setBackground(U.rr(U.CARD2, 10, this));
        reset.setPadding(0, U.dp(this, 10), 0, U.dp(this, 10));
        reset.setClickable(true);
        reset.setOnClickListener(v -> {
            exportPick.clear();
            lastStructKey = null;
            render();
            U.toast(this, "已恢复为按网关勾选导出");
        });
        LinearLayout.LayoutParams rlp2 = new LinearLayout.LayoutParams(0, -2, 1f);
        rlp2.leftMargin = U.dp(this, 8);
        srow.addView(reset, rlp2);
        scope.addView(srow, U.lpm(this, -1, -2, 10));
        scope.addView(prefRow("按测速排序（快的在前）", App.store.settings.exportSortBySpeed,
                (btn2, on) -> {
                    App.store.settings.exportSortBySpeed = on;
                    App.saveAsync();
                    lastStructKey = null;
                    render();
                }), U.lpm(this, -1, -2, 4));
        scope.addView(U.tv(this, App.store.settings.exportSortBySpeed
                        ? "导出结果会按「可用 → 受限 → 未测 → 失效」再按延迟排序"
                        : "按导入顺序导出；打开后可用且延迟低的排在前面",
                10f, U.faintText()), U.lpm(this, -1, -2, 2));
        list.addView(scope, U.lpm(this, -1, -2, 8));

        int willExport = previewExportCount(selected);
        list.addView(U.section(this, "导出格式 · 点一下即复制（本次会导出 " + willExport + " 把）"),
                hpad(4, 22, 4, 0));
        if (willExport == 0) {
            list.addView(U.tv(this, "按现在的范围一把都导不出来：检查上面的网关开关、"
                    + "「只导出可用的密钥」，或者换个导出范围。", 11.5f, U.WARN),
                    hpad(4, 0, 4, 8));
        }

        String lastGroup = null;
        for (final Exporter.Fmt f : Exporter.formats()) {
            String g = Exporter.groupOf(f);
            if (!g.equals(lastGroup)) {
                lastGroup = g;
                list.addView(U.section(this, g), hpad(4, 14, 4, 0));
            }
            View row = inf.inflate(R.layout.item_format_row, list, false);
            ((TextView) row.findViewById(R.id.tv_title)).setText(f.title);
            ((TextView) row.findViewById(R.id.tv_desc)).setText(f.desc);
            ((TextView) row.findViewById(R.id.tv_lang)).setText(f.lang);
            row.setOnClickListener(v -> exportOne(f, selected));
            list.addView(row, U.lpm(this, -1, -2, 8));
        }

        // 备份入口统一：这里打开的就是设置页那一个备份面板，避免两套文案两套行为
        LinearLayout bar = U.row(this);
        TextView keep = U.bold(this, "整份备份 / 恢复", 13f, U.onPrimary());
        keep.setGravity(Gravity.CENTER);
        keep.setBackgroundResource(R.drawable.bg_filled);
        keep.setOnClickListener(v -> backupSheet());
        TextView copyJson = U.bold(this, "复制全部 JSON", 13f, U.PRIMARY);
        copyJson.setGravity(Gravity.CENTER);
        copyJson.setBackgroundResource(R.drawable.bg_btn_ghost);
        copyJson.setOnClickListener(v -> U.copy(this, App.store.toJsonString(), "已复制整份数据 JSON"));
        bar.addView(keep, U.lp(0, U.dp(this, 48), 1.3f));
        LinearLayout.LayoutParams shp = U.lp(0, U.dp(this, 48), 1f);
        shp.leftMargin = U.dp(this, 10);
        bar.addView(copyJson, shp);
        list.addView(bar, U.lpm(this, -1, -2, 20));

        list.addView(U.tv(this, "「整份备份 / 恢复」= 网关、密钥、账号、模型缓存、外观一起打包；"
                + "只想要密钥清单就用上面的格式。", 11.5f, U.faintText()), hpad(2, 12, 2, 0));
    }

    /** 按当前范围（网关勾选 + 可用筛选 + 指定密钥）算一下会导出几把 */
    private int previewExportCount(java.util.Set<String> selected) {
        List<Model.Provider> ps = new ArrayList<>();
        for (Model.Provider p : App.store.providers) if (selected.contains(p.id)) ps.add(p);
        java.util.HashSet<String> pickedValues = new java.util.HashSet<>();
        for (String id : exportPick) {
            Model.Key k = App.store.key(id);
            if (k != null) pickedValues.add(k.value);
        }
        int n = 0;
        for (Exporter.Row r : Exporter.rows(ps, App.store.keys,
                exportPick.isEmpty() && App.store.settings.exportOnlyOk, true)) {
            if (!exportPick.isEmpty() && !pickedValues.contains(r.key)) continue;
            n++;
        }
        return n;
    }

    /** 选择「只导出这几把密钥」：一个可勾选清单，带全选可用 / 清空 */
    private void exportScopeSheet() {
        M3.Sheet sh = M3.Sheet.build(this).title("指定要导出的密钥")
                .subtitle("勾上的才会进导出结果");
        LinearLayout body = U.col(this);
        body.setPadding(U.dp(this, 16), U.dp(this, 4), U.dp(this, 16), U.dp(this, 8));

        LinearLayout ops = U.row(this);
        TextView allOk = U.tv(this, "全选可用", 11.5f, U.PRIMARY);
        allOk.setGravity(Gravity.CENTER);
        allOk.setBackground(U.rr(U.CARD2, 9, this));
        allOk.setPadding(0, U.dp(this, 8), 0, U.dp(this, 8));
        allOk.setClickable(true);
        ops.addView(allOk, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView clear = U.tv(this, "清空", 11.5f, U.faintText());
        clear.setGravity(Gravity.CENTER);
        clear.setBackground(U.rr(U.CARD2, 9, this));
        clear.setPadding(0, U.dp(this, 8), 0, U.dp(this, 8));
        clear.setClickable(true);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
        clp.leftMargin = U.dp(this, 8);
        ops.addView(clear, clp);
        body.addView(ops, U.lpm(this, -1, -2, 6));

        final java.util.List<TextView> boxes = new ArrayList<>();
        final java.util.List<Model.Key> allKeys = new ArrayList<>();
        for (Model.Provider p : App.store.providers) {
            List<Model.Key> ks = App.store.keysOf(p.id);
            if (ks.isEmpty()) continue;
            body.addView(U.tv(this, p.name, 10.5f, U.faintText()), U.lpm(this, -1, -2, 10));
            for (final Model.Key k : ks) {
                allKeys.add(k);
                final boolean on0 = exportPick.contains(k.id);
                LinearLayout row = U.row(this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, U.dp(this, 7), 0, U.dp(this, 7));
                row.setClickable(true);
                final TextView box = U.tv(this, on0 ? "\u2713" : "", 12f,
                        on0 ? U.onPrimary() : U.faintText());
                box.setGravity(Gravity.CENTER);
                box.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                box.setBackground(U.rr(on0 ? U.PRIMARY : U.CARD2, 7,
                        on0 ? U.PRIMARY : U.STROKE, this));
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                        U.dp(this, 22), U.dp(this, 22));
                blp.rightMargin = U.dp(this, 10);
                row.addView(box, blp);
                boxes.add(box);
                LinearLayout mid = U.col(this);
                mid.addView(U.tv(this, k.note != null && !k.note.isEmpty() ? k.note : k.shortValue(),
                        12f, U.TEXT));
                mid.addView(U.tv(this, p.name + " · " + k.shortValue(), 10f, U.faintText()));
                row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));
                row.addView(U.tv(this, U.statusText(k.status), 10f, U.statusColor(k.status)));
                row.setOnClickListener(v -> {
                    boolean now = !exportPick.contains(k.id);
                    if (now) exportPick.add(k.id); else exportPick.remove(k.id);
                    box.setText(now ? "\u2713" : "");
                    box.setTextColor(now ? U.onPrimary() : U.faintText());
                    box.setBackground(U.rr(now ? U.PRIMARY : U.CARD2, 7,
                            now ? U.PRIMARY : U.STROKE, MainActivity.this));
                });
                body.addView(row);
            }
        }
        if (allKeys.isEmpty()) body.addView(U.tv(this, "还没有密钥", 11.5f, U.faintText()));

        allOk.setOnClickListener(v -> {
            exportPick.clear();
            for (int i = 0; i < allKeys.size(); i++) {
                Model.Key k = allKeys.get(i);
                if (k.status != Model.Key.ST_OK || !k.enabled) continue;
                exportPick.add(k.id);
                boxes.get(i).setText("\u2713");
                boxes.get(i).setTextColor(U.onPrimary());
                boxes.get(i).setBackground(U.rr(U.PRIMARY, 7, U.PRIMARY, this));
            }
            U.toast(this, "已选 " + exportPick.size() + " 把可用密钥");
        });
        clear.setOnClickListener(v -> {
            exportPick.clear();
            for (TextView b : boxes) {
                b.setText("");
                b.setTextColor(U.faintText());
                b.setBackground(U.rr(U.CARD2, 7, U.STROKE, this));
            }
        });

        sh.limitHeight().scrollBody(body);
        sh.actions("", null, "完成", () -> {
            sh.dismiss();
            lastStructKey = null;
            render();
        });
        sh.show();
    }

    private void exportOne(Exporter.Fmt f, java.util.Set<String> selected) {
        List<Model.Provider> ps = new ArrayList<>();
        for (Model.Provider p : App.store.providers) if (selected.contains(p.id)) ps.add(p);
        if (ps.isEmpty()) { U.toast(this, "请至少选择一个网关"); return; }
        List<Exporter.Row> rows = new ArrayList<>();
        boolean scopeKeys = !exportPick.isEmpty();
        // exportPick 里是密钥 id，Exporter.Row 里是值：先换成值的集合
        java.util.HashSet<String> pickedValues = new java.util.HashSet<>();
        if (scopeKeys) {
            for (String id : exportPick) {
                Model.Key k = App.store.key(id);
                if (k != null) pickedValues.add(k.value);
            }
        }
        for (Exporter.Row r0 : Exporter.rows(ps, App.store.keys,
                scopeKeys ? false : App.store.settings.exportOnlyOk, true)) {
            // 有勾选范围时就只导勾选的那几把
            if (scopeKeys && !pickedValues.contains(r0.key)) continue;
            rows.add(r0);
        }
        if (rows.isEmpty()) { U.toast(this, "没有可导出的密钥"); return; }
        if (App.store.settings.exportSortBySpeed) Exporter.sortBySpeed(rows);
        final String out = Exporter.build(f.id, rows);
        final String fname = "gateway-" + f.id + "." + (f.lang.equals("json") ? "json"
                : f.lang.equals("bash") ? "sh" : f.lang.equals("markdown") ? "md"
                : f.lang.equals("csv") ? "csv" : f.lang.equals("toml") ? "toml" : "txt");

        // 预览：等宽文本 + 复制 / 存文件
        TextView tv = U.mono(this, out, 11.5f, U.TEXT);
        tv.setTextIsSelectable(true);
        ScrollView sv = new ScrollView(this);
        sv.setBackground(U.rr(U.BG, 14, U.OUTLINE, this));
        sv.setPadding(U.dp(this, 12), U.dp(this, 12), U.dp(this, 12), U.dp(this, 12));
        android.widget.FrameLayout holder = new android.widget.FrameLayout(this);
        holder.addView(sv, new android.widget.FrameLayout.LayoutParams(-1, U.dp(this, 260)));
        sv.addView(tv, new ScrollView.LayoutParams(-1, -2));

        M3.Sheet sheet = M3.Sheet.build(this)
                .title(f.title)
                .subtitle(rows.size() + " 条 · " + f.lang + " · 可直接粘到 " + f.desc)
                .body(holder);
        sheet.actions("复制全部", () -> U.copy(this, out, "已复制 " + out.length() + " 字符"),
                "存成文件", () -> saveToFile(fname, out));
        sheet.show();
    }

    /* ================== 设置页 ================== */

    private void fillSettingsPage() {
        list.addView(U.section(this, "外观"), hpad(4, 6, 4, 0));
        LinearLayout g0 = U.group(this);
        g0.addView(actionRow("外观：" + themeSummary(), R.drawable.ic_visibility, false,
                () -> ToolsSheet.appearance(this, () -> {
                    lastStructKey = null;
                    applyThemeToWindow();
                    render();
                })));
        list.addView(g0, U.lpm(this, -1, -2, 8));

        list.addView(U.section(this, "检测"), hpad(4, 22, 4, 0));

        LinearLayout g1 = U.group(this);
        g1.addView(sliderRow("并发数", App.store.settings.concurrency, 1, 32, v -> {
            App.store.settings.concurrency = v;
            Engine.configure(v);
            App.saveAsync();
            tvSummary.setText("并发 " + v + " · 超时 " + App.store.settings.timeoutSec + "s");
        }));
        g1.addView(U.tv(this, "越大越快；网络不稳建议 6~10，稳定可拉到 24~32", 11.5f, U.faintText()),
                hpad(14, 0, 14, 14));
        list.addView(g1, U.lpm(this, -1, -2, 8));

        LinearLayout g2 = U.group(this);
        g2.addView(intRow("超时时间", App.store.settings.timeoutSec + " 秒",
                new int[]{3, 5, 6, 8, 10, 15, 20, 30, 45, 60},
                App.store.settings.timeoutSec, v -> {
                    App.store.settings.timeoutSec = v;
                    App.saveAsync();
                    tvSummary.setText("并发 " + App.store.settings.concurrency + " · 超时 " + v + "s");
                }));
        g2.addView(divider());
        g2.addView(prefRow("用 /models 快速探活", App.store.settings.probeModelsEndpoint,
                (b, on) -> { App.store.settings.probeModelsEndpoint = on; App.saveAsync(); }));
        g2.addView(divider());
        g2.addView(prefRow("导入后自动检测", App.store.settings.autoProbeOnImport,
                (b, on) -> { App.store.settings.autoProbeOnImport = on; App.saveAsync(); }));
        g2.addView(divider());
        g2.addView(actionRow("低余额提醒：" + (App.store.settings.lowBalance <= 0
                        ? "关闭" : money(App.store.settings.lowBalance) + " 以下提醒"),
                R.drawable.ic_account, App.store.settings.lowBalance > 0, this::editLowBalance));
        list.addView(g2, U.lpm(this, -1, -2, 12));

        list.addView(U.section(this, "治理与用量"), hpad(4, 22, 4, 0));
        LinearLayout gv = U.group(this);
        gv.addView(actionRow("用量治理（余额 / 签到 / 热力图）", R.drawable.ic_bolt, false,
                () -> setPage(PAGE_GOV)));
        gv.addView(divider());
        gv.addView(actionRow("客户端接入（网关地址与口令）", R.drawable.ic_open, false,
                () -> ToolsSheet.gateway(this)));
        gv.addView(divider());
        gv.addView(actionRow("隐私脱敏：" + maskSummary(), R.drawable.ic_key, false,
                () -> ToolsSheet.mask(this, () -> { lastStructKey = null; render(); })));
        gv.addView(divider());
        gv.addView(actionRow("用量上限：" + (App.store.settings.usageLimit <= 0 ? "关闭"
                        : Fmt.tok(App.store.settings.usageLimit)), R.drawable.ic_bolt, false,
                () -> ToolsSheet.usageLimit(this, () -> { lastStructKey = null; render(); })));
        list.addView(gv, U.lpm(this, -1, -2, 8));

        list.addView(U.section(this, "数据"), hpad(4, 22, 4, 0));
        LinearLayout g3 = U.group(this);
        g3.addView(actionRow("站点账号（自动抓取密钥）", R.drawable.ic_sync, false,
                () -> setPage(PAGE_ACCOUNTS)));
        g3.addView(divider());
        g3.addView(actionRow("共用 JS 脚本（适配站点接口）", R.drawable.ic_key,
                !App.store.settings.sharedScript.trim().isEmpty(), this::editSharedScript));
        g3.addView(divider());
        g3.addView(actionRow("备份全部数据（密钥 + 账号 + 设置）", R.drawable.ic_save, false,
                () -> backupSheet()));
        g3.addView(divider());
        g3.addView(actionRow("从备份文件恢复", R.drawable.ic_download, false,
                this::restorePickFile));
        g3.addView(divider());
        g3.addView(actionRow("从文件导入", R.drawable.ic_upload, false, this::openFilePicker));
        g3.addView(divider());
        g3.addView(actionRow("数据体检", healthSub(), R.drawable.ic_sort, false,
                this::healthCheckSheet));
        g3.addView(divider());
        g3.addView(actionRow("清空全部数据", "网关 / 密钥 / 模型 / 测速 / 账号 / 走势全部删除，不可撤销",
                R.drawable.ic_delete, true, this::clearEverythingConfirm));
        list.addView(g3, U.lpm(this, -1, -2, 8));

        list.addView(U.section(this, "关于"), hpad(4, 22, 4, 0));
        LinearLayout g4 = U.group(this);
        g4.addView(actionRow("使用指南", R.drawable.ic_help, false, this::showHelp));
        g4.addView(divider());
        g4.addView(actionRow("诊断日志", R.drawable.ic_create, false, () -> {
            String log = Crash.read();
            M3.message(this, "诊断日志",
                    Crash.deviceInfo() + "\n\n" + (log.isEmpty() ? "没有崩溃记录" : log), "复制");
        }));
        g4.addView(divider());
        g4.addView(actionRow("版本 " + BuildConfig.VERSION_NAME + " · 检查更新", R.drawable.ic_open, false,
                () -> U.copy(this, "https://github.com/yz8023/ApiGatewayTool/releases/latest", "已复制下载地址")));
        list.addView(g4, U.lpm(this, -1, -2, 8));
        list.addView(U.tv(this, "所有密钥只保存在本机，不会上传到任何服务器。", 11.5f, U.faintText()),
                hpad(6, 18, 6, 0));
    }

    /* ================== 治理页（用量 / 签到 / 切换 / 热力图 / 脱敏） ================== */

    /**
     * 首屏智能提示条：一句结论 + 一个能立刻执行的按钮。
     * 没有需要提醒的事就返回 null（不占地方）。
     */
    /**
     * 首次上手引导：有密钥、但一把都还没测过时，给一条三步路径。
     * 用户第一次打开 App 最常见的问题不是「功能在哪」，而是「我该先做什么」。
     */
    private View firstRunCard() {
        int total = 0, tested = 0;
        for (Model.Key k : App.store.keys) {
            total++;
            if (k.status != Model.Key.ST_UNKNOWN) tested++;
        }
        if (total == 0 || tested > 0) return null;

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(U.rr(U.CARD, 12, this));
        box.setPadding(U.dp(this, 14), U.dp(this, 12), U.dp(this, 14), U.dp(this, 12));

        LinearLayout h = U.row(this);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.addView(U.bold(this, "按这四步就能用起来", 12.5f, U.TEXT),
                new LinearLayout.LayoutParams(0, -2, 1f));
        h.addView(U.chip(this, "第一次使用", U.PRIMARY, U.ACCENT2));
        box.addView(h);

        String[][] steps = {
                {"1", "确认密钥在不在", "点右下角「导入」粘贴或选文件，同域名的会自动归组", "去导入"},
                {"2", "测一遍", "看看到底哪几把能直接用（只探活，不烧额度）", "一键测速"},
                {"3", "清掉失效的", "测完自动告诉你几把不可用，确认后一键清理", "先测再清"},
                {"4", "导出能用的", "选一个客户端格式，复制粘贴即可", "去导出"},
        };
        for (String[] st : steps) {
            LinearLayout row = U.row(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, U.dp(this, 9), 0, 0);
            TextView num = U.bold(this, st[0], 11f, U.onPrimary());
            num.setGravity(Gravity.CENTER);
            num.setBackground(U.rr(U.PRIMARY, 9, this));
            row.addView(num, new LinearLayout.LayoutParams(U.dp(this, 20), U.dp(this, 20)));
            LinearLayout mid = U.col(this);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, -2, 1f);
            mlp.leftMargin = U.dp(this, 10);
            mid.addView(U.bold(this, st[1], 12f, U.TEXT));
            mid.addView(U.tv(this, st[2], 10.5f, U.faintText()));
            row.addView(mid, mlp);
            TextView go = U.tv(this, st[3] + " ›", 11f, U.PRIMARY);
            go.setClickable(true);
            final int idx = Integer.parseInt(st[0]);
            go.setOnClickListener(v -> {
                if (idx == 1) openClipboardImport();
                else if (idx == 2) probeAll(false);
                else if (idx == 3) cleanUnusableKeys();
                else setPage(PAGE_EXPORT);
            });
            row.addView(go);
            box.addView(row);
        }
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.bottomMargin = U.dp(this, 10);
        box.setLayoutParams(blp);
        return box;
    }

    private View smartBar() {
        List<com.gw.app.ui.GovLogic.Tip> tips = GovView.tips();
        if (tips.isEmpty()) return null;
        com.gw.app.ui.GovLogic.Tip first = tips.get(0);
        if (first.level == 0) return null;     // 一切正常就不打扰

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        int bg = first.level >= 3 ? U.BAD_BG : (first.level == 2 ? U.WARN_BG : U.ACCENT2);
        int fg = first.level >= 3 ? U.BAD : (first.level == 2 ? U.WARN : U.PRIMARY);
        box.setBackground(U.rr(bg, 12, this));
        box.setPadding(U.dp(this, 12), U.dp(this, 10), U.dp(this, 12), U.dp(this, 10));
        box.addView(U.tv(this, "\u26a1", 12f, fg));
        TextView t = U.tv(this, first.title, 11.5f, first.level >= 2 ? U.TEXT : U.TEXT2);
        t.setMaxLines(3);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setLineSpacing(U.dp(this, 1), 1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.leftMargin = U.dp(this, 8);
        box.addView(t, lp);
        if (first.action != null && !first.action.isEmpty()) {
            TextView act = U.bold(this, first.action, 11.5f, fg);
            act.setPadding(U.dp(this, 8), U.dp(this, 4), 0, U.dp(this, 4));
            act.setClickable(true);
            act.setOnClickListener(v -> runTipAction(first.code));
            box.addView(act);
        }
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.bottomMargin = U.dp(this, 10);
        box.setLayoutParams(blp);
        return box;
    }

    /** 外观设置的摘要文案（设置页那一行） */
    private String themeSummary() {
        int m = App.store.settings.themeMode;
        String mode = m == 0 ? "跟随系统" : (m == 1 ? "深色" : "浅色");
        return mode + " · " + U.THEME_NAMES[Math.max(0, Math.min(3, App.store.settings.themeColor))];
    }

    /** 主题切换后：窗口背景/状态栏 + 底栏图标这些 XML 里的东西也要跟上 */
    private void applyThemeToWindow() {
        try {
            getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(U.BG));
            getWindow().setStatusBarColor(U.BG);
            getWindow().setNavigationBarColor(U.CARD);
            View decor = getWindow().getDecorView();
            int flags = decor.getSystemUiVisibility();
            if (U.LIGHT) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            else flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            decor.setSystemUiVisibility(flags);
            findViewById(R.id.nav_bar).setBackground(
                    new android.graphics.drawable.ColorDrawable(U.TAB_BG));
            int[] icons = {R.id.btn_help, R.id.btn_more, R.id.btn_sort, R.id.btn_reveal};
            for (int id : icons) {
                View ic = findViewById(id);
                if (ic instanceof ImageView) ((ImageView) ic).setImageTintList(
                        android.content.res.ColorStateList.valueOf(U.TEXT2));
            }
            updateNav();
        } catch (Throwable ignored) {}
    }

    private String maskSummary() {
        long m = App.store.maskMask();
        int on = 0;
        for (int i = 0; i < FmtExt.RULE_NAMES.length; i++) if (FmtExt.ruleOn(m, i)) on++;
        return on + " 条规则" + (FmtExt.validRegex(App.store.settings.maskRegex) ? " + 正则" : "");
    }

    private void fillGovPage() {
        GovView.fill(this, list, new GovView.Act() {
            public void runTip(int code) { runTipAction(code); }
            public void openCheckin() { openCheckinSheet(); }
            public void openFallback() { ToolsSheet.fallback(MainActivity.this); }
            public void openGateway() { ToolsSheet.gateway(MainActivity.this); }
            public void openMask() {
                ToolsSheet.mask(MainActivity.this, () -> { lastStructKey = null; render(); });
            }
            public void openUsageLimit() {
                ToolsSheet.usageLimit(MainActivity.this, () -> { lastStructKey = null; render(); });
            }
        });
        list.addView(button("返回设置", R.drawable.ic_settings, v -> setPage(PAGE_SETTINGS)),
                hpad(16, 14, 16, 24));
    }

    /**
     * 路由组面板：每个组显示主 / 备用密钥与切换情况，可一键检测主密钥、
     * 生成组、启用停用。所有改动只在本机，不影响站点。
     */
    private void routeGroupsSheet() {
        LinearLayout box = U.group(this);
        if (App.store.groups.isEmpty()) {
            box.addView(U.tv(this, "按网关把可用密钥编成一组：组名就是客户端要填的模型名，"
                    + "主密钥失败时自动切到下一把。", 11.5f, U.faintText()));
        }
        for (final Model.RouteGroup g : App.store.groups) {
            LinearLayout c = U.col(this);
            c.setPadding(U.dp(this, 12), U.dp(this, 11), U.dp(this, 12), U.dp(this, 11));
            c.setBackground(U.rr(U.CARD2, 12, this));
            LinearLayout h = U.row(this);
            h.setGravity(Gravity.CENTER_VERTICAL);
            h.addView(U.mono(this, g.name, 12.5f, U.TEXT), U.lp(0, -2, 1f));
            h.addView(U.chip(this, g.enabled ? "启用" : "停用",
                    g.enabled ? U.OK : U.faintText(), g.enabled ? U.OK_BG : U.CARD2));
            c.addView(h);

            List<Model.Key> ks = App.store.groupKeys(g);
            Model.Key main = App.store.groupPrimary(g);
            String line = main == null ? "没有可用密钥（全被停用或检测失败）"
                    : "主 " + GovView.keyLabel(main) + " · " + FmtExt.shortId(main)
                      + " · " + U.fmtMs(main.latency);
            c.addView(U.tv(this, line, 11f, main == null ? U.BAD : U.TEXT2), U.lpm(this, -1, -2, 6));
            StringBuilder alt = new StringBuilder();
            for (int i = 1; i < ks.size(); i++) {
                if (alt.length() > 0) alt.append(" · ");
                alt.append(i + 1).append(". ").append(FmtExt.shortId(ks.get(i)));
            }
            if (alt.length() > 0) {
                c.addView(U.tv(this, "备用顺序：" + alt, 10.5f, U.faintText()), U.lpm(this, -1, -2, 4));
            }
            if (!g.lastNote.isEmpty()) {
                c.addView(U.tv(this, g.lastNote, 10.5f, U.faintText()), U.lpm(this, -1, -2, 4));
            }

            LinearLayout ops = U.row(this);
            ops.setPadding(0, U.dp(this, 8), 0, 0);
            TextView test = U.tv(this, "检测主密钥", 11f, U.PRIMARY);
            test.setClickable(true);
            test.setOnClickListener(v -> {
                if (main != null) testModelsForKey(App.store.provider(main.providerId), main,
                        ModelList.models(main.providerId));
            });
            ops.addView(test, U.lp(0, -2, 1f));
            TextView tog = U.tv(this, g.enabled ? "停用此组" : "启用此组", 11f, U.TEXT2);
            tog.setClickable(true);
            tog.setOnClickListener(v -> {
                g.enabled = !g.enabled;
                App.saveAsync();
                lastStructKey = null;
                render();
                U.toast(this, g.enabled ? "已启用 " + g.name : "已停用 " + g.name);
            });
            ops.addView(tog);
            c.addView(ops);
            box.addView(c, U.lpm(this, -1, -2, 8));
        }

        M3.Sheet sh = M3.Sheet.build(this).limitHeight().title("模型路由组").scrollBody(box);
        if (App.store.groups.isEmpty()) {
            sh.actions("生成路由组", () -> {
                int n = App.store.seedGroups();
                App.saveAsync();
                sh.dismiss();
                lastStructKey = null;
                render();
                U.toast(this, n > 0 ? "已生成 " + n + " 个路由组" : "没有可编组的密钥");
            }, "关闭", sh::dismiss);
        } else {
            sh.actions("", null, "关闭", sh::dismiss);
        }
        sh.show();
    }

    /** 执行治理页的一条智能建议 */
    private void runTipAction(int code) {
        switch (code) {
            case GovView.ACT_PROBE:
                probeAll(true);
                break;
            case GovView.ACT_FETCH_MODELS:
                setPage(PAGE_MODELS);
                break;
            case GovView.ACT_PULL_ACCOUNTS:
                setPage(PAGE_ACCOUNTS);
                pullAllAccounts(false);
                break;
            case GovView.ACT_CHECKIN:
                openCheckinSheet();
                break;
            case GovView.ACT_SWITCH_KEY:
                Model.Key best = GovView.bestKey();
                if (best == null) { U.toast(this, "现在没有可用密钥"); return; }
                Model.Provider bp = App.store.provider(best.providerId);
                if (bp == null) { U.toast(this, "找不到这个网关"); return; }
                openKeyId = best.id;
                focusKeyId = best.id;
                setPage(PAGE_MODELS);
                U.toast(this, "已定位到最优密钥：" + GovView.keyLabel(best));
                break;
            case GovView.ACT_SET_LIMIT:
                ToolsSheet.usageLimit(this, () -> { lastStructKey = null; render(); });
                break;
            default:
                U.toast(this, "按提示操作即可");
        }
    }

    /** 签到面板 → 一键签到（串行，逐个账号） */
    private void openCheckinSheet() {
        ToolsSheet.checkin(this, new ToolsSheet.OnCheckin() {
            public void runAll() { runCheckins(null); }
            public void runOne(Model.Account a) { runCheckins(a); }
        });
    }

    private void runCheckins(final Model.Account only) {
        List<Model.Account> targets = new ArrayList<>();
        if (only != null) {
            targets.add(only);
        } else {
            for (Model.Account a : App.store.accounts) {
                if (a.checkin && !FmtExt.checkedToday(a.checkinDay)) targets.add(a);
            }
            if (targets.isEmpty()) {
                for (Model.Account a : App.store.accounts) if (a.checkin) targets.add(a);
            }
        }
        if (targets.isEmpty()) {
            U.toast(this, "没有启用签到的账号，先在面板里勾选");
            return;
        }
        U.toast(this, "开始签到 " + targets.size() + " 个账号…");
        new Thread(() -> {
            int ok = 0;
            StringBuilder err = new StringBuilder();
            for (int i = 0; i < targets.size(); i++) {
                Model.Account a = targets.get(i);
                boolean r = SiteSync.checkin(a);
                if (r) ok++;
                else err.append(a.label()).append("：").append(a.checkinStatus).append('\n');
                try { Thread.sleep(400); } catch (InterruptedException ignored) {}
            }
            final int okN = ok;
            final String errS = err.toString().trim();
            runOnUiThread(() -> {
                lastStructKey = null;
                render();
                U.toast(this, "签到完成 " + okN + "/" + targets.size());
                if (!errS.isEmpty()) {
                    M3.message(this, "部分账号签到失败", errS, "知道了");
                }
            });
        }).start();
    }

    /* ================== 账号页（站点登录 → 自动抓取密钥） ================== */

    /** 账号页的结构指纹：状态变了才重建 */
    private String accountKey() {
        StringBuilder sb = new StringBuilder();
        for (Model.Account a : App.store.accounts) {
            sb.append(a.id).append(':').append(a.email).append(':').append(a.keyCount)
              .append(':').append(a.lastError).append(':').append(a.syncedAt)
              .append(':').append(a.note).append(':').append(a.expanded)
              .append(':').append(a.balance).append(':').append(a.quotaLimit)
              .append(':').append(a.loggedIn())
              .append(':').append(a.scriptStatus).append(':').append(a.scriptAt)
              .append(':').append(a.autoSync)
              .append(':').append(a.statOk).append(':').append(a.statTotalTokens)
              .append(':').append(a.statInTokens).append(':').append(a.statOutTokens)
              .append(':').append(a.statCacheTokens).append(':').append(a.statRequests)
              .append(':').append(a.statTotalCost).append(':').append(a.statAvgLatency)
              .append(':').append(a.statAt)
              .append(':').append(a.statError)
              .append(':').append(a.balance).append(':').append(App.store.historyOf(a.id).size())
              .append('|');
            // 该账号下密钥的状态也要纳入，否则「可用 3 个」不会跟着检测结果变
            for (Model.Key k : App.store.keysOf(providerIdOf(a))) {
                sb.append(k.id).append(',').append(k.status).append(',')
                  .append(k.quota).append(',').append(k.quotaUsed).append(',')
                  .append(k.unlimited).append(',').append(k.createdAt).append(',')
                  .append(k.expiresAt).append(',').append(k.note).append(',')
                  .append(k.groupName).append(';');
            }
            sb.append('|');
        }
        return sb.toString();
    }

    private void fillAccountsPage() {
        LayoutInflater inf = LayoutInflater.from(this);

        View lowBanner = lowBalanceBanner();
        if (lowBanner != null) list.addView(lowBanner, U.lpm(this, -1, -2, 8));

        // 有账号时不再用大段说明占版面，只在第一次（没账号）时讲清楚
        if (App.store.accounts.isEmpty()) {
            LinearLayout intro = U.group(this);
            intro.setPadding(U.dp(this, 16), U.dp(this, 14), U.dp(this, 16), U.dp(this, 14));
            intro.addView(U.bold(this, "登录站点，自动抓取密钥", 13.5f, U.TEXT));
            intro.addView(U.tv(this, "填一次账号密码，App 会登录站点拉取该账号下的全部密钥（含备注、分组、启用状态），"
                    + "以后点「同步」就能拿到最新列表，不用再手动复制粘贴。同一站点可以挂多个账号，互不覆盖。",
                    11.5f, U.faintText()), hpad(0, 6, 0, 0));
            list.addView(intro, U.lpm(this, -1, -2, 4));
        }

        if (App.store.accounts.isEmpty()) {
            LinearLayout empty = U.group(this);
            empty.setPadding(U.dp(this, 16), U.dp(this, 22), U.dp(this, 16), U.dp(this, 22));
            empty.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            ImageView ic = new ImageView(this);
            ic.setImageResource(R.drawable.ic_sync);
            ic.setImageTintList(android.content.res.ColorStateList.valueOf(U.faintText()));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(U.dp(this, 34), U.dp(this, 34));
            ilp.bottomMargin = U.dp(this, 10);
            empty.addView(ic, ilp);
            TextView t = U.tv(this, "还没有站点账号", 13, U.TEXT2);
            t.setGravity(android.view.Gravity.CENTER);
            empty.addView(t);
            TextView t2 = U.tv(this, "每个账号一行独立配置，可以同时挂多个账号", 11.5f, U.faintText());
            t2.setGravity(android.view.Gravity.CENTER);
            empty.addView(t2, hpad(0, 6, 0, 0));
            empty.addView(button("添加账号", R.drawable.ic_add, v -> addAccountInline()), hpad(0, 14, 0, 0));
            list.addView(empty, U.lpm(this, -1, -2, 12));
            return;
        }

        list.addView(accountsDigest(), U.lpm(this, -1, -2, 10));
        list.addView(pullAllRow(), U.lpm(this, -1, -2, 8));
        if (accountsMore) {
            list.addView(accountsOverview(), U.lpm(this, -1, -2, 8));
            list.addView(balanceCard(), U.lpm(this, -1, -2, 8));
        }

        // 站点分类：同一站点的账号归在一起（站点标题 + 该类统计 + 账号卡片）
        LinkedHashMap<String, List<Model.Account>> bySite = new LinkedHashMap<>();
        for (Model.Account a : App.store.accounts) {
            String host = a.origin().replaceFirst("^https?://", "");
            List<Model.Account> l = bySite.get(host);
            if (l == null) { l = new ArrayList<>(); bySite.put(host, l); }
            l.add(a);
        }
        for (final java.util.Map.Entry<String, List<Model.Account>> e : bySite.entrySet()) {
            final boolean folded = foldedSites.contains(e.getKey());
            list.addView(siteHeader(e.getKey(), e.getValue(), folded), U.lpm(this, -1, -2, 14));
            if (folded) continue;
            for (final Model.Account a : e.getValue()) {
                list.addView(accountCard(inf, a), U.lpm(this, -1, -2, 8));
            }
        }
        LinearLayout addRow = U.group(this);
        addRow.addView(actionRow("再加一个账号", R.drawable.ic_add, false, this::addAccountInline));
        list.addView(addRow, U.lpm(this, -1, -2, 10));

        LinearLayout tips = U.group(this);
        tips.setPadding(U.dp(this, 16), U.dp(this, 13), U.dp(this, 16), U.dp(this, 13));
        tips.addView(U.tv(this, "· 密码只保存在本机（和密钥同一个文件），用于令牌过期后自动重新登录\n"
                + "· 站点上删除的密钥，下次同步会从本机一并移除；手动导入的密钥不受影响\n"
                + "· 同步只读取，不会修改站点上的任何设置", 11.5f, U.faintText()));
        list.addView(tips, hpad(0, 14, 0, 0));
    }

    /* ================== 账号页数据统计 ================== */

    /** 汇总所有账号的统计（只累加真的取到数据的账号） */
    private final class Total {
        long tokens, in, out, cache, reqs;
        double cost, todayCost, latSum;
        int latN, accOk, accTotal, keyTotal, keyOk, unlimited;
        boolean any;
    }

    private Total totals() {
        Total t = new Total();
        for (Model.Account a : App.store.accounts) {
            t.accTotal++;
            if (a.loggedIn()) t.accOk++;
            if (a.statOk) {
                t.any = true;
                if (a.statTotalTokens > 0) t.tokens += a.statTotalTokens;
                if (a.statInTokens > 0) t.in += a.statInTokens;
                if (a.statOutTokens > 0) t.out += a.statOutTokens;
                if (a.statCacheTokens > 0) t.cache += a.statCacheTokens;
                if (a.statRequests > 0) t.reqs += a.statRequests;
                if (a.statTotalCost >= 0) t.cost += a.statTotalCost;
                if (a.statTodayCost > 0) t.todayCost += a.statTodayCost;
                if (a.statAvgLatency >= 0) { t.latSum += a.statAvgLatency; t.latN++; }
            }
            for (Model.Key k : App.store.keysOf(providerIdOf(a))) {
                t.keyTotal++;
                if (k.status == Model.Key.ST_OK) t.keyOk++;
                if (k.unlimited || k.quota <= 0) t.unlimited++;
            }
        }
        if (t.tokens == 0 && t.in == 0 && t.out == 0) t.any = false;
        return t;
    }

    /** 余额统计卡：各账号余额合计 + 走势图（自绘） */
    private View balanceCard() {
        double total = 0;
        int withBal = 0, unlimitedQuota = 0;
        double quota = 0, used = 0;
        List<Model.BalancePoint> all = new ArrayList<>();
        for (Model.Account a : App.store.accounts) {
            if (a.balance >= 0) { total += a.balance; withBal++; }
            if (a.quotaLimit > 0) { quota += a.quotaLimit; used += Math.max(0, a.quotaUsed); }
            else if (a.statOk || a.balance >= 0) unlimitedQuota++;
            all.addAll(App.store.historyOf(a.id));
        }
        all.sort((x, y) -> Long.compare(x.at, y.at));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(U.rr(U.CARD, 12, this));
        box.setPadding(U.dp(this, 12), U.dp(this, 11), U.dp(this, 12), U.dp(this, 12));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = U.bold(this, "余额统计", 12.5f, U.TEXT);
        t.setMaxLines(1);
        head.addView(t, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView sub = U.tv(this, withBal == 0 ? "还没有余额数据"
                : (all.size() >= 2 ? "最近 " + App.ts(all.get(all.size() - 1).at) + " 记录" : "累计 " + withBal + " 个账号"),
                9.5f, U.faintText());
        sub.setMaxLines(1);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setGravity(Gravity.END);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        slp.leftMargin = U.dp(this, 8);
        head.addView(sub, slp);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.bottomMargin = U.dp(this, 8);
        box.addView(head, hlp);

        // 大数字：余额合计 + 额度合计
        View[] cells = new View[]{
                Metrics.box(this, "余额合计", withBal == 0 ? "—" : Metrics.money(total),
                        withBal == 0 ? "同步后自动获取" : withBal + " 个账号有余额", U.OK),
                Metrics.box(this, "额度合计",
                        quota > 0 ? Metrics.money(Math.max(0, quota - used)) + " / " + Metrics.money(quota)
                                : (unlimitedQuota > 0 ? unlimitedQuota + " 个不限量" : "—"),
                        quota > 0 ? "剩余 / 总额" : null, U.PRIMARY),
        };
        box.addView(Metrics.grid(this, cells));

        com.gw.app.ui.Sparkline chart =
                com.gw.app.ui.Sparkline.of(this, all, 96)
                        .markChanges(0.5)
                        .emptyText("再同步几次（或点下面的「一键拉取」）就会有余额走势");
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, U.dp(this, 96));
        clp.topMargin = U.dp(this, 10);
        box.addView(chart, clp);
        // 图例：绿色 ↑ 是余额增加，红色 ↓ 是消耗；阈值说明写清楚，避免误读成告警
        box.addView(U.tv(this, "图上标注＝相邻两次同步的余额变化（超过 $0.5 才标）", 10f, U.faintText()),
                U.lpm(this, -1, -2, 6));
        return box;
    }

    /** 「一键拉取」：串行拉取所有账号的余额、额度、密钥与统计 */
    private View pullAllRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setWeightSum(2f);

        TextView all = U.bold(this, pullAllBusy ? "拉取中…" : "一键拉取全部", 12.5f, U.onPrimary());
        all.setGravity(Gravity.CENTER);
        all.setBackground(U.rr(U.PRIMARY, 12, this));
        all.setPadding(0, U.dp(this, 11), 0, U.dp(this, 11));
        all.setClickable(true);
        all.setOnClickListener(v -> pullAllAccounts(false));
        row.addView(all, new LinearLayout.LayoutParams(0, -2, 1.15f));

        TextView only = U.tv(this, "只拉余额/额度", 12f, U.PRIMARY);
        only.setGravity(Gravity.CENTER);
        only.setBackground(U.rr(U.CARD2, 12, this));
        only.setPadding(0, U.dp(this, 11), 0, U.dp(this, 11));
        only.setClickable(true);
        only.setOnClickListener(v -> pullAllAccounts(true));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.leftMargin = U.dp(this, 8);
        row.addView(only, lp);
        return row;
    }

    private boolean pullAllBusy = false;

    /**
     * 一键拉取所有账号。
     * @param lightOnly true = 只拉余额/额度（快），false = 连密钥与统计一起拉
     */
    private void pullAllAccounts(final boolean lightOnly) {
        if (pullAllBusy) { U.toast(this, "正在拉取中…"); return; }
        if (App.store.accounts.isEmpty()) { U.toast(this, "还没有站点账号"); return; }
        pullAllBusy = true;
        lastStructKey = null;
        render();
        final int n = App.store.accounts.size();
        U.toast(this, "开始拉取 " + n + " 个账号" + (lightOnly ? "的余额/额度…" : "（含密钥与统计）…"));
        new Thread(() -> {
            int ok = 0, fail = 0;
            StringBuilder errs = new StringBuilder();
            // 逐账号结果，最后一次性给出清单（一句 toast 看不出是谁失败）
            final List<String[]> results = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                Model.Account a = App.store.accounts.get(i);
                try {
                    boolean got;
                    String why = "";
                    if (lightOnly) {
                        got = SiteSync.fetchBalance(a);
                        if (got) App.store.recordBalance(a);
                        else why = "余额没取到（登录态可能过期）";
                    } else {
                        SiteSync.Result r = SiteSync.sync(App.store, a);
                        got = r != null && r.ok;
                        if (!got) why = r == null ? "没有返回结果" : (r.error == null ? "同步失败" : r.error);
                        if (!got) errs.append(a.label()).append("：").append(why).append('\n');
                    }
                    if (got) ok++; else fail++;
                    results.add(new String[]{a.label(), got ? "1" : "0", why});
                } catch (Exception e) {
                    fail++;
                    String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                    errs.append(a.label()).append("：").append(msg).append('\n');
                    results.add(new String[]{a.label(), "0", msg});
                }
                App.saveAsync();
                final int done = i + 1;
                runOnUiThread(() -> {
                    lastStructKey = null;
                    render();
                    U.toast(this, "已拉取 " + done + " / " + n);
                });
                if (i < n - 1) {
                    try { Thread.sleep(500); } catch (InterruptedException ignored) {}
                }
            }
            final int fok = ok, ffail = fail;
            final String ferr = errs.toString();
            runOnUiThread(() -> {
                pullAllBusy = false;
                lastStructKey = null;
                render();
                showPullResults(results, lightOnly, fok, ffail);
            });
        }, "pull-all").start();
    }

    /** 单个账号：拉余额 + 额度 + 统计（不动密钥） */
    private void pullOneAccount(final Model.Account a) {
        U.toast(this, "正在拉取 " + a.label() + " …");
        new Thread(() -> {
            boolean bal = false;
            try { bal = SiteSync.fetchBalance(a); } catch (Exception ignored) {}
            if (bal) App.store.recordBalance(a);
            boolean stat = false;
            try { stat = SiteSync.fetchUsageStats(a); } catch (Exception ignored) {}
            final boolean fb = bal, fs = stat;
            App.saveAsync();
            runOnUiThread(() -> {
                lastStructKey = null;
                render();
                U.toast(this, (fb ? "余额 " + money(a.balance) : "余额没取到")
                        + " · " + (fs ? "统计已更新" : "统计未取到"));
            });
        }, "pull-one").start();
    }

    /** 拉取失败原因（哪些账号没取到） */
    /**
     * 拉取结果清单：每个账号一行「✓ 成功 / ✗ 原因」。
     * 比一句「成功 2 · 失败 1」有用得多——能直接看出是哪个号、为什么。
     */
    private void showPullResults(List<String[]> results, boolean lightOnly, int ok, int fail) {
        LinearLayout body = U.col(this);
        body.setPadding(U.dp(this, 14), U.dp(this, 2), U.dp(this, 14), U.dp(this, 6));
        body.addView(U.tv(this, (lightOnly ? "只拉余额/额度" : "含密钥与统计")
                + " · 成功 " + ok + " / 共 " + results.size(), 11f,
                fail == 0 ? U.OK : U.WARN), U.lpm(this, -1, -2, 6));
        for (String[] r : results) {
            boolean good = "1".equals(r[1]);
            LinearLayout row = U.row(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, U.dp(this, 7), 0, U.dp(this, 7));
            row.addView(U.tv(this, good ? "\u2713" : "\u2715", 12f, good ? U.OK : U.BAD));
            LinearLayout mid = U.col(this);
            mid.addView(U.tv(this, r[0], 12f, U.TEXT));
            if (!good && r[2] != null && !r[2].isEmpty())
                mid.addView(U.tv(this, shortText(r[2], 46), 10.5f, U.BAD));
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, -2, 1f);
            mlp.leftMargin = U.dp(this, 9);
            row.addView(mid, mlp);
            body.addView(row);
        }
        if (fail > 0) {
            body.addView(U.tv(this, "失败的账号多半是登录态过期：展开账号 → 「设置」页签 → 保存并同步，重新登录即可。",
                    10.5f, U.faintText()), U.lpm(this, -1, -2, 8));
        }
        M3.Sheet sh = M3.Sheet.build(this).title(fail == 0 ? "全部拉取成功" : "拉取结果")
                .subtitle(fail == 0 ? "数据已更新" : (fail + " 个账号没成功"))
                .scrollBody(body);
        sh.actions("知道了", sh::dismiss, null, null);
        sh.show();
    }

    private void showPullErrors(String errs) {
        TextView tv = U.tv(this, errs, 11f, U.TEXT2);
        tv.setLineSpacing(U.dp(this, 2), 1f);
        android.widget.ScrollView sc = new android.widget.ScrollView(this);
        sc.addView(tv);
        M3.Sheet sh = M3.Sheet.build(this).title("这些账号没拉取成功")
                .subtitle("多半是登录态过期，展开账号点「保存并同步」重新登录即可")
                .body(sc);
        sh.actions("知道了", sh::dismiss, "", null);
        sh.show();
    }

    /** 站点分类标题：站点域名 + 该站点的账号数 / 密钥数 / Token 合计 */
    private View siteHeader(final String host, List<Model.Account> accs) {
        return siteHeader(host, accs, false);
    }

    private View siteHeader(final String host, List<Model.Account> accs, final boolean folded) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(U.dp(this, 4), 0, U.dp(this, 4), 0);
        box.setClickable(true);
        box.setOnClickListener(v -> {
            if (folded) foldedSites.remove(host); else foldedSites.add(host);
            lastStructKey = null;
            render();
        });

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView h = U.tv(this, host.toUpperCase(), 11f, U.TEXT2);
        h.setTypeface(Typeface.DEFAULT_BOLD);
        h.setLetterSpacing(0.06f);
        head.addView(h, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        long tokens = 0, reqs = 0;
        double cost = 0;
        int keys = 0;
        for (Model.Account a : accs) {
            if (a.statOk) {
                tokens += Math.max(0, a.statTotalTokens);
                reqs += Math.max(0, a.statRequests);
                cost += Math.max(0, a.statTotalCost);
            }
            keys += App.store.keysOf(providerIdOf(a)).size();
        }
        TextView sum = U.tv(this, accs.size() + " 账号 · " + keys + " 密钥"
                + (tokens > 0 ? " · " + Metrics.tok(tokens) : "")
                + (cost > 0 ? " · " + Metrics.money(cost) : ""), 10.5f, U.faintText());
        sum.setMaxLines(1);
        sum.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(sum, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView fold = U.tv(this, folded ? "展开 \u203a" : "收起 \u2304", 10.5f, U.PRIMARY);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-2, -2);
        flp.leftMargin = U.dp(this, 8);
        head.addView(fold, flp);
        box.addView(head);
        // 折叠时给一行摘要，避免只剩标题看不出内容
        if (folded) {
            StringBuilder sb2 = new StringBuilder();
            int ok = 0;
            double bal = 0;
            for (Model.Account a : accs) {
                if (a.loggedIn()) ok++;
                if (a.balance > 0) bal += a.balance;
            }
            sb2.append(ok).append("/").append(accs.size()).append(" 在线");
            if (bal > 0) sb2.append(" · 余额 ").append(money(bal));
            TextView sm = U.tv(this, sb2.toString(), 10f, U.faintText());
            sm.setPadding(0, U.dp(this, 5), 0, 0);
            box.addView(sm);
        }
        return box;
    }

    /**
     * 账号页顶部的「一眼看懂」摘要：余额合计 / 在线账号 / 可用密钥 + 一行提醒。
     * 完整统计与走势图收进「更多统计」，默认收起，避免一进页面就是一堵数字墙。
     */
    private View accountsDigest() {
        Total t = totals();
        double bal = App.store.totalBalance();
        int withBal = 0;
        int stayOn = 0;
        for (Model.Account a : App.store.accounts) {
            if (a.balance >= 0) withBal++;
            if (a.stayLoggedIn) stayOn++;
        }

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(U.rr(U.CARD, 14, this));
        box.setPadding(U.dp(this, 14), U.dp(this, 13), U.dp(this, 14), U.dp(this, 13));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout money = new LinearLayout(this);
        money.setOrientation(LinearLayout.VERTICAL);
        money.addView(U.tv(this, "余额合计", 10.5f, U.faintText()));
        money.addView(U.bold(this, withBal == 0 ? "—" : money(bal), 22f,
                withBal == 0 ? U.faintText() : U.OK), hpad(0, 2, 0, 0));
        top.addView(money, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout pills = new LinearLayout(this);
        pills.setOrientation(LinearLayout.VERTICAL);
        pills.setGravity(Gravity.END);
        pills.addView(pill(t.accOk + "/" + t.accTotal + " 在线",
                t.accOk == t.accTotal && t.accTotal > 0 ? U.OK : U.WARN));
        pills.addView(pill(t.keyOk + "/" + t.keyTotal + " 密钥可用",
                t.keyOk > 0 ? U.PRIMARY : U.BAD), hpad(0, 5, 0, 0));
        top.addView(pills);
        box.addView(top);

        // 一句话结论：常驻登录是否全开 / 是否有同步失败
        String bad = "";
        for (Model.Account a : App.store.accounts) {
            if (a.lastError != null && !a.lastError.isEmpty()) { bad = a.lastError; break; }
        }
        String line;
        int color = U.faintText();
        if (!bad.isEmpty()) {
            line = "有账号同步失败：" + (bad.length() > 26 ? bad.substring(0, 26) + "…" : bad);
            color = U.BAD;
        } else if (stayOn == App.store.accounts.size()) {
            line = "全部 " + stayOn + " 个账号常驻在线 · 令牌到期自动续，不用重新登录";
            color = U.OK;
        } else {
            line = (App.store.accounts.size() - stayOn) + " 个账号未开常驻登录 · 令牌过期会掉线";
            color = U.WARN;
        }
        TextView l = U.tv(this, line, 10.5f, color);
        l.setMaxLines(2);
        l.setPadding(0, U.dp(this, 9), 0, 0);
        box.addView(l);

        TextView more = U.tv(this, accountsMore ? "收起详细统计 ‹" : "查看详细统计 / 余额走势 ›", 11f, U.PRIMARY);
        more.setPadding(0, U.dp(this, 8), 0, 0);
        more.setClickable(true);
        more.setOnClickListener(v -> {
            accountsMore = !accountsMore;
            lastStructKey = null;
            render();
        });
        box.addView(more);
        return box;
    }

    /** 余额格下面的小字：优先显示相对上次的变动，其次显示更新时间 */
    private String balanceSub(Model.Account a) {
        double[] d = com.gw.app.ui.GovLogic.balanceDelta(a.id);
        if (d != null) {
            String txt = com.gw.app.ui.GovLogic.deltaText(d);
            if (!txt.isEmpty()) return txt + " · " + App.ts(a.balAt);
        }
        return a.balAt > 0 ? App.ts(a.balAt) + " 更新" : null;
    }

    private static String shortText(String t, int max) {
        if (t == null) return "";
        return t.length() <= max ? t : t.substring(0, max) + "…";
    }

    /** 四宫格小格：标签 / 数值 / 一行备注（备注可为 null） */
    private View statBox2(String label, String value, int color, String sub) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(U.rr(U.CARD2, 10, this));
        box.setPadding(U.dp(this, 11), U.dp(this, 9), U.dp(this, 11), U.dp(this, 9));
        TextView l = U.tv(this, label, 10f, U.faintText());
        l.setMaxLines(1);
        box.addView(l);
        TextView v = U.bold(this, value, 14f, color);
        v.setMaxLines(1);
        v.setEllipsize(TextUtils.TruncateAt.END);
        box.addView(v, hpad(0, 2, 0, 0));
        if (sub != null && !sub.isEmpty()) {
            TextView s2 = U.tv(this, sub, 9.5f, U.faintText());
            s2.setMaxLines(1);
            s2.setEllipsize(TextUtils.TruncateAt.END);
            box.addView(s2, hpad(0, 2, 0, 0));
        }
        return box;
    }

    /** 小胶囊标签 */
    private TextView pill(String text, int color) {
        TextView t = U.tv(this, text, 10.5f, color);
        t.setGravity(Gravity.CENTER);
        t.setBackground(U.rr(U.ACCENT2, 8, this));
        t.setPadding(U.dp(this, 9), U.dp(this, 4), U.dp(this, 9), U.dp(this, 4));
        return t;
    }

    /** 账号页顶部「总数据统计」 */
    private View accountsOverview() {
        Total t = totals();
        String sub;
        if (t.any) {
            sub = t.latN > 0 ? "平均耗时 " + Metrics.dur(t.latSum / t.latN) : "跨全部账号累计";
        } else {
            String hint = "";
            for (Model.Account a : App.store.accounts) {
                String e = statFailText(a);
                if (!e.isEmpty()) { hint = e; break; }
            }
            sub = hint.isEmpty() ? "同步后自动获取" : hint;
        }
        View[] cells = new View[]{
                Metrics.box(this, "总 Token", t.any ? Metrics.tok(t.tokens) : "—",
                        t.any ? "输入 " + Metrics.tok(t.in) + " · 输出 " + Metrics.tok(t.out) : "同步后自动获取",
                        U.PRIMARY),
                Metrics.box(this, "总消费", t.any ? Metrics.money(t.cost) : "—",
                        t.todayCost > 0 ? "今日 " + Metrics.money(t.todayCost) : "累计",
                        U.OK),
                Metrics.box(this, "总请求数", t.any && t.reqs > 0 ? String.valueOf(t.reqs) : "—",
                        t.any && t.reqs > 0 && t.tokens > 0
                                ? "均 " + Metrics.tok(Math.round((double) t.tokens / t.reqs)) + "/次" : "全部账号",
                        U.TEXT),
                Metrics.box(this, "缓存 Token", t.any && t.cache > 0 ? Metrics.tok(t.cache) : "—",
                        t.any && t.tokens > 0 && t.cache > 0
                                ? "占 " + Math.round(t.cache * 100.0 / Math.max(1, t.tokens + t.cache)) + "%" : "创建 + 读取",
                        U.ACCENT),
                Metrics.box(this, "账号 / 在线", t.accOk + " / " + t.accTotal,
                        t.accTotal == 0 ? "还没有账号" : "登录态正常", t.accOk > 0 ? U.OK : U.WARN),
                Metrics.box(this, "可用密钥", t.keyOk + " / " + t.keyTotal,
                        t.unlimited > 0 ? "含 " + t.unlimited + " 个不限量" : "全部账号合计",
                        t.keyOk > 0 ? U.OK : U.BAD),
        };
        return Metrics.section(this, "总数据统计", sub, Metrics.grid(this, cells));
    }

    /** 单个账号的统计块（展开后） */
    private View accountStatBlock(Model.Account a) {
        String sub = a.statOk
                ? (a.statBy != null && !a.statBy.isEmpty()
                        ? a.statBy.replaceAll(" · /api/.*$", "") + " · " + App.ts(a.statAt)
                        : (a.statAt > 0 ? "读取于 " + App.ts(a.statAt) : "站点用量"))
                : statFailText(a);
        View[] cells = new View[]{
                Metrics.box(this, "总 Token", a.statOk ? Metrics.tok(a.statTotalTokens) : "—",
                        a.statOk ? "输入 " + Metrics.tok(a.statInTokens) + " · 输出 " + Metrics.tok(a.statOutTokens) : "未获取",
                        U.PRIMARY),
                Metrics.box(this, "缓存 Token", a.statOk && a.statCacheTokens > 0 ? Metrics.tok(a.statCacheTokens) : "—",
                        !a.statOk ? "未获取"
                                : (a.statCacheTokens > 0 ? "创建 + 读取" : "站点未返回"), U.ACCENT),
                Metrics.box(this, "总消费", a.statOk ? Metrics.money(a.statTotalCost) : "—",
                        !a.statOk ? "未获取"
                                : (a.statTodayCost > 0 ? "今日 " + Metrics.money(a.statTodayCost) : "累计"), U.OK),
                Metrics.box(this, "总请求数", a.statOk && a.statRequests > 0 ? String.valueOf(a.statRequests) : "—",
                        a.statOk && a.statRequests > 0 ? "次调用" : "未获取", U.TEXT),
                Metrics.box(this, "平均耗时", a.statOk ? Metrics.dur(a.statAvgLatency) : "—",
                        !a.statOk ? "未获取"
                                : (a.statAvgLatency >= 0 ? "每次请求" : "站点未返回"), U.WARN),
                Metrics.box(this, "密钥额度合计", Metrics.quotaSummary(App.store.keysOf(providerIdOf(a))),
                        unlimitedHint(a), U.PRIMARY),
        };
        return Metrics.section(this, "数据统计", sub, Metrics.grid(this, cells));
    }

    /** 统计没取到的原因（尽量短，能一行放下） */
    private String statFailText(Model.Account a) {
        if (a.statError != null && !a.statError.isEmpty()) {
            String e = a.statError;
            if (e.length() > 42) e = e.substring(0, 42) + "…";
            return e;
        }
        return a.loggedIn() ? "站点未提供统计" : "未登录，同步后获取";
    }

    /** 手动重取这个账号的用量统计 */
    private void refreshStats(final Model.Account a) {
        U.toast(this, "正在读取用量统计…");
        new Thread(() -> {
            boolean ok = false;
            try { ok = SiteSync.fetchUsageStats(a); } catch (Exception ignored) {}
            final boolean fok = ok;
            final String err = a.statError;
            App.saveAsync();
            runOnUiThread(() -> {
                lastStructKey = null;
                render();
                U.toast(this, fok ? "已获取用量统计"
                        : "没取到统计：" + (err == null || err.isEmpty() ? "站点未提供该接口" : err));
            });
        }, "stat-fetch").start();
    }

    /**
     * 账号下自己的密钥，按站点分组（group_name）分段显示；点击任一密钥跳到模型页定位它。
     */
    private View accountKeyList(final Model.Account a, String pid, List<Model.Key> keys) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        if (keys.isEmpty()) {
            box.addView(U.tv(this, "还没有同步到密钥，点「保存并同步」后自动出现", 11f, U.faintText()));
            return box;
        }
        // 分组：先按分组名聚，未分组的放「未分组」
        LinkedHashMap<String, List<Model.Key>> groups = new LinkedHashMap<>();
        for (Model.Key k : keys) {
            String g = k.groupName == null || k.groupName.trim().isEmpty() ? "未分组" : k.groupName.trim();
            List<Model.Key> l = groups.get(g);
            if (l == null) { l = new ArrayList<>(); groups.put(g, l); }
            l.add(k);
        }
        final Model.Provider p = App.store.provider(pid);
        for (java.util.Map.Entry<String, List<Model.Key>> e : groups.entrySet()) {
            LinearLayout gh = new LinearLayout(this);
            gh.setOrientation(LinearLayout.HORIZONTAL);
            gh.setGravity(Gravity.CENTER_VERTICAL);
            TextView gname = U.tv(this, e.getKey(), 11f, U.TEXT2);
            gname.setTypeface(Typeface.DEFAULT_BOLD);
            gh.addView(gname, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            gh.addView(U.tv(this, e.getValue().size() + " 个", 10f, U.faintText()));
            gh.setPadding(0, U.dp(this, 8), 0, U.dp(this, 4));
            box.addView(gh);
            for (int i = 0; i < e.getValue().size(); i++) {
                final Model.Key k = e.getValue().get(i);
                View row = Metrics.keyRow(this, k, i == e.getValue().size() - 1);
                row.setClickable(true);
                row.setOnClickListener(v -> {
                    if (p == null) { U.toast(this, "这个账号还没同步出网关"); return; }
                    openKeyInModels(p, k);
                });
                box.addView(row);
            }
        }
        box.addView(U.tv(this, "点任一密钥 → 跳到「模型」页并可一键测速 ›", 10f, U.PRIMARY),
                hpad(0, 8, 0, 0));
        return box;
    }

    /** 「另有 N 个不限量」提示；没有就返回 null */
    private String unlimitedHint(Model.Account a) {
        List<Model.Key> ks = App.store.keysOf(providerIdOf(a));
        if (!Metrics.hasFixedQuota(ks)) return null;   // 全是无上限时主数字已经说明，不重复
        int n = 0;
        for (Model.Key k : ks) if (k.unlimited || k.quota <= 0) n++;
        return n == 0 ? null : "另有 " + n + " 个不限量";
    }

    /** 收起态一行统计摘要 */
    private String statLine(Model.Account a) {
        if (!a.statOk) {
            String why = statFailText(a);
            return "用量统计：" + (why.isEmpty() ? "未获取（同步时自动尝试）" : why);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Token ").append(Metrics.tok(a.statTotalTokens))
          .append("（输入 ").append(Metrics.tok(a.statInTokens))
          .append(" / 输出 ").append(Metrics.tok(a.statOutTokens)).append("）");
        if (a.statCacheTokens > 0) sb.append(" · 缓存 ").append(Metrics.tok(a.statCacheTokens));
        return sb.toString();
    }

    /**
     * 一个账号 = 一行独立配置：站点 / 邮箱 / 密码 都能就地在页面上改，
     * 保存、同步、删除各自独立，不用先关掉前一个账号。
     */
    /**
     * 一个账号 = 一张可折叠卡片：
     * 收起时只显示「备注 · 邮箱 / 站点」+ 余额 + 可用密钥数（一眼看完，多个账号也不占屏）；
     * 展开后才是站点 / 邮箱 / 密码的就地编辑区与操作按钮。
     */
    private View accountCard(LayoutInflater inf, final Model.Account a) {
        final boolean open = a.expanded;

        LinearLayout card = U.group(this);
        card.setBackgroundResource(open ? R.drawable.bg_card_open : R.drawable.bg_card);
        card.setPadding(U.dp(this, 14), U.dp(this, 13), U.dp(this, 14), U.dp(this, 13));

        // ---------- 统计（收起时也要显示） ----------
        int kTotal = 0, kOk = 0;
        double kQuota = 0, kUsed = 0;
        String pid = providerIdOf(a);
        if (!pid.isEmpty()) {
            for (Model.Key k : App.store.keysOf(pid)) {
                kTotal++;
                if (k.status == Model.Key.ST_OK) kOk++;
                if (k.quota > 0) { kQuota += k.quota; kUsed += Math.max(0, k.quotaUsed); }
            }
        }

        // ---------- 头部（点击折叠 / 展开） ----------
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setClickable(true);
        head.setOnClickListener(v -> toggleAccount(a));
        card.addView(head);

        TextView mono = U.bold(this, initial(a.email != null && !a.email.isEmpty() ? a.email : a.label()),
                16f, U.TEXT);
        mono.setGravity(Gravity.CENTER);
        mono.setBackgroundResource(R.drawable.bg_monogram);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(U.dp(this, 38), U.dp(this, 38));
        mlp.rightMargin = U.dp(this, 12);
        head.addView(mono, mlp);

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        head.addView(titles, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 标题优先显示账号备注
        String title = a.note != null && !a.note.isEmpty()
                ? a.note : a.origin().replaceFirst("^https?://", "");
        TextView site = U.bold(this, title, 13.5f, U.TEXT);
        site.setMaxLines(1);
        site.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titles.addView(site);

        // 副行：邮箱 · 站点（有备注时两个都要能看见）
        String sub = (a.email == null ? "" : a.email);
        if (a.note != null && !a.note.isEmpty()) sub = sub + " · " + a.origin().replaceFirst("^https?://", "");
        TextView who = U.tv(this, sub, 11.5f, U.faintText());
        who.setMaxLines(1);
        who.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titles.addView(who, hpad(0, 2, 0, 0));

        // 收起时把余额 / 可用密钥数放在头部右侧，展开时右上是登录态 + 展开箭头
        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        side.setGravity(Gravity.END);
        final boolean in = a.loggedIn();

        if (!open) {
            TextView bal = U.bold(this, a.balance >= 0 ? money(a.balance) : "—", 13f,
                    a.balance < 0 ? U.faintText() : (isLowBalance(a) ? U.BAD : U.OK));
            bal.setMaxLines(1);
            bal.setGravity(Gravity.END);
            side.addView(bal);
            double[] d0 = com.gw.app.ui.GovLogic.balanceDelta(a.id);
            if (d0 != null && Math.abs(d0[0]) >= 0.005) {
                TextView dl = U.tv(this, com.gw.app.ui.GovLogic.deltaText(d0), 9.5f,
                        d0[0] > 0 ? U.OK : U.WARN);
                dl.setMaxLines(1);
                dl.setGravity(Gravity.END);
                side.addView(dl);
            }
            // 常驻在线状态一眼可见：绿点 + 「在线 / 掉线」
            LinearLayout stateRow = new LinearLayout(this);
            stateRow.setOrientation(LinearLayout.HORIZONTAL);
            stateRow.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
            View dot = new View(this);
            android.graphics.drawable.GradientDrawable dg = new android.graphics.drawable.GradientDrawable();
            dg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            dg.setColor(in ? U.OK : (a.stayLoggedIn ? U.WARN : U.faintText()));
            dot.setBackground(dg);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(U.dp(this, 6), U.dp(this, 6));
            dlp.rightMargin = U.dp(this, 4);
            stateRow.addView(dot, dlp);
            stateRow.addView(U.tv(this, in ? (a.stayLoggedIn ? "常驻在线" : "已登录") : (a.stayLoggedIn ? "掉线" : "未登录"),
                    10f, in ? U.OK : (a.stayLoggedIn ? U.WARN : U.faintText())));
            side.addView(stateRow, hpad(0, 2, 0, 0));
            if (kTotal > 0) {
                TextView kline = U.tv(this, kOk + "/" + kTotal + " 密钥可用", 10f, U.faintText());
                kline.setMaxLines(1);
                kline.setGravity(Gravity.END);
                side.addView(kline, hpad(0, 2, 0, 0));
            }
        } else {
            TextView badge = U.tv(this, in ? (a.stayLoggedIn ? "常驻在线" : "已登录") : "未登录",
                    11.5f, in ? U.OK : U.faintText());
            badge.setMaxLines(1);
            badge.setGravity(Gravity.END);
            side.addView(badge);
        }
        head.addView(side, U.lpm(this, -2, -2, 0));

        ImageView arrow = new ImageView(this);
        arrow.setImageResource(open ? R.drawable.ic_expand_less : R.drawable.ic_expand_more);
        arrow.setImageTintList(android.content.res.ColorStateList.valueOf(open ? U.PRIMARY : U.TEXT2));
        arrow.setPadding(U.dp(this, 9), U.dp(this, 9), U.dp(this, 9), U.dp(this, 9));
        arrow.setContentDescription(open ? "收起" : "展开");
        arrow.setOnClickListener(v -> toggleAccount(a));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(U.dp(this, 30), U.dp(this, 30));
        alp.leftMargin = U.dp(this, 4);
        head.addView(arrow, alp);

        // 长按账号头：常用动作面板（同步 / 复制邮箱 / 只看这个账号的密钥 / 折叠）
        card.setOnLongClickListener(v -> { accountQuickSheet(a, pid); return true; });

        // 展开箭头后面留一个「备注」小提示：收起时就靠这行文案体现可点
        if (!open) {
            // 收起状态下一行摘要：额度 / 上次同步
            StringBuilder sb = new StringBuilder();
            if (kQuota > 0) sb.append("密钥额度 ").append(money(kQuota - kUsed)).append(" / ").append(money(kQuota));
            else if (a.quotaLimit > 0) sb.append("账户额度 ").append(money(a.quotaLimit - Math.max(0, a.quotaUsed)));
            if (a.lastError != null && !a.lastError.isEmpty()) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append("同步失败：").append(a.lastError);
            } else if (a.syncedAt > 0) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append("同步于 ").append(App.ts(a.syncedAt));
            }
            if (sb.length() > 0) {
                TextView sum = U.tv(this, sb.toString(), 10.5f,
                        (a.lastError != null && !a.lastError.isEmpty()) ? U.BAD : U.faintText());
                sum.setMaxLines(1);
                sum.setEllipsize(android.text.TextUtils.TruncateAt.END);
                sum.setPadding(0, U.dp(this, 8), 0, 0);
                sum.setClickable(true);
                sum.setOnClickListener(v -> toggleAccount(a));
                card.addView(sum);
            }
            // 用量摘要：收起时也能看见总 Token / 消费
            TextView stat = U.tv(this, statLine(a), 10.5f, a.statOk ? U.TEXT2 : U.faintText());
            stat.setMaxLines(2);
            stat.setEllipsize(android.text.TextUtils.TruncateAt.END);
            stat.setPadding(0, U.dp(this, 4), 0, 0);
            card.addView(stat);
            // 脚本状态：收起态也要能看见「脚本成没成功」
            String scriptTag = scriptStatusLine(a);
            if (!scriptTag.isEmpty()) {
                TextView st = U.tv(this, scriptTag, 10.5f,
                        (a.scriptStatus != null && a.scriptStatus.contains("异常")) ? U.BAD : U.PRIMARY);
                st.setMaxLines(1);
                st.setEllipsize(android.text.TextUtils.TruncateAt.END);
                st.setPadding(0, U.dp(this, 6), 0, 0);
                st.setClickable(true);
                st.setOnClickListener(v -> showScriptLog(a));
                card.addView(st);
            }
            return card;
        }

        // ================= 展开后：卡内分页，一次只看一块 =================
        // 页签和「同步」按钮并排，省掉原来独立的一整行动作条
        card.addView(accountTabs(a, pid));

        if (a.tab == TAB_ACC_INFO) {
            card.addView(accountInfoBlock(a, pid, kTotal, kOk, kQuota, kUsed));
        } else if (a.tab == TAB_ACC_STATS) {
            // 统计页只要数据，不再重复一遍空密钥清单
            card.addView(accountStatBlock(a), hpad(0, 12, 0, 0));
        } else if (a.tab == TAB_ACC_KEYS) {
            card.addView(accountKeysBlock(a, pid));
        } else if (a.tab == TAB_ACC_CFG) {
            card.addView(accountConfigBlock(a, in));
        }
        return card;
    }

    /** 模型行长按：测这把 / 只测失败的 / 拉取模型 / 复制密钥 */
    private void modelQuickSheet(final ModelList.Item it) {
        LinearLayout body = U.col(this);
        body.setPadding(U.dp(this, 16), U.dp(this, 4), U.dp(this, 16), U.dp(this, 8));
        body.addView(U.bold(this, it.key.note == null || it.key.note.isEmpty()
                ? it.key.shortValue() : it.key.note, 13f, U.TEXT));
        body.addView(U.tv(this, it.provider.name + " · " + ModelList.models(it.provider.id).size()
                + " 个模型 · " + U.statusText(it.key.status), 10.5f, U.faintText()),
                U.lpm(this, -1, -2, 4));

        LinearLayout r1 = U.row(this);
        r1.setPadding(0, U.dp(this, 12), 0, 0);
        TextView t1 = quickBtn("测这把的全部模型", U.onPrimary(), U.PRIMARY);
        t1.setOnClickListener(v -> {
            M3.LastDialog.dismissAll();
            testModelsForKey(it.provider, it.key, ModelList.models(it.provider.id));
        });
        r1.addView(t1, new LinearLayout.LayoutParams(0, -2, 1.5f));
        TextView t2 = quickBtn("拉取模型", U.PRIMARY, U.CARD2);
        t2.setOnClickListener(v -> {
            M3.LastDialog.dismissAll();
            fetchModelsForKey(it, null);
        });
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(0, -2, 1f);
        l2.leftMargin = U.dp(this, 8);
        r1.addView(t2, l2);
        body.addView(r1);

        LinearLayout r2 = U.row(this);
        r2.setPadding(0, U.dp(this, 8), 0, 0);
        TextView t3 = quickBtn("复制密钥", U.TEXT2, U.CARD2);
        t3.setOnClickListener(v -> { M3.LastDialog.dismissAll(); U.copy(this, it.key.value, "已复制密钥"); });
        r2.addView(t3, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView t4 = quickBtn("复制密钥+地址", U.TEXT2, U.CARD2);
        t4.setOnClickListener(v -> {
            M3.LastDialog.dismissAll();
            U.copy(this, it.key.value + "  " + (it.provider.url == null ? "" : it.provider.url),
                    "已复制密钥 + 地址");
        });
        LinearLayout.LayoutParams l4 = new LinearLayout.LayoutParams(0, -2, 1f);
        l4.leftMargin = U.dp(this, 8);
        r2.addView(t4, l4);
        body.addView(r2);

        M3.Sheet.build(this).title("这把密钥的模型").subtitle("长按快捷操作")
                .scrollBody(body).actions(null, null, "关闭", null).show();
    }

    /** 账号卡长按：把常用动作放一屏，不用展开再翻页签 */
    private void accountQuickSheet(final Model.Account a, final String pid) {
        LinearLayout body = U.col(this);
        body.setPadding(U.dp(this, 16), U.dp(this, 4), U.dp(this, 16), U.dp(this, 8));
        body.addView(U.bold(this, a.note == null || a.note.isEmpty() ? a.email : a.note, 13f, U.TEXT));
        body.addView(U.tv(this, a.email + " · " + a.origin().replaceFirst("^https?://", "")
                + (a.balance >= 0 ? " · 余额 " + money(a.balance) : ""), 10.5f, U.faintText()),
                U.lpm(this, -1, -2, 4));

        LinearLayout r1 = U.row(this);
        r1.setPadding(0, U.dp(this, 12), 0, 0);
        TextView t1 = quickBtn(a.stayLoggedIn ? "同步 / 刷新" : "登录并同步", U.onPrimary(), U.PRIMARY);
        t1.setOnClickListener(v -> { M3.LastDialog.dismissAll(); pullOneAccount(a); });
        r1.addView(t1, new LinearLayout.LayoutParams(0, -2, 1.2f));
        TextView t2 = quickBtn("全部密钥", U.PRIMARY, U.CARD2);
        t2.setOnClickListener(v -> {
            M3.LastDialog.dismissAll();
            if (pid.isEmpty()) { U.toast(this, "这个账号还没同步过"); return; }
            AccountKeys.show(this, a);
        });
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(0, -2, 1f);
        l2.leftMargin = U.dp(this, 8);
        r1.addView(t2, l2);
        body.addView(r1);

        LinearLayout r2 = U.row(this);
        r2.setPadding(0, U.dp(this, 8), 0, 0);
        TextView t3 = quickBtn("复制邮箱", U.TEXT2, U.CARD2);
        t3.setOnClickListener(v -> { M3.LastDialog.dismissAll(); U.copy(this, a.email, "已复制邮箱"); });
        r2.addView(t3, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView t4 = quickBtn("编辑账号", U.TEXT2, U.CARD2);
        t4.setOnClickListener(v -> {
            M3.LastDialog.dismissAll();
            a.expanded = true;
            a.tab = TAB_ACC_CFG;
            App.saveAsync();
            lastStructKey = null;
            render();
        });
        LinearLayout.LayoutParams l4 = new LinearLayout.LayoutParams(0, -2, 1f);
        l4.leftMargin = U.dp(this, 8);
        r2.addView(t4, l4);
        body.addView(r2);

        M3.Sheet.build(this).title("这个账号").subtitle("长按快捷操作")
                .scrollBody(body).actions(null, null, "关闭", null).show();
    }

    /* ---------- 账号卡片里的三个小页签 ---------- */
    private static final int TAB_ACC_INFO = 0, TAB_ACC_KEYS = 1, TAB_ACC_STATS = 2, TAB_ACC_CFG = 3;

    /** 页签：概览 / 密钥 / 统计 / 设置，点一下就换内容，卡片高度不再失控 */
    private View accountTabs(final Model.Account a, final String pid) {
        String[] names = {"概览", "密钥", "统计", "设置"};
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.HORIZONTAL);
        outer.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-1, -2);
        olp.topMargin = U.dp(this, 10);
        outer.setLayoutParams(olp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackground(U.rr(U.CARD2, 10, this));
        row.setPadding(U.dp(this, 3), U.dp(this, 3), U.dp(this, 3), U.dp(this, 3));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, -2, 1f);
        row.setLayoutParams(rlp);
        // 同步按钮：右上角小圆角按钮，不再占一整行
        TextView syncBtn = U.bold(this, a.stayLoggedIn ? "同步" : "登录", 11f, U.onPrimary());
        syncBtn.setGravity(Gravity.CENTER);
        syncBtn.setBackground(U.rr(U.PRIMARY, 9, this));
        syncBtn.setPadding(U.dp(this, 12), U.dp(this, 8), U.dp(this, 12), U.dp(this, 8));
        syncBtn.setClickable(true);
        syncBtn.setOnClickListener(v -> pullOneAccount(a));
        TextView keyBtn = U.bold(this, "全部密钥", 11f, U.PRIMARY);
        keyBtn.setGravity(Gravity.CENTER);
        keyBtn.setBackground(U.rr(U.CARD2, 9, this));
        keyBtn.setPadding(U.dp(this, 10), U.dp(this, 8), U.dp(this, 10), U.dp(this, 8));
        keyBtn.setClickable(true);
        keyBtn.setOnClickListener(v -> {
            if (pid.isEmpty()) { U.toast(this, "这个账号还没同步过"); return; }
            AccountKeys.show(this, a);
        });
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            boolean on = a.tab == i;
            TextView t = U.bold(this, names[i], 11.5f, on ? U.TEXT : U.faintText());
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, U.dp(this, 7), 0, U.dp(this, 7));
            if (on) t.setBackground(U.rr(U.CARD, 8, this));
            t.setClickable(true);
            t.setOnClickListener(v -> {
                a.tab = idx;
                App.saveAsync();
                lastStructKey = null;
                render();
            });
            row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        outer.addView(row);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, -2);
        slp.leftMargin = U.dp(this, 8);
        outer.addView(syncBtn, slp);
        LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(-2, -2);
        klp.leftMargin = U.dp(this, 6);
        outer.addView(keyBtn, klp);
        return outer;
    }

    /** 概览页：余额/额度/用量 + 登录方式一句话（不再堆开关） */
    private View accountInfoBlock(final Model.Account a, String pid, int kTotal, int kOk,
                                  double kQuota, double kUsed) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, U.dp(this, 10), 0, 0);

        // 一句人话：这个号现在能干什么
        String verdict;
        int vcolor;
        if (a.lastError != null && !a.lastError.isEmpty()) {
            verdict = "同步失败：" + shortText(a.lastError, 34) + " · 去「设置」改账号密码后重试";
            vcolor = U.BAD;
        } else if (a.statError != null && !a.statError.isEmpty()) {
            verdict = "用量统计没取到：" + shortText(a.statError, 30) + " · 去「设置」重试";
            vcolor = U.WARN;
        } else if (kTotal == 0) {
            verdict = "还没有密钥 · 点「同步 / 刷新」拉一次";
            vcolor = U.WARN;
        } else if (kOk == 0) {
            verdict = kTotal + " 个密钥都不可用 · 去「密钥」看原因，或「统计」看是否余额不足";
            vcolor = U.BAD;
        } else {
            verdict = "这个号能用：" + kOk + "/" + kTotal + " 个密钥可用"
                    + (a.balance >= 0 ? " · 余额 " + money(a.balance) : "");
            vcolor = U.OK;
        }
        TextView v = U.tv(this, verdict, 11f, vcolor);
        v.setMaxLines(2);
        box.addView(v);

        View[] cells = new View[]{
                statBox2("余额", a.balance >= 0 ? money(a.balance) : "—",
                        a.balance >= 0 ? (isLowBalance(a) ? U.BAD : U.OK) : U.faintText(),
                        balanceSub(a)),
                statBox2("可用密钥", kOk + " / " + kTotal, kOk > 0 ? U.OK : U.BAD,
                        a.syncedAt > 0 ? "同步于 " + App.ts(a.syncedAt) : "还没同步过"),
                statBox2("密钥额度", kQuota > 0 ? money(Math.max(0, kQuota - kUsed)) : "—",
                        U.PRIMARY, kQuota > 0 ? "共 " + money(kQuota) : (kTotal > 0 ? "不限量 / 未提供" : null)),
                statBox2("总 Token", a.statOk ? Metrics.tok(a.statTotalTokens) : "—",
                        U.ACCENT, a.statOk ? (a.statRequests > 0 ? a.statRequests + " 次请求" : null) : "去「统计」获取"),
        };
        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        r1.setPadding(0, U.dp(this, 10), 0, 0);
        r1.addView(cells[0], weightOnly());
        r1.addView(cells[1], weightMargin(8));
        box.addView(r1);
        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        r2.setPadding(0, U.dp(this, 8), 0, 0);
        r2.addView(cells[2], weightOnly());
        r2.addView(cells[3], weightMargin(8));
        box.addView(r2);

        // 登录方式一句话，不放开关
        String how = a.stayLoggedIn
                ? "常驻在线 · 令牌到期自动续，不会掉登录"
                : "按需登录 · 令牌过期后需要手动同步";
        TextView h = U.tv(this, how + (a.autoSync ? " · 打开 App 自动拉取" : ""), 10f, U.faintText());
        h.setPadding(0, U.dp(this, 10), 0, 0);
        box.addView(h);
        return box;
    }

    /** 密钥页：这个账号自己的密钥（与密钥页分开） */
    private View accountKeysBlock(final Model.Account a, String pid) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, U.dp(this, 10), 0, 0);
        List<Model.Key> ownKeys = pid.isEmpty()
                ? new java.util.ArrayList<>() : App.store.keysOf(pid);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(U.tv(this, ownKeys.size() + " 个密钥 · 只属于这个账号", 10.5f, U.faintText()),
                new LinearLayout.LayoutParams(0, -2, 1f));
        TextView all = U.tv(this, "全部密钥 ›", 10.5f, U.PRIMARY);
        all.setClickable(true);
        all.setOnClickListener(v -> {
            if (pid.isEmpty()) { U.toast(this, "这个账号还没同步过"); return; }
            AccountKeys.show(this, a);
        });
        head.addView(all);
        box.addView(head);
        box.addView(accountKeyList(a, pid, ownKeys));

        return box;
    }

    /** 设置页：备注、站点、账号密码、两个开关、签到、脚本 —— 全部收在这里 */
    private View accountConfigBlock(final Model.Account a, boolean in) {
        return accountConfigBlock(a, in, true);
    }

    /** 「高级」折叠行：脚本与统计脚本 / 本账号余额走势 都在里面 */
    private View advancedToggle(final Model.Account a) {
        LinearLayout row = U.row(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, U.dp(this, 14), 0, 0);
        row.setClickable(true);
        row.addView(U.tv(this, a.advancedOpen ? "高级设置 ‹" : "高级设置（脚本 / 走势）›",
                11f, U.PRIMARY), new LinearLayout.LayoutParams(0, -2, 1f));
        row.setOnClickListener(v -> {
            a.advancedOpen = !a.advancedOpen;
            App.saveAsync();
            lastStructKey = null;
            render();
        });
        return row;
    }

    /** 高级段内容：本账号余额走势 + 统计脚本 */
    private View advancedBlock(final Model.Account a) {
        LinearLayout box = U.col(this);
        box.setPadding(0, U.dp(this, 8), 0, 0);

        List<Model.BalancePoint> hist = App.store.historyOf(a.id);
        if (hist.size() >= 2) {
            box.addView(U.tv(this, "本账号余额走势（" + hist.size() + " 次记录）", 10f, U.faintText()));
            com.gw.app.ui.Sparkline sp = com.gw.app.ui.Sparkline.of(this, hist, 64)
                    .markChanges(0.5);
            LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(-1, U.dp(this, 64));
            splp.topMargin = U.dp(this, 2);
            box.addView(sp, splp);
        } else {
            box.addView(U.tv(this, "多同步几次就会有余额走势", 10f, U.faintText()));
        }

        TextView statScript = U.tv(this, "站点统计脚本 ›", 10.5f, U.PRIMARY);
        statScript.setPadding(0, U.dp(this, 10), 0, 0);
        statScript.setClickable(true);
        statScript.setOnClickListener(v -> statsScriptSheet(a));
        box.addView(statScript);
        return box;
    }

    private View accountConfigBlock(final Model.Account a, boolean in, boolean statsToo) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, U.dp(this, 12), 0, 0);

        // 备注
        final EditText edNote = DialogX.field(this, "备注（例如：主力号 / 客户 A）", a.note, false);
        LinearLayout noteRow = new LinearLayout(this);
        noteRow.setOrientation(LinearLayout.HORIZONTAL);
        noteRow.setGravity(Gravity.CENTER_VERTICAL);
        noteRow.addView(edNote, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView saveNote = U.bold(this, "保存备注", 11.5f, U.PRIMARY);
        saveNote.setGravity(Gravity.CENTER);
        saveNote.setBackground(U.rr(U.CARD2, 9, this));
        saveNote.setPadding(U.dp(this, 14), U.dp(this, 8), U.dp(this, 14), U.dp(this, 8));
        saveNote.setClickable(true);
        saveNote.setOnClickListener(v -> {
            a.note = edNote.getText().toString().trim();
            App.saveAsync();
            lastStructKey = null;
            render();
            U.toast(this, "备注已保存");
        });
        LinearLayout.LayoutParams snlp = new LinearLayout.LayoutParams(-2, -2);
        snlp.leftMargin = U.dp(this, 8);
        noteRow.addView(saveNote, snlp);
        box.addView(noteRow);

        // 站点 + 邮箱 + 密码
        final EditText edSite = DialogX.field(this, "站点地址", a.origin(), false);
        final EditText edMail = DialogX.field(this, "登录邮箱", a.email, false);
        final EditText edPass = DialogX.password(this, "登录密码", a.password);
        box.addView(configLabel("站点地址"), hpad(0, 12, 0, 0));
        box.addView(edSite);

        box.addView(configLabel("登录邮箱 / 密码"), hpad(0, 10, 0, 0));
        LinearLayout pair = new LinearLayout(this);
        pair.setOrientation(LinearLayout.HORIZONTAL);
        pair.setGravity(Gravity.CENTER_VERTICAL);
        pair.addView(edMail, new LinearLayout.LayoutParams(0, -2, 1.05f));
        LinearLayout pwWrap = new LinearLayout(this);
        pwWrap.setOrientation(LinearLayout.HORIZONTAL);
        pwWrap.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams pwp = new LinearLayout.LayoutParams(0, -2, 1f);
        pwp.leftMargin = U.dp(this, 8);
        pair.addView(pwWrap, pwp);
        pwWrap.addView(edPass, new LinearLayout.LayoutParams(0, -2, 1f));
        final ImageView eye = new ImageView(this);
        eye.setImageResource(R.drawable.ic_visibility_off);
        eye.setImageTintList(android.content.res.ColorStateList.valueOf(U.faintText()));
        eye.setPadding(U.dp(this, 9), U.dp(this, 9), U.dp(this, 9), U.dp(this, 9));
        eye.setClickable(true);
        eye.setContentDescription("显示密码");
        eye.setOnClickListener(v -> {
            boolean masked = (edPass.getInputType()
                    & android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD) != 0;
            edPass.setInputType(masked
                    ? android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    : android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
            eye.setImageResource(masked ? R.drawable.ic_visibility : R.drawable.ic_visibility_off);
            eye.setContentDescription(masked ? "隐藏密码" : "显示密码");
            edPass.setSelection(edPass.getText().length());
        });
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(U.dp(this, 38), U.dp(this, 38));
        elp.leftMargin = U.dp(this, 2);
        pwWrap.addView(eye, elp);
        box.addView(pair);
        box.addView(U.tv(this, "只保存在本机 · 不会上传", 10f, U.faintText()), hpad(0, 6, 0, 0));

        // 两个开关（说明文字缩短，避免一行被截断）
        box.addView(prefRowWithSub("常驻在线（不掉登录）",
                a.stayLoggedIn ? "令牌到期自动续期，不用重新登录" : "已关闭：过期后要手动同步",
                a.stayLoggedIn, (row, on) -> {
                    a.stayLoggedIn = on;
                    App.saveAsync();
                    lastStructKey = null;
                    render();
                    U.toast(this, on ? "已开启常驻在线" : "已关闭常驻在线");
                }), hpad(0, 10, 0, 0));
        box.addView(prefRowWithSub("打开 App 时自动拉取",
                a.autoSync ? "启动时静默更新密钥与余额" : "已关闭：只手动同步",
                a.autoSync, (row, on) -> {
                    a.autoSync = on;
                    App.saveAsync();
                    lastStructKey = null;
                    render();
                    U.toast(this, on ? "已开启自动拉取" : "已关闭自动拉取");
                }), hpad(0, 8, 0, 0));

        // 签到
        LinearLayout ck = new LinearLayout(this);
        ck.setOrientation(LinearLayout.HORIZONTAL);
        ck.setGravity(Gravity.CENTER_VERTICAL);
        ck.setPadding(0, U.dp(this, 10), 0, 0);
        String ckState = FmtExt.checkedToday(a.checkinDay)
                ? "今天已签到" + (a.checkinStreak > 0 ? " · 连续 " + a.checkinStreak + " 天" : "")
                : (a.checkinStreak > 0 ? "连续 " + a.checkinStreak + " 天 · 今天未签到" : "今天未签到");
        ck.addView(U.tv(this, "每日签到 · " + ckState, 10.5f,
                FmtExt.checkedToday(a.checkinDay) ? U.OK : U.faintText()),
                new LinearLayout.LayoutParams(0, -2, 1f));
        TextView ckToggle = U.tv(this, a.checkin ? "关闭" : "启用", 10.5f, U.PRIMARY);
        ckToggle.setClickable(true);
        ckToggle.setOnClickListener(v -> {
            a.checkin = !a.checkin;
            App.saveAsync();
            lastStructKey = null;
            render();
        });
        ck.addView(ckToggle);
        if (a.checkin) {
            TextView ckNow = U.tv(this, "立即签 ›", 10.5f, U.PRIMARY);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
            clp.leftMargin = U.dp(this, 12);
            ckNow.setClickable(true);
            ckNow.setOnClickListener(v -> runCheckins(a));
            ck.addView(ckNow, clp);
        }
        box.addView(ck);
        if (a.checkinStatus != null && !a.checkinStatus.isEmpty()) {
            box.addView(U.tv(this, a.checkinStatus, 10f, U.faintText()), hpad(0, 4, 0, 0));
        }

        // ---------- 高级段（默认收起）：脚本与统计脚本属于低频配置 ----------
        box.addView(advancedToggle(a));
        if (a.advancedOpen) {
            box.addView(advancedBlock(a));
        }

        // 统计：重试（高频，留在外面）
        LinearLayout statOps = new LinearLayout(this);
        statOps.setOrientation(LinearLayout.HORIZONTAL);
        statOps.setGravity(Gravity.CENTER_VERTICAL);
        statOps.setPadding(0, U.dp(this, 10), 0, 0);
        TextView statFix = U.tv(this, a.statOk ? "重新获取统计 ›" : "重试获取统计 ›", 10.5f,
                a.statOk ? U.faintText() : U.WARN);
        statFix.setClickable(true);
        statFix.setOnClickListener(v -> refreshStats(a));
        statOps.addView(statFix, new LinearLayout.LayoutParams(0, -2, 1f));
        box.addView(statOps);

        // 脚本入口挪到「高级」段里
        if (a.advancedOpen) {
            String eff0 = Scripts.effective(a, App.store);
            String lbl = (a.script != null && !a.script.trim().isEmpty())
                    ? "脚本 · 本账号独立（" + a.script.length() + " 字符） ›"
                    : (eff0.isEmpty() ? "脚本 · 未设置 ›" : "脚本 · 使用共用脚本 ›");
            TextView sr = U.tv(this, lbl, 10.5f, U.PRIMARY);
            sr.setPadding(0, U.dp(this, 8), 0, 0);
            sr.setClickable(true);
            final Model.Account accS = a;
            sr.setOnClickListener(v -> editAccountScript(accS));
            box.addView(sr);
        }
        String eff = Scripts.effective(a, App.store);
        String scriptLabel = (a.script != null && !a.script.trim().isEmpty())
                ? "脚本 · 本账号独立（" + a.script.length() + " 字符） ›"
                : (eff.isEmpty() ? "脚本 · 未设置 ›" : "脚本 · 使用共用脚本 ›");

        // 保存 / 删除 / 登录态
        LinearLayout ops = new LinearLayout(this);
        ops.setOrientation(LinearLayout.HORIZONTAL);
        ops.setPadding(0, U.dp(this, 12), 0, 0);
        ops.setWeightSum(2f);
        TextView save = U.bold(this, "保存配置", 11.5f, U.PRIMARY);
        save.setGravity(Gravity.CENTER);
        save.setBackground(U.rr(U.CARD2, 10, this));
        save.setPadding(0, U.dp(this, 9), 0, U.dp(this, 9));
        save.setClickable(true);
        save.setOnClickListener(v -> {
            if (applyAccountEdits(a, edSite, edMail, edPass, edNote)) {
                App.save();
                lastStructKey = null;
                render();
                U.toast(this, "已保存");
            }
        });
        ops.addView(save, weightOnly());
        TextView del = U.bold(this, "删除账号", 11.5f, U.BAD);
        del.setGravity(Gravity.CENTER);
        del.setBackground(U.rr(U.CARD2, 10, this));
        del.setPadding(0, U.dp(this, 9), 0, U.dp(this, 9));
        del.setClickable(true);
        del.setOnClickListener(v -> confirmRemoveAccount(a));
        ops.addView(del, weightMargin(8));
        box.addView(ops);

        TextView auth = U.tv(this, in ? "退出这个账号的登录（不影响其他账号）" : "单独登录这个账号", 10.5f, U.faintText());
        auth.setGravity(Gravity.CENTER);
        auth.setPadding(0, U.dp(this, 10), 0, 0);
        auth.setClickable(true);
        auth.setOnClickListener(v -> {
            if (!applyAccountEdits(a, edSite, edMail, edPass, edNote)) return;
            if (in) logoutAccount(a); else loginAccount(a);
        });
        box.addView(auth);

        if (a.scriptAt > 0 || (a.scriptLog != null && !a.scriptLog.isEmpty())) {
            String st = (a.scriptStatus == null || a.scriptStatus.isEmpty()) ? "脚本运行记录" : a.scriptStatus;
            TextView logRow = U.tv(this, st + " · " + App.ts(a.scriptAt) + " ›", 10f,
                    st.contains("异常") ? U.BAD : U.faintText());
            logRow.setPadding(0, U.dp(this, 8), 0, 0);
            logRow.setClickable(true);
            final Model.Account accLog = a;
            logRow.setOnClickListener(v -> showScriptLog(accLog));
            box.addView(logRow);
        }
        return box;
    }

    /** 折叠 / 展开某个账号卡片（立即生效，不依赖后台渲染） */
    private void toggleAccount(Model.Account a) {
        a.expanded = !a.expanded;
        App.saveAsync();
        lastStructKey = null;
        final int y = scroll.getScrollY();
        render();
        ui.post(() -> scroll.scrollTo(0, y));
    }

    /** 余额/额度小格；second=true 时左边留间距 */
    private View statBox(String label, String value, int color) {
        return statBox(label, value, color, false);
    }

    private View statBox(String label, String value, int color, boolean gap) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView l = U.tv(this, label, 10.5f, U.faintText());
        l.setMaxLines(1);
        box.addView(l);
        TextView v = U.bold(this, value, 13f, color);
        v.setMaxLines(1);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        box.addView(v, hpad(0, 2, 0, 0));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = U.dp(this, gap ? 8 : 0);
        box.setLayoutParams(lp);
        return box;
    }

    /** 金额显示（站点用美元计价），去掉多余的 0 */
    private String money(double v) {
        if (v < 0) return "—";
        String t = String.format(java.util.Locale.US, "%.4f", v);
        while (t.endsWith("0")) t = t.substring(0, t.length() - 1);
        if (t.endsWith(".")) t = t.substring(0, t.length() - 1);
        return "$" + t;
    }

    /** 只登录这一个账号：先读页面上的值，再单独登录，不碰别人的令牌 */
    private void loginAccount(final Model.Account a) {
        if (a.email == null || a.email.trim().isEmpty()) { U.toast(this, "先填登录邮箱"); return; }
        if (a.password == null || a.password.isEmpty()) { U.toast(this, "先填登录密码"); return; }
        U.toast(this, "正在登录 " + a.email + " …");
        new Thread(() -> {
            boolean ok;
            String err = "";
            try {
                SiteSync.relogin(a);
                ok = true;
            } catch (Exception e) {
                ok = false;
                err = e.getMessage() == null ? "登录失败" : e.getMessage();
                a.lastError = err;
            }
            final boolean fok = ok;
            final String ferr = err;
            App.saveAsync();
            ui.post(() -> {
                lastStructKey = null;
                render();
                U.toast(this, fok ? "已登录 " + a.email + "（独立登录态）"
                        : "登录失败：" + ferr);
            });
        }, "site-login").start();
    }

    /** 只退出这一个账号的登录态，密钥与配置保留 */
    private void logoutAccount(final Model.Account a) {
        a.logout();
        a.lastError = "";
        App.saveAsync();
        lastStructKey = null;
        render();
        U.toast(this, "已退出 " + a.email + "，其他账号不受影响");
    }

    /** 把页面上改过的三个值写回账号；有改动就返回 true */
    private boolean applyAccountEdits(Model.Account a, EditText edSite, EditText edMail, EditText edPass) {
        return applyAccountEdits(a, edSite, edMail, edPass, null);
    }

    private boolean applyAccountEdits(Model.Account a, EditText edSite, EditText edMail,
                                      EditText edPass, EditText edNote) {
        if (edNote != null) {
            String n = edNote.getText().toString().trim();
            if (!n.equals(a.note == null ? "" : a.note)) { a.note = n; }
        }
        String site = edSite.getText().toString().trim();
        String mail = edMail.getText().toString().trim();
        String pw = edPass.getText().toString();
        if (site.isEmpty() || mail.isEmpty()) {
            U.toast(this, "站点地址和邮箱不能为空");
            return false;
        }
        boolean siteChanged = !site.equals(a.origin());
        boolean mailChanged = !mail.equals(a.email);
        boolean pwChanged = !pw.equals(a.password == null ? "" : a.password);
        a.base = site;
        a.email = mail;
        a.password = pw;
        if (siteChanged || mailChanged || pwChanged) {
            // 换了站点或账号：旧令牌作废，重新登录
            a.token = "";
            a.tokenAt = 0;
            a.lastError = "";
            App.saveAsync();
        }
        return true;
    }

    /** 配置改了之后重新渲染 + 同步（保留其余账号不动） */
    private void editAccountInlineSaved(final Model.Account a) {
        App.saveAsync();
        lastStructKey = null;
        render();
        syncAccount(a, true);
    }

    private void confirmRemoveAccount(final Model.Account a) {
        M3.danger(this, "删除账号", "将停止同步并解除本机关联；已抓取的密钥会一起删除（手动导入的保留）。",
                "删除", () -> {
                    String pid = providerIdOf(a);
                    List<Model.Key> gone = new ArrayList<>(App.store.keysOf(pid));
                    App.store.keys.removeAll(gone);
                    for (java.util.Iterator<Model.Provider> it = App.store.providers.iterator(); it.hasNext(); ) {
                        if (a.id.equals(it.next().accountId)) it.remove();
                    }
                    App.store.accounts.remove(a);
                    App.store.invalidate();
                    lastStructKey = null;
                    App.saveAsync();
                    render();
                    U.toast(this, "已删除账号");
                });
    }

    private TextView configLabel(String text) {
        TextView t = U.bold(this, text, 11, U.faintText());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = U.dp(this, 10);
        lp.bottomMargin = U.dp(this, 5);
        t.setLayoutParams(lp);
        return t;
    }

    /** 展开区里的分区标题（带一条细分隔感，让长卡片有层次） */
    private View sectionLabel(String text) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView t = U.tv(this, text, 10.5f, U.faintText());
        t.setLetterSpacing(0.08f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(t);
        return box;
    }

    private View statusLine(String text, int color) {
        TextView t = U.tv(this, text, 11.5f, color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = U.dp(this, 8);
        t.setLayoutParams(lp);
        return t;
    }

    private void accountMenu(final Model.Account a) {
        M3.MenuItem[] items = {
                M3.item("立即同步", R.drawable.ic_sync, "抓取最新密钥与备注", false),
                M3.item("修改账号 / 密码", R.drawable.ic_create, a.email, false),
                M3.item("改名（网关显示名）", R.drawable.ic_create, null, false),
                M3.divider(),
                M3.item("删除这个账号", R.drawable.ic_delete, "本机密钥是否保留可选", true)
        };
        M3.menu(this, a.origin().replaceFirst("^https?://", ""), items, null, null, i -> {
            switch (i) {
                case 0: syncAccount(a, true); break;
                case 1: editAccount(a); break;
                case 2: {
                    Model.Provider p = null;
                    for (Model.Provider x : App.store.providers) if (a.id.equals(x.accountId)) { p = x; break; }
                    if (p == null) { U.toast(this, "这个账号还没同步过"); return; }
                    renameProvider(p);
                    break;
                }
                case 3: {
                    M3.danger(this, "删除账号", "将停止同步并解除本机关联；已抓取的密钥会一起删除（手动导入的保留）。",
                            "删除", () -> {
                                App.store.accounts.remove(a);
                                List<Model.Key> gone = new ArrayList<>(App.store.keysOf(
                                        providerIdOf(a)));
                                App.store.keys.removeAll(gone);
                                for (java.util.Iterator<Model.Provider> it = App.store.providers.iterator();
                                     it.hasNext(); ) {
                                    if (a.id.equals(it.next().accountId)) it.remove();
                                }
                                App.store.invalidate();
                                lastStructKey = null;
                                App.saveAsync();
                                render();
                                U.toast(this, "已删除账号");
                            });
                    break;
                }
            }
        }).show();
    }

    private String providerIdOf(Model.Account a) {
        for (Model.Provider x : App.store.providers) if (a.id.equals(x.accountId)) return x.id;
        return "";
    }

    /**
     * 页内直接新增一个账号行（不弹窗）：
     * 新行默认带上 keyruo.com，填完邮箱密码点「保存并同步」即可；已有账号完全不受影响。
     */
    private void addAccountInline() {
        String base = "https://keyruo.com";
        // 沿用上一个账号的站点，连续添加同站点不同账号时少打一次字
        if (!App.store.accounts.isEmpty()) {
            base = App.store.accounts.get(App.store.accounts.size() - 1).origin();
        }
        Model.Account a = new Model.Account(App.uid("a"), base, "");
        a.expanded = true;          // 新加的直接展开，方便立刻填账号密码
        App.store.accounts.add(a);
        lastStructKey = null;
        render();
        // 滚到新行并聚焦邮箱
        ui.post(() -> {
            scroll.smoothScrollTo(0, Math.max(0, list.getHeight()));
            U.toast(this, "新账号已添加：填好邮箱和密码后点「保存并同步」");
        });
    }

    /** 新增 / 编辑账号（保留：从菜单里修改时仍可用弹窗方式） */
    private void editAccount(final Model.Account exist) {
        final EditText base = DialogX.field(this, "站点地址", exist == null ? "https://keyruo.com" : exist.origin(), false);
        final EditText email = DialogX.field(this, "登录邮箱", exist == null ? "" : exist.email, false);
        final EditText pass = DialogX.password(this, "登录密码", exist == null ? "" : exist.password);

        LinearLayout box = U.col(this);
        box.addView(formLabel("站点地址"));
        box.addView(base);
        box.addView(formLabel("登录邮箱"));
        box.addView(email);
        box.addView(formLabel("登录密码"));
        box.addView(pass);
        TextView hint = U.tv(this, "密码只保存在本机；支持 keyruo.com 一类面板（/api/v1 接口）", 11.5f, U.faintText());
        box.addView(hint, hpad(0, 10, 0, 0));

        final M3.Sheet sheet = M3.Sheet.build(this)
                .title(exist == null ? "登录站点" : "修改账号")
                .subtitle("登录后自动抓取该账号下的全部密钥")
                .body(box);
        sheet.actions(exist == null ? "登录并同步" : "保存并同步", () -> {
            String b = base.getText().toString().trim();
            String e = email.getText().toString().trim();
            String pw = pass.getText().toString();
            if (b.isEmpty() || e.isEmpty() || pw.isEmpty()) {
                U.toast(this, "地址、邮箱、密码都要填");
                return;
            }
            Model.Account a = exist;
            boolean fresh = a == null;
            if (fresh) {
                a = new Model.Account(App.uid("a"), b, e);
                App.store.accounts.add(a);
            }
            a.base = b;
            a.email = e;
            a.password = pw;
            a.token = "";
            a.tokenAt = 0;
            sheet.dismiss();
            syncAccount(a, fresh);
        }, "取消", () -> sheet.dismiss());
        sheet.show();
    }

    private TextView formLabel(String text) {
        TextView t = U.bold(this, text, 11.5f, U.faintText());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = U.dp(this, 12);
        lp.bottomMargin = U.dp(this, 6);
        t.setLayoutParams(lp);
        return t;
    }

    /** 后台同步 + 进度提示 */
    private void syncAccount(final Model.Account a, final boolean autoProbe) {
        final String script = Scripts.effective(a, App.store);
        U.toast(this, "正在登录 " + a.origin().replaceFirst("^https?://", "")
                + (script.isEmpty() ? " …" : " （含脚本）…"));
        new Thread(() -> {
            // 1) 先用内置逻辑抓取；失败但有脚本时再交给脚本兜底
            List<SiteSync.RemoteKey> remote = null;
            String builtinErr = null;
            try {
                remote = SiteSync.fetchForScript(a);
            } catch (Exception e) {
                builtinErr = e.getMessage() == null ? "抓取失败" : e.getMessage();
            }
            final List<SiteSync.RemoteKey> fRemote = remote;
            final String fErr = builtinErr;

            if (script.isEmpty()) {
                final SiteSync.Result r = fRemote == null
                        ? errResult(a, fErr) : SiteSync.mergeOnly(App.store, a, fRemote);
                if (!a.statOk) {
                    ui.post(() -> runStatsAuto(a, r, autoProbe));
                    return;
                }
                finishSync(a, r, autoProbe);
                return;
            }

            // 2) 有脚本：在主线程跑 WebView，把结果带回来再合并
            ui.post(() -> {
                String keysJson = keysToJson(fRemote);
                String input = Scripts.inputJson(a, keysJson);
                ScriptRunner.Mode mode = ScriptRunner.detectMode(script);
                final StringBuilder buf = new StringBuilder();
                ScriptRunner.run(this, a, script, input, mode, false,
                        (text, err) -> {
                            if (buf.length() < 3000) buf.append(err ? "✕ " : "· ").append(text).append('\n');
                        },
                        (out, raw, logList) -> {
                            // 记下这次脚本执行的日志与结论，账号卡片上能直接看到
                            a.scriptLog = buf.toString();
                            a.scriptStatus = (out == null ? "脚本无输出"
                                    : (out.error != null ? "脚本异常：" + out.error
                                    : (mode == ScriptRunner.Mode.PAGE ? "页面脚本已执行" : "数据处理完成")))
                                    + " · " + logList.size() + " 条日志";
                            a.scriptAt = System.currentTimeMillis();
                            new Thread(() -> {
                                SiteSync.Result r;
                                if (out != null && out.error != null && fRemote == null) {
                                    r = errResult(a, out.error);
                                } else {
                                    List<SiteSync.RemoteKey> list = fRemote;
                                    if (out != null) {
                                        if (out.keysJson != null) {
                                            List<SiteSync.RemoteKey> fromScript = SiteSync.parseRemoteKeys(out.keysJson);
                                            if (!fromScript.isEmpty()) list = fromScript;
                                        }
                                        if (!Double.isNaN(out.balance)) { a.balance = out.balance; a.balAt = System.currentTimeMillis(); }
                                        if (!Double.isNaN(out.quota)) a.quotaLimit = out.quota;
                                        if (!Double.isNaN(out.quotaUsed)) a.quotaUsed = out.quotaUsed;
                                    }
                                    r = list == null ? errResult(a, fErr) : SiteSync.mergeOnly(App.store, a, list);
                                }
                                // 内置接口没拿到统计 → 交给统计脚本（内置「站点统计抓取」）补一次
                                if (!a.statOk) {
                                    final String stScript = a.statScript != null && !a.statScript.trim().isEmpty()
                                            ? a.statScript : ScriptRunner.builtinStatsScript(this);
                                    if (!stScript.isEmpty()) {
                                        final String stInput = Scripts.inputJson(a, keysJson);
                                        ScriptRunner.run(MainActivity.this, a, stScript, stInput,
                                                ScriptRunner.Mode.PAGE, false, null,
                                                (o2, raw2, logs2) -> {
                                                    ScriptRunner.applyStats(o2, a);
                                                    a.statScriptAt = System.currentTimeMillis();
                                                    a.statScriptStatus = a.statOk
                                                            ? "同步时自动抓取成功" : "未取到统计";
                                                    App.saveAsync();
                                                    finishSync(a, r, autoProbe);
                                                });
                                        return;
                                    }
                                }
                                finishSync(a, r, autoProbe);
                            }, "site-sync-merge").start();
                        });
            });
        }, "site-sync").start();
    }

    private SiteSync.Result errResult(Model.Account a, String err) {
        SiteSync.Result r = new SiteSync.Result();
        r.ok = false;
        r.error = err == null ? "同步失败" : err;
        a.lastError = r.error;
        return r;
    }

    /** 同步末尾：内置接口没拿到统计时，自动跑一次统计脚本（内置或自定义） */
    private void runStatsAuto(final Model.Account a, final SiteSync.Result r,
                              final boolean autoProbe) {
        final String stScript = a.statScript != null && !a.statScript.trim().isEmpty()
                ? a.statScript : ScriptRunner.builtinStatsScript(this);
        if (stScript.isEmpty()) { finishSync(a, r, autoProbe); return; }
        final String input = Scripts.inputJson(a, keysToJsonForScript(providerIdOf(a)));
        ScriptRunner.run(this, a, stScript, input, ScriptRunner.Mode.PAGE, false, null,
                (o, raw, logs) -> {
                    ScriptRunner.applyStats(o, a);
                    a.statScriptAt = System.currentTimeMillis();
                    a.statScriptStatus = a.statOk ? "同步时自动抓取成功" : "未取到统计";
                    App.saveAsync();
                    finishSync(a, r, autoProbe);
                });
    }

    private void finishSync(final Model.Account a, final SiteSync.Result r, final boolean autoProbe) {
        App.saveAsync();
        ui.post(() -> {
            lastStructKey = null;
            render();
            if (!r.ok) {
                U.toast(this, "同步失败：" + r.error);
                return;
            }
            U.toast(this, r.summary());
            if (autoProbe && App.store.settings.autoProbeOnImport) {
                List<Model.Key> ks = App.store.keysOf(r.providerId);
                if (!ks.isEmpty()) probeAllKeys(ks, "正在检测 " + a.email);
            }
        });
    }

    /** 把已有远程密钥序列化给脚本用 */
    private String keysToJson(List<SiteSync.RemoteKey> list) {
        org.json.JSONArray arr = new org.json.JSONArray();
        if (list != null) for (SiteSync.RemoteKey k : list) {
            org.json.JSONObject o = new org.json.JSONObject();
            try {
                o.put("id", k.id); o.put("name", k.name); o.put("key", k.key);
                o.put("status", k.status); o.put("group_id", k.groupId);
                o.put("group_name", k.groupName); o.put("quota", k.quota);
                o.put("quota_used", k.quotaUsed);
            } catch (Exception ignored) {}
            arr.put(o);
        }
        return arr.toString();
    }

    /** 脚本状态一句话：文件名 + 结论 + 日志条数 */
    private String scriptStatusLine(Model.Account a) {
        boolean has = (a.script != null && !a.script.trim().isEmpty())
                || (App.store.settings.sharedScript != null && !App.store.settings.sharedScript.trim().isEmpty());
        if (!has) return "";
        String file = a.scriptFile == null || a.scriptFile.isEmpty()
                ? (a.script != null && !a.script.trim().isEmpty() ? "账号脚本" : "共用脚本")
                : a.scriptFile;
        if (a.scriptAt == 0) return "脚本 " + file + " · 还没运行过 ›";
        String st = a.scriptStatus == null || a.scriptStatus.isEmpty() ? "已运行" : a.scriptStatus;
        return "脚本 " + file + " · " + st + " · 看日志 ›";
    }

    /** 查看上次脚本执行日志（就是判断「成没成功」的地方） */
    private void showScriptLog(final Model.Account a) {
        String log = a.scriptLog == null || a.scriptLog.isEmpty() ? "（没有日志）" : a.scriptLog;
        LinearLayout box = U.group(this);
        box.addView(U.tv(this, a.scriptStatus == null || a.scriptStatus.isEmpty()
                ? "运行于 " + App.ts(a.scriptAt) : a.scriptStatus + " · " + App.ts(a.scriptAt),
                11.5f, U.TEXT2), hpad(0, 0, 0, 8));
        TextView tv = U.tv(this, log, 10.5f, U.faintText());
        tv.setLineSpacing(U.dp(this, 2), 1f);
        tv.setPadding(U.dp(this, 10), U.dp(this, 8), U.dp(this, 10), U.dp(this, 8));
        tv.setBackgroundResource(R.drawable.bg_input);
        android.widget.ScrollView sc = new android.widget.ScrollView(this);
        sc.addView(tv);
        box.addView(sc, new LinearLayout.LayoutParams(-1, U.dp(this, 260)));
        final M3.Sheet sheet = M3.Sheet.build(this)
                .title("脚本日志 · " + a.label())
                .subtitle("console 输出与 fetch 结果都在这里")
                .body(box);
        sheet.actions("复制日志", () -> U.copy(this, log, "日志已复制"), "关闭", sheet::dismiss);
        sheet.show();
    }

    /**
     * 站点统计脚本：因为「统计接口」各家站点都不一样，App 不猜了——
     * 用一段在站点页面环境里跑的脚本去抓（可读 localStorage、可带令牌请求任意接口）。
     * 内置一段「站点统计抓取」脚本，也可以换成自己的。
     */
    private void statsScriptSheet(final Model.Account a) {
        final String builtin = ScriptRunner.builtinStatsScript(this);
        final boolean usingBuiltin = a.statScript == null || a.statScript.trim().isEmpty();

        LinearLayout box = U.group(this);
        box.addView(U.bold(this, "让脚本去站点里抓统计", 13f, U.TEXT));
        box.addView(U.tv(this, "统计接口因站点而异，App 不写死：脚本在账号的站点页面里执行，"
                + "能读 localStorage 的登录态、能带令牌请求任意接口，结果写回「数据统计」。",
                11.5f, U.faintText()), hpad(0, 6, 0, 0));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setBackground(U.rr(U.CARD2, 10, this));
        info.setPadding(U.dp(this, 12), U.dp(this, 10), U.dp(this, 12), U.dp(this, 10));
        info.addView(U.tv(this, "当前：", 10.5f, U.faintText()));
        info.addView(U.bold(this, usingBuiltin ? "内置统计抓取脚本"
                        + (builtin.isEmpty() ? "（未找到）" : "（" + builtin.length() + " 字符）")
                        : a.statScriptName.isEmpty() ? "自定义统计脚本" : a.statScriptName,
                12f, U.PRIMARY), hpad(0, 3, 0, 0));
        String lastSt = a.statScriptAt <= 0 ? "还没运行过"
                : (a.statScriptStatus.isEmpty() ? "上次运行 " + App.ts(a.statScriptAt) : a.statScriptStatus)
                + " · " + App.ts(a.statScriptAt);
        info.addView(U.tv(this, lastSt, 10.5f, U.faintText()), hpad(0, 4, 0, 0));
        box.addView(info, hpad(0, 10, 0, 0));

        final TextView statusTv = U.tv(this, "", 10.5f, U.faintText());
        statusTv.setPadding(0, U.dp(this, 10), 0, 0);
        box.addView(statusTv);

        final TextView logsTv = U.tv(this, "", 10f, U.faintText());
        logsTv.setLineSpacing(U.dp(this, 1.5f), 1f);
        logsTv.setPadding(U.dp(this, 10), U.dp(this, 8), U.dp(this, 10), U.dp(this, 8));
        logsTv.setBackgroundResource(R.drawable.bg_input);
        logsTv.setVisibility(View.GONE);
        android.widget.ScrollView sc = new android.widget.ScrollView(this);
        sc.setBackgroundResource(R.drawable.bg_input);
        logsTv.setBackground(null);
        sc.addView(logsTv);
        box.addView(sc, new LinearLayout.LayoutParams(-1, U.dp(this, 120)));

        if (a.statLog == null || a.statLog.isEmpty()) {
            // 没日志就不占位置（整块高度给说明与来源）
            logsTv.setVisibility(View.GONE);
            sc.setVisibility(View.GONE);
        } else {
            logsTv.setVisibility(View.VISIBLE);
            logsTv.setText(a.statLog);
        }

        final M3.Sheet sheet = M3.Sheet.build(this)
                .title("站点统计脚本")
                .subtitle(a.label())
                .body(box);

        TextView btnRun = U.bold(this, "运行并解析", 12.5f, U.onPrimary());
        btnRun.setGravity(Gravity.CENTER);
        btnRun.setBackground(U.rr(U.PRIMARY, 12, this));
        btnRun.setPadding(0, U.dp(this, 12), 0, U.dp(this, 12));
        btnRun.setClickable(true);
        btnRun.setOnClickListener(v -> {
            String script = usingBuiltin ? builtin : a.statScript;
            if (script == null || script.trim().isEmpty()) {
                U.toast(this, builtin.isEmpty() ? "内置脚本没找到，请手动导入" : "先用「导入脚本」选一个");
                return;
            }
            runStatsScript(a, script, statusTv, logsTv);
        });
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.addView(btnRun, new LinearLayout.LayoutParams(-1, -2));
        btnRow.setPadding(0, U.dp(this, 12), 0, 0);
        box.addView(btnRow);

        // 脚本来源切换 / 导入 / 查看
        LinearLayout ops = new LinearLayout(this);
        ops.setOrientation(LinearLayout.HORIZONTAL);
        ops.setWeightSum(3f);
        ops.setPadding(0, U.dp(this, 8), 0, 0);
        TextView bIn = U.tv(this, "内置脚本", 11.5f, usingBuiltin ? U.OK : U.PRIMARY);
        TextView bFile = U.tv(this, "导入脚本", 11.5f, U.PRIMARY);
        TextView bView = U.tv(this, "看脚本", 11.5f, U.PRIMARY);
        int[][] dummy = {};
        for (TextView t : new TextView[]{bIn, bFile, bView}) {
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, U.dp(this, 9), 0, U.dp(this, 9));
            t.setClickable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.leftMargin = U.dp(this, 4);
            lp.rightMargin = U.dp(this, 4);
            ops.addView(t, lp);
        }
        bIn.setOnClickListener(v -> {
            a.statScript = "";
            a.statScriptName = "";
            App.saveAsync();
            sheet.dismiss();
            statsScriptSheet(a);
            U.toast(this, "已切回内置统计抓取脚本");
        });
        bFile.setOnClickListener(v -> {
            sheet.dismiss();
            pickStatsScriptFile(a);
        });
        bView.setOnClickListener(v -> {
            String script = usingBuiltin ? builtin : a.statScript;
            LinearLayout sb = U.group(this);
            TextView tv = U.tv(this, script, 10f, U.faintText());
            tv.setLineSpacing(U.dp(this, 1.5f), 1f);
            tv.setPadding(U.dp(this, 10), U.dp(this, 8), U.dp(this, 10), U.dp(this, 8));
            tv.setBackgroundResource(R.drawable.bg_input);
            android.widget.ScrollView s2 = new android.widget.ScrollView(this);
            s2.addView(tv);
            sb.addView(s2, new LinearLayout.LayoutParams(-1, U.dp(this, 320)));
            M3.Sheet s3 = M3.Sheet.build(this).title(usingBuiltin ? "内置统计抓取脚本" : "自定义统计脚本")
                    .subtitle("可改好后再从文件导入替换").body(sb);
            s3.actions("关闭", s3::dismiss, "", null);
            s3.show();
        });
        box.addView(ops);

        box.addView(U.tv(this, "输出：window.__gwOut = { totalTokens, inputTokens, outputTokens, "
                + "cacheTokens, requests, totalCost, todayCost, avgLatencyMs }，缺的字段不覆盖。",
                10.5f, U.faintText()), hpad(0, 10, 0, 0));

        sheet.actions("", null, "关闭", sheet::dismiss);
        sheet.show();
    }

    /** 运行统计脚本：Page 模式（站点页面环境）跑，日志留在弹层里 */
    private void runStatsScript(final Model.Account a, final String script,
                                final TextView statusTv, final TextView logsTv) {
        final ScriptRunner.Mode mode = ScriptRunner.detectMode(script);
        final StringBuilder buf = new StringBuilder();
        if (statusTv != null) {
            statusTv.setTextColor(U.PRIMARY);
            statusTv.setText("运行中…（" + (mode == ScriptRunner.Mode.PAGE ? "站点页面模式，最多 20 秒" : "数据处理模式") + "）");
        }
        if (logsTv != null) {
            logsTv.setVisibility(View.VISIBLE);
            logsTv.setText("");
        }
        final String input = Scripts.inputJson(a, keysToJsonForScript(providerIdOf(a)));
        ScriptRunner.run(this, a, script, input, mode, false,
                (text, err) -> {
                    if (buf.length() > 6000) return;
                    buf.append(err ? "✕ " : "· ").append(text).append('\n');
                    if (logsTv != null) logsTv.setText(buf.toString());
                },
                (out, raw, logList) -> {
                    boolean ok = out != null && ScriptRunner.applyStats(out, a);
                    String head;
                    if (out != null && out.error != null) {
                        head = "没取到：" + out.error;
                    } else if (ok) {
                        head = "统计已更新 · " + Metrics.tok(a.statTotalTokens)
                                + (a.statRequests > 0 ? " · " + a.statRequests + " 次请求" : "")
                                + (a.statAvgLatency >= 0 ? " · " + Metrics.dur(a.statAvgLatency) : "");
                    } else {
                        head = "脚本没有返回统计字段（看下面的日志）";
                    }
                    a.statLog = buf.toString().length() > 4000
                            ? buf.toString().substring(0, 4000) : buf.toString();
                    a.statScriptStatus = head;
                    a.statScriptAt = System.currentTimeMillis();
                    if (!ok) a.statError = "脚本未取到统计";
                    App.saveAsync();
                    final String h = head;
                    runOnUiThread(() -> {
                        if (statusTv != null) {
                            statusTv.setTextColor(ok ? U.OK : U.BAD);
                            statusTv.setText(h + " · " + logList.size() + " 条日志");
                        }
                        if (logsTv != null && buf.length() > 0) logsTv.setText(buf.toString());
                        lastStructKey = null;
                        render();
                        U.toast(this, h);
                    });
                });
    }

    /** 导入统计脚本（.js） */
    private void pickStatsScriptFile(final Model.Account a) {
        pendingStatsAccount = a;
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("*/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(i, REQ_STAT_SCRIPT); }
        catch (Exception e) { U.toast(this, "无法打开文件选择器"); }
    }

    /** 打开脚本文件选择器 */
    private void pickScriptFile() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("*/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(i, REQ_SCRIPT); }
        catch (Exception e) { U.toast(this, "无法打开文件选择器"); }
    }

    /**
     * 跑一次脚本并把过程写进日志面板。
     * @param offline true = 离线演练（不真的联网，只看脚本流程）；false = 真跑
     */
    private void runScript(final Model.Account a, final boolean offline,
                           final TextView statusTv, final TextView logsTv) {
        final String script = a.script == null || a.script.trim().isEmpty()
                ? App.store.settings.sharedScript : a.script;
        if (script == null || script.trim().isEmpty()) {
            U.toast(this, "还没有脚本，先粘贴或从文件导入");
            return;
        }
        final ScriptRunner.Mode mode = ScriptRunner.detectMode(script);
        final boolean page = mode == ScriptRunner.Mode.PAGE;
        if (offline && !page) {
            // 数据处理脚本本来就离线跑
        }

        final StringBuilder logBuf = new StringBuilder();
        final String[] status = {"运行中…"};
        if (statusTv != null) {
            statusTv.setTextColor(U.PRIMARY);
            statusTv.setText("运行中…（" + (page ? "页面脚本" : "数据处理脚本")
                    + (offline ? " · 离线演练" : "") + "）");
        }
        if (logsTv != null) {
            logBuf.setLength(0);
            logsTv.setVisibility(View.VISIBLE);
            logsTv.setText("");
        }
        U.toast(this, page ? "正在页面模式执行（最多 20 秒）…" : "正在执行脚本…");

        final String pid = providerIdOf(a);
        final String keysJson = keysToJsonForScript(pid);
        final String input = Scripts.inputJson(a, keysJson);

        ScriptRunner.run(this, a, script, input, mode, offline,
                (text, err) -> {
                    if (logBuf.length() > 6000) return;
                    logBuf.append(err ? "✕ " : "· ").append(text).append('\n');
                    if (logsTv != null) logsTv.setText(logBuf.toString());
                },
                (out, raw, logList) -> {
                    boolean ok = out != null;
                    String head;
                    if (out != null && out.error != null) {
                        ok = false;
                        head = "脚本异常：" + out.error;
                    } else if (out == null) {
                        ok = false;
                        head = page ? "已执行完毕（页面脚本通常不返回数据）" : "没有返回结果";
                    } else if (out.keysJson != null) {
                        head = "成功 · 返回 " + SiteSync.parseRemoteKeys(out.keysJson).size() + " 个密钥";
                    } else if (!Double.isNaN(out.balance)) {
                        head = "成功 · 余额 " + money(out.balance);
                    } else {
                        head = "已执行（脚本未返回数据）";
                    }
                    status[0] = head + " · " + logList.size() + " 条日志 · " + App.ts(System.currentTimeMillis());
                    final String full = logBuf.length() == 0
                            ? (page ? "（脚本没有输出；页面脚本一般靠 console.log 记录）" : "（无输出）")
                            : logBuf.toString();

                    a.scriptLog = full.length() > 4000 ? full.substring(0, 4000) : full;
                    a.scriptStatus = head + " · " + logList.size() + " 条日志";
                    a.scriptAt = System.currentTimeMillis();
                    App.saveAsync();

                    if (statusTv != null) {
                        statusTv.setTextColor(ok ? U.OK : U.BAD);
                        statusTv.setText(a.scriptStatus + " · " + App.ts(a.scriptAt));
                    }
                    if (logsTv != null) {
                        logsTv.setVisibility(View.VISIBLE);
                        logsTv.setText(full);
                    }
                    lastStructKey = null;
                    render();
                    U.toast(this, head);
                    // 脚本带回统计（例如内置「站点统计抓取」）→ 直接写进账号
                    if (out != null && ScriptRunner.applyStats(out, a)) {
                        App.saveAsync();
                        lastStructKey = null;
                        render();
                        U.toast(this, "统计已更新：" + Metrics.tok(a.statTotalTokens));
                    }
                    // 「应用到同步」：数据处理结果直接落库
                    if (out != null && out.keysJson != null) {
                        List<SiteSync.RemoteKey> list = SiteSync.parseRemoteKeys(out.keysJson);
                        if (!list.isEmpty()) {
                            SiteSync.Result r = SiteSync.mergeOnly(App.store, a, list);
                            App.saveAsync();
                            render();
                            U.toast(this, "已把脚本结果写进本机：" + r.summary());
                        }
                    }
                });
    }

    private String keysToJsonForScript(String pid) {
        return keysToJson(App.store.keysOf(pid).isEmpty() ? null : toRemote(App.store.keysOf(pid)));
    }

    private List<SiteSync.RemoteKey> toRemote(List<Model.Key> ks) {
        List<SiteSync.RemoteKey> out = new ArrayList<>();
        for (Model.Key k : ks) {
            SiteSync.RemoteKey r = new SiteSync.RemoteKey();
            r.id = k.remoteId == null ? "" : k.remoteId;
            r.name = k.note == null ? "" : k.note;
            r.key = k.value;
            r.status = k.remoteStatus == null ? "" : k.remoteStatus;
            r.groupName = k.groupName == null ? "" : k.groupName;
            r.quota = k.quota;
            r.quotaUsed = k.quotaUsed;
            out.add(r);
        }
        return out;
    }

    /** 所有账号共用的脚本（账号独立脚本优先） */
    private void editSharedScript() {
        final EditText et = DialogX.field(this,
                "window.__gw 里有 keys / token / balance；把结果写到 window.__gwOut",
                App.store.settings.sharedScript, true);
        et.setTextSize(11.5f);
        et.setMinHeight(U.dp(this, 180));
        LinearLayout box = U.group(this);
        box.addView(U.tv(this, "对所有账号生效；某个账号单独设了脚本时以那个为准。\n"
                + "输入：window.__gw = { origin, email, token, keys[] }\n"
                + "输出：window.__gwOut = { keys:[...], balance, quota, quotaUsed }\n"
                + "在本机沙箱运行、不允许联网，留空 = 不使用脚本。", 11f, U.faintText()));
        box.addView(et, hpad(0, 10, 0, 0));
        LinearLayout tools2 = new LinearLayout(this);
        tools2.setOrientation(LinearLayout.HORIZONTAL);
        tools2.setWeightSum(2f);
        tools2.setPadding(0, U.dp(this, 10), 0, 0);
        tools2.addView(button("从文件导入", R.drawable.ic_upload, v -> {
            pendingScriptTarget = null;
            pickScriptFile();
        }), weightOnly());
        tools2.addView(button("试运行", R.drawable.ic_bolt, v -> {
            App.store.settings.sharedScript = et.getText().toString();
            App.saveAsync();
            Model.Account probe = App.store.accounts.isEmpty() ? null : App.store.accounts.get(0);
            if (probe == null) { U.toast(this, "先添加一个站点账号，才能试运行"); return; }
            Model.Account tmp = probe;
            String keep = tmp.script;
            tmp.script = et.getText().toString();
            runScript(tmp, true, null, null);
            tmp.script = keep;
        }), weightMargin(8));
        box.addView(tools2);

        final M3.Sheet sheet = M3.Sheet.build(this)
                .title("共用 JS 脚本")
                .subtitle("给所有站点账号用同一段适配脚本")
                .body(box);
        sheet.actions("保存", () -> {
            App.store.settings.sharedScript = et.getText().toString();
            App.saveAsync();
            lastStructKey = null;
            render();
            sheet.dismiss();
            U.toast(this, App.store.settings.sharedScript.trim().isEmpty()
                    ? "已清空共用脚本" : "已保存共用脚本");
        }, "取消", sheet::dismiss);
        sheet.show();
    }

    /** 编辑某个账号的脚本（独立脚本，留空则用共用脚本） */
    private void editAccountScript(final Model.Account a) {
        final EditText et = DialogX.field(this, "window.__gw 里有 keys / token / balance；把结果写到 window.__gwOut", a.script, true);
        et.setTextSize(11.5f);
        et.setMinHeight(U.dp(this, 180));
        LinearLayout box = U.group(this);
        box.addView(U.tv(this, "输入：window.__gw = { origin, email, token, keys[] }\n"
                + "输出：window.__gwOut = { keys:[...], balance, quota, quotaUsed }\n"
                + "留空表示用「设置 → 共用脚本」；脚本在本机沙箱运行，不允许联网。", 11f, U.faintText()));
        box.addView(et, hpad(0, 10, 0, 0));
        final M3.Sheet sheet = M3.Sheet.build(this)
                .title("JS 脚本 · " + a.label())
                .subtitle("用来适配站点接口差异，可独立也可共用")
                .body(box);
        sheet.actions("保存脚本", () -> {
            a.script = et.getText().toString();
            App.saveAsync();
            lastStructKey = null;
            render();
            sheet.dismiss();
            U.toast(this, a.script.trim().isEmpty() ? "已清空：这个账号改用共用脚本" : "已保存这个账号的脚本");
        }, "取消", sheet::dismiss);
        sheet.show();
    }

    /* -------- 设置页用的小组件 -------- */

    private LinearLayout.LayoutParams hpad(int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.leftMargin = U.dp(this, l); p.topMargin = U.dp(this, t);
        p.rightMargin = U.dp(this, r); p.bottomMargin = U.dp(this, b);
        return p;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(0xFF232A33);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, 1));
        return v;
    }

    private interface OnBool { void on(View row, boolean checked); }
    private interface OnInt { void on(int value); }

    /** 开关行：文字 + M3 Switch（自绘，不用原生 CheckBox） */
    /** 低余额阈值（0 = 关闭） */
    private void editLowBalance() {
        LinearLayout box = U.group(this);
        box.addView(U.tv(this, "余额低于这个数值时，账号卡片标红并在顶部提示。填 0 关闭提醒。", 11.5f, U.faintText()));
        final EditText et = DialogX.field(this, "例如 5（美元）",
                App.store.settings.lowBalance <= 0 ? "" : String.valueOf(App.store.settings.lowBalance), false);
        et.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        box.addView(et, hpad(0, 10, 0, 0));
        LinearLayout quick = new LinearLayout(this);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        quick.setPadding(0, U.dp(this, 8), 0, 0);
        String[] presets = {"关闭", "$1", "$5", "$10"};
        double[] vals = {0, 1, 5, 10};
        for (int i = 0; i < presets.length; i++) {
            final double v = vals[i];
            TextView b = U.tv(this, presets[i], 11.5f, U.PRIMARY);
            b.setGravity(Gravity.CENTER);
            b.setBackground(U.rr(U.CARD2, 9, this));
            b.setPadding(0, U.dp(this, 7), 0, U.dp(this, 7));
            b.setClickable(true);
            b.setOnClickListener(x -> et.setText(v <= 0 ? "0" : String.valueOf(v)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.leftMargin = U.dp(this, i == 0 ? 0 : 6);
            quick.addView(b, lp);
        }
        box.addView(quick);
        M3.Sheet sh = M3.Sheet.build(this).title("低余额提醒").body(box);
        sh.actions("保存", () -> {
            try {
                App.store.settings.lowBalance = Double.parseDouble(et.getText().toString().trim());
            } catch (Exception e) {
                App.store.settings.lowBalance = 0;
            }
            App.saveAsync();
            sh.dismiss();
            lastStructKey = null;
            render();
            U.toast(this, App.store.settings.lowBalance > 0
                    ? "低于 " + money(App.store.settings.lowBalance) + " 时提醒" : "已关闭低余额提醒");
        }, "取消", sh::dismiss);
        sh.show();
    }

    /** 低余额的账号（用于顶部提示与卡片标红） */
    private boolean isLowBalance(Model.Account a) {
        double th = App.store.settings.lowBalance;
        return th > 0 && a.balance >= 0 && a.balance < th;
    }

    /** 顶部提示条：有账号余额低于阈值时出现 */
    private View lowBalanceBanner() {
        List<Model.Account> low = new ArrayList<>();
        for (Model.Account a : App.store.accounts) if (isLowBalance(a)) low.add(a);
        if (low.isEmpty()) return null;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBackground(U.rr(U.WARN_BG, 12, this));
        box.setPadding(U.dp(this, 12), U.dp(this, 10), U.dp(this, 12), U.dp(this, 10));
        TextView ic = U.tv(this, "!", 13f, U.WARN);
        ic.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(ic);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < low.size() && i < 3; i++) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(low.get(i).label()).append(' ').append(money(low.get(i).balance));
        }
        if (low.size() > 3) sb.append(" 等 ").append(low.size()).append(" 个");
        TextView t = U.tv(this, "余额偏低（低于 " + money(App.store.settings.lowBalance) + "）：" + sb,
                11f, U.WARN);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.leftMargin = U.dp(this, 8);
        box.addView(t, lp);
        return box;
    }

    private View prefRow(String label, boolean value, OnBool cb) {
        return prefRowWithSub(label, null, value, cb);
    }

    private View prefRowWithSub(String label, String sub, boolean value, OnBool cb) {
        View row = LayoutInflater.from(this).inflate(R.layout.item_pref_switch, list, false);
        ((TextView) row.findViewById(R.id.tv_label)).setText(label);
        TextView subTv = row.findViewById(R.id.tv_sub);
        if (sub == null || sub.isEmpty()) subTv.setVisibility(View.GONE);
        else subTv.setText(sub);
        final View sw = row.findViewById(R.id.sw);
        final boolean[] on = {value};
        applySwitch(sw, value, false);
        row.setOnClickListener(v -> {
            boolean now = !on[0];
            on[0] = now;
            applySwitch(sw, now, true);
            cb.on(row, now);
        });
        row.setBackgroundResource(R.drawable.bg_row);
        return row;
    }

    /** 自绘 M3 Switch：轨道颜色切换 + 圆点左右平移（切换时带动画） */
    private void applySwitch(View track, boolean on, boolean animate) {
        track.setSelected(on);
        track.setActivated(on);
        View thumb = (View) ((ViewGroup) track).getChildAt(0);
        float travel = U.dp(this, 48 - 22 - 8);   // 轨道宽 - 圆点 - 两侧留白
        if (animate) {
            thumb.animate().translationX(on ? travel : 0f).setDuration(160)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        } else {
            thumb.setTranslationX(on ? travel : 0f);
        }
    }

    /** 可点行：图标 + 文字 + 右箭头 */
    private View actionRow(String label, int icon, boolean danger, Runnable onClick) {
        return actionRow(label, null, icon, danger, onClick);
    }

    /**
     * 清空全部数据：以前只清网关/密钥/模型/测速，账号、余额走势、统计快照、路由组
     * 都还留着，清完还会被体检报成"残留"。现在一次清干净，并明确告诉用户会清什么。
     */
    private void clearEverythingConfirm() {
        M3.danger(this, "清空全部数据",
                "将删除本机保存的全部内容：网关、密钥、账号（含密码）、模型缓存、测速记录、"
                        + "余额走势、统计快照和路由组。站点上的数据不受影响，但本机无法恢复，"
                        + "建议先「备份全部数据」。",
                "全部清空", () -> {
                    App.store.providers.clear();
                    App.store.keys.clear();
                    App.store.models.clear();
                    App.store.pings.clear();
                    App.store.accounts.clear();
                    App.store.history.clear();
                    App.store.groups.clear();
                    App.store.invalidate();
                    App.saveAsync();
                    lastStructKey = null;
                    render();
                    U.toast(this, "已清空全部本机数据");
                });
    }

    /** 设置页数据体检行的副标题    /** 设置页数据体检行的副标题：没残留时说明「无残留」，有残留时直接报数（入口即是入口，也是状态） */
    private String healthSub() {
        int n = App.store.orphanTotal();
        return n == 0 ? "无残留，六类数据都对得上号"
                : ("发现 " + n + " 条残留，可一键清理（只动本机）");
    }

    /** 带一行灰色说明的设置行：说明能省就省在标题下面，不另占一段 */
    private View actionRow(String label, String sub, int icon, boolean danger, Runnable onClick) {
        View row = LayoutInflater.from(this).inflate(R.layout.item_action_row, list, false);
        ((TextView) row.findViewById(R.id.tv_label)).setText(label);
        TextView subTv = row.findViewById(R.id.tv_sub);
        if (sub != null && !sub.isEmpty()) {
            subTv.setText(sub);
            subTv.setVisibility(View.VISIBLE);
            subTv.setTextColor(danger ? U.alpha(U.BAD, 0.85f) : U.faintText());
        } else {
            subTv.setVisibility(View.GONE);
        }
        ((TextView) row.findViewById(R.id.tv_label)).setTextColor(danger ? U.BAD : U.TEXT);
        ImageView ic = row.findViewById(R.id.img_icon);
        if (icon == 0) ic.setVisibility(View.GONE);
        else {
            ic.setImageResource(icon);
            ic.setImageTintList(android.content.res.ColorStateList.valueOf(danger ? U.BAD : U.TEXT2));
        }
        ImageView chev = row.findViewById(R.id.img_chevron);
        chev.setImageTintList(android.content.res.ColorStateList.valueOf(
                danger ? U.alpha(U.BAD, 0.7f) : U.faintText()));
        row.setOnClickListener(v -> onClick.run());
        return row;
    }

    /** 滑块行（M3 风格 SeekBar） */
    private View sliderRow(String label, int value, int min, int max, OnInt cb) {
        LinearLayout box = U.col(this);
        box.setPadding(U.dp(this, 16), U.dp(this, 14), U.dp(this, 16), U.dp(this, 6));
        LinearLayout head = U.row(this);
        TextView name = U.tv(this, label, 14, U.TEXT);
        final TextView val = U.bold(this, String.valueOf(value), 13.5f, U.PRIMARY);
        head.addView(name, U.lp(0, -2, 1f));
        head.addView(val);
        box.addView(head);
        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(value - min);
        sb.setPadding(0, U.dp(this, 10), 0, U.dp(this, 6));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s2, int p, boolean fromUser) {
                val.setText(String.valueOf(min + p));
                cb.on(min + p);
            }
            public void onStartTrackingTouch(SeekBar s2) {}
            public void onStopTrackingTouch(SeekBar s2) {}
        });
        box.addView(sb, U.lp(-1, -2));
        return box;
    }

    /** 数值行：点开底部选择器 */
    private View intRow(String label, String valueText, final int[] values, int cur, OnInt cb) {
        View row = LayoutInflater.from(this).inflate(R.layout.item_pref_value, list, false);
        ((TextView) row.findViewById(R.id.tv_label)).setText(label);
        final TextView v = row.findViewById(R.id.tv_value);
        v.setText(valueText);
        row.setOnClickListener(x -> {
            String[] opts = new String[values.length];
            int sel = 0;
            for (int i = 0; i < values.length; i++) {
                opts[i] = values[i] + " 秒";
                if (values[i] == cur) sel = i;
            }
            M3.singleChoice(this, label, opts, sel, i -> {
                int val = values[i];
                v.setText(val + " 秒");
                cb.on(val);
            }).show();
        });
        return row;
    }

    /**
     * 数据体检：把「指向已删除对象的残留」列清楚，一键清掉。
     * 这些东西不影响使用，但会让统计数字虚高、导出出现幽灵条目。
     */
    private void healthCheckSheet() {
        final List<Model.Key> ok1 = App.store.orphanKeys();
        final List<Model.Ping> ok2 = App.store.orphanPings();
        final List<String> ok3 = App.store.orphanModelProviders();
        final List<Model.Provider> ok4 = App.store.orphanAccountProviders();
        // 总数要和「一键清理」实际清掉的条数一致：失效账号网关会连同它名下的密钥、
        // 模型缓存一起清，这里也算进去，免得用户看到「发现 5 条」却提示「已清理 7 条」。
        int total = App.store.orphanTotal();

        LinearLayout body = U.col(this);
        body.setPadding(U.dp(this, 16), U.dp(this, 4), U.dp(this, 16), U.dp(this, 8));
        if (total == 0) {
            body.addView(U.tv(this, "六类残留都是 0：密钥、测速记录、模型缓存、账号网关、"
                    + "余额走势、路由组引用全都对得上号。", 12f, U.OK));
        } else {
            // 条数已经在副标里说过一次了，正文不再重复

            final List<Model.BalancePoint> ok5 = App.store.orphanHistory();
            final List<String[]> ok6 = App.store.orphanGroupRefs();
            String[][] rows = {
                    {"孤儿密钥", ok1.size() + " 把", "所属网关（或网关指向的账号）已被删除"},
                    {"孤儿测速记录", ok2.size() + " 条", "对应密钥已不存在"},
                    {"孤儿模型缓存", ok3.size() + " 个网关", "网关已删除但模型清单还在"},
                    {"失效账号网关", ok4.size() + " 个", ok4Sub(ok4)},
                    {"孤儿余额走势", ok5.size() + " 个点", "账号已删除但走势点还留着"},
                    {"失效路由组引用", ok6.size() + " 处", "组里还挂着不存在的密钥 id"},
            };
            for (String[] r : rows) {
                if (r[1].startsWith("0 ")) continue;
                LinearLayout row = U.row(this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, U.dp(this, 7), 0, U.dp(this, 7));
                LinearLayout mid = U.col(this);
                mid.addView(U.bold(this, r[0], 12f, U.TEXT));
                mid.addView(U.tv(this, r[2], 10.5f, U.faintText()));
                row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));
                row.addView(U.tv(this, r[1], 12f, U.BAD));
                body.addView(row);
            }
            // 一句话说清「要不要紧」+「动了什么」，太长会被底部按钮挤掉
            body.addView(U.tv(this, "不影响使用，只是统计虚高；清理只动本机，不碰站点。",
                    10.5f, U.faintText()), U.lpm(this, -1, -2, 6));
        }

        M3.Sheet sh = M3.Sheet.build(this).title("数据体检")
                .subtitle(total == 0 ? "一切正常" : ("发现 " + total + " 条可清理的残留"))
                .scrollBody(body);
        if (total > 0) {
            sh.actions("一键清理", () -> {
                int n = App.store.sanitize();
                App.saveAsync();
                lastStructKey = null;
                render();
                // 清完把结论说全：清了几条、还剩几条（正常应当为 0），
                // 不让用户带着「到底清完没」的疑问关掉弹层。
                int left = App.store.orphanTotal();
                U.toast(this, left == 0
                        ? ("已清理 " + n + " 条残留数据，现在结构很干净")
                        : ("已清理 " + n + " 条，还剩 " + left + " 条"));
            }, "关闭", null);
        } else {
            sh.actions(null, null, "关闭", null);
        }
        sh.show();
    }

    /** 失效账号网关的副标题：带上会一起清掉的密钥条数 */
    private String ok4Sub(List<Model.Provider> ps) {
        int kn = 0;
        for (Model.Provider p : ps) kn += App.store.keysOf(p.id).size();
        String base = "网关指向的站点账号已被删除";
        if (kn == 0) return base;
        return base + "，会连同 " + kn + " 把密钥一起清";
    }

    /* ================== 备份 / 恢复 ================== */

    /** 备份面板：说明里面有什么、能存文件 / 分享 / 直接复制 */
    private void backupSheet() {
        M3.Sheet sh = M3.Sheet.build(this).title("备份全部数据")
                .subtitle("密钥 · 网关 · 账号 · 设置 · 模型缓存 · 统计快照");
        LinearLayout box = U.col(this);
        box.setPadding(U.dp(this, 16), U.dp(this, 4), U.dp(this, 16), U.dp(this, 8));

        int accN = App.store.accounts.size();
        int provN = 0, keyN = 0;
        for (Model.Provider p : App.store.providers) {
            if (!isManualProvider(p)) continue;
            provN++;
            keyN += App.store.keysOf(p.id).size();
        }
        int withModels = 0;
        for (java.util.List<String> ml : App.store.models.values())
            if (ml != null && !ml.isEmpty()) withModels++;
        String themeName = App.store.settings.themeMode == 1 ? "深色"
                : App.store.settings.themeMode == 2 ? "浅色" : "跟随系统";
        box.addView(U.tv(this, "这份备份里有：" + provN + " 个网关 · "
                + App.store.keys.size() + " 把密钥（手动 " + keyN + "）· "
                + accN + " 个站点账号（含密码，用于自动续期）· "
                + withModels + " 个网关的模型缓存 · "
                + "外观（" + themeName + " / " + U.THEME_NAMES[Math.max(0, Math.min(3,
                        App.store.settings.themeColor))] + "）。", 11.5f, U.faintText()));
        box.addView(U.tv(this, "文件是明文 JSON，请自己保管好；恢复时会整份替换当前数据。",
                11f, U.WARN), U.lpm(this, -1, -2, 8));

        LinearLayout r1 = U.row(this);
        TextView save = U.bold(this, "存成文件", 13f, U.onPrimary());
        save.setGravity(Gravity.CENTER);
        save.setBackground(U.rr(U.PRIMARY, 10, this));
        save.setPadding(0, U.dp(this, 11), 0, U.dp(this, 11));
        save.setOnClickListener(v -> {
            sh.dismiss();
            saveToFile("gateway-backup-" + App.ts(System.currentTimeMillis())
                    .replace(':', '-').replace(' ', '_') + ".json",
                    App.store.toJsonString());
        });
        r1.addView(save, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView share = U.bold(this, "分享 / 发送", 13f, U.PRIMARY);
        share.setGravity(Gravity.CENTER);
        share.setBackground(U.rr(U.CARD2, 10, this));
        share.setPadding(0, U.dp(this, 11), 0, U.dp(this, 11));
        share.setOnClickListener(v -> {
            sh.dismiss();
            ShareKit.shareText(this, App.store.toJsonString(), "gateway-backup.json");
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, -2, 1f);
        slp.leftMargin = U.dp(this, 8);
        r1.addView(share, slp);
        box.addView(r1, U.lpm(this, -1, -2, 12));

        TextView copy = U.tv(this, "复制 JSON 到剪贴板 ›", 12f, U.PRIMARY);
        copy.setPadding(0, U.dp(this, 12), 0, U.dp(this, 4));
        copy.setClickable(true);
        copy.setOnClickListener(v -> {
            U.copy(this, App.store.toJsonString(), "整份备份已复制到剪贴板");
            sh.dismiss();
        });
        box.addView(copy);

        TextView restore = U.tv(this, "从备份文件恢复 ›", 12f, U.PRIMARY);
        restore.setPadding(0, U.dp(this, 6), 0, 0);
        restore.setClickable(true);
        restore.setOnClickListener(v -> { sh.dismiss(); restorePickFile(); });
        box.addView(restore);

        sh.body(box);
        sh.actions("", null, "完成", sh::dismiss);
        sh.show();
    }

    /** 选一个备份文件来恢复（整份替换，先确认） */
    private void restorePickFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try { startActivityForResult(i, REQ_RESTORE); }
        catch (Exception e) { U.toast(this, "没有可用的文件选择器"); }
    }

    /** 真正执行恢复：解析 → 确认 → 替换 → 刷新界面 */
    private void restoreFromJson(final String text) {
        Model.Store parsed;
        try {
            parsed = Model.Store.parse(text);
        } catch (Throwable e) {
            U.toast(this, "这不是有效的备份文件");
            return;
        }
        if (parsed == null || (parsed.providers.isEmpty() && parsed.accounts.isEmpty())) {
            U.toast(this, "备份里没有网关或账号，可能选错文件了");
            return;
        }
        M3.danger(this, "恢复这份备份？",
                "会用备份里的 " + parsed.providers.size() + " 个网关、"
                        + parsed.keys.size() + " 把密钥、"
                        + parsed.accounts.size() + " 个账号"
                        + " 覆盖当前全部数据，当前数据不可恢复。", "覆盖恢复", () -> {
                    App.store.providers.clear();
                    App.store.providers.addAll(parsed.providers);
                    App.store.keys.clear();
                    App.store.keys.addAll(parsed.keys);
                    App.store.accounts.clear();
                    App.store.accounts.addAll(parsed.accounts);
                    App.store.models.clear();
                    App.store.models.putAll(parsed.models);
                    App.store.pings.clear();
                    App.store.pings.addAll(parsed.pings);
                    App.store.invalidate();
                    App.save();
                    App.applyTheme();
                    foldedSites.clear();
                    lastStructKey = null;
                    render();
                    U.toast(this, "已恢复：" + parsed.providers.size() + " 个网关 · "
                            + parsed.keys.size() + " 把密钥 · " + parsed.accounts.size() + " 个账号");
                });
    }

    /* ================== 网关卡片 ================== */

    private View providerCard(LayoutInflater inf, final Model.Provider p) {
        final boolean open = p.id.equals(expandedId);
        View card = cardCache.get(p.id);
        if (card == null) {
            card = inf.inflate(R.layout.item_provider, list, false);
            card.findViewById(R.id.head).setTag(R.id.tag_provider, p.id);
            cardCache.put(p.id, card);
        }
        card.setBackgroundResource(open ? R.drawable.bg_card_open : R.drawable.bg_card);

        TextView mono = card.findViewById(R.id.tv_monogram);
        mono.setText(initial(p.name));

        TextView nameTv = card.findViewById(R.id.tv_name);
        TextView urlTv = card.findViewById(R.id.tv_url);
        Model.Account acc = p.accountId == null ? null : App.store.account(p.accountId);
        if (acc != null) {
            // 站点账号来的网关：标题放站点，副标题放邮箱（同站点多账号时一眼能区分）
            nameTv.setText(acc.origin().replaceFirst("^https?://", ""));
            urlTv.setText(acc.email + " · " + acc.origin().replaceFirst("^https?://", ""));
        } else {
            nameTv.setText(p.name);
            urlTv.setText(shortUrl(p.url));
        }

        List<Model.Key> ks = App.store.keysOf(p.id);
        int ok = 0;
        for (Model.Key k : ks) if (k.status == Model.Key.ST_OK) ok++;
        TextView statOk = card.findViewById(R.id.tv_stat_ok);
        statOk.setText(String.valueOf(ok));
        statOk.setTextColor(ok > 0 ? U.OK : U.BAD);
        TextView statTotal = card.findViewById(R.id.tv_stat_total);
        statTotal.setText("/" + ks.size() + " · " + models(p.id).size() + " 模型");

        // 折叠状态也要知道「为什么不行」：网关级把失败密钥的原因聚合成一句短标签
        TextView reasonTv = card.findViewById(R.id.tv_reason);
        String reasonTag = worstReasonTag(ks);
        if (reasonTv != null) {
            reasonTv.setText(reasonTag);
            reasonTv.setTextColor(U.BAD);
            reasonTv.setVisibility(reasonTag.isEmpty() ? View.GONE : View.VISIBLE);
        }

        ImageView expand = card.findViewById(R.id.btn_expand);
        expand.setImageResource(open ? R.drawable.ic_expand_less : R.drawable.ic_expand_more);
        expand.setImageTintList(android.content.res.ColorStateList.valueOf(open ? U.PRIMARY : U.TEXT2));

        final View cardView = card;
        View.OnClickListener toggle = v -> {
            expandedId = open ? null : p.id;
            collapseNow(cardView);      // 先立刻收起/展开，渲染后台再做补齐
            render();
            if (!open) {
                final int top = cardView.getTop();
                ui.post(() -> scroll.smoothScrollTo(0, Math.max(0, top)));
            }
        };
        card.findViewById(R.id.head).setOnClickListener(toggle);
        expand.setOnClickListener(toggle);
        card.findViewById(R.id.btn_more).setOnClickListener(v -> providerMenu(p));

        LinearLayout body = card.findViewById(R.id.body);
        if (open) {
            body.setVisibility(View.VISIBLE);
            body.removeAllViews();
            if (tab == TAB_KEYS) fillKeys(body, p, ks);
            else fillModels(body, p, models(p.id));
        }
        return card;
    }

    /**
     * 点击表头时立刻把 body 收起/展开（同步生效），
     * 之后 render() 再补齐内容；这样点一下就有反应，不会出现「展开/收起无效」。
     */
    private void collapseNow(View card) {
        if (card == null) return;
        LinearLayout body = card.findViewById(R.id.body);
        if (body == null) return;
        boolean shouldShow = bodyShouldShow(card);
        if (!shouldShow) body.removeAllViews();          // 收起：内容也清掉，不会再露出来
        body.setVisibility(shouldShow ? View.VISIBLE : View.GONE);
        card.setBackgroundResource(shouldShow ? R.drawable.bg_card_open : R.drawable.bg_card);
        ImageView ex = card.findViewById(R.id.btn_expand);
        if (ex != null) {
            ex.setImageResource(shouldShow ? R.drawable.ic_expand_less : R.drawable.ic_expand_more);
            ex.setImageTintList(android.content.res.ColorStateList.valueOf(shouldShow ? U.PRIMARY : U.TEXT2));
        }
    }

    /** 这张卡片对应的网关是否处于展开状态 */
    private boolean bodyShouldShow(View card) {
        Object tag = card.findViewById(R.id.head).getTag(R.id.tag_provider);
        String pid = tag == null ? null : String.valueOf(tag);
        return pid != null && expandedId != null && expandedId.equals(pid);
    }

    /* -------- 密钥视图 -------- */

    /**
     * 网关卡片上的一句原因标签：取失败密钥里出现最多的那个原因（最多两个）。
     * 例：`密钥无效 ×2 · 超时 ×1`；全部可用时返回空串（不占地方）。
     */
    private String worstReasonTag(List<Model.Key> ks) {
        java.util.Map<String, Integer> count = new java.util.HashMap<>();
        java.util.List<Model.Ping> pseudo = new ArrayList<>();
        for (Model.Key k : ks) {
            if (k.status != Model.Key.ST_BAD && k.status != Model.Key.ST_WARN) continue;
            Model.Ping pp = new Model.Ping();
            pp.status = k.status;
            pp.reason = k.message;
            pp.http = k.http;
            pseudo.add(pp);
        }
        if (pseudo.isEmpty()) return "";
        for (Model.Ping pp : pseudo) count.merge(PingText.shortReason(pp), 1, Integer::sum);
        java.util.List<java.util.Map.Entry<String, Integer>> list = new ArrayList<>(count.entrySet());
        list.sort((a, b) -> b.getValue() - a.getValue());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size() && i < 2; i++) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(list.get(i).getKey());
            if (list.get(i).getValue() > 1) sb.append(" ×").append(list.get(i).getValue());
        }
        return sb.toString();
    }

    /** 只重测「有问题的」密钥：失败 / 受限 / 从未测过，跑得快又直接 */
    private void reprobeProblemKeys() {
        List<Model.Key> targets = new ArrayList<>();
        for (Model.Key k : App.store.keys) {
            if (k.status == Model.Key.ST_OK) continue;
            targets.add(k);
        }
        if (targets.isEmpty()) { U.toast(this, "全部密钥都是可用状态，没东西要重测"); return; }
        probeAllKeys(targets, "重测有问题的密钥");
    }

    private void fillKeys(LinearLayout body, final Model.Provider p, List<Model.Key> ks) {
        body.addView(sectionRow("密钥 " + ks.size() + " 个", "添加", v -> addKey(p)));

        if (ks.isEmpty()) {
            body.addView(textSmall("还没有密钥，点「添加」或重新导入"));
        }
        int shown = 0;
        for (final Model.Key k : ks) {
            if (shown++ >= 200) break;
            body.addView(keyRow(p, k));
        }

        if (ks.size() > 1) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, U.dp(this, 10), 0, 0);
            row.addView(button("测全部密钥", R.drawable.ic_bolt, v -> probeKeys(p, App.store.keysOf(p.id))));
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            l.leftMargin = U.dp(this, 8);
            row.addView(button("复制全部", R.drawable.ic_copy, v -> {
                StringBuilder sb = new StringBuilder();
                for (Model.Key k : App.store.keysOf(p.id)) sb.append(k.value).append('\n');
                U.copy(this, sb.toString().trim(), "已复制 " + App.store.keysOf(p.id).size() + " 个密钥");
            }), l);
            body.addView(row);
        }
    }

    /**
     * 读取每个密钥在站点上的额度（/keys/{id}）。只对「账号同步来的」密钥有效，
     * 手动导入的密钥站点不认，直接跳过。
     */
    private void fetchKeyQuotas(final Model.Provider p) {
        final Model.Account acc = p.accountId == null ? null : App.store.account(p.accountId);
        if (acc == null) { U.toast(this, "手动导入的密钥没有站点额度，只有账号同步的密钥能读"); return; }
        final List<Model.Key> ks = new ArrayList<>(App.store.keysOf(p.id));
        if (ks.isEmpty()) { U.toast(this, "没有密钥"); return; }
        U.toast(this, "正在读取 " + ks.size() + " 个密钥的额度 …");
        new Thread(() -> {
            int okN = 0;
            for (Model.Key k : ks) {
                String rid = k.remoteId == null ? "" : k.remoteId;
                if (rid.isEmpty()) continue;
                SiteSync.RemoteKey rk = new SiteSync.RemoteKey();
                rk.id = rid;
                if (SiteSync.fetchKeyQuota(acc, rk)) {
                    k.quota = rk.quota;
                    k.quotaUsed = rk.quotaUsed;
                    if (rk.todayCost >= 0) k.todayCost = rk.todayCost;
                    if (rk.totalCost >= 0) k.totalCost = rk.totalCost;
                    okN++;
                }
            }
            final int n = okN;
            App.saveAsync();
            ui.post(() -> {
                lastStructKey = null;
                render();
                U.toast(this, n == 0 ? "站点没有返回这些密钥的额度" : "已读取 " + n + " 个密钥的额度");
            });
        }, "key-quota").start();
    }

    private View keyRow(final Model.Provider p, final Model.Key k) {
        View v = LayoutInflater.from(this).inflate(R.layout.item_key, null, false);
        v.setTag(R.id.tag_key, k.id);
        final boolean picked = keyPickMode && keyPick.contains(k.id);
        v.findViewById(R.id.btn_copy).setOnClickListener(x -> U.copy(this, k.value, "已复制密钥"));
        v.findViewById(R.id.btn_probe).setOnClickListener(x -> probeSingle(p, k));
        TextView keyTv = v.findViewById(R.id.tv_key);
        if (keyPickMode) {
            // 批量模式：整行就是勾选框，点一下切换选中，不再跳模型页
            v.setBackground(U.rr(picked ? U.ACCENT2 : U.CARD2, 10, this));
            v.setOnClickListener(x -> {
                if (keyPick.contains(k.id)) keyPick.remove(k.id); else keyPick.add(k.id);
                lastStructKey = null;
                render();
            });
            keyTv.setOnClickListener(x -> v.performClick());
            keyTv.setOnLongClickListener(null);
        } else {
            // 点密钥 = 跳到模型页，定位这条密钥并自动展开（点一下模型就能测速）；
            // 长按 = 原来的操作菜单（复制 / 分组 / 额度 / 删除）
            keyTv.setOnClickListener(x -> openKeyInModels(p, k));
            keyTv.setOnLongClickListener(x -> { keyMenu(p, k); return true; });
            v.findViewById(R.id.tv_msg).setOnClickListener(x -> openKeyInModels(p, k));
        }
        // 长按整行空白处：快捷动作面板（测速 / 复制 / 复制含地址 / 启停 / 更多）
        v.setOnLongClickListener(x -> { keyQuickSheet(p, k); return true; });
        updateKeyRow(v, p, k);
        if (keyPickMode) {
            TextView keyTv2 = v.findViewById(R.id.tv_key);
            keyTv2.setText((picked ? "[已选] " : "[ ] ") + keyTv2.getText());
            keyTv2.setTextColor(picked ? U.PRIMARY : U.TEXT2);
            View copyBtn = v.findViewById(R.id.btn_copy);
            if (copyBtn != null) copyBtn.setVisibility(View.GONE);
            View probeBtn = v.findViewById(R.id.btn_probe);
            if (probeBtn != null) probeBtn.setVisibility(View.GONE);
        }
        return v;
    }

    /**
     * 长按密钥行弹出的快捷动作：把最常用的四个动作放一屏，不用先进菜单再翻。
     * 只测这一把 / 复制密钥 / 复制「密钥+地址」 / 启用停用 / 其余交给完整菜单。
     */
    private void keyQuickSheet(final Model.Provider p, final Model.Key k) {
        LinearLayout body = U.col(this);
        body.setPadding(U.dp(this, 16), U.dp(this, 4), U.dp(this, 16), U.dp(this, 8));
        body.addView(U.mono(this, k.note == null || k.note.isEmpty() ? k.shortValue() : k.note,
                12f, U.TEXT));
        body.addView(U.tv(this, p.name + " · " + k.shortValue() + " · "
                + U.statusText(k.status) + (k.latency > 0 ? " · " + k.latency + "ms" : ""),
                10.5f, U.faintText()), U.lpm(this, -1, -2, 4));

        LinearLayout r1 = U.row(this);
        r1.setPadding(0, U.dp(this, 12), 0, 0);
        TextView t1 = quickBtn("只测这一把", U.PRIMARY, U.CARD2);
        t1.setOnClickListener(v -> { M3.LastDialog.dismissAll(); probeSingle(p, k); });
        r1.addView(t1, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView t2 = quickBtn("复制密钥", U.PRIMARY, U.CARD2);
        t2.setOnClickListener(v -> { M3.LastDialog.dismissAll(); U.copy(this, k.value, "已复制密钥"); });
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(0, -2, 1f);
        l2.leftMargin = U.dp(this, 8);
        r1.addView(t2, l2);
        body.addView(r1);

        LinearLayout r2 = U.row(this);
        r2.setPadding(0, U.dp(this, 8), 0, 0);
        TextView t3 = quickBtn(k.enabled ? "停用这把" : "启用这把",
                k.enabled ? U.TEXT2 : U.OK, U.CARD2);
        t3.setOnClickListener(v -> {
            M3.LastDialog.dismissAll();
            k.setEnabled(!k.enabled);
            App.saveAsync();
            lastStructKey = null;
            render();
            U.toast(this, k.enabled ? "已启用" : "已停用");
        });
        r2.addView(t3, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView t4 = quickBtn("复制含地址", U.TEXT2, U.CARD2);
        t4.setOnClickListener(v -> {
            M3.LastDialog.dismissAll();
            U.copy(this, k.value + "  " + (p.url == null ? "" : p.url), "已复制密钥 + 地址");
        });
        LinearLayout.LayoutParams l4 = new LinearLayout.LayoutParams(0, -2, 1f);
        l4.leftMargin = U.dp(this, 8);
        r2.addView(t4, l4);
        body.addView(r2);

        M3.Sheet.build(this)
                .title("这把密钥")
                .subtitle("长按快捷操作")
                .scrollBody(body)
                .actions("更多操作（分组 / 额度 / 删除）", () -> {
                    M3.LastDialog.dismissAll();
                    keyMenu(p, k);
                }, "关闭", null)
                .show();
    }

    private TextView quickBtn(String text, int color, int bg) {
        TextView t = U.bold(this, text, 12f, color);
        t.setGravity(Gravity.CENTER);
        t.setBackground(U.rr(bg, 10, this));
        t.setPadding(0, U.dp(this, 11), 0, U.dp(this, 11));
        t.setClickable(true);
        return t;
    }

    /** 已有行原地更新：状态点、密钥文本、延迟、状态胶囊、说明 */
    private void updateKeyRow(View v, final Model.Provider p, final Model.Key k) {
        v.findViewById(R.id.dot).setBackground(dotFor(k.status));

        TextView keyTv = v.findViewById(R.id.tv_key);
        String want;
        if (k.note != null && !k.note.isEmpty()) {
            want = k.note + (k.groupName != null && !k.groupName.isEmpty() ? "  ·  " + k.groupName : "");
        } else {
            want = (reveal ? k.value : k.shortValue())
                    + (k.groupName != null && !k.groupName.isEmpty() ? "  ·  " + k.groupName : "");
        }
        if (!want.contentEquals(keyTv.getText())) keyTv.setText(want);

        TextView lat = v.findViewById(R.id.tv_latency);
        String latTxt = k.latency > 0 && k.status != Model.Key.ST_UNKNOWN ? U.fmtMs(k.latency) : "";
        if (!latTxt.contentEquals(lat.getText())) lat.setText(latTxt);

        TextView chip = v.findViewById(R.id.chip_status);
        String chipTxt = k.status == Model.Key.ST_UNKNOWN ? "未检测" : U.statusText(k.status);
        if (!chipTxt.contentEquals(chip.getText())) {
            chip.setText(chipTxt);
            chip.setTextColor(k.status == Model.Key.ST_UNKNOWN ? U.faintText() : U.statusColor(k.status));
            chip.setBackgroundResource(chipBgFor(k.status));
        }

        TextView msg = v.findViewById(R.id.tv_msg);
        String sub = k.message == null ? "" : k.message;
        if (k.note != null && !k.note.isEmpty()) {
            String masked = k.shortValue();
            sub = masked + (sub.isEmpty() ? "" : " · " + sub);
        }
        if (k.checkedAt > 0) sub = (sub.isEmpty() ? "" : sub + " · ") + App.ts(k.checkedAt);
        msg.setText(sub);

        // 停用的密钥整行变淡，一眼能区分
        v.setAlpha(k.enabled ? 1f : 0.45f);
        TextView keyTv2 = v.findViewById(R.id.tv_key);
        keyTv2.setTextColor(k.enabled ? U.TEXT : U.faintText());
    }

    /* -------- 模型视图 -------- */

    private void fillModels(LinearLayout body, final Model.Provider p, List<String> models) {
        body.addView(sectionRow("模型 " + models.size() + " 个", "拉取列表", v -> fetchModels(p)));

        if (models.isEmpty()) {
            body.addView(textSmall("点「拉取列表」从网关自动获取，或「添加」手动补充"));
            body.addView(button("手动添加模型", R.drawable.ic_add, v -> addModel(p)));
            return;
        }

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setPadding(0, U.dp(this, 8), 0, U.dp(this, 6));
        tools.addView(button("测速全部", R.drawable.ic_bolt, v -> testModels(p, models)));
        tools.addView(button("复制可用", R.drawable.ic_copy, v -> {
            StringBuilder sb = new StringBuilder();
            for (String m : models) {
                Model.Ping pg = ping(p.id, m);
                if (pg == null || pg.status == Model.Key.ST_OK) sb.append(m).append('\n');
            }
            U.copy(this, sb.toString().trim(), "已复制模型名");
        }), weightMargin(8));
        tools.addView(button("添加", R.drawable.ic_add, v -> addModel(p)), weightMargin(8));
        body.addView(tools);

        int shown = 0;
        for (String m : models) {
            if (shown++ >= 300) break;
            body.addView(modelRow(p, m));
        }
        if (models.size() > shown) body.addView(textSmall("仅显示前 " + shown + " 个，共 " + models.size() + " 个"));

        LinearLayout more = new LinearLayout(this);
        more.setOrientation(LinearLayout.HORIZONTAL);
        more.setPadding(0, U.dp(this, 8), 0, 0);
        more.addView(button("清理失效", R.drawable.ic_delete, v -> cleanModels(p)));
        body.addView(more);
    }

    private View modelRow(final Model.Provider p, final String m) {
        View v = LayoutInflater.from(this).inflate(R.layout.item_model, null, false);
        v.setTag(R.id.tag_model, m);
        ((TextView) v.findViewById(R.id.tv_model)).setText(m);
        v.findViewById(R.id.btn_copy).setOnClickListener(x -> U.copy(this, m, "已复制模型名"));
        v.setOnLongClickListener(x -> {
            Model.Ping cur = ping(p.id, m);
            LinearLayout box = U.group(this);
            box.addView(infoRow("状态", cur == null ? "还没测过" : U.statusText(cur.status),
                    cur == null ? U.faintText() : U.statusColor(cur.status)));
            box.addView(infoRow("延迟", cur == null ? "-" : U.fmtMs(cur.latency), U.TEXT));
            box.addView(infoRow("HTTP", cur == null || cur.http == 0 ? "-" : String.valueOf(cur.http), U.TEXT));
            if (cur != null && !TextUtils.isEmpty(cur.reason)) {
                box.addView(infoRow("详情", cur.reason, U.TEXT2));
            }
            M3.Sheet.build(this).title(m)
                    .subtitle(p.name + " · 测试详情")
                    .body(box)
                    .actions("复制模型名", () -> U.copy(this, m, "已复制模型名"), "关闭", null)
                    .show();
            return true;
        });
        updateModelRow(v, p, m);
        return v;
    }

    private void updateModelRow(View v, Model.Provider p, String m) {
        Model.Ping pg = ping(p.id, m);
        TextView lat = v.findViewById(R.id.tv_latency);
        ImageView st = v.findViewById(R.id.img_status);
        if (pg == null) {
            lat.setText("");
            st.setVisibility(View.GONE);
        } else {
            lat.setText(U.fmtMs(pg.latency));
            st.setVisibility(View.VISIBLE);
            st.setImageResource(pg.status == Model.Key.ST_OK ? R.drawable.ic_check
                    : pg.status == Model.Key.ST_WARN ? R.drawable.ic_help : R.drawable.ic_close);
            st.setImageTintList(android.content.res.ColorStateList.valueOf(U.statusColor(pg.status)));
        }
    }

    /* ================== 小部件 ================== */

    /** 等分一行（文字不许被挤成竖排） */
    private LinearLayout.LayoutParams weightMargin(int dp) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        l.leftMargin = U.dp(this, dp);
        return l;
    }

    private LinearLayout.LayoutParams weightOnly() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private View sectionRow(String title, String action, View.OnClickListener cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, U.dp(this, 10), 0, 0);
        TextView t = U.tv(this, title, 11, U.TEXT2);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLetterSpacing(0.04f);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (action != null) {
            TextView a = U.tv(this, action, 12.5f, U.PRIMARY);
            a.setTypeface(Typeface.DEFAULT_BOLD);
            a.setPadding(U.dp(this, 10), U.dp(this, 6), U.dp(this, 10), U.dp(this, 6));
            a.setOnClickListener(cb);
            row.addView(a);
        }
        return row;
    }

    /** M3 文本按钮（带前导图标） */
    private TextView button(String text, int iconRes, View.OnClickListener cb) {
        TextView t = U.tv(this, text, 12.5f, U.PRIMARY);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setCompoundDrawablesWithIntrinsicBounds(iconRes, 0, 0, 0);
        t.setCompoundDrawablePadding(U.dp(this, 5));
        t.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(U.PRIMARY));
        t.setBackgroundResource(R.drawable.bg_btn_outline);
        t.setPadding(U.dp(this, 8), U.dp(this, 8), U.dp(this, 8), U.dp(this, 8));
        t.setClickable(true);
        t.setOnClickListener(cb);
        return t;
    }

    private TextView textSmall(String s) {
        TextView t = U.tv(this, s, 11.5f, U.faintText());
        t.setPadding(0, U.dp(this, 8), 0, U.dp(this, 4));
        t.setLineSpacing(U.dp(this, 2), 1f);
        return t;
    }

    private String initial(String name) {
        if (name == null || name.isEmpty()) return "?";
        String s = name.replaceAll("[^A-Za-z0-9\\u4e00-\\u9fa5]", "");
        return s.isEmpty() ? "?" : s.substring(0, 1).toUpperCase();
    }

    private Model.Ping ping(String providerId, String model) {
        synchronized (App.store) {
            for (Model.Ping p : App.store.pings)
                if (p.providerId.equals(providerId) && p.model.equals(model)) return p;
        }
        return null;
    }

    private List<String> models(String providerId) {
        List<String> l = App.store.models.get(providerId);
        return l == null ? new ArrayList<>() : l;
    }

    /* ================== 菜单 ================== */

    private void providerMenu(final Model.Provider p) {
        String mode = p.apiMode == null || p.apiMode.isEmpty() ? "自动" : p.apiMode;
        M3.MenuItem[] items = {
                M3.item("复制网关地址", R.drawable.ic_copy, p.url, false),
                M3.item("复制全部密钥", R.drawable.ic_key, App.store.keysOf(p.id).size() + " 个密钥", false),
                M3.item("编辑网关 / 密钥", R.drawable.ic_create),
                M3.item("重命名", R.drawable.ic_create, p.name, false),
                M3.item("添加密钥", R.drawable.ic_add),
                M3.item("测试全部密钥", R.drawable.ic_bolt),
                M3.item("拉取模型列表", R.drawable.ic_refresh),
                M3.item("接口协议", R.drawable.ic_settings, mode, false),
                M3.item("导出此网关", R.drawable.ic_upload),
                M3.divider(),
                M3.item("删除网关", R.drawable.ic_delete, null, true)
        };
        M3.menu(this, p.name, items, null, null, i -> {
            switch (i) {
                case 0: U.copy(this, p.url, "已复制网关地址"); break;
                case 1: {
                    StringBuilder sb = new StringBuilder();
                    for (Model.Key k : App.store.keysOf(p.id)) sb.append(k.value).append('\n');
                    U.copy(this, sb.toString().trim(), "已复制 " + App.store.keysOf(p.id).size() + " 个密钥");
                    break;
                }
                case 2: editProvider(p); break;
                case 3: renameProvider(p); break;
                case 4: addKey(p); break;
                case 5: probeKeys(p, App.store.keysOf(p.id)); break;
                case 6: fetchModels(p); break;
                case 7: chooseProtocol(p); break;
                case 8: {
                    List<Model.Provider> ps = new ArrayList<>();
                    ps.add(p);
                    List<Exporter.Row> rows = Exporter.rows(ps, App.store.keys, false, true);
                    String out = Exporter.build("openai", rows);
                    M3.Sheet.build(this).title(p.name + " 导出")
                            .subtitle(rows.size() + " 条 · json")
                            .body(monoBox(out, 200))
                            .actions("复制全部", () -> U.copy(this, out, "已复制"),
                                    "存成文件", () -> saveToFile("gateway-" + p.name + ".json", out))
                            .show();
                    break;
                }
                default:
                    M3.danger(this, "删除网关",
                            "删除「" + p.name + "」及其 " + App.store.keysOf(p.id).size()
                                    + " 个密钥？此操作无法撤销。", "删除", () -> {
                                final String pid = p.id;
                                java.util.Iterator<Model.Key> ki = App.store.keys.iterator();
                                while (ki.hasNext()) if (ki.next().providerId.equals(pid)) ki.remove();
                                App.store.providers.remove(p);
                                App.store.invalidate();
                                App.store.models.remove(pid);
                                java.util.Iterator<Model.Ping> pi = App.store.pings.iterator();
                                while (pi.hasNext()) if (pi.next().providerId.equals(pid)) pi.remove();
                                if (pid.equals(expandedId)) expandedId = null;
                                App.saveAsync();
                                render();
                            });
                    break;
            }
        }).show();
    }

    private void renameProvider(final Model.Provider p) {
        final EditText et = DialogX.field(this, "网关名称", p.name, false);
        M3.Sheet sheet = M3.Sheet.build(this).title("重命名网关")
                .subtitle(p.url)
                .body(et);
        sheet.actions("保存", () -> {
            String n = et.getText().toString().trim();
            if (n.isEmpty()) { U.toast(this, "名称不能为空"); return; }
            p.name = n;
            App.saveAsync();
            render();
            sheet.dismiss();
            U.toast(this, "已重命名");
        }, "取消", () -> sheet.dismiss());
        sheet.show();
    }

    /** 等宽只读文本框（导出预览 / 密钥详情用） */
    private View monoBox(String text, int heightDp) {
        TextView tv = U.mono(this, text, 11.5f, U.TEXT);
        tv.setTextIsSelectable(true);
        ScrollView sv = new ScrollView(this);
        sv.setBackground(U.rr(U.BG, 14, U.OUTLINE, this));
        sv.setPadding(U.dp(this, 12), U.dp(this, 12), U.dp(this, 12), U.dp(this, 12));
        sv.addView(tv, new ScrollView.LayoutParams(-1, -2));
        android.widget.FrameLayout holder = new android.widget.FrameLayout(this);
        holder.addView(sv, new android.widget.FrameLayout.LayoutParams(-1, U.dp(this, heightDp)));
        return holder;
    }

    /** 批量操作（长按顶栏汇总进入）：启用全部 / 停用全部 / 只测失败的 */
    private void showBatchActions() {
        if (App.store.keys.isEmpty()) { U.toast(this, "还没有密钥"); return; }
        M3.MenuItem[] items = {
                M3.item("启用全部密钥", R.drawable.ic_check, App.store.keys.size() + " 个", false),
                M3.item("停用全部密钥", R.drawable.ic_close, "检测与导出会跳过", false),
                M3.item("只测上次失败的", R.drawable.ic_bolt, null, false),
                M3.item("清理不可用的密钥", R.drawable.ic_delete, "只删除红色标记的密钥", true)
        };
        M3.menu(this, "批量操作", items, null, null, i -> {
            switch (i) {
                case 0:
                    for (Model.Key k : App.store.keys) k.enabled = true;
                    App.saveAsync(); render(); U.toast(this, "已全部启用");
                    break;
                case 1:
                    for (Model.Key k : App.store.keys) k.enabled = false;
                    App.saveAsync(); render(); U.toast(this, "已全部停用");
                    break;
                case 2: {
                    List<Model.Key> bad = new ArrayList<>();
                    for (Model.Key k : App.store.keys) {
                        if (k.enabled && (k.status == Model.Key.ST_BAD || k.status == Model.Key.ST_WARN)) bad.add(k);
                    }
                    if (bad.isEmpty()) { U.toast(this, "没有失败的密钥"); return; }
                    probeAllKeys(bad, "重测 " + bad.size() + " 个失败密钥");
                    break;
                }
                default: {
                    int n = 0;
                    java.util.Iterator<Model.Key> it = App.store.keys.iterator();
                    while (it.hasNext()) {
                        Model.Key k = it.next();
                        if (k.status == Model.Key.ST_BAD) { it.remove(); n++; }
                    }
                    App.store.invalidate();
                    App.saveAsync(); render();
                    U.toast(this, n == 0 ? "没有不可用的密钥" : "已清理 " + n + " 个不可用密钥");
                    break;
                }
            }
        }).show();
    }

    /** 一键复制所有「可用」密钥（含账号同步来的），去重，按网关分组换行 */
    private void copyAllUsableKeys() {
        StringBuilder sb = new StringBuilder();
        int n = 0;
        java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>();
        for (Model.Provider p : App.store.providers) {
            for (Model.Key k : App.store.keysOf(p.id)) {
                if (k.status != Model.Key.ST_OK || !k.enabled) continue;
                if (!seen.add(k.value)) continue;
                sb.append(k.value).append('\n');
                n++;
            }
        }
        if (n == 0) { U.toast(this, "还没有检测通过的密钥"); return; }
        U.copy(this, sb.toString().trim(), "已复制 " + n + " 个可用密钥");
    }

    /** 账号健康摘要：一句话说明每个账号在线状态、可用密钥比例、余额 */
    private String accountHealthSummary() {
        if (App.store.accounts.isEmpty()) return "还没有站点账号";
        int online = 0;
        StringBuilder sb = new StringBuilder();
        for (Model.Account a : App.store.accounts) {
            if (a.loggedIn()) online++;
            String pid = providerIdOf(a);
            int ok = 0, total = 0;
            for (Model.Key k : App.store.keysOf(pid)) { total++; if (k.status == Model.Key.ST_OK) ok++; }
            sb.append(ok).append('/').append(total).append(" 可用");
            break;
        }
        return App.store.accounts.size() + " 个账号 · " + online + " 个在线 · " + sb;
    }

    /** 账号健康总览：账号 / 在线 / 可用密钥 / 余额 / 额度，一眼看全 */
    private void showAccountHealth() {
        LinearLayout box = U.group(this);
        if (App.store.accounts.isEmpty()) {
            box.addView(U.tv(this, "还没有站点账号，去「账号」页登录一个", 12f, U.faintText()));
        }
        for (Model.Account a : App.store.accounts) {
            LinearLayout row = U.group(this);
            row.setBackgroundResource(R.drawable.bg_key_row);
            row.setPadding(U.dp(this, 12), U.dp(this, 10), U.dp(this, 12), U.dp(this, 10));
            String pid = providerIdOf(a);
            int ok = 0, total = 0;
            for (Model.Key k : App.store.keysOf(pid)) { total++; if (k.status == Model.Key.ST_OK) ok++; }
            LinearLayout line1 = new LinearLayout(this);
            line1.setOrientation(LinearLayout.HORIZONTAL);
            TextView name = U.bold(this, a.label(), 12.5f, U.TEXT);
            name.setMaxLines(1);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            line1.addView(name, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView st = U.tv(this, a.loggedIn() ? "在线" : "离线", 11f,
                    a.loggedIn() ? U.OK : U.faintText());
            line1.addView(st);
            row.addView(line1);
            StringBuilder sub = new StringBuilder();
            sub.append(ok).append('/').append(total).append(" 可用");
            if (a.balance >= 0) sub.append(" · 余额 ").append(money(a.balance));
            if (a.quotaLimit > 0) sub.append(" · 额度 ")
                    .append(money(a.quotaLimit - Math.max(0, a.quotaUsed))).append('/').append(money(a.quotaLimit));
            if (a.lastError != null && !a.lastError.isEmpty()) sub.append(" · ").append(a.lastError);
            row.addView(U.tv(this, sub.toString(), 11f,
                    (a.lastError != null && !a.lastError.isEmpty()) ? U.BAD : U.faintText()));
            box.addView(row, hpad(0, 8, 0, 0));
        }
        final M3.Sheet sheet = M3.Sheet.build(this)
                .title("账号健康总览")
                .subtitle("在线状态 · 可用密钥 · 余额与额度")
                .body(box);
        sheet.actions("关闭", sheet::dismiss, "", null);
        sheet.show();
    }

    private void showOverflow() {
        M3.MenuItem[] items = {
                M3.item("复制全部可用密钥", R.drawable.ic_copy, "只复制检测通过的", false),
                M3.item("账号健康总览", R.drawable.ic_account, accountHealthSummary(), false),
                M3.divider(),
                M3.item("备份 / 导出全部数据", R.drawable.ic_save, "写成 JSON，可再导入回来", false),
                M3.item("分享备份", R.drawable.ic_share),
                M3.item("使用指南", R.drawable.ic_help),
                M3.item("关于", R.drawable.ic_search),
                M3.divider(),
                M3.item("清空全部数据", R.drawable.ic_delete, null, true)
        };
        M3.menu(this, "更多", items, null, null, i -> {
            switch (i) {
                case 0: copyAllUsableKeys(); break;
                case 1: showAccountHealth(); break;
                case 2: saveToFile("gateway-backup.json", App.store.toJsonString()); break;
                case 3: ShareKit.shareText(this, App.store.toJsonString(), "gateway-backup.json"); break;
                case 4: showHelp(); break;
                case 5:
                    showAbout();
                    break;
                default:
                    M3.danger(this, "清空全部数据", "将删除所有网关、密钥和模型缓存，无法撤销。", "全部清空", () -> {
                        App.store.providers.clear();
                        App.store.keys.clear();
                        App.store.models.clear();
                        App.store.pings.clear();
                        App.store.invalidate();
                        App.saveAsync();
                        render();
                        U.toast(this, "已清空");
                    });
                    break;
            }
        }).show();
    }

    private void showAbout() {
        LinearLayout box = U.col(this);
        LinearLayout card = U.row(this);
        TextView logo = U.bold(this, "GW", 18, U.onPrimary());
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(U.grad(U.PRIMARY, 0xFF7FB0FF, 16, this));
        card.addView(logo, U.lp(U.dp(this, 56), U.dp(this, 56)));
        LinearLayout txt = U.col(this);
        TextView name = U.bold(this, "网关密钥管家", 16, U.TEXT);
        TextView ver = U.tv(this, "版本 " + BuildConfig.VERSION_NAME + " · Android 7.0+", 11.5f, U.faintText());
        ver.setPadding(0, U.dp(this, 3), 0, 0);
        txt.addView(name);
        txt.addView(ver);
        LinearLayout.LayoutParams tlp = U.lp(0, -2, 1f);
        tlp.leftMargin = U.dp(this, 14);
        card.addView(txt, tlp);
        box.addView(card);
        TextView desc = U.tv(this, "批量检测 / 管理 AI 网关密钥。\n智能导入 · 同地址自动归类 · 三协议自动适配 · 9 种导出格式。\n\n所有数据只保存在本机。",
                12.5f, U.TEXT2);
        desc.setLineSpacing(U.dp(this, 4), 1f);
        box.addView(desc, hpad(0, 16, 0, 0));
        box.addView(actionRow("复制项目地址", R.drawable.ic_copy, false,
                () -> U.copy(this, "https://github.com/yz8023/ApiGatewayTool",
                        "已复制项目地址")));
        M3.Sheet s = M3.Sheet.build(this).title("关于").body(box);
        s.actions("好", () -> s.dismiss(), null, null);
        s.show();
    }

    private void chooseProtocol(final Model.Provider p) {
        final String[] modes = {"自动（推荐）", "chat/completions", "responses", "anthropic messages"};
        String cur = p.apiMode == null ? "" : p.apiMode;
        int sel = cur.equals("chat") ? 1 : cur.equals("responses") ? 2 : cur.equals("anthropic") ? 3 : 0;
        M3.singleChoice(this, "接口协议", modes, sel, i -> {
            p.apiMode = i == 1 ? "chat" : i == 2 ? "responses" : i == 3 ? "anthropic" : "";
            App.saveAsync();
            render();
            U.toast(this, "已切换：" + modes[i]);
        }).show();
    }

    private void keyMenu(final Model.Provider p, final Model.Key kk) {
        // 视图里可能持有旧引用（存档重载/列表重建后），统一换成 store 里的当前对象
        Model.Key cur = null;
        for (Model.Key x : App.store.keys) if (x.id.equals(kk.id)) cur = x;
        final Model.Key k = cur != null ? cur : kk;
        final boolean wantEnabled = !k.enabled;   // 菜单语义：显示什么就执行什么（幂等）
        M3.MenuItem[] items = {
                M3.item("复制密钥", R.drawable.ic_copy, U.ellipsize(k.value, 26), false),
                M3.item("查看完整密钥", R.drawable.ic_visibility),
                M3.item("编辑密钥", R.drawable.ic_create),
                M3.item("立即检测", R.drawable.ic_bolt),
                M3.item("读取站点额度", R.drawable.ic_account, quotaLabel(k), false),
                M3.item(k.enabled ? "停用（检测和导出时跳过）" : "启用此密钥",
                        k.enabled ? R.drawable.ic_close : R.drawable.ic_check),
                M3.divider(),
                M3.item("删除密钥", R.drawable.ic_delete, null, true)
        };
        M3.menu(this, "密钥操作", items, null, null, i -> {
            switch (i) {
                case 0: U.copy(this, k.value, "已复制密钥"); break;
                case 1:
                    M3.Sheet.build(this).title("完整密钥")
                            .body(monoBox(k.value, 90))
                            .actions("复制", () -> U.copy(this, k.value, "已复制"), null, null)
                            .show();
                    break;
                case 2:
                    DialogX.input(this, "编辑密钥", "Key 值", k.value, false, false, txt -> {
                        k.value = txt.trim();
                        App.saveAsync();
                        render();
                    });
                    break;
                case 3: probeSingle(p, k); break;
                case 4: fetchKeyQuotas(p); break;
                case 5:
                    // 用菜单打开时算好的目标状态，重复触发也不会来回翻转
                    k.enabled = wantEnabled;
                    App.saveAsync();
                    refreshAll();
                    U.toast(this, k.enabled ? "已启用" : "已停用，检测和导出都会跳过");
                    break;
                default:
                    M3.danger(this, "删除密钥", "删除该密钥？此操作无法撤销。", "删除", () -> {
                        App.store.keys.remove(k);
                        App.store.invalidate();
                        App.saveAsync();
                        render();
                    });
                    break;
            }
        }).show();
    }

    /** 菜单里显示该密钥当前额度 */
    private String quotaLabel(Model.Key k) {
        if (k.unlimited || k.quota <= 0) {
            return k.quotaUsed > 0 ? "不限量 · 已用 " + money(k.quotaUsed) : "不限量（站点未设上限）";
        }
        if (k.quota > 0) {
            double left = k.quota - Math.max(0, k.quotaUsed);
            return "剩余 " + money(left) + " / " + money(k.quota);
        }
        return k.quotaUsed >= 0 ? "已用 " + money(k.quotaUsed) : "站点额度（未读取）";
    }

    /* ================== 编辑 ================== */

    private void editProvider(final Model.Provider p) {
        LinearLayout box = U.col(this);

        box.addView(U.section(this, "配置名称"));
        final EditText name = DialogX.field(this, "如 sub.omniai.cc", p == null ? "" : p.name, false);
        box.addView(name, U.lpm(this, -1, -2, 6));

        box.addView(U.section(this, "网关地址 base_url"), U.lpm(this, -1, -2, 14));
        final EditText url = DialogX.field(this, "https://sub.omniai.cc/v1", p == null ? "" : p.url, false);
        box.addView(url, U.lpm(this, -1, -2, 6));

        box.addView(U.section(this, "密钥（一行一个）"), U.lpm(this, -1, -2, 14));
        final EditText keys = DialogX.field(this, "sk-xxxx\nsk-yyyy", "", true);
        box.addView(keys, U.lpm(this, -1, -2, 6));
        box.addView(U.tv(this, "同一个域名的密钥会自动归到一组；已存在的密钥不会重复添加。",
                11.5f, U.faintText()), U.lpm(this, -1, -2, 8));

        M3.Sheet.build(this)
                .title(p == null ? "新增网关" : "编辑网关")
                .body(box)
                .actions("保存", () -> {
                    String n = name.getText().toString().trim();
                    String u = SmartParser.normalizeUrl(url.getText().toString());
                    if (u == null) { U.toast(this, "网关地址无效，请检查"); return; }
                    if (n.isEmpty()) n = SmartParser.deriveName(u);
                    Model.Provider target;
                    if (p == null) {
                        target = new Model.Provider(App.uid("p"), n, u);
                        target.hostGroup = SmartParser.hostOf(u);
                        App.store.providers.add(target);
                    } else {
                        target = p;
                        target.name = n;
                        target.url = u;
                        target.hostGroup = SmartParser.hostOf(u);
                    }
                    int added = addKeyLines(target, keys.getText().toString());
                    App.saveAsync();
                    expandedId = target.id;
                    render();
                    M3.LastDialog.dismissAll();
                    U.toast(this, added > 0 ? ("已保存，新增 " + added + " 个密钥") : "已保存");
                    if (added > 0 && App.store.settings.autoProbeOnImport)
                        probeKeys(target, App.store.keysOf(target.id));
                }, "取消", null)
                .show();
    }

    private int addKeyLines(Model.Provider target, String txt) {
        int added = 0;
        LinkedHashSet<String> exist = new LinkedHashSet<>();
        for (Model.Key k : App.store.keys) exist.add(k.value);
        for (String line : txt.split("[\\r\\n,;，；]+")) {
            String kv = line.trim();
            if (kv.length() < 8 || exist.contains(kv)) continue;
            App.store.keys.add(new Model.Key(App.uid("k"), target.id, kv));
            exist.add(kv);
            added++;
        }
        if (added > 0) App.store.invalidate();
        return added;
    }

    private void addKey(final Model.Provider p) {
        final EditText et = DialogX.field(this, "sk-...\n支持多行，一行一个", "", true);
        M3.Sheet.build(this).title("添加密钥")
                .subtitle("添加到「" + p.name + "」")
                .body(et)
                .actions("添加", () -> {
                    int added = addKeyLines(p, et.getText().toString());
                    App.saveAsync();
                    render();
                    M3.LastDialog.dismissAll();
                    U.toast(this, added == 0 ? "没有新增密钥（可能已存在）" : "已添加 " + added + " 个密钥");
                }, "取消", null)
                .show();
    }

    private void addModel(final Model.Provider p) {
        DialogX.input(this, "手动添加模型", "如 gpt-5.5（多个用逗号分隔）", "", false, false, txt -> {
            List<String> cur = models(p.id);
            int add = 0;
            for (String m : txt.split("[,，\\s]+")) {
                String mm = m.trim();
                if (mm.isEmpty() || cur.contains(mm)) continue;
                cur.add(mm);
                add++;
            }
            App.store.models.put(p.id, cur);
            App.saveAsync();
            render();
            U.toast(this, "已添加 " + add + " 个模型");
        });
    }

    private void cleanModels(final Model.Provider p) {
        List<String> keep = new ArrayList<>();
        int removed = 0;
        for (String m : models(p.id)) {
            Model.Ping pg = ping(p.id, m);
            if (pg != null && pg.status == Model.Key.ST_BAD) removed++;
            else keep.add(m);
        }
        if (removed == 0) { U.toast(this, "没有测出不可用的模型"); return; }
        final int rm = removed;
        M3.danger(this, "清理失效模型", "将移除 " + rm + " 个已测出不可用的模型（未测过的保留）。", "清理", () -> {
            App.store.models.put(p.id, keep);
            App.saveAsync();
            render();
            U.toast(this, "已清理 " + rm + " 个");
        });
    }

    /* ================== 网络动作 ================== */

    private void setBusy(boolean b) {
        busy = b;
        setBusyUi(true);
        if (!b) progress.setProgress(0);
    }

    /** 进度面板只在「检测后停在该页」时显示 */
    private void setBusyUi(boolean show) {
        boolean visible = show && (page == PAGE_KEYS || page == PAGE_MODELS);
        runPanel.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    /**
     * 分组测速弹层：整组全测 / 只测失败的 / 只测没测过的。
     * 和排序弹层一致的交互——一次看清有几种测法，而不是只有一个「全测」。
     */
    private void groupProbeSheet(final String host, final List<Model.Provider> ps) {
        LinearLayout body = U.col(this);
        body.setPadding(U.dp(this, 12), U.dp(this, 4), U.dp(this, 12), U.dp(this, 8));

        List<Model.Key> all = new ArrayList<>();
        for (Model.Provider p : ps) all.addAll(App.store.keysOf(p.id));
        int okN = 0, badN = 0, unN = 0;
        for (Model.Key k : all) {
            if (k.status == Model.Key.ST_OK) okN++;
            else if (k.status == Model.Key.ST_UNKNOWN) unN++;
            else badN++;
        }
        body.addView(U.tv(this, all.size() + " 把密钥 · 可用 " + okN + " · 未测 " + unN
                + (badN > 0 ? " · 未通过 " + badN : ""), 11f, U.faintText()),
                U.lpm(this, -1, -2, 4));

        String[][] opts = {
                {"整组全测", all.size() + " 把都跑一遍，最彻底", "1"},
                {"只测没通过的", (badN + unN) + " 把需要复核（失败 / 受限 / 未测）", "2"},
                {"只测没测过的", unN + " 把从未测过", "3"},
        };
        for (final String[] o : opts) {
            final int mode = Integer.parseInt(o[2]);
            final int count = mode == 1 ? all.size() : (mode == 2 ? badN + unN : unN);
            LinearLayout row = U.row(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(U.dp(this, 12), U.dp(this, 11), U.dp(this, 12), U.dp(this, 11));
            row.setClickable(true);
            LinearLayout mid = U.col(this);
            mid.addView(U.bold(this, o[0], 12.5f, count == 0 ? U.faintText() : U.TEXT));
            mid.addView(U.tv(this, o[1], 10.5f, U.faintText()));
            row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));
            row.addView(U.tv(this, count + "", 12f, count == 0 ? U.faintText() : U.PRIMARY));
            row.setOnClickListener(v -> {
                M3.LastDialog.dismissAll();
                if (count == 0) { U.toast(this, "这一类里没有密钥"); return; }
                List<Model.Key> pick = new ArrayList<>();
                for (Model.Key k : all) {
                    if (mode == 1) pick.add(k);
                    else if (mode == 2 && k.status != Model.Key.ST_OK) pick.add(k);
                    else if (mode == 3 && k.status == Model.Key.ST_UNKNOWN) pick.add(k);
                }
                probeAllKeys(pick, "正在检测 " + host.toUpperCase());
            });
            body.addView(row, U.lpm(this, -1, -2, 3));
        }
        M3.Sheet.build(this).title(host.toUpperCase())
                .subtitle("这个站点下所有网关的密钥")
                .scrollBody(body).actions(null, null, "关闭", null).show();
    }

    /** 组内密钥最近一次测速距今最久的多久（ms），没有测过返回 -1 */
    private long groupStalestAge(List<Model.Provider> ps) {
        long oldest = -1;
        for (Model.Provider p : ps) {
            for (Model.Key k : App.store.keysOf(p.id)) {
                if (k.checkedAt <= 0) return -1;
                long age = System.currentTimeMillis() - k.checkedAt;
                if (age > oldest) oldest = age;
            }
        }
        return oldest;
    }

    private void probeGroup(List<Model.Provider> ps) {
        List<Model.Key> keys = new ArrayList<>();
        for (Model.Provider p : ps) keys.addAll(App.store.keysOf(p.id));
        if (keys.isEmpty()) { U.toast(this, "这个分组里没有密钥"); return; }
        probeAllKeys(keys, "正在检测该分组");
    }

    private void probeAll(boolean incremental) {
        if (Engine.isRunning()) { U.toast(this, "已有任务在进行，请先停止"); return; }
        List<Model.Key> all = new ArrayList<>();
        for (Model.Key k : App.store.keys) {
            if (!incremental) { all.add(k); continue; }
            if (k.status != Model.Key.ST_OK || System.currentTimeMillis() - k.checkedAt > 6 * 3600_000L) all.add(k);
        }
        if (all.isEmpty()) { U.toast(this, "没有需要检测的密钥"); return; }
        probeAllKeys(all, incremental ? "增量检测" : "正在检测全部密钥");
    }

    private void probeKeys(final Model.Provider p, final List<Model.Key> ks) {
        if (ks.isEmpty()) { U.toast(this, "没有密钥"); return; }
        probeAllKeys(ks, "正在检测 " + p.name);
    }

    private void probeAllKeys(final List<Model.Key> keys, String title) {
        if (Engine.isRunning()) { U.toast(this, "已有任务在进行，请先停止"); return; }
        for (Model.Key k : keys) k.status = Model.Key.ST_RUNNING;
        setBusy(true);
        tvRunTitle.setText(title);
        tvRunCount.setText("0/" + keys.size());
        render();
        final long t0 = System.currentTimeMillis();
        Engine.probeKeys(App.store, keys, App.store.settings, false, new Engine.Listener() {
            public void onKey(Model.Key k) { refreshForKey(k); }
            public void onProgress(int done, int total) {
                ui.post(() -> {
                    progress.setProgress((int) (1000f * done / Math.max(1, total)));
                    tvRunCount.setText(done + "/" + total);
                });
            }
            public void onPing(Model.Ping p) {}
            public void onFinish(Engine.Summary s) {
                App.saveAsync();
                ui.post(() -> {
                    setBusy(false);
                    lastStructKey = null;
                    render();
                    U.toast(MainActivity.this, "完成：可用 " + s.ok + " · 受限 " + s.warn + " · 失效 " + s.bad
                            + " · 用时 " + U.fmtMs(System.currentTimeMillis() - t0));
                });
            }
        });
    }

    /** 数据改动后强制干净重建一次（不用增量路径，避免行状态残留） */


    private void refreshAll() {
        lastStructKey = null;
        render();
    }


    private void probeSingle(final Model.Provider p, final Model.Key k) {
        k.status = Model.Key.ST_RUNNING;
        render();
        new Thread(() -> {
            Model.Settings s = new Model.Settings();
            s.timeoutSec = App.store.settings.timeoutSec;
            s.probeModelsEndpoint = App.store.settings.probeModelsEndpoint;
            Model.Key r = Net.probe(p, k, s, false);
            k.status = r.status;
            k.http = r.http;
            k.latency = r.latency;
            k.message = r.message;
            k.models = r.models;
            k.checkedAt = r.checkedAt;
            App.saveAsync();
            ui.post(this::render);
        }).start();
    }

    private void fetchModels(final Model.Provider p) {
        final List<Model.Key> ks = App.store.keysOf(p.id);
        if (ks.isEmpty()) { U.toast(this, "先添加密钥"); return; }
        U.toast(this, "正在拉取模型列表…");
        new Thread(() -> {
            Engine.ListResult r = Engine.fetchModels(App.store, p, ks, App.store.settings);
            ui.post(() -> {
                if (r.models.isEmpty()) {
                    U.toast(MainActivity.this, "拉取失败：" + (r.error == null ? "未知错误" : r.error));
                    return;
                }
                App.store.models.put(p.id, r.models);
                App.saveAsync();
                render();
                U.toast(MainActivity.this, "获取到 " + r.models.size() + " 个模型");
            });
        }).start();
    }

    private void testModels(final Model.Provider p, final List<String> models) {
        if (Engine.isRunning()) { U.toast(this, "已有任务在进行，请先停止"); return; }
        List<Model.Key> ks = App.store.keysOf(p.id);
        if (ks.isEmpty()) { U.toast(this, "先添加密钥"); return; }
        setBusy(true);
        tvRunTitle.setText("正在测速 " + models.size() + " 个模型");
        tvRunCount.setText("0/" + models.size());
        final long t0 = System.currentTimeMillis();
        Engine.testModels(App.store, p, ks, models, App.store.settings, new Engine.Listener() {
            public void onKey(Model.Key k) {}
            public void onPing(Model.Ping pg) { refreshModelCard(pg.providerId); }
            public void onProgress(int done, int total) {
                ui.post(() -> {
                    progress.setProgress((int) (1000f * done / Math.max(1, total)));
                    tvRunCount.setText(done + "/" + total);
                });
            }
            public void onFinish(Engine.Summary s) {
                App.saveAsync();
                ui.post(() -> {
                    setBusy(false);
                    lastStructKey = null;
                    render();
                    U.toast(MainActivity.this, "测速完成：可用 " + s.ok + " / " + s.total
                            + " · 用时 " + U.fmtMs(System.currentTimeMillis() - t0));
                });
            }
        });
    }

    /* ================== 设置 / 指南 ================== */

    private void showHelp() {
        LinearLayout box = U.col(this);
        for (String[] sc : HelpText.SECTIONS) {
            box.addView(U.bold(this, sc[0], 13.5f, U.TEXT), U.lpm(this, -1, -2, 14));
            TextView body = U.tv(this, sc[1], 12.5f, U.TEXT2);
            body.setLineSpacing(U.dp(this, 4), 1f);
            box.addView(body, U.lpm(this, -1, -2, 5));
        }
        M3.Sheet.build(this).title("使用指南")
                .subtitle(HelpText.SECTIONS.length + " 节 · 全部数据只存在本机")
                .scrollBody(box)
                .actions("开始用", null, null, null)
                .show();
    }

    /** 详情弹层用的一行：左标签 右值 */
    private View infoRow(String label, String value, int valueColor) {
        LinearLayout r = U.row(this);
        r.setPadding(U.dp(this, 16), U.dp(this, 14), U.dp(this, 16), U.dp(this, 14));
        r.addView(U.tv(this, label, 12.5f, U.faintText()), U.lp(0, -2, 1f));
        TextView v = U.tv(this, value, 13, valueColor);
        v.setGravity(Gravity.RIGHT);
        v.setMaxLines(3);
        r.addView(v, U.lp(0, -2, 1.6f));
        return r;
    }
}
