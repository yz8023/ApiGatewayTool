package com.gw.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.gw.app.ui.Buttons;
import com.gw.app.ui.DialogX;
import com.gw.app.Exporter;
import com.gw.app.ui.ExportSheet;
import com.gw.app.ui.ImportSheet;
import com.gw.app.ui.ShareKit;
import com.gw.app.ui.U;

import java.util.ArrayList;
import java.util.List;

/**
 * 单一首页：
 *  - 顶部品牌条 + 一键全部检测 / 导入 / 导出
 *  - 网关卡片列表（每组：网关、可用密钥数、可用模型数）
 *  - 展开后：密钥列表（状态 / 延迟 / 复制 / 单测 / 编辑 / 删除）+ 模型列表（测速 / 复制）
 *  - 底部批量测模型
 */
public class MainActivity extends Activity {

    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean renderPending = false;
    private long lastRender = 0;

    /** 限流重绘：最多 6 次/秒，避免大量结果刷爆 UI */
    private void renderSoon() {
        if (renderPending) return;
        renderPending = true;
        long delay = Math.max(0, 160 - (System.currentTimeMillis() - lastRender));
        ui.postDelayed(() -> { renderPending = false; lastRender = System.currentTimeMillis(); render(); }, delay);
    }
    private LinearLayout listWrap;
    private TextView statBar, runBtn;
    private ProgressBar progress;
    private String expandedId = null;
    private ScrollView scroll;
    private boolean busy = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        buildUi();
        render();
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    /** 支持从别的 app 分享文本进来 */
    private void handleIntent(Intent it) {
        if (it == null) return;
        String action = it.getAction();
        if (Intent.ACTION_SEND.equals(action) && "text/plain".equals(it.getType())) {
            String txt = it.getStringExtra(Intent.EXTRA_TEXT);
            if (txt != null && !txt.trim().isEmpty()) {
                ImportSheet.show(this, txt, (p, k) -> { render(); autoProbeAll(); });
            }
        }
    }

    private static final int REQ_OPEN = 1001;
    private static final int REQ_SAVE = 1002;
    private String pendingSaveName = null;
    private String pendingSaveBody = null;

