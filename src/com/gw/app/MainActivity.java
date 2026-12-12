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
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.gw.app.ui.DialogX;
import com.gw.app.ui.ExportSheet;
import com.gw.app.ui.ImportSheet;
import com.gw.app.ui.ShareKit;
import com.gw.app.ui.U;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 单页界面：
 *  品牌头 → 导入/导出/设置 → 一键检测 → 状态筛选 → 网关卡片列表（按地址自动归组）→ 展开密钥/模型
 */
public class MainActivity extends Activity {

    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean renderPending = false;
    private long lastRender = 0;

    private LinearLayout list;
    private ScrollView scroll;
    private TextView tvSummary, tvRunHint, btnRun, tvEmpty;
    private ProgressBar progress;

    private String expandedId = null;
    private boolean busy = false;
    private int filter = 0;            // 0=全部 1=可用 2=受限 3=不可用 4=未检测
    private boolean reveal = false;    // 是否明文显示密钥

    private static final int REQ_OPEN = 1001;
    private static final int REQ_SAVE = 1002;
    private String pendingSaveName, pendingSaveBody;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        bindViews();
        render();
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    private void bindViews() {
        list = findViewById(R.id.list);
        scroll = findViewById(R.id.scroll);
        tvSummary = findViewById(R.id.tv_summary);
        tvRunHint = findViewById(R.id.tv_run_hint);
        btnRun = findViewById(R.id.btn_run);
        progress = findViewById(R.id.progress);

        findViewById(R.id.btn_import).setOnClickListener(v ->
                ImportSheet.show(this, readClipboard(), (p, k) -> {
                    render();
                    if (App.store.settings.autoProbeOnImport) autoProbeAll();
                }));
        // 长按导入 = 选文件
        findViewById(R.id.btn_import).setOnLongClickListener(v -> { openFilePicker(); return true; });
        findViewById(R.id.btn_export).setOnClickListener(v -> ExportSheet.show(this));
        findViewById(R.id.btn_settings).setOnClickListener(v -> showSettings());
        findViewById(R.id.btn_help).setOnClickListener(v -> showHelp());
        btnRun.setOnClickListener(v -> {
            if (busy) { Engine.cancel(); U.toast(this, "正在停止…"); }
            else autoProbeAll(false);
        });
        // 长按 = 增量检测（只测未检测 / 失效的密钥，最快）
        btnRun.setOnLongClickListener(v -> {
            if (busy) { Engine.cancel(); return true; }
            autoProbeAll(true);
            return true;
        });

        findViewById(R.id.f_all).setOnClickListener(v -> setFilter(0));
        findViewById(R.id.f_ok).setOnClickListener(v -> setFilter(1));
        findViewById(R.id.f_warn).setOnClickListener(v -> setFilter(2));
        findViewById(R.id.f_bad).setOnClickListener(v -> setFilter(3));
        findViewById(R.id.f_untested).setOnClickListener(v -> setFilter(4));
        findViewById(R.id.btn_reveal).setOnClickListener(v -> {
            reveal = !reveal;
            ((TextView) v).setText(reveal ? "👁 隐藏密钥" : "👁 显示密钥");
            ((TextView) v).setBackgroundResource(reveal ? R.drawable.bg_filter_on : R.drawable.bg_filter_off);
            ((TextView) v).setTextColor(reveal ? 0xFFFFFFFF : U.TEXT2);
            render();
        });
    }

    private void setFilter(int f) {
        filter = f;
        int[] ids = {R.id.f_all, R.id.f_ok, R.id.f_warn, R.id.f_bad, R.id.f_untested};
        for (int i = 0; i < ids.length; i++) {
            TextView t = findViewById(ids[i]);
            boolean on = i == f;
            t.setBackgroundResource(on ? R.drawable.bg_filter_on : R.drawable.bg_filter_off);
            t.setTextColor(on ? 0xFFFFFFFF : U.TEXT2);
            t.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
        render();
    }

    /** 支持从别的 app 分享文本进来 */
    private void handleIntent(Intent it) {
        if (it == null) return;
        if (Intent.ACTION_SEND.equals(it.getAction()) && "text/plain".equals(it.getType())) {
            String txt = it.getStringExtra(Intent.EXTRA_TEXT);
            if (txt != null && !txt.trim().isEmpty()) {
                ImportSheet.show(this, txt, (p, k) -> { render(); autoProbeAll(); });
            }
        }
    }

    private String readClipboard() {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
            CharSequence s = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
            if (s != null && s.length() > 20) return s.toString();
        }
        return "";
    }

