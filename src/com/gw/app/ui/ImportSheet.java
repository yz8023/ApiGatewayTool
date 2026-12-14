package com.gw.app.ui;

import android.app.Activity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.gw.app.App;
import com.gw.app.R;
import com.gw.app.Model;
import com.gw.app.SmartParser;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 智能导入面板（XML 布局）：
 *  粘贴 / 读剪贴板 / 选文件 → 自动识别 → 按网关分组预览 → 逐组编辑并导入
 *  指向同一地址的配置会自动合并（追加密钥，而不是新建重复网关）
 */
public class ImportSheet {

    public interface OnDone {
        void done(int providers, int keys);
    }

    public static void show(Activity a, String initialText, OnDone onDone) {
        if (a == null) return;
        new Sheet(a, initialText == null ? "" : initialText, onDone).show();
    }

    private static class Sheet {
        private final Activity a;
        private final OnDone onDone;
        private final String initialText;
        private LinearLayout preview;
        private EditText input;
        private TextView count;

        Sheet(Activity a, String text, OnDone onDone) {
            this.a = a;
            this.initialText = text;
            this.onDone = onDone;
        }

        void show() {
            ScrollView sv = new ScrollView(a);
            sv.setLayoutParams(new android.view.ViewGroup.LayoutParams(-1, -2));
            sv.setFillViewport(false);
            View v = LayoutInflater.from(a).inflate(R.layout.sheet_import, sv, false);
            sv.addView(v);
            preview = v.findViewById(R.id.preview);
            input = v.findViewById(R.id.ed_input);
            count = v.findViewById(R.id.tv_count);

            input.setText(initialText);
            if (!initialText.isEmpty()) count.setText(initialText.length() + " 字符");
            if (!initialText.isEmpty()) renderPreview(initialText);

            v.findViewById(R.id.btn_read_clip).setOnClickListener(x -> readClip());
            v.findViewById(R.id.btn_pick_file).setOnClickListener(x -> {
                if (a instanceof com.gw.app.MainActivity) ((com.gw.app.MainActivity) a).openFilePicker();
            });
            v.findViewById(R.id.btn_scan).setOnClickListener(x -> {
                String txt = input.getText().toString();
                if (txt.trim().isEmpty()) { U.toast(a, "请先粘贴内容"); return; }
                renderPreview(txt);
            });

            M3.Sheet sheet = M3.Sheet.build(a)
                    .title("导入配置")
                    .subtitle("粘贴任意内容，自动提取网关地址与全部密钥，并按地址归组")
                    .body(sv);
            sheet.show();
        }

        private void readClip() {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) a.getSystemService(Activity.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(a);
                if (cs != null && cs.length() > 0) {
                    input.setText(cs.toString());
                    count.setText("已读剪贴板 " + cs.length() + " 字符");
                    renderPreview(cs.toString());
                    U.toast(a, "已读取剪贴板");
                    return;
                }
            }
            U.toast(a, "剪贴板是空的");
        }

