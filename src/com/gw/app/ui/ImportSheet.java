package com.gw.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.gw.app.App;
import com.gw.app.Model;
import com.gw.app.SmartParser;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 智能导入面板：
 *  1. 粘贴 / 从剪贴板一键读取
 *  2. 自动识别网关 + 密钥（可编辑、可勾选）
 *  3. 导入后可立即探活
 */
public class ImportSheet {

    public interface OnDone {
        void done(int providers, int keys);
    }

    public static void show(final Activity a, String initialText, final OnDone onDone) {
        ScrollView sv = new ScrollView(a);
        final LinearLayout root = U.col(a);
        int p = U.dp(a, 18);
        root.setPadding(p, p, p, p);
        sv.addView(root);

        TextView tip = U.tv(a, "支持直接粘贴：论坛帖子 / 文档 / JSON / env / shell / settings.json / config.toml。会自动提取网关地址和所有 sk-、nvapi-、gsk_ 等密钥，并自动配对分组。", 12, U.TEXT3);
        root.addView(tip);

        /* 文本输入 */
        LinearLayout inRow = U.row(a);
        inRow.setGravity(Gravity.END);
        TextView paste = Buttons.small(a, "从剪贴板读取", U.ACCENT);
        paste.setOnClickListener(v -> {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) a.getSystemService(Activity.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(a);
                if (cs != null) {
                    EditText et = (EditText) root.findViewWithTag("input");
                    et.setText(cs.toString());
                    U.toast(a, "已读取剪贴板");
                }
            }
        });
        inRow.addView(paste);
        TextView file = Buttons.small(a, "选择文件", U.TEXT2);
        file.setOnClickListener(v -> {
            if (a instanceof com.gw.app.MainActivity) ((com.gw.app.MainActivity) a).openFilePicker();
        });
        LinearLayout.LayoutParams fl = U.lp(-2, -2); fl.leftMargin = U.dp(a, 8);
        inRow.addView(file, fl);
        root.addView(inRow, U.lpm(a, -1, -2, 8));

        final EditText input = new EditText(a);
        input.setTag("input");
        input.setHint("在这里粘贴内容…\n\n例：\nexport ANTHROPIC_BASE_URL=\"https://api.keyruo.com\"\nexport ANTHROPIC_AUTH_TOKEN=\"sk-xxxx\"");
        input.setText(initialText == null ? "" : initialText);
        input.setTextColor(U.TEXT);
        input.setHintTextColor(U.TEXT3);
        input.setTextSize(12);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(6);
        input.setMaxLines(10);
        input.setBackground(U.rr(U.CARD2, 12, U.STROKE, a));
        input.setPadding(U.dp(a, 12), U.dp(a, 10), U.dp(a, 12), U.dp(a, 10));
        root.addView(input, U.lpm(a, -1, U.dp(a, 150), 8));

        /* 识别按钮 */
        TextView scan = Buttons.primary(a, "识别并预览");
        root.addView(scan, U.lpm(a, -1, U.dp(a, 44), 12));

        final LinearLayout preview = U.col(a);
        root.addView(preview, U.lpm(a, -1, -2, 12));

        scan.setOnClickListener(v -> {
            String txt = input.getText().toString();
            if (txt.trim().isEmpty()) { U.toast(a, "请先粘贴内容"); return; }
            renderPreview(a, preview, txt, onDone);
        });