    /* ================== 文件导入 / 保存 ================== */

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
        catch (Exception e) { U.copy(this, body, "无法保存文件，已复制到剪贴板"); }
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
                ImportSheet.show(this, text, (pp, kk) -> { render(); if (App.store.settings.autoProbeOnImport) autoProbeAll(); });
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

    private String summaryLine() {
        int ok = 0, warn = 0, bad = 0, total = 0, models = 0;
        for (Model.Key k : App.store.keys) {
            total++;
            if (k.status == Model.Key.ST_OK) ok++;
            else if (k.status == Model.Key.ST_WARN) warn++;
            else if (k.status == Model.Key.ST_BAD) bad++;
        }
        for (List<String> l : App.store.models.values()) models += l.size();
        if (total == 0) return App.store.providers.size() + " 个网关 · 还没有密钥";
        return App.store.providers.size() + " 网关 · " + ok + " 可用 / " + total + " · " + models + " 模型"
                + (bad > 0 || warn > 0 ? "（" + bad + " 失效）" : "");
    }

    private void render() {
        try {
            doRender();
        } catch (Throwable e) {
            // 界面出错也不让 App 挂掉，给出提示并留着日志
            list.removeAllViews();
            TextView t = new TextView(this);
            t.setText("界面渲染出错：" + e.getClass().getSimpleName() + "\n" + e.getMessage()
                    + "\n\n可在「设置」里复制崩溃日志反馈。");
            t.setTextColor(U.BAD);
            t.setTextSize(12);
            t.setPadding(U.dp(this, 16), U.dp(this, 24), U.dp(this, 16), U.dp(this, 16));
            list.addView(t);
            Crash.install(getApplicationContext());
        }
    }

    private void doRender() {
        tvSummary.setText(summaryLine());
        list.removeAllViews();

        LayoutInflater inf = LayoutInflater.from(this);

        if (App.store.providers.isEmpty()) {
            View empty = inf.inflate(R.layout.item_empty, list, false);
            empty.findViewById(R.id.btn_add).setOnClickListener(v -> editProvider(null));
            list.addView(empty);
            return;
        }

        // 按 host 自动归组
        LinkedHashMap<String, List<Model.Provider>> groups = new LinkedHashMap<>();
        for (Model.Provider p : App.store.providers) {
            String g = p.hostGroup == null || p.hostGroup.isEmpty() ? SmartParser.hostOf(p.url) : p.hostGroup;
            List<Model.Provider> l = groups.get(g);
            if (l == null) { l = new ArrayList<>(); groups.put(g, l); }
            l.add(p);
        }

        int shown = 0;
        for (java.util.Map.Entry<String, List<Model.Provider>> e : groups.entrySet()) {
            List<Model.Provider> ps = e.getValue();
            int pass = 0;
            for (Model.Provider p : ps) if (matchesFilter(p)) pass++;
            if (pass == 0 && filter != 0) continue;

            if (groups.size() > 1) {
                View gh = inf.inflate(R.layout.item_group_header, list, false);
                ((TextView) gh.findViewById(R.id.tv_group)).setText(e.getKey().toUpperCase() + "   ·   " + ps.size() + " 个配置");
                list.addView(gh);
            }
            for (Model.Provider p : ps) {
                if (!matchesFilter(p)) continue;
                list.addView(providerCard(inf, p));
                shown++;
            }
        }

        if (shown == 0) {
            View empty = inf.inflate(R.layout.item_empty, list, false);
            ((TextView) empty.findViewById(R.id.btn_add)).setText("＋ 新增网关");
            empty.findViewById(R.id.btn_add).setOnClickListener(v -> editProvider(null));
            list.addView(empty);
        }

        View footer = inf.inflate(R.layout.item_footer, list, false);
        footer.findViewById(R.id.btn_add_provider).setOnClickListener(v -> editProvider(null));
        footer.findViewById(R.id.btn_backup).setOnClickListener(v ->
                ShareKit.shareText(this, App.store.toJsonString(), "gateway-backup.json"));
        footer.findViewById(R.id.btn_clear).setOnClickListener(v ->
                DialogX.confirm(this, "清空全部数据", "将删除所有网关、密钥和模型缓存，无法撤销。", "清空", () -> {
                    App.store.providers.clear();
                    App.store.keys.clear();
                    App.store.models.clear();
                    App.store.pings.clear();
                    App.saveAsync();
                    render();
                }));
        list.addView(footer);
    }