        private void renderPreview(String text) {
            preview.removeAllViews();
            final SmartParser.Result r = SmartParser.parse(text);
            if (r.hits.isEmpty()) {
                preview.addView(U.tv(a, "没有识别到密钥。可以手动新增，或检查内容格式。", 12, U.BAD));
                return;
            }
            // 汇总
            LinearLayout sum = U.row(a);
            sum.setPadding(U.dp(a, 11), U.dp(a, 9), U.dp(a, 11), U.dp(a, 9));
            sum.setBackground(U.rr(U.alpha(U.ACCENT, 0.10f), 10, a));
            sum.addView(U.bold(a, String.valueOf(r.keys.size()), 16, U.OK));
            sum.addView(U.tv(a, " 个密钥 · ", 11.5f, U.TEXT2));
            sum.addView(U.bold(a, String.valueOf(r.hits.size()), 16, U.ACCENT));
            sum.addView(U.tv(a, " 个网关分组（同地址已合并）", 11.5f, U.TEXT2));
            preview.addView(sum);

            for (final SmartParser.Hit h : r.hits) {
                final View g = LayoutInflater.from(a).inflate(R.layout.sheet_import_group, preview, false);
                ((TextView) g.findViewById(R.id.tv_group_name)).setText(
                        h.name == null || h.name.isEmpty() ? "未命名" : h.name);
                TextView chipCount = g.findViewById(R.id.chip_count);
                chipCount.setText(h.keys.size() + " 个密钥");
                chipCount.setTextColor(U.PRIMARY);
                chipCount.setBackgroundResource(R.drawable.bg_chip_primary);

                final EditText urlEt = g.findViewById(R.id.ed_url);
                final EditText nameEt = g.findViewById(R.id.ed_name);
                urlEt.setText(h.url == null ? "" : h.url);
                nameEt.setText(h.name == null ? "" : h.name);

                LinearLayout keyBox = g.findViewById(R.id.key_checks);
                final List<View> boxes = new ArrayList<>();
                LinkedHashSet<String> exist = new LinkedHashSet<>();
                for (Model.Key k : App.store.keys) exist.add(k.value);
                for (String k : h.keys) {
                    final boolean dup = exist.contains(k);
                    final View cb = LayoutInflater.from(a).inflate(R.layout.item_key_check, keyBox, false);
                    TextView label = cb.findViewById(R.id.tv_label);
                    label.setText(dup ? "（已存在）" + U.ellipsize(k, 30) : U.ellipsize(k, 40));
                    label.setTextColor(dup ? U.faintText() : U.TEXT2);
                    cb.setTag(k);
                    cb.setEnabled(!dup);
                    cb.setSelected(!dup);
                    cb.setAlpha(dup ? 0.55f : 1f);
                    applyCheck(cb);
                    cb.setOnClickListener(x -> {
                        if (!cb.isEnabled()) return;
                        cb.setSelected(!cb.isSelected());
                        applyCheck(cb);
                    });
                    keyBox.addView(cb);
                    boxes.add(cb);
                }
                if (h.keys.size() > 1) {
                    TextView tg = U.tv(a, "全选 / 全不选", 11, U.ACCENT);
                    tg.setPadding(0, U.dp(a, 7), 0, 0);
                    tg.setOnClickListener(x -> {
                        boolean anyOff = false;
                        for (View cb : boxes) if (cb.isEnabled() && !cb.isSelected()) anyOff = true;
                        for (View cb : boxes) if (cb.isEnabled()) {
                            cb.setSelected(anyOff);
                            applyCheck(cb);
                        }
                    });
                    keyBox.addView(tg);
                }

                g.findViewById(R.id.btn_import_one).setOnClickListener(x -> {
                    String url = SmartParser.normalizeUrl(urlEt.getText().toString());
                    if (url == null) { U.toast(a, "网关地址无效"); return; }
                    String name = nameEt.getText().toString().trim();
                    if (name.isEmpty()) name = SmartParser.deriveName(url);

                    // 同一 host 已有配置 → 追加密钥（自动归类）
                    Model.Provider target = null;
                    for (Model.Provider p : App.store.providers) {
                        if (SmartParser.hostOf(p.url).equalsIgnoreCase(SmartParser.hostOf(url))) {
                            target = p;
                            break;
                        }
                    }
                    boolean isNew = target == null;
                    if (isNew) {
                        target = new Model.Provider(App.uid("p"), uniqueName(name), url);
                        target.hostGroup = SmartParser.hostOf(url);
                        App.store.providers.add(target);
                    }
                    int n = 0;
                    for (View cb : boxes) {
                        if (!cb.isEnabled() || !cb.isSelected()) continue;
                        App.store.keys.add(new Model.Key(App.uid("k"), target.id, (String) cb.getTag()));
                        cb.setEnabled(false);
                        cb.setSelected(false);
                        cb.setAlpha(0.55f);
                        applyCheck(cb);
                        n++;
                    }
                    App.store.invalidate();
                    App.saveAsync();
                    g.findViewById(R.id.btn_import_one).setVisibility(View.GONE);
                    U.toast(a, n == 0 ? "没有新增密钥"
                            : (isNew ? "新建网关「" + target.name + "」，导入 " : "合并到「" + target.name + "」，导入 ")
                            + n + " 个密钥");
                    if (onDone != null && n > 0) onDone.done(isNew ? 1 : 0, n);
                });

                preview.addView(g);
            }
        }
    }

    /** 自绘勾选框状态 */
    private static void applyCheck(View row) {
        row.findViewById(R.id.box).setSelected(row.isSelected());
        row.findViewById(R.id.check).setVisibility(row.isSelected() ? View.VISIBLE : View.GONE);
    }

    private static String uniqueName(String base) {
        String name = base;
        int i = 2;
        while (nameExists(name)) name = base + "-" + (i++);
        return name;
    }

    private static boolean nameExists(String name) {
        for (Model.Provider p : App.store.providers) if (p.name.equals(name)) return true;
        return false;
    }
}
