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
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.gw.app.ui.DialogX;
import com.gw.app.ui.ImportSheet;
import com.gw.app.ui.M3;
import com.gw.app.ui.ShareKit;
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
    private static final int PAGE_SETTINGS = 3;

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
    private int sort = 0;            // 0 默认(按健康度) 1 延迟 2 名称
    private String expandedId = null;
    private boolean busy = false;

    private static final int REQ_OPEN = 1001;
    private static final int REQ_SAVE = 1002;
    private String pendingSaveName, pendingSaveBody;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        bind();
        updateNav();
        updateChrome();
        render();
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    /* ================== 绑定 ================== */

    private void bind() {
        list = findViewById(R.id.list);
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

        findViewById(R.id.fab).setOnClickListener(v ->
                ImportSheet.show(this, readClipboard(), (p, k) -> {
                    render();
                    if (App.store.settings.autoProbeOnImport) probeAll(false);
                }));
        findViewById(R.id.fab).setOnLongClickListener(v -> { openFilePicker(); return true; });


        findViewById(R.id.btn_help).setOnClickListener(v -> showHelp());
        findViewById(R.id.btn_more).setOnClickListener(v -> showOverflow());
        findViewById(R.id.btn_stop).setOnClickListener(v -> { if (busy) Engine.cancel(); });
        findViewById(R.id.btn_sort).setOnClickListener(v -> cycleSort());

        btnReveal.setOnClickListener(v -> {
            reveal = !reveal;
            btnReveal.setImageResource(reveal ? R.drawable.ic_visibility : R.drawable.ic_visibility_off);
            btnReveal.setImageTintList(android.content.res.ColorStateList.valueOf(reveal ? U.PRIMARY : U.TEXT2));
            render();
        });

        tvSummary.setOnClickListener(v -> {
            if (page == PAGE_KEYS || page == PAGE_MODELS) probeAll(false);
        });
        bindNav(R.id.nav_keys, () -> setPage(PAGE_KEYS));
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
        int[] items = {R.id.nav_keys, R.id.nav_models, R.id.nav_export, R.id.nav_settings};
        int[] icons = {R.id.ic_nav_keys, R.id.ic_nav_models, R.id.ic_nav_export, R.id.ic_nav_settings};
        int[] labels = {R.id.tx_nav_keys, R.id.tx_nav_models, R.id.tx_nav_export, R.id.tx_nav_settings};
        for (int i = 0; i < items.length; i++) {
            boolean on = i == page;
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
            chips[i].setTextColor(on ? 0xFF0B1526 : U.TEXT2);
            chips[i].setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
        render();
    }

    private void cycleSort() {
        sort = (sort + 1) % 3;
        U.toast(this, sort == 0 ? "默认排序（按可用率）" : sort == 1 ? "按延迟排序" : "按名称排序");
        render();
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

    private void doRender() {
        int ok = 0, warn = 0, bad = 0, untested = 0, models = 0;
        for (Model.Key k : App.store.keys) {
            if (k.status == Model.Key.ST_OK) ok++;
            else if (k.status == Model.Key.ST_WARN) warn++;
            else if (k.status == Model.Key.ST_BAD) bad++;
            else untested++;
        }
        for (List<String> l : App.store.models.values()) models += l.size();
        setBusyUi(busy);

        if (page == PAGE_EXPORT) {
            tvSummary.setText("9 种格式 · 一键复制到 Claude Code / Codex / 脚本");
        } else if (page == PAGE_SETTINGS) {
            tvSummary.setText("并发 " + App.store.settings.concurrency + " · 超时 "
                    + App.store.settings.timeoutSec + "s");
        } else {
            tvSummary.setContentDescription("点击检测全部密钥");
        tvSummary.setText(App.store.providers.size() + " 个网关 · " + ok + "/" + App.store.keys.size()
                    + " 密钥可用" + (models > 0 ? " · " + models + " 模型" : ""));
        }

        list.removeAllViews();
        LayoutInflater inf = LayoutInflater.from(this);

        if (page == PAGE_EXPORT) { fillExportPage(); return; }
        if (page == PAGE_SETTINGS) { fillSettingsPage(); return; }

        if (App.store.providers.isEmpty()) {
            list.addView(inf.inflate(R.layout.item_empty, list, false));
            return;
        }

        // 按域名分组
        LinkedHashMap<String, List<Model.Provider>> groups = new LinkedHashMap<>();
        for (Model.Provider p : App.store.providers) {
            String g = (p.hostGroup == null || p.hostGroup.isEmpty()) ? SmartParser.hostOf(p.url) : p.hostGroup;
            List<Model.Provider> l = groups.get(g);
            if (l == null) { l = new ArrayList<>(); groups.put(g, l); }
            l.add(p);
        }

        int shown = 0;
        for (java.util.Map.Entry<String, List<Model.Provider>> e : groups.entrySet()) {
            List<Model.Provider> ps = new ArrayList<>(e.getValue());
            if (sort == 1) java.util.Collections.sort(ps, (a, b2) -> Long.compare(avgLatency(a.id), avgLatency(b2.id)));
            else if (sort == 2) java.util.Collections.sort(ps, (a, b2) -> a.name.compareToIgnoreCase(b2.name));

            List<Model.Provider> visible = new ArrayList<>();
            for (Model.Provider p : ps) if (matchesFilter(p)) visible.add(p);
            if (visible.isEmpty() && filter != 0) continue;

            if (groups.size() > 1) {
                View h = inf.inflate(R.layout.item_header, list, false);
                ((TextView) h.findViewById(R.id.tv_header)).setText(e.getKey().toUpperCase());
                TextView act = h.findViewById(R.id.tv_action);
                act.setText("全测");
                act.setOnClickListener(v -> probeGroup(e.getValue()));
                list.addView(h);
            }
            for (Model.Provider p : visible) {
                list.addView(providerCard(inf, p));
                shown++;
            }
        }

        if (shown == 0) {
            View h = inf.inflate(R.layout.item_header, list, false);
            ((TextView) h.findViewById(R.id.tv_header)).setText("没有符合筛选条件的网关");
            h.findViewById(R.id.tv_action).setVisibility(View.GONE);
            list.addView(h);
        }

        View footer = inf.inflate(R.layout.item_footer, list, false);
        footer.findViewById(R.id.btn_add_provider).setOnClickListener(v -> editProvider(null));
        list.addView(footer);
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

    private long avgLatency(String providerId) {
        long sum = 0;
        int n = 0;
        for (Model.Key k : App.store.keysOf(providerId)) {
            if (k.status == Model.Key.ST_OK && k.latency > 0) { sum += k.latency; n++; }
        }
        return n == 0 ? Long.MAX_VALUE : sum / n;
    }


    /* ================== 导出页 ================== */

    private void fillExportPage() {
        LayoutInflater inf = LayoutInflater.from(this);
        LinearLayout card = U.col(this);
        card.setBackgroundResource(R.drawable.bg_card);
        card.setPadding(U.dp(this, 16), U.dp(this, 14), U.dp(this, 16), U.dp(this, 8));

        card.addView(U.bold(this, "导出的配置", 13, U.TEXT));
        final LinkedHashSet<String> selected = new LinkedHashSet<>();
        if (App.store.providers.isEmpty()) {
            card.addView(U.tv(this, "还没有网关，先在「密钥」页导入", 12, U.TEXT3),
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

        list.addView(U.section(this, "导出格式 · 点一下即复制"), hpad(4, 22, 4, 0));

        for (final Exporter.Fmt f : Exporter.formats()) {
            View row = inf.inflate(R.layout.item_format_row, list, false);
            ((TextView) row.findViewById(R.id.tv_title)).setText(f.title);
            ((TextView) row.findViewById(R.id.tv_desc)).setText(f.desc);
            ((TextView) row.findViewById(R.id.tv_lang)).setText(f.lang);
            row.setOnClickListener(v -> exportOne(f, selected));
            list.addView(row, U.lpm(this, -1, -2, 8));
        }

        LinearLayout bar = U.row(this);
        TextView save = U.bold(this, "保存备份", 13.5f, 0xFF0B1526);
        save.setGravity(Gravity.CENTER);
        save.setBackgroundResource(R.drawable.bg_filled);
        save.setOnClickListener(v -> saveToFile("gateway-backup.json", App.store.toJsonString()));
        TextView share = U.bold(this, "分享备份", 13.5f, U.PRIMARY);
        share.setGravity(Gravity.CENTER);
        share.setBackgroundResource(R.drawable.bg_btn_ghost);
        share.setOnClickListener(v -> ShareKit.shareText(this, App.store.toJsonString(), "gateway-backup.json"));
        bar.addView(save, U.lp(0, U.dp(this, 48), 1.2f));
        LinearLayout.LayoutParams shp = U.lp(0, U.dp(this, 48), 1f);
        shp.leftMargin = U.dp(this, 10);
        bar.addView(share, shp);
        list.addView(bar, U.lpm(this, -1, -2, 20));

        list.addView(U.tv(this, "「保存备份」会把网关、密钥、模型缓存全部写成 JSON，可随时用「导入」读回来。",
                11.5f, U.TEXT3), hpad(2, 12, 2, 0));
    }

    private void exportOne(Exporter.Fmt f, java.util.Set<String> selected) {
        List<Model.Provider> ps = new ArrayList<>();
        for (Model.Provider p : App.store.providers) if (selected.contains(p.id)) ps.add(p);
        if (ps.isEmpty()) { U.toast(this, "请至少选择一个网关"); return; }
        List<Exporter.Row> rows = Exporter.rows(ps, App.store.keys,
                App.store.settings.exportOnlyOk, true);
        if (rows.isEmpty()) { U.toast(this, "没有可导出的密钥"); return; }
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
        list.addView(U.section(this, "检测"), hpad(4, 6, 4, 0));

        LinearLayout g1 = U.group(this);
        g1.addView(sliderRow("并发数", App.store.settings.concurrency, 1, 32, v -> {
            App.store.settings.concurrency = v;
            App.saveAsync();
            tvSummary.setText("并发 " + v + " · 超时 " + App.store.settings.timeoutSec + "s");
        }));
        g1.addView(U.tv(this, "越大越快；网络不稳建议 6~10，稳定可拉到 24~32", 11.5f, U.TEXT3),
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
        list.addView(g2, U.lpm(this, -1, -2, 12));

        list.addView(U.section(this, "数据"), hpad(4, 22, 4, 0));
        LinearLayout g3 = U.group(this);
        g3.addView(actionRow("备份 / 导出全部数据", R.drawable.ic_save, false,
                () -> saveToFile("gateway-backup.json", App.store.toJsonString())));
        g3.addView(divider());
        g3.addView(actionRow("从文件导入", R.drawable.ic_upload, false, this::openFilePicker));
        g3.addView(divider());
        g3.addView(actionRow("清空全部数据", R.drawable.ic_delete, true,
                () -> M3.danger(this, "清空全部数据", "将删除所有网关、密钥和模型缓存，此操作无法撤销。",
                        "全部清空", () -> {
                            App.store.providers.clear();
                            App.store.keys.clear();
                            App.store.models.clear();
                            App.store.pings.clear();
                            App.saveAsync();
                            render();
                            U.toast(this, "已清空");
                        })));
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
        list.addView(U.tv(this, "所有密钥只保存在本机，不会上传到任何服务器。", 11.5f, U.TEXT3),
                hpad(6, 18, 6, 0));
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
        View row = LayoutInflater.from(this).inflate(R.layout.item_action_row, list, false);
        ((TextView) row.findViewById(R.id.tv_label)).setText(label);
        ((TextView) row.findViewById(R.id.tv_label)).setTextColor(danger ? U.BAD : U.TEXT);
        ImageView ic = row.findViewById(R.id.img_icon);
        if (icon == 0) ic.setVisibility(View.GONE);
        else {
            ic.setImageResource(icon);
            ic.setImageTintList(android.content.res.ColorStateList.valueOf(danger ? U.BAD : U.TEXT2));
        }
        ImageView chev = row.findViewById(R.id.img_chevron);
        chev.setImageTintList(android.content.res.ColorStateList.valueOf(
                danger ? U.alpha(U.BAD, 0.7f) : U.TEXT3));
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

    /* ================== 网关卡片 ================== */

    private View providerCard(LayoutInflater inf, final Model.Provider p) {
        final boolean open = p.id.equals(expandedId);
        View card = inf.inflate(R.layout.item_provider, list, false);
        card.setBackgroundResource(open ? R.drawable.bg_card_open : R.drawable.bg_card);

        TextView mono = card.findViewById(R.id.tv_monogram);
        mono.setText(initial(p.name));

        ((TextView) card.findViewById(R.id.tv_name)).setText(p.name);
        ((TextView) card.findViewById(R.id.tv_url)).setText(shortUrl(p.url));

        List<Model.Key> ks = App.store.keysOf(p.id);
        int ok = 0;
        for (Model.Key k : ks) if (k.status == Model.Key.ST_OK) ok++;
        TextView statOk = card.findViewById(R.id.tv_stat_ok);
        statOk.setText(String.valueOf(ok));
        statOk.setTextColor(ok > 0 ? U.OK : U.BAD);
        TextView statTotal = card.findViewById(R.id.tv_stat_total);
        statTotal.setText("/" + ks.size() + " · " + models(p.id).size() + " 模型");

        ImageView expand = card.findViewById(R.id.btn_expand);
        expand.setImageResource(open ? R.drawable.ic_expand_less : R.drawable.ic_expand_more);
        expand.setImageTintList(android.content.res.ColorStateList.valueOf(open ? U.PRIMARY : U.TEXT2));

        View.OnClickListener toggle = v -> {
            expandedId = open ? null : p.id;
            render();
            if (!open) {
                final int top = card.getTop();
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

    /* -------- 密钥视图 -------- */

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

    private View keyRow(final Model.Provider p, final Model.Key k) {
        View v = LayoutInflater.from(this).inflate(R.layout.item_key, null, false);

        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(U.statusColor(k.status));
        dot.setSize(U.dp(this, 8), U.dp(this, 8));
        v.findViewById(R.id.dot).setBackground(dot);

        TextView keyTv = v.findViewById(R.id.tv_key);
        keyTv.setText(reveal ? k.value : k.shortValue());
        keyTv.setOnClickListener(x -> keyMenu(p, k));

        TextView lat = v.findViewById(R.id.tv_latency);
        lat.setText(k.latency > 0 && k.status != Model.Key.ST_UNKNOWN ? U.fmtMs(k.latency) : "");

        TextView chip = v.findViewById(R.id.chip_status);
        if (k.status == Model.Key.ST_UNKNOWN) {
            chip.setText("未检测");
            chip.setTextColor(U.TEXT3);
            chip.setBackgroundResource(R.drawable.bg_chip_neutral);
        } else {
            chip.setText(U.statusText(k.status));
            chip.setTextColor(U.statusColor(k.status));
            chip.setBackgroundResource(k.status == Model.Key.ST_OK ? R.drawable.bg_chip_ok
                    : k.status == Model.Key.ST_WARN ? R.drawable.bg_chip_warn
                    : k.status == Model.Key.ST_BAD ? R.drawable.bg_chip_bad : R.drawable.bg_chip_primary);
        }

        TextView msg = v.findViewById(R.id.tv_msg);
        String sub = k.message == null ? "" : k.message;
        if (k.checkedAt > 0) sub = (sub.isEmpty() ? "" : sub + " · ") + App.ts(k.checkedAt);
        msg.setText(sub);

        v.findViewById(R.id.btn_copy).setOnClickListener(x -> U.copy(this, k.value, "已复制密钥"));
        v.findViewById(R.id.btn_probe).setOnClickListener(x -> probeSingle(p, k));
        return v;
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
        ((TextView) v.findViewById(R.id.tv_model)).setText(m);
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
        v.findViewById(R.id.btn_copy).setOnClickListener(x -> U.copy(this, m, "已复制模型名"));
        v.setOnLongClickListener(x -> {
            Model.Ping cur = ping(p.id, m);
            LinearLayout box = U.group(this);
            box.addView(infoRow("状态", cur == null ? "还没测过" : U.statusText(cur.status),
                    cur == null ? U.TEXT3 : U.statusColor(cur.status)));
            box.addView(infoRow("延迟", cur == null ? "-" : U.fmtMs(cur.latency), U.TEXT));
            box.addView(infoRow("HTTP", cur == null || cur.http == 0 ? "-" : String.valueOf(cur.http), U.TEXT));
            if (cur != null && !TextUtils.isEmpty(cur.reason)) {
                box.addView(infoRow("详情", cur.reason, U.TEXT2));
            }
            M3.Sheet.build(this).title(m)
                    .subtitle(p.name + " · 长按查看的测试详情")
                    .body(box)
                    .actions("复制模型名", () -> U.copy(this, m, "已复制模型名"), "关闭", null)
                    .show();
            return true;
        });
        return v;
    }

    /* ================== 小部件 ================== */

    private LinearLayout.LayoutParams weightMargin(int dp) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        l.leftMargin = U.dp(this, dp);
        return l;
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
        TextView t = U.tv(this, s, 11.5f, U.TEXT3);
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
                case 3: addKey(p); break;
                case 4: probeKeys(p, App.store.keysOf(p.id)); break;
                case 5: fetchModels(p); break;
                case 6: chooseProtocol(p); break;
                case 7: {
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
                case 8:
                    M3.danger(this, "删除网关",
                            "删除「" + p.name + "」及其 " + App.store.keysOf(p.id).size()
                                    + " 个密钥？此操作无法撤销。", "删除", () -> {
                                final String pid = p.id;
                                java.util.Iterator<Model.Key> ki = App.store.keys.iterator();
                                while (ki.hasNext()) if (ki.next().providerId.equals(pid)) ki.remove();
                                App.store.providers.remove(p);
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

    private void showOverflow() {
        M3.MenuItem[] items = {
                M3.item("备份 / 导出全部数据", R.drawable.ic_save, "写成 JSON，可再导入回来", false),
                M3.item("分享备份", R.drawable.ic_share),
                M3.item("使用指南", R.drawable.ic_help),
                M3.item("关于", R.drawable.ic_search),
                M3.divider(),
                M3.item("清空全部数据", R.drawable.ic_delete, null, true)
        };
        M3.menu(this, "更多", items, null, null, i -> {
            switch (i) {
                case 0: saveToFile("gateway-backup.json", App.store.toJsonString()); break;
                case 1: ShareKit.shareText(this, App.store.toJsonString(), "gateway-backup.json"); break;
                case 2: showHelp(); break;
                case 3:
                    showAbout();
                    break;
                default:
                    M3.danger(this, "清空全部数据", "将删除所有网关、密钥和模型缓存，无法撤销。", "全部清空", () -> {
                        App.store.providers.clear();
                        App.store.keys.clear();
                        App.store.models.clear();
                        App.store.pings.clear();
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
        TextView logo = U.bold(this, "GW", 18, 0xFF0B1526);
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(U.grad(U.PRIMARY, 0xFF7FB0FF, 16, this));
        card.addView(logo, U.lp(U.dp(this, 56), U.dp(this, 56)));
        LinearLayout txt = U.col(this);
        TextView name = U.bold(this, "网关密钥管家", 16, U.TEXT);
        TextView ver = U.tv(this, "版本 " + BuildConfig.VERSION_NAME + " · Android 7.0+", 11.5f, U.TEXT3);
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

    private void keyMenu(final Model.Provider p, final Model.Key k) {
        M3.MenuItem[] items = {
                M3.item("复制密钥", R.drawable.ic_copy, U.ellipsize(k.value, 26), false),
                M3.item("查看完整密钥", R.drawable.ic_visibility),
                M3.item("编辑密钥", R.drawable.ic_create),
                M3.item("立即检测", R.drawable.ic_bolt),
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
                default:
                    M3.danger(this, "删除密钥", "删除该密钥？此操作无法撤销。", "删除", () -> {
                        App.store.keys.remove(k);
                        App.saveAsync();
                        render();
                    });
                    break;
            }
        }).show();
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
                11.5f, U.TEXT3), U.lpm(this, -1, -2, 8));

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
            public void onKey(Model.Key k) { renderSoon(); }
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
                    render();
                    U.toast(MainActivity.this, "完成：可用 " + s.ok + " · 受限 " + s.warn + " · 失效 " + s.bad
                            + " · 用时 " + U.fmtMs(System.currentTimeMillis() - t0));
                });
            }
        });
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
            public void onPing(Model.Ping pg) { renderSoon(); }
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
                    render();
                    U.toast(MainActivity.this, "测速完成：可用 " + s.ok + " / " + s.total
                            + " · 用时 " + U.fmtMs(System.currentTimeMillis() - t0));
                });
            }
        });
    }

    /* ================== 设置 / 指南 ================== */

    private void showHelp() {
        String[][] secs = {
                {"一、导入", "点右下角「导入」自动读剪贴板，粘贴任意内容；长按「导入」从手机选文件；"
                        + "其它 app 里选中文本也可以直接分享过来。指向同一个域名的密钥会自动归到一组，"
                        + "已存在的网关会追加密钥而不是重复创建。"},
                {"二、检测", "分组标题右侧「全测」只测某一组；密钥行的闪电按钮可单独重测。"
                        + "绿=可用，黄=受限（限流/额度/协议不同），红=失效。会自动适配 chat / responses / anthropic 协议。"},
                {"三、视图", "「密钥」页顶部分段切换密钥 / 模型；筛选 chip 过滤状态；"
                        + "顶栏眼睛图标切换密钥明文 / 打码；排序图标循环切换可用率 / 延迟 / 名称。"},
                {"四、导出", "底部「导出」页：选网关、勾选只要可用的，9 种格式点一下就能复制，"
                        + "也可以存成文件，直接粘到 Claude Code / Codex / 各个脚本里。"}
        };
        LinearLayout box = U.col(this);
        for (String[] sc : secs) {
            box.addView(U.bold(this, sc[0], 13.5f, U.TEXT), U.lpm(this, -1, -2, 14));
            TextView body = U.tv(this, sc[1], 12.5f, U.TEXT2);
            body.setLineSpacing(U.dp(this, 4), 1f);
            box.addView(body, U.lpm(this, -1, -2, 5));
        }
        M3.Sheet.build(this).title("使用指南")
                .subtitle("4 步上手 · 全部数据只存在本机")
                .body(box)
                .actions("开始用", null, null, null)
                .show();
    }

    /** 详情弹层用的一行：左标签 右值 */
    private View infoRow(String label, String value, int valueColor) {
        LinearLayout r = U.row(this);
        r.setPadding(U.dp(this, 16), U.dp(this, 14), U.dp(this, 16), U.dp(this, 14));
        r.addView(U.tv(this, label, 12.5f, U.TEXT3), U.lp(0, -2, 1f));
        TextView v = U.tv(this, value, 13, valueColor);
        v.setGravity(Gravity.RIGHT);
        v.setMaxLines(3);
        r.addView(v, U.lp(0, -2, 1.6f));
        return r;
    }
}