    private boolean matchesFilter(Model.Provider p) {
        if (filter == 0) return true;
        for (Model.Key k : App.store.keysOf(p.id)) {
            if (filter == 1 && k.status == Model.Key.ST_OK) return true;
            if (filter == 2 && k.status == Model.Key.ST_WARN) return true;
            if (filter == 3 && k.status == Model.Key.ST_BAD) return true;
            if (filter == 4 && k.status == Model.Key.ST_UNKNOWN) return true;
        }
        // 没有密钥的网关：只在「未检测」里显示
        return filter == 4 && App.store.keysOf(p.id).isEmpty();
    }

    /* ================== 网关卡片 ================== */

    private View providerCard(LayoutInflater inf, final Model.Provider p) {
        final boolean open = p.id.equals(expandedId);
        View card = inf.inflate(R.layout.item_provider, list, false);
        card.findViewById(R.id.card).setBackgroundResource(open ? R.drawable.bg_card_open : R.drawable.bg_card);

        TextView mono = card.findViewById(R.id.tv_monogram);
        mono.setText(initial(p.name));
        gradient(mono, colorFor(p.name));

        ((TextView) card.findViewById(R.id.tv_name)).setText(p.name);
        ((TextView) card.findViewById(R.id.tv_url)).setText(p.url);

        List<Model.Key> ks = App.store.keysOf(p.id);
        int ok = 0, bad = 0;
        for (Model.Key k : ks) {
            if (k.status == Model.Key.ST_OK) ok++;
            else if (k.status == Model.Key.ST_BAD) bad++;
        }
        TextView ck = card.findViewById(R.id.chip_keys);
        ck.setText(ok + "/" + ks.size());
        ck.setTextColor(ok > 0 ? U.OK : (bad > 0 ? U.BAD : U.TEXT3));
        ck.setBackgroundResource(ok > 0 ? R.drawable.bg_chip_ok : (bad > 0 ? R.drawable.bg_chip_bad : R.drawable.bg_chip));

        int modelCount = models(p.id).size();
        TextView cm = card.findViewById(R.id.chip_models);
        if (modelCount > 0) {
            cm.setVisibility(View.VISIBLE);
            cm.setText(modelCount + " 模型");
        } else {
            cm.setVisibility(View.GONE);
        }

        ((TextView) card.findViewById(R.id.tv_arrow)).setText(open ? "▾" : "▸");

        View.OnClickListener toggle = v -> {
            expandedId = open ? null : p.id;
            render();
            if (!open) {
                // 展开后滚到卡片顶部
                final View target = card;
                ui.post(() -> scroll.smoothScrollTo(0, Math.max(0, target.getTop() - 8)));
            }
        };
        card.findViewById(R.id.head).setOnClickListener(toggle);
        card.findViewById(R.id.tv_arrow).setOnClickListener(toggle);
        card.findViewById(R.id.btn_more).setOnClickListener(v -> providerMenu(p));

        LinearLayout body = card.findViewById(R.id.body);
        if (open) {
            body.setVisibility(View.VISIBLE);
            fillBody(body, p, ks, models(p.id));
        }
        return card;
    }