        AlertDialog d = DialogX.custom(a, "导入配置", sv, null, null, null, null);
        d.getButton(DialogInterface.BUTTON_NEGATIVE).setOnClickListener(x -> d.dismiss());
    }

    private static void renderPreview(final Activity a, final LinearLayout box, String text, final OnDone onDone) {
        box.removeAllViews();
        final SmartParser.Result r = SmartParser.parse(text);

        if (r.hits.isEmpty() && r.keys.isEmpty()) {
            box.addView(U.tv(a, "没有识别到可用的密钥。请检查内容，或手动新增配置。", 13, U.BAD));
            return;
        }

        // 汇总
        LinearLayout sum = U.row(a);
        sum.setPadding(U.dp(a, 12), U.dp(a, 10), U.dp(a, 12), U.dp(a, 10));
        sum.setBackground(U.rr(U.alpha(U.ACCENT, 0.12f), 12, U.alpha(U.ACCENT, 0.4f), a));
        TextView s1 = U.bold(a, String.valueOf(r.keys.size()), 18, U.OK);
        TextView s2 = U.tv(a, " 个密钥 · ", 12, U.TEXT2);
        TextView s3 = U.bold(a, String.valueOf(r.hits.size()), 18, U.ACCENT);
        TextView s4 = U.tv(a, " 个网关来源", 12, U.TEXT2);
        sum.addView(s1); sum.addView(s2); sum.addView(s3); sum.addView(s4);
        box.addView(sum);

        if (r.note != null && !r.note.isEmpty()) {
            box.addView(U.tv(a, r.note, 11, U.WARN), U.lpm(a, -1, -2, 6));
        }

        final List<Model.Provider> toAddProviders = new ArrayList<>();
        final List<Model.Key> toAddKeys = new ArrayList<>();
        final LinkedHashSet<String> existingKeys = new LinkedHashSet<>();
        for (Model.Key k : App.store.keys) existingKeys.add(k.value);

        for (final SmartParser.Hit h : r.hits) {
            LinearLayout card = U.col(a);
            card.setPadding(U.dp(a, 12), U.dp(a, 12), U.dp(a, 12), U.dp(a, 12));
            card.setBackground(U.rr(U.CARD2, 14, U.STROKE, a));

            LinearLayout head = U.row(a);
            head.addView(U.bold(a, h.name == null ? "未命名" : h.name, 14, U.TEXT), U.lp(0, -2, 1f));
            head.addView(U.chip(a, h.keys.size() + " keys", U.ACCENT, U.alpha(U.ACCENT, 0.15f)));
            card.addView(head);

            final EditText urlEt = new EditText(a);
            urlEt.setText(h.url == null ? "" : h.url);
            urlEt.setTextColor(U.TEXT2);
            urlEt.setTextSize(12);
            urlEt.setSingleLine(true);
            urlEt.setBackground(U.rr(U.CARD, 8, U.STROKE, a));
            urlEt.setPadding(U.dp(a, 8), U.dp(a, 6), U.dp(a, 8), U.dp(a, 6));
            card.addView(urlEt, U.lpm(a, -1, -2, 8));

            final EditText nameEt = new EditText(a);
            nameEt.setText(h.name);
            nameEt.setTextColor(U.TEXT);
            nameEt.setTextSize(12);
            nameEt.setSingleLine(true);
            nameEt.setHint("配置名称");
            nameEt.setBackground(U.rr(U.CARD, 8, U.STROKE, a));
            nameEt.setPadding(U.dp(a, 8), U.dp(a, 6), U.dp(a, 8), U.dp(a, 6));
            card.addView(nameEt, U.lpm(a, -1, -2, 6));

            final List<CheckBox> boxes = new ArrayList<>();
            for (String k : h.keys) {
                boolean dup = existingKeys.contains(k);
                CheckBox cb = new CheckBox(a);
                cb.setText(k.length() > 46 ? k.substring(0, 40) + "…" + k.substring(k.length() - 4) : k);
                cb.setTextColor(dup ? U.TEXT3 : U.TEXT);
                cb.setTextSize(12);
                cb.setChecked(!dup);
                cb.setEnabled(!dup);
                cb.setTag(k);
                card.addView(cb);
                boxes.add(cb);
            }
            if (h.keys.size() > 1) {
                TextView all = Buttons.small(a, "全选/全不选", U.TEXT2);
                all.setOnClickListener(v -> {
                    boolean anyOff = false;
                    for (CheckBox cb : boxes) if (!cb.isChecked() && cb.isEnabled()) anyOff = true;
                    for (CheckBox cb : boxes) if (cb.isEnabled()) cb.setChecked(anyOff);
                });
                card.addView(all, U.lpm(a, -2, -2, 8));
            }

            box.addView(card, U.lpm(a, -1, -2, 10));

            TextView addBtn = Buttons.primary(a, "导入这个");
            addBtn.setOnClickListener(v -> {
                String url = SmartParser.normalizeUrl(urlEt.getText().toString());
                if (url == null) { U.toast(a, "网关地址无效"); return; }
                String name = nameEt.getText().toString().trim();
                if (name.isEmpty()) name = SmartParser.deriveName(url);
                Model.Provider p = new Model.Provider(App.uid("p"), uniqueName(name), url);
                int n = 0;
                for (CheckBox cb : boxes) {
                    if (cb.isChecked() && cb.isEnabled()) {
                        toAddKeys.add(new Model.Key(App.uid("k"), p.id, (String) cb.getTag()));
                        cb.setEnabled(false);
                        cb.setChecked(false);
                        n++;
                    }
                }
                if (n == 0) { U.toast(a, "请至少勾选一个密钥"); return; }
                toAddProviders.add(p);
                App.store.providers.add(p);
                App.store.keys.addAll(toAddKeys.subList(toAddKeys.size() - n, toAddKeys.size()));
                App.markDirty();
                U.toast(a, "已导入 " + n + " 个密钥");
                addBtn.setVisibility(View.GONE);
                if (onDone != null) onDone.done(1, n);
            });
            box.addView(addBtn, U.lpm(a, -1, U.dp(a, 40), 10));
        }

        if (r.hits.isEmpty() && !r.keys.isEmpty()) {
            box.addView(U.tv(a, "识别到 " + r.keys.size() + " 个密钥但没有网关地址，请在配置页手动新增并粘贴。", 12, U.WARN));
        }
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