    /** 选择本地文件导入（txt/json/toml/md 都行） */
    public void openFilePicker() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try { startActivityForResult(i, REQ_OPEN); }
        catch (Exception e) { U.toast(this, "没有可用的文件选择器"); }
    }

    /** 把导出内容存成文件 */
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
                ImportSheet.show(this, text, (pp, kk) -> {
                    render();
                    if (App.store.settings.autoProbeOnImport) autoProbeAll();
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

    /* ================== UI 构建 ================== */

    private void buildUi() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(U.BG);
        sv.setFillViewport(true);
        scroll = sv;

        LinearLayout root = U.col(this);
        root.setPadding(U.dp(this, 12), U.dp(this, 8), U.dp(this, 12), U.dp(this, 24));

        /* --- 品牌头部 --- */
        LinearLayout brand = U.row(this);
        TextView logo = U.tv(this, "⚡", 22, U.ACCENT);
        logo.setBackground(U.rr(U.alpha(U.ACCENT, 0.14f), 12, this));
        logo.setPadding(U.dp(this, 9), U.dp(this, 3), U.dp(this, 9), U.dp(this, 6));
        brand.addView(logo);
        LinearLayout titleBox = U.col(this);
        TextView title = U.tv(this, "网关密钥管家", 18, U.TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(0.02f);
        titleBox.addView(title);
        statBar = U.tv(this, "", 11, U.TEXT3);
        titleBox.addView(statBar, U.lpm(this, -1, -2, 2));
        brand.addView(titleBox, U.lp(0, -2, 1f));
        TextView help = U.tv(this, "?", 16, U.TEXT2);
        help.setGravity(Gravity.CENTER);
        help.setBackground(U.rr(U.alpha(U.TEXT2, 0.12f), 16, this));
        help.setOnClickListener(v -> showHelp());
        brand.addView(help, U.lp(U.dp(this, 30), U.dp(this, 30)));
        root.addView(brand);

        /* --- 三主操作按钮 --- */
        LinearLayout acts = U.row(this);
        TextView imp = Buttons.primary(this, "＋ 导入");
        imp.setOnClickListener(v -> ImportSheet.show(this, readClipboard(), (p, k) -> {
            render();
            if (App.store.settings.autoProbeOnImport) autoProbeAll();
        }));
        TextView exp = Buttons.normal(this, "⇪ 导出");
        exp.setOnClickListener(v -> ExportSheet.show(this));
        imp.setOnLongClickListener(v -> { openFilePicker(); return true; });
        TextView set = Buttons.normal(this, "⚙");
        set.setOnClickListener(v -> showSettings());
        acts.addView(imp, U.lp(0, U.dp(this, 44), 1.2f));
        LinearLayout.LayoutParams l1 = U.lp(0, U.dp(this, 44), 1f); l1.leftMargin = U.dp(this, 8);
        acts.addView(exp, l1);
        LinearLayout.LayoutParams l2 = U.lp(U.dp(this, 48), U.dp(this, 44)); l2.leftMargin = U.dp(this, 8);
        acts.addView(set, l2);
        root.addView(acts, U.lpm(this, -1, -2, 12));

        /* --- 一键全测 + 进度 --- */
        LinearLayout runCard = U.col(this);
        runCard.setPadding(U.dp(this, 14), U.dp(this, 12), U.dp(this, 14), U.dp(this, 12));
        runCard.setBackground(U.rr(U.CARD, 16, U.STROKE, this));
        LinearLayout runRow = U.row(this);
        LinearLayout runTxt = U.col(this);
        runTxt.addView(U.bold(this, "一键全部检测", 14, U.TEXT));
        runTxt.addView(U.tv(this, "所有网关 · 所有密钥 · 并发探活", 11, U.TEXT3), U.lpm(this, -1, -2, 2));
        runRow.addView(runTxt, U.lp(0, -2, 1f));
        runBtn = Buttons.smallSolid(this, "开始", U.OK);
        runBtn.setOnClickListener(v -> { if (busy) { Engine.cancel(); U.toast(this, "正在停止…"); } else autoProbeAll(); });
        runRow.addView(runBtn);
        runCard.addView(runRow);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(U.OK));
        progress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF1A2436));
        runCard.addView(progress, U.lpm(this, -1, U.dp(this, 4), 10));
        root.addView(runCard, U.lpm(this, -1, -2, 10));

        /* --- 网关列表 --- */
        listWrap = U.col(this);
        root.addView(listWrap, U.lpm(this, -1, -2, 12));

        sv.addView(root);
        setContentView(sv);
    }

    private String readClipboard() {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
            CharSequence s = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
            if (s != null && s.length() > 20) return s.toString();
        }
        return "";
    }

    /* ================== 列表渲染 ================== */

    private void render() {
        statBar.setText(summaryLine());
        listWrap.removeAllViews();

        if (App.store.providers.isEmpty()) {
            LinearLayout empty = U.col(this);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(U.dp(this, 20), U.dp(this, 46), U.dp(this, 20), U.dp(this, 46));
            empty.setBackground(U.rr(U.CARD, 18, U.STROKE, this));
            empty.addView(U.tv(this, "🗂", 34, U.TEXT3));
            TextView t1 = U.bold(this, "还没有任何网关配置", 15, U.TEXT);
            empty.addView(t1, U.lpm(this, -2, -2, 10));
            empty.addView(U.tv(this, "点「导入」粘贴任意文本自动识别，\n或点下方按钮手动添加一个。", 12, U.TEXT3));
            TextView add = Buttons.primary(this, "＋ 手动添加网关");
            add.setOnClickListener(v -> editProvider(null));
            LinearLayout.LayoutParams ap = U.lpm(this, -1, U.dp(this, 44), 16);
            empty.addView(add, ap);
            listWrap.addView(empty);
            return;
        }

        for (Model.Provider p : App.store.providers) {
            listWrap.addView(providerCard(p), U.lpm(this, -1, -2, 10));
        }

        TextView addMore = Buttons.normal(this, "＋ 新增网关");
        addMore.setOnClickListener(v -> editProvider(null));
        listWrap.addView(addMore, U.lpm(this, -1, U.dp(this, 44), 12));

        LinearLayout foot = U.row(this);
        foot.setGravity(Gravity.CENTER);
        TextView backup = Buttons.small(this, "备份导出", U.TEXT2);
        backup.setOnClickListener(v -> ShareKit.shareText(this, App.store.toJsonString(), "gateway-backup.json"));
        TextView clear = Buttons.small(this, "清空全部", U.BAD);
        clear.setOnClickListener(v -> DialogX.confirm(this, "清空全部数据", "将删除所有网关、密钥和模型缓存，无法撤销。是否继续？", "清空", () -> {
            App.store.providers.clear();
            App.store.keys.clear();
            App.store.models.clear();
            App.store.pings.clear();
            App.saveAsync();
            render();
        }));
        foot.addView(backup);
        LinearLayout.LayoutParams cl = U.lp(-2, -2); cl.leftMargin = U.dp(this, 10);
        foot.addView(clear, cl);
        listWrap.addView(foot, U.lpm(this, -1, -2, 18));
    }

    private String summaryLine() {
        int ok = 0, total = 0, models = 0;
        for (Model.Key k : App.store.keys) { total++; if (k.status == Model.Key.ST_OK) ok++; }
        for (List<String> l : App.store.models.values()) models += l.size();
        if (total == 0) return App.store.providers.size() + " 个网关 · 暂无密钥";
        return App.store.providers.size() + " 网关 · " + ok + "/" + total + " 可用密钥 · " + models + " 模型";
    }

    private View providerCard(final Model.Provider p) {
        final boolean open = p.id.equals(expandedId);
        LinearLayout card = U.col(this);
        card.setBackground(U.rr(U.CARD, 18, open ? U.alpha(U.ACCENT, 0.5f) : U.STROKE, this));

        /* 头部 */
        LinearLayout head = U.row(this);
        head.setPadding(U.dp(this, 14), U.dp(this, 13), U.dp(this, 10), U.dp(this, 13));
        head.setClickable(true);

        LinearLayout left = U.col(this);
        LinearLayout nameRow = U.row(this);
        TextView name = U.bold(this, p.name, 15, U.TEXT);
        nameRow.addView(name);
        int ok = App.okKeys(p.id);
        List<Model.Key> ks = App.store.keysOf(p.id);
        nameRow.addView(U.chip(this, ok + "/" + ks.size() + " keys",
                ok > 0 ? U.OK : (ks.isEmpty() ? U.TEXT3 : U.WARN),
                ok > 0 ? U.OK_BG : (ks.isEmpty() ? 0xFF1B2437 : U.WARN_BG)), leftRight());
        int modelCount = models(p.id).size();
        if (modelCount > 0) {
            nameRow.addView(U.chip(this, modelCount + " 模型", U.ACCENT, U.alpha(U.ACCENT, 0.13f)), leftRight());
        }
        left.addView(nameRow);
        TextView url = U.tv(this, U.ellipsize(p.url, 44), 11, U.TEXT3);
        url.setPadding(0, U.dp(this, 4), 0, 0);
        left.addView(url);
        head.addView(left, U.lp(0, -2, 1f));

        TextView arrow = U.tv(this, open ? "▾" : "▸", 16, U.TEXT3);
        arrow.setPadding(U.dp(this, 8), 0, U.dp(this, 4), 0);
        head.addView(arrow);

        TextView more = U.tv(this, "⋮", 20, U.TEXT2);
        more.setPadding(U.dp(this, 8), 0, U.dp(this, 6), 0);
        more.setOnClickListener(v -> providerMenu(p));
        head.addView(more);

        head.setOnClickListener(v -> {
            expandedId = open ? null : p.id;
            render();
        });
        card.addView(head);

        /* 展开区 */
        if (open) {
            View body = providerBody(p);
            card.addView(body);
        }
        return card;
    }

    private LinearLayout.LayoutParams leftRight() {
        LinearLayout.LayoutParams l = U.lp(-2, -2);
        l.leftMargin = U.dp(this, 6);
        return l;
    }

    private LinearLayout providerBody(final Model.Provider p) {
        LinearLayout body = U.col(this);
        body.setPadding(U.dp(this, 12), 0, U.dp(this, 12), U.dp(this, 14));

        body.addView(divider());

        /* 密钥区 */
        body.addView(sectionTitle("密钥 (" + App.store.keysOf(p.id).size() + ")", "＋ 添加", v -> addKey(p)));

        List<Model.Key> ks = App.store.keysOf(p.id);
        if (ks.isEmpty()) {
            body.addView(U.tv(this, "暂无密钥", 12, U.TEXT3), U.lpm(this, -1, -2, 6));
        }
        int shown = 0;
        for (final Model.Key k : ks) {
            if (shown++ >= 200) break;
            body.addView(keyRow(p, k));
        }

        body.addView(divider());

        /* 模型区 */
        final List<String> models = models(p.id);
        LinearLayout modelHead = U.row(this);
        modelHead.addView(U.bold(this, "模型 (" + models.size() + ")", 13, U.TEXT2), U.lp(0, -2, 1f));
        TextView fetch = Buttons.small(this, "拉取列表", U.ACCENT);
        fetch.setOnClickListener(v -> fetchModels(p));
        modelHead.addView(fetch);
        LinearLayout.LayoutParams mh = U.lp(-1, -2); mh.topMargin = U.dp(this, 12);
        body.addView(modelHead, mh);

        if (models.isEmpty()) {
            body.addView(U.tv(this, "点「拉取列表」从网关获取，或手动添加模型名", 12, U.TEXT3), U.lpm(this, -1, -2, 6));
        } else {
            LinearLayout btns = U.row(this);
            TextView testAll = Buttons.small(this, "⚡ 测速全部模型", U.OK);
            testAll.setOnClickListener(v -> testModels(p, models));
            btns.addView(testAll);
            TextView copyOk = Buttons.small(this, "复制可用模型", U.TEXT2);
            copyOk.setOnClickListener(v -> {
                StringBuilder sb = new StringBuilder();
                for (String m : models) {
                    Model.Ping pg = ping(p.id, m);
                    if (pg == null || pg.status == Model.Key.ST_OK) sb.append(m).append('\n');
                }
                U.copy(this, sb.toString().trim(), "已复制模型名");
            });
            LinearLayout.LayoutParams b2 = U.lp(-2, -2); b2.leftMargin = U.dp(this, 8);
            btns.addView(copyOk, b2);
            TextView addModel = Buttons.small(this, "＋ 模型", U.TEXT2);
            LinearLayout.LayoutParams b3 = U.lp(-2, -2); b3.leftMargin = U.dp(this, 8);
            addModel.setOnClickListener(v -> DialogX.input(this, "手动添加模型名", "如 gpt-5.5（多个用逗号分隔）", "", false, false, txt -> {
                List<String> cur = models(p.id);
                int add = 0;
                for (String m : txt.split("[,，\\s]+")) {
                    String mm = m.trim();
                    if (mm.isEmpty() || cur.contains(mm)) continue;
                    cur.add(mm); add++;
                }
                App.store.models.put(p.id, cur);
                App.saveAsync();
                render();
                U.toast(this, "已添加 " + add + " 个模型");
            }));
            btns.addView(addModel, b3);
            TextView cleanBad = Buttons.small(this, "清理不可用", U.BAD);
            LinearLayout.LayoutParams b4 = U.lp(-2, -2); b4.leftMargin = U.dp(this, 8);
            cleanBad.setOnClickListener(v -> {
                List<String> keep = new ArrayList<>();
                int removed = 0;
                for (String m : models(p.id)) {
                    Model.Ping pg = ping(p.id, m);
                    if (pg != null && pg.status == Model.Key.ST_BAD) removed++;
                    else keep.add(m);
                }
                if (removed == 0) { U.toast(this, "没有测出不可用的模型"); return; }
                final int rm = removed;
                DialogX.confirm(this, "清理不可用模型", "将移除 " + rm + " 个已测出不可用的模型（未测过的保留）。", "清理", () -> {
                    App.store.models.put(p.id, keep);
                    App.saveAsync();
                    render();
                    U.toast(this, "已清理 " + rm + " 个");
                });
            });
            btns.addView(cleanBad, b4);
            body.addView(btns, U.lpm(this, -1, -2, 8));

            for (String m : models) body.addView(modelRow(p, m));
        }
        return body;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(0xFF1C2740);
        LinearLayout.LayoutParams l = U.lp(-1, U.dp(this, 1));
        l.topMargin = U.dp(this, 10);
        l.bottomMargin = U.dp(this, 4);
        v.setLayoutParams(l);
        return v;
    }

    private View sectionTitle(String title, String action, View.OnClickListener cb) {
        LinearLayout r = U.row(this);
        r.addView(U.bold(this, title, 13, U.TEXT2), U.lp(0, -2, 1f));
        if (action != null) {
            TextView a = Buttons.small(this, action, U.ACCENT);
            a.setOnClickListener(cb);
            r.addView(a);
        }
        LinearLayout.LayoutParams l = U.lp(-1, -2);
        l.topMargin = U.dp(this, 12);
        r.setLayoutParams(l);
        return r;
    }

    /* 单条密钥 */
    private View keyRow(final Model.Provider p, final Model.Key k) {
        LinearLayout row = U.row(this);
        row.setPadding(U.dp(this, 10), U.dp(this, 9), U.dp(this, 6), U.dp(this, 9));
        row.setBackground(U.rr(U.CARD2, 12, this));

        /* 状态点 */
        View dot = new View(this);
        dot.setBackground(U.rr(U.statusColor(k.status), 6, this));
        LinearLayout.LayoutParams dl = U.lp(U.dp(this, 8), U.dp(this, 8));
        dl.rightMargin = U.dp(this, 9);
        row.addView(dot, dl);

        LinearLayout mid = U.col(this);
        LinearLayout line1 = U.row(this);
        TextView keyTv = U.mono(this, k.shortValue(), 12, U.TEXT);
        keyTv.setOnClickListener(v -> keyMenu(p, k));
        line1.addView(keyTv);
        if (k.status == Model.Key.ST_RUNNING) {
            line1.addView(U.chip(this, "检测中…", U.ACCENT, 0xFF152744), leftRight());
        } else if (k.status != Model.Key.ST_UNKNOWN) {
            line1.addView(U.chip(this, U.statusText(k.status), U.statusColor(k.status), U.statusBg(k.status)), leftRight());
        }
        if (k.latency > 0 && k.status != Model.Key.ST_UNKNOWN) {
            line1.addView(U.tv(this, " " + U.fmtMs(k.latency), 11, U.TEXT3), U.lp(-2, -2));
        }
        mid.addView(line1);
        String sub = k.message == null ? "" : k.message;
        if (k.checkedAt > 0) sub = (sub.isEmpty() ? "" : sub + " · ") + App.ts(k.checkedAt);
        if (!sub.isEmpty()) mid.addView(U.tv(this, U.ellipsize(sub, 46), 10, U.TEXT3), U.lpm(this, -1, -2, 2));
        row.addView(mid, U.lp(0, -2, 1f));

        TextView cp = U.tv(this, "⧉", 16, U.TEXT2);
        cp.setPadding(U.dp(this, 8), U.dp(this, 4), U.dp(this, 8), U.dp(this, 4));
        cp.setOnClickListener(v -> U.copy(this, k.value, "已复制密钥"));
        row.addView(cp);

        TextView probe = U.tv(this, "⚡", 15, U.OK);
        probe.setPadding(U.dp(this, 6), U.dp(this, 4), U.dp(this, 6), U.dp(this, 4));
        probe.setOnClickListener(v -> probeSingle(p, k));
        row.addView(probe);

        LinearLayout.LayoutParams lp = U.lp(-1, -2);
        lp.topMargin = U.dp(this, 6);
        row.setLayoutParams(lp);
        return row;
    }

    /* 单条模型 */
    private View modelRow(final Model.Provider p, final String m) {
        final Model.Ping pg = ping(p.id, m);
        LinearLayout row = U.row(this);
        row.setPadding(U.dp(this, 10), U.dp(this, 8), U.dp(this, 8), U.dp(this, 8));

        TextView name = U.tv(this, m, 12, U.TEXT);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        row.addView(name, U.lp(0, -2, 1f));

        if (pg != null) {
            if (pg.latency > 0) row.addView(U.tv(this, U.fmtMs(pg.latency) + "  ", 11, U.TEXT3));
            row.addView(U.chip(this, pg.status == Model.Key.ST_OK ? "✓" : pg.status == Model.Key.ST_WARN ? "!" : "✕",
                    U.statusColor(pg.status), U.statusBg(pg.status)));
        }
        TextView cp = U.tv(this, "⧉", 15, U.TEXT3);
        cp.setPadding(U.dp(this, 8), U.dp(this, 2), U.dp(this, 4), U.dp(this, 2));
        cp.setOnClickListener(v -> U.copy(this, m, "已复制模型名"));
        row.addView(cp);

        row.setClickable(true);
        row.setOnLongClickListener(v -> {
            Model.Ping cur = ping(p.id, m);
            String msg = cur == null ? "还没测过这个模型" :
                    ("状态：" + U.statusText(cur.status) + "\n延迟：" + U.fmtMs(cur.latency)
                            + "\nHTTP：" + (cur.http == 0 ? "-" : cur.http)
                            + (cur.reason == null || cur.reason.isEmpty() ? "" : "\n详情：" + cur.reason));
            DialogX.message(this, m, msg, "好");
            return true;
        });
        return row;
    }

    /* ================== 菜单 ================== */

    private void providerMenu(final Model.Provider p) {
        String mode = p.apiMode == null ? "" : p.apiMode;
        String modeLabel = mode.isEmpty() ? "自动" : mode;
        String[] items = {"复制网关地址", "复制全部密钥", "重命名 / 改地址", "添加密钥", "测试此网关全部密钥",
                "拉取模型列表", "接口协议（当前：" + modeLabel + "）", "导出此网关", "删除此网关"};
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
                        case 6: {
                            final String[] modes = {"自动（推荐）", "chat/completions", "responses", "anthropic messages"};
                            String cur = p.apiMode == null ? "" : p.apiMode;
                            int sel = cur.equals("chat") ? 1 : cur.equals("responses") ? 2 : cur.equals("anthropic") ? 3 : 0;
                            new android.app.AlertDialog.Builder(this)
                                    .setTitle("选择接口协议")
                                    .setSingleChoiceItems(modes, sel, (dd, w2) -> {
                                        p.apiMode = w2 == 1 ? "chat" : w2 == 2 ? "responses" : w2 == 3 ? "anthropic" : "";
                                        App.saveAsync();
                                        render();
                                        dd.dismiss();
                                        U.toast(this, "协议已切换为 " + modes[w2]);
                                    }).show();
                            break;
                        }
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
                })
                .show();
    }

    private void keyMenu(final Model.Provider p, final Model.Key k) {
        String[] items = {"复制密钥", "编辑 / 备注", "立即检测", "删除密钥"};
        new android.app.AlertDialog.Builder(this)
                .setItems(items, (d, i) -> {
                    switch (i) {
                        case 0: U.copy(this, k.value, "已复制密钥"); break;
                        case 1:
                            DialogX.input(this, "编辑密钥", "Key 值", k.value, false, false, txt -> {
                                k.value = txt.trim();
                                App.saveAsync();
                                render();
                            });
                            break;
                        case 2: probeSingle(p, k); break;
                        case 3:
                            DialogX.confirm(this, "删除密钥", "删除该密钥？", "删除", () -> {
                                App.store.keys.remove(k);
                                App.saveAsync();
                                render();
                            });
                            break;
                    }
                }).show();
    }

    private void editProvider(final Model.Provider p) {
        LinearLayout box = U.col(this);
        int pad = U.dp(this, 18);
        box.setPadding(pad, pad, pad, pad);

        box.addView(U.tv(this, "配置名称", 12, U.TEXT3));
        final android.widget.EditText name = new android.widget.EditText(this);
        name.setHint("如 sub.omniai.cc");
        if (p != null) name.setText(p.name);
        styleInput(name);
        box.addView(name, U.lpm(this, -1, -2, 4));

        box.addView(U.tv(this, "网关地址（base_url，一般以 /v1 结尾）", 12, U.TEXT3), U.lpm(this, -1, -2, 12));
        final android.widget.EditText url = new android.widget.EditText(this);
        url.setHint("https://sub.omniai.cc/v1");
        if (p != null) url.setText(p.url);
        styleInput(url);
        box.addView(url, U.lpm(this, -1, -2, 4));

        box.addView(U.tv(this, "密钥（可一次粘贴多条，每行一个）", 12, U.TEXT3), U.lpm(this, -1, -2, 12));
        final android.widget.EditText keys = new android.widget.EditText(this);
        keys.setHint("sk-xxxx\nsk-yyyy");
        keys.setMinLines(3);
        keys.setGravity(Gravity.TOP);
        styleInput(keys);
        box.addView(keys, U.lpm(this, -1, -2, 4));

        DialogX.custom(this, p == null ? "新增网关" : "编辑网关", box, "保存", (dlg, w) -> {
            String n = name.getText().toString().trim();
            String u = SmartParser.normalizeUrl(url.getText().toString());
            if (u == null) { U.toast(this, "网关地址无效"); return; }
            if (n.isEmpty()) n = SmartParser.deriveName(u);
            Model.Provider target;
            if (p == null) {
                target = new Model.Provider(App.uid("p"), n, u);
                App.store.providers.add(target);
            } else {
                target = p;
                target.name = n;
                target.url = u;
            }
            int added = 0;
            for (String line : keys.getText().toString().split("[\\r\\n,;，；]+")) {
                String kv = line.trim();
                if (kv.length() < 8) continue;
                boolean dup = false;
                for (Model.Key ek : App.store.keys) if (ek.value.equals(kv)) dup = true;
                if (dup) continue;
                App.store.keys.add(new Model.Key(App.uid("k"), target.id, kv));
                added++;
            }
            App.saveAsync();
            expandedId = target.id;
            render();
            U.toast(this, added > 0 ? ("已保存，新增 " + added + " 个密钥") : "已保存");
            if (added > 0 && App.store.settings.autoProbeOnImport) probeKeys(target, App.store.keysOf(target.id));
        }, null, null);
    }

    private void addKey(final Model.Provider p) {
        DialogX.input(this, "添加密钥到 " + p.name, "sk-... （多行用换行分隔）", "", false, true, txt -> {
            int added = 0;
            for (String line : txt.split("[\\r\\n,;，；]+")) {
                String kv = line.trim();
                if (kv.length() < 8) continue;
                boolean dup = false;
                for (Model.Key ek : App.store.keys) if (ek.value.equals(kv)) dup = true;
                if (dup) continue;
                App.store.keys.add(new Model.Key(App.uid("k"), p.id, kv));
                added++;
            }
            App.saveAsync();
            render();
            U.toast(this, "已添加 " + added + " 个密钥");
        });
    }

    private void styleInput(android.widget.EditText et) {
        et.setTextColor(U.TEXT);
        et.setHintTextColor(U.TEXT3);
        et.setTextSize(13);
        et.setBackground(U.rr(U.CARD2, 10, U.STROKE, this));
        et.setPadding(U.dp(this, 10), U.dp(this, 8), U.dp(this, 10), U.dp(this, 8));
    }

    /* ================== 网络动作 ================== */

    private Model.Ping ping(String providerId, String model) {
        synchronized (App.store) {
            for (Model.Ping p : App.store.pings) if (p.providerId.equals(providerId) && p.model.equals(model)) return p;
        }
        return null;
    }

    private List<String> models(String providerId) {
        List<String> l = App.store.models.get(providerId);
        return l == null ? new ArrayList<>() : l;
    }

    private void setBusy(boolean b) {
        busy = b;
        runBtn.setText(b ? "■ 停止" : "开始");
        runBtn.setTextColor(b ? U.BAD : U.OK);
        render();
    }

    /** 全部网关所有密钥 */
    private void autoProbeAll() {
        if (Engine.isRunning()) { U.toast(this, "已有任务在进行，请先停止"); return; }
        List<Model.Key> all = new ArrayList<>(App.store.keys);
        if (all.isEmpty()) { U.toast(this, "没有密钥可检测"); return; }
        for (Model.Key k : all) k.status = Model.Key.ST_RUNNING;
        setBusy(true);
        final long t0 = System.currentTimeMillis();
        Engine.probeKeys(App.store, all, App.store.settings, false, new Engine.Listener() {
            public void onKey(Model.Key k) { renderSoon(); }
            public void onProgress(int done, int total) {
                ui.post(() -> {
                    if (progress != null) progress.setProgress((int) (1000f * done / Math.max(1, total)));
                    runBtn.setText("■ 停止 " + done + "/" + total);
                });
            }
            public void onPing(Model.Ping p) {}
            public void onFinish(Engine.Summary s) {
                App.saveAsync();
                ui.post(() -> {
                    setBusy(false);
                    if (progress != null) progress.setProgress(0);
                    U.toast(MainActivity.this, "检测完成：可用 " + s.ok + " · 受限 " + s.warn + " · 不可用 " + s.bad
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
        // 协议未知的网关顺手做一次深度校验（/models 正常不代表对话能通）
        boolean deep = (p.apiMode == null || p.apiMode.isEmpty());
        Engine.probeKeys(App.store, ks, App.store.settings, deep, new Engine.Listener() {
            public void onKey(Model.Key k) { renderSoon(); }
            public void onProgress(int done, int total) { }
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
            k.status = r.status; k.http = r.http; k.latency = r.latency; k.message = r.message;
            k.models = r.models; k.checkedAt = r.checkedAt;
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
                    runBtn.setText("■ 停止 " + done + "/" + total);
                });
            }
            public void onFinish(Engine.Summary s) {
                App.saveAsync();
                ui.post(() -> {
                    setBusy(false);
                    progress.setProgress(0);
                    U.toast(MainActivity.this, "测速完成：可用 " + s.ok + " / " + s.total + " · " + U.fmtMs(System.currentTimeMillis() - t0));
                });
            }
        });
    }

    /* ================== 使用指南 ================== */

    private void showHelp() {
        String help =
            "【导入】三种方式，都会自动识别\n" +
            "1. 点「导入」→ 自动读取剪贴板，直接粘贴任意内容\n" +
            "2. 长按「导入」→ 从手机里选文件（txt/json/toml/md）\n" +
            "3. 在别的 app 里选中文本 → 分享到本 app\n\n" +
            "支持的内容：\n" +
            "· Claude Code 的 settings.json\n" +
            "· export ANTHROPIC_BASE_URL / OPENAI_API_KEY\n" +
            "· Codex 的 config.toml\n" +
            "· providers JSON 数组\n" +
            "· 论坛帖子里的 url + 一堆 sk-xxx\n" +
            "会自动提取网关地址、所有密钥，并按上下文分组配对。\n\n" +
            "【检测】\n" +
            "· 一键全部检测：并发探活所有密钥，自动重试\n" +
            "· 单个密钥右边 ⚡ 可单独重测\n" +
            "· 「受限」= 能用但被限流/额度不足/协议不同\n" +
            "· 会自动适配 chat/completions、responses、anthropic 三种协议\n\n" +
            "【导出】\n" +
            "8 种格式：通用 JSON、env 变量、Claude Code settings、\n" +
            "Codex toml、CC-Switch providers、CSV、url----key、Markdown。\n" +
            "点一下即复制，直接粘贴到对应的 app；也可存成文件。\n\n" +
            "【效率】\n" +
            "· HTTP/2 连接复用 + 连接池，比浏览器 fetch 快数倍\n" +
            "· 并发数可在设置里调（默认 8，最高 32）\n" +
            "· 边测边刷新，随时可停";
        DialogX.message(this, "使用指南", help, "开始用");
    }

    /* ================== 设置 ================== */

    private void showSettings() {
        LinearLayout box = U.col(this);
        int pad = U.dp(this, 18);
        box.setPadding(pad, pad, pad, pad);

        box.addView(U.tv(this, "并发数（越大越快，网络差时建议 6~10）", 12, U.TEXT3));
        final android.widget.SeekBar conc = new android.widget.SeekBar(this);
        conc.setMax(31);
        conc.setProgress(Math.max(0, App.store.settings.concurrency - 1));
        final TextView concV = U.bold(this, String.valueOf(App.store.settings.concurrency), 14, U.ACCENT);
        LinearLayout cr = U.row(this);
        cr.addView(conc, U.lp(0, -2, 1f));
        cr.addView(concV, U.lpm(this, U.dp(this, 44), -2, 0));
        box.addView(cr, U.lpm(this, -1, -2, 6));
        conc.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(android.widget.SeekBar sb, int p, boolean f) {
                App.store.settings.concurrency = p + 1;
                concV.setText(String.valueOf(p + 1));
            }
            public void onStartTrackingTouch(android.widget.SeekBar sb) {}
            public void onStopTrackingTouch(android.widget.SeekBar sb) {}
        });

        box.addView(U.tv(this, "超时（秒）", 12, U.TEXT3), U.lpm(this, -1, -2, 12));
        final android.widget.EditText to = new android.widget.EditText(this);
        to.setText(String.valueOf(App.store.settings.timeoutSec));
        to.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        styleInput(to);
        box.addView(to, U.lpm(this, -1, -2, 6));

        final CheckBox probe = new CheckBox(this);
        probe.setText("检测时调用 /models 接口（更快更准）");
        probe.setTextColor(U.TEXT);
        probe.setTextSize(13);
        probe.setChecked(App.store.settings.probeModelsEndpoint);
        box.addView(probe, U.lpm(this, -1, -2, 12));

        final CheckBox auto = new CheckBox(this);
        auto.setText("导入后自动检测");
        auto.setTextColor(U.TEXT);
        auto.setTextSize(13);
        auto.setChecked(App.store.settings.autoProbeOnImport);
        box.addView(auto);

        DialogX.custom(this, "设置", box, "保存", (d, w) -> {
            try { App.store.settings.timeoutSec = Math.max(1, Integer.parseInt(to.getText().toString().trim())); } catch (Exception ignored) {}
            App.store.settings.probeModelsEndpoint = probe.isChecked();
            App.store.settings.autoProbeOnImport = auto.isChecked();
            App.saveAsync();
            U.toast(this, "设置已保存 · 并发 " + App.store.settings.concurrency + " · 超时 " + App.store.settings.timeoutSec + "s");
        }, null, null);
    }
}