    private void fillBody(LinearLayout body, final Model.Provider p, List<Model.Key> ks, List<String> models) {
        body.removeAllViews();

        /* ---- 密钥区 ---- */
        LinearLayout keyHead = row();
        keyHead.addView(label("密钥 · " + ks.size()));
        keyHead.addView(spacer());
        TextView addKey = ghost("＋ 添加");
        addKey.setOnClickListener(v -> addKey(p));
        keyHead.addView(addKey);
        body.addView(keyHead);

        if (ks.isEmpty()) {
            body.addView(hint("还没有密钥，点「添加」或重新导入"));
        }
        int shown = 0;
        for (final Model.Key k : ks) {
            if (shown++ >= 150) break;
            body.addView(keyRow(p, k));
        }

        if (ks.size() > 1) {
            LinearLayout actions = row();
            actions.setPadding(0, U.dp(this, 8), 0, 0);
            TextView probeAll = ghost("⚡ 测全部密钥");
            probeAll.setTextColor(U.OK);
            probeAll.setOnClickListener(v -> probeKeys(p, App.store.keysOf(p.id)));
            actions.addView(probeAll);

            TextView copyAll = ghost("⧉ 复制全部");
            copyAll.setOnClickListener(v -> {
                StringBuilder sb = new StringBuilder();
                for (Model.Key k : App.store.keysOf(p.id)) sb.append(k.value).append('\n');
                U.copy(this, sb.toString().trim(), "已复制 " + App.store.keysOf(p.id).size() + " 个密钥");
            });
            LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(-2, -2);
            l2.leftMargin = U.dp(this, 8);
            actions.addView(copyAll, l2);
            body.addView(actions);
        }

        /* ---- 模型区 ---- */
        View div = new View(this);
        div.setBackgroundColor(0xFF1A2337);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, U.dp(this, 1));
        dl.topMargin = U.dp(this, 12);
        body.addView(div, dl);

        LinearLayout modelHead = row();
        modelHead.setPadding(0, U.dp(this, 10), 0, 0);
        modelHead.addView(label("模型 · " + models.size()));
        modelHead.addView(spacer());
        TextView fetch = ghost("拉取列表");
        fetch.setTextColor(U.ACCENT);
        fetch.setOnClickListener(v -> fetchModels(p));
        modelHead.addView(fetch);
        body.addView(modelHead);

        if (models.isEmpty()) {
            body.addView(hint("点「拉取列表」从网关自动获取"));
        } else {
            LinearLayout tools = row();
            tools.setPadding(0, U.dp(this, 8), 0, U.dp(this, 2));
            TextView test = ghost("⚡ 测速全部");
            test.setTextColor(U.OK);
            test.setOnClickListener(v -> testModels(p, models));
            tools.addView(test);

            TextView copyOk = ghost("复制可用");
            copyOk.setOnClickListener(v -> {
                StringBuilder sb = new StringBuilder();
                for (String m : models) {
                    Model.Ping pg = ping(p.id, m);
                    if (pg == null || pg.status == Model.Key.ST_OK) sb.append(m).append('\n');
                }
                U.copy(this, sb.toString().trim(), "已复制模型名");
            });
            tools.addView(copyOk, margin(8));

            TextView addM = ghost("＋ 模型");
            addM.setOnClickListener(v -> addModel(p));
            tools.addView(addM, margin(8));

            TextView clean = ghost("清理失效");
            clean.setTextColor(U.BAD);
            clean.setOnClickListener(v -> cleanModels(p));
            tools.addView(clean, margin(8));
            body.addView(tools);

            int shownM = 0;
            for (String m : models) {
                if (shownM++ >= 300) break;
                body.addView(modelRow(p, m));
            }
            if (models.size() > shownM) body.addView(hint("仅显示前 " + shownM + " 个，共 " + models.size() + " 个"));
        }
    }

    private View keyRow(final Model.Provider p, final Model.Key k) {
        View v = LayoutInflater.from(this).inflate(R.layout.item_key, null, false);
        View dot = v.findViewById(R.id.dot);
        dot.setBackgroundResource(R.drawable.bg_dot);
        int color = U.statusColor(k.status);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        g.setSize(U.dp(this, 7), U.dp(this, 7));
        dot.setBackground(g);

        TextView keyTv = v.findViewById(R.id.tv_key);
        keyTv.setText(reveal ? mask(k.value) : k.shortValue());
        keyTv.setOnClickListener(x -> keyMenu(p, k));

        TextView st = v.findViewById(R.id.chip_status);
        if (k.status == Model.Key.ST_UNKNOWN) st.setVisibility(View.GONE);
        else {
            st.setVisibility(View.VISIBLE);
            st.setText(U.statusText(k.status));
            st.setTextColor(color);
            st.setBackgroundResource(k.status == Model.Key.ST_OK ? R.drawable.bg_chip_ok
                    : k.status == Model.Key.ST_WARN ? R.drawable.bg_chip_warn
                    : k.status == Model.Key.ST_BAD ? R.drawable.bg_chip_bad : R.drawable.bg_chip_accent);
        }

        TextView lat = v.findViewById(R.id.tv_latency);
        lat.setText(k.latency > 0 && k.status != Model.Key.ST_UNKNOWN ? U.fmtMs(k.latency) : "");

        TextView msg = v.findViewById(R.id.tv_msg);
        String sub = (k.message == null ? "" : k.message);
        if (k.checkedAt > 0) sub = (sub.isEmpty() ? "" : sub + " · ") + App.ts(k.checkedAt);
        if (sub.isEmpty()) msg.setVisibility(View.GONE);
        else {
            msg.setVisibility(View.VISIBLE);
            msg.setText(sub);
        }

        v.findViewById(R.id.btn_copy).setOnClickListener(x -> U.copy(this, k.value, "已复制密钥"));
        v.findViewById(R.id.btn_probe).setOnClickListener(x -> probeSingle(p, k));
        return v;
    }

    private View modelRow(final Model.Provider p, final String m) {
        View v = LayoutInflater.from(this).inflate(R.layout.item_model, null, false);
        ((TextView) v.findViewById(R.id.tv_model)).setText(m);
        Model.Ping pg = ping(p.id, m);
        TextView lat = v.findViewById(R.id.tv_latency);
        TextView st = v.findViewById(R.id.chip_status);
        if (pg == null) {
            lat.setText("");
            st.setVisibility(View.GONE);
        } else {
            lat.setText(U.fmtMs(pg.latency));
            st.setVisibility(View.VISIBLE);
            st.setText(pg.status == Model.Key.ST_OK ? "✓" : pg.status == Model.Key.ST_WARN ? "!" : "✕");
            st.setTextColor(U.statusColor(pg.status));
            st.setBackgroundResource(pg.status == Model.Key.ST_OK ? R.drawable.bg_chip_ok
                    : pg.status == Model.Key.ST_WARN ? R.drawable.bg_chip_warn : R.drawable.bg_chip_bad);
        }
        v.findViewById(R.id.btn_copy).setOnClickListener(x -> U.copy(this, m, "已复制模型名"));
        v.setOnLongClickListener(x -> {
            Model.Ping cur = ping(p.id, m);
            String msg = cur == null ? "还没测过这个模型"
                    : "状态：" + U.statusText(cur.status) + "\n延迟：" + U.fmtMs(cur.latency)
                    + "\nHTTP：" + (cur.http == 0 ? "-" : cur.http)
                    + (TextUtils.isEmpty(cur.reason) ? "" : "\n详情：" + cur.reason);
            DialogX.message(this, m, msg, "好");
            return true;
        });
        return v;
    }

    /* ================== 小部件 ================== */

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private LinearLayout.LayoutParams margin(int dp) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, -2);
        l.leftMargin = U.dp(this, dp);
        return l;
    }

    private View spacer() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        return v;
    }

    private TextView label(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(12.5f);
        t.setTextColor(U.TEXT2);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView ghost(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(11.5f);
        t.setTextColor(U.TEXT2);
        t.setGravity(Gravity.CENTER);
        t.setBackgroundResource(R.drawable.bg_ghost);
        t.setPadding(U.dp(this, 10), U.dp(this, 5), U.dp(this, 10), U.dp(this, 5));
        t.setClickable(true);
        return t;
    }

    private TextView hint(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(11.5f);
        t.setTextColor(U.TEXT3);
        t.setPadding(0, U.dp(this, 8), 0, U.dp(this, 4));
        return t;
    }

    private String initial(String name) {
        if (name == null || name.isEmpty()) return "?";
        String s = name.replaceAll("[^A-Za-z0-9\\u4e00-\\u9fa5]", "");
        return s.isEmpty() ? "?" : s.substring(0, 1).toUpperCase();
    }

    private int colorFor(String seed) {
        int[] palette = {0xFF4F7DFF, 0xFF8B5CF6, 0xFF10B981, 0xFFF59E0B, 0xFF06B6D4, 0xFFEC4899, 0xFF6366F1};
        int h = seed == null ? 0 : seed.hashCode();
        return palette[Math.abs(h) % palette.length];
    }

    private void gradient(View v, int color) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{color, U.adjust(color, 0.72f)});
        d.setCornerRadius(U.dp(this, 12));
        v.setBackground(d);
    }

    /** 明文显示：中间露出，两端打码 */
    private String mask(String key) {
        if (key == null) return "";
        if (key.length() <= 16) return key;
        return key.substring(0, 6) + "••••" + key.substring(key.length() - 6);
    }

    /* ================== 菜单 ================== */

    private void providerMenu(final Model.Provider p) {
        String mode = p.apiMode == null || p.apiMode.isEmpty() ? "自动" : p.apiMode;
        String[] items = {"复制网关地址", "复制全部密钥", "重命名 / 改地址", "添加密钥",
                "测试此网关全部密钥", "拉取模型列表", "接口协议（" + mode + "）", "导出此网关", "删除此网关"};
        new android.app.AlertDialog.Builder(this)
                .setItems(items, (d, i) -> {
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
                            DialogX.textBox(this, p.name + " 导出", Exporter.build("openai", rows), "复制全部", null);
                            break;
                        }
                        case 8:
                            DialogX.confirm(this, "删除网关", "删除「" + p.name + "」及其 " + App.store.keysOf(p.id).size() + " 个密钥？", "删除", () -> {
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

    private void chooseProtocol(final Model.Provider p) {
        final String[] modes = {"自动（推荐）", "chat/completions", "responses", "anthropic messages"};
        String cur = p.apiMode == null ? "" : p.apiMode;
        int sel = cur.equals("chat") ? 1 : cur.equals("responses") ? 2 : cur.equals("anthropic") ? 3 : 0;
        new android.app.AlertDialog.Builder(this)
                .setTitle("接口协议")
                .setSingleChoiceItems(modes, sel, (d, w) -> {
                    p.apiMode = w == 1 ? "chat" : w == 2 ? "responses" : w == 3 ? "anthropic" : "";
                    App.saveAsync();
                    render();
                    d.dismiss();
                    U.toast(this, "已切换：" + modes[w]);
                }).show();
    }

    private void keyMenu(final Model.Provider p, final Model.Key k) {
        String[] items = {"复制密钥", "显示完整密钥", "编辑密钥", "立即检测", "删除密钥"};
        new android.app.AlertDialog.Builder(this)
                .setItems(items, (d, i) -> {
                    switch (i) {
                        case 0: U.copy(this, k.value, "已复制密钥"); break;
                        case 1: DialogX.message(this, "完整密钥", k.value, "复制").show(); U.copy(this, k.value, "已复制"); break;
                        case 2:
                            DialogX.input(this, "编辑密钥", "Key 值", k.value, false, false, txt -> {
                                k.value = txt.trim();
                                App.saveAsync();
                                render();
                            });
                            break;
                        case 3: probeSingle(p, k); break;
                        case 4:
                            DialogX.confirm(this, "删除密钥", "删除该密钥？", "删除", () -> {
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
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = U.dp(this, 16);
        box.setPadding(pad, pad, pad, pad);

        box.addView(hint("配置名称"));
        final EditText name = input("如 sub.omniai.cc", p == null ? "" : p.name);
        box.addView(name, U.lpm(this, -1, -2, 4));

        box.addView(hint("网关地址（base_url，一般以 /v1 结尾）"));
        final EditText url = input("https://sub.omniai.cc/v1", p == null ? "" : p.url);
        box.addView(url, U.lpm(this, -1, -2, 4));

        box.addView(hint("密钥（一行一个，可一次粘贴多条）"));
        final EditText keys = input("sk-xxxx\nsk-yyyy", "");
        keys.setMinLines(3);
        keys.setGravity(Gravity.TOP);
        box.addView(keys, U.lpm(this, -1, -2, 4));

        DialogX.custom(this, p == null ? "新增网关" : "编辑网关", box, "保存", (dlg, w) -> {
            String n = name.getText().toString().trim();
            String u = SmartParser.normalizeUrl(url.getText().toString());
            if (u == null) { U.toast(this, "网关地址无效"); return; }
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
            U.toast(this, added > 0 ? ("已保存，新增 " + added + " 个密钥") : "已保存");
            if (added > 0 && App.store.settings.autoProbeOnImport) probeKeys(target, App.store.keysOf(target.id));
        }, null, null);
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

    private EditText input(String hint, String value) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(value == null ? "" : value);
        et.setTextColor(U.TEXT);
        et.setHintTextColor(U.TEXT3);
        et.setTextSize(13);
        et.setSingleLine(true);
        et.setBackgroundResource(R.drawable.bg_input);
        et.setPadding(U.dp(this, 11), U.dp(this, 9), U.dp(this, 11), U.dp(this, 9));
        return et;
    }

    private void addKey(final Model.Provider p) {
        DialogX.input(this, "添加密钥到 " + p.name, "sk-... （多行用换行分隔）", "", false, true, txt -> {
            int added = addKeyLines(p, txt);
            App.saveAsync();
            render();
            U.toast(this, "已添加 " + added + " 个密钥");
        });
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
        DialogX.confirm(this, "清理失效模型", "将移除 " + rm + " 个已测出不可用的模型（未测过的保留）。", "清理", () -> {
            App.store.models.put(p.id, keep);
            App.saveAsync();
            render();
            U.toast(this, "已清理 " + rm + " 个");
        });
    }

    /* ================== 网络动作 ================== */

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

    private void setBusy(boolean b) {
        busy = b;
        btnRun.setText(b ? "■ 停止" : "开始");
        render();
    }

    private void autoProbeAll() { autoProbeAll(false); }

    /** incremental=true 时只测「未检测 / 失效」的密钥 */
    private void autoProbeAll(boolean incremental) {
        if (Engine.isRunning()) { U.toast(this, "已有任务在进行，请先停止"); return; }
        List<Model.Key> all = new ArrayList<>();
        for (Model.Key k : App.store.keys) {
            if (!incremental) { all.add(k); continue; }
            if (k.status == Model.Key.ST_UNKNOWN || k.status == Model.Key.ST_BAD || k.status == Model.Key.ST_WARN
                    || System.currentTimeMillis() - k.checkedAt > 6 * 3600_000L) all.add(k);
        }
        if (all.isEmpty()) { U.toast(this, "没有需要检测的密钥（全部可用且刚测过）"); return; }
        if (incremental) U.toast(this, "增量检测 " + all.size() + " 个（跳过已可用的）");
        for (Model.Key k : all) k.status = Model.Key.ST_RUNNING;
        setBusy(true);
        final long t0 = System.currentTimeMillis();
        Engine.probeKeys(App.store, all, App.store.settings, false, new Engine.Listener() {
            public void onKey(Model.Key k) { renderSoon(); }
            public void onProgress(int done, int total) {
                ui.post(() -> {
                    progress.setProgress((int) (1000f * done / Math.max(1, total)));
                    btnRun.setText("■ 停止 " + done + "/" + total);
                });
            }
            public void onPing(Model.Ping p) {}
            public void onFinish(Engine.Summary s) {
                App.saveAsync();
                ui.post(() -> {
                    setBusy(false);
                    progress.setProgress(0);
                    U.toast(MainActivity.this, "检测完成：可用 " + s.ok + " · 受限 " + s.warn + " · 失效 " + s.bad
                            + " · " + U.fmtMs(System.currentTimeMillis() - t0));
                });
            }
        });
    }

    private void probeKeys(final Model.Provider p, final List<Model.Key> ks) {
        if (ks.isEmpty()) { U.toast(this, "没有密钥"); return; }
        if (Engine.isRunning()) { U.toast(this, "已有任务在进行，请先停止"); return; }
        for (Model.Key k : ks) k.status = Model.Key.ST_RUNNING;
        render();
        boolean deep = (p.apiMode == null || p.apiMode.isEmpty());
        Engine.probeKeys(App.store, ks, App.store.settings, deep, new Engine.Listener() {
            public void onKey(Model.Key k) { renderSoon(); }
            public void onProgress(int done, int total) {}
            public void onPing(Model.Ping pg) {}
            public void onFinish(Engine.Summary s) {
                App.saveAsync();
                ui.post(() -> { render(); U.toast(MainActivity.this, "完成：可用 " + s.ok + " / " + s.total); });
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
        final long t0 = System.currentTimeMillis();
        Engine.testModels(App.store, p, ks, models, App.store.settings, new Engine.Listener() {
            public void onKey(Model.Key k) {}
            public void onPing(Model.Ping pg) { renderSoon(); }
            public void onProgress(int done, int total) {
                ui.post(() -> {
                    progress.setProgress((int) (1000f * done / Math.max(1, total)));
                    btnRun.setText("■ 停止 " + done + "/" + total);
                });
            }
            public void onFinish(Engine.Summary s) {
                App.saveAsync();
                ui.post(() -> {
                    setBusy(false);
                    progress.setProgress(0);
                    U.toast(MainActivity.this, "测速完成：可用 " + s.ok + " / " + s.total
                            + " · " + U.fmtMs(System.currentTimeMillis() - t0));
                });
            }
        });
    }

    /* ================== 设置 / 指南 ================== */

    private void showSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = U.dp(this, 16);
        box.setPadding(pad, pad, pad, pad);

        final TextView concV = label("并发数  " + App.store.settings.concurrency);
        box.addView(concV);
        final android.widget.SeekBar conc = new android.widget.SeekBar(this);
        conc.setMax(31);
        conc.setProgress(Math.max(0, App.store.settings.concurrency - 1));
        conc.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(android.widget.SeekBar sb, int p, boolean f) {
                App.store.settings.concurrency = p + 1;
                concV.setText("并发数  " + (p + 1));
            }
            public void onStartTrackingTouch(android.widget.SeekBar sb) {}
            public void onStopTrackingTouch(android.widget.SeekBar sb) {}
        });
        box.addView(conc, U.lpm(this, -1, -2, 2));
        box.addView(hint("越大越快；网络不稳时建议 6~10，稳定时可拉到 24~32"));

        box.addView(hint("超时（秒）"), U.lpm(this, -1, -2, 10));
        final EditText to = input("6", String.valueOf(App.store.settings.timeoutSec));
        to.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        box.addView(to, U.lpm(this, -1, -2, 4));

        final CheckBox probe = new CheckBox(this);
        probe.setText("用 /models 快速探活（更快、更省额度）");
        probe.setTextColor(U.TEXT2);
        probe.setTextSize(13);
        probe.setChecked(App.store.settings.probeModelsEndpoint);
        box.addView(probe, U.lpm(this, -1, -2, 8));

        final CheckBox auto = new CheckBox(this);
        auto.setText("导入后自动开始检测");
        auto.setTextColor(U.TEXT2);
        auto.setTextSize(13);
        auto.setChecked(App.store.settings.autoProbeOnImport);
        box.addView(auto);

        LinearLayout logRow = row();
        logRow.setPadding(0, U.dp(this, 12), 0, 0);
        TextView seeLog = ghost("崩溃 / 诊断日志");
        seeLog.setOnClickListener(v -> {
            String log = Crash.read();
            String body = Crash.deviceInfo() + "\n\n" + (log.isEmpty() ? "没有崩溃记录 ✓" : log);
            DialogX.textBox(this, "诊断日志", body, "复制日志", null);
        });
        logRow.addView(seeLog);
        box.addView(logRow);

        DialogX.custom(this, "设置", box, "保存", (d, w) -> {
            try { App.store.settings.timeoutSec = Math.max(1, Integer.parseInt(to.getText().toString().trim())); } catch (Exception ignored) {}
            App.store.settings.probeModelsEndpoint = probe.isChecked();
            App.store.settings.autoProbeOnImport = auto.isChecked();
            App.saveAsync();
            U.toast(this, "已保存 · 并发 " + App.store.settings.concurrency + " · 超时 " + App.store.settings.timeoutSec + "s");
        }, null, null);
    }

    private void showHelp() {
        String help = "【导入】\n"
                + "· 点「导入」自动读剪贴板，粘贴任意内容\n"
                + "· 长按「导入」从手机选文件\n"
                + "· 别的 app 里分享文本 → 本 app\n"
                + "支持 settings.json / export 命令 / config.toml / providers JSON / 论坛帖子。\n"
                + "指向同一网关地址（含仅路径不同）的密钥会自动归到一组。\n\n"
                + "【检测】\n"
                + "· 一键全部检测：所有网关所有密钥并发探活\n"
                + "· 单密钥 ⚡ 可单独重测；密钥右侧 ⧉ 复制\n"
                + "· 绿=可用 黄=受限(限流/额度/协议不同) 红=失效\n"
                + "· 自动适配 chat / responses / anthropic 三种协议\n\n"
                + "【筛选 / 显示】\n"
                + "顶部胶囊可按状态过滤；「显示密钥」把打码的 key 展开成明文便于核对。\n\n"
                + "【导出】\n"
                + "8 种格式点一下即复制，也可存成文件或分享。";
        DialogX.message(this, "使用指南", help, "开始用");
    }
}
