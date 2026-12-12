package com.gw.app.ui;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.gw.app.App;
import com.gw.app.Exporter;
import com.gw.app.Model;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** 导出面板：选格式 / 选配置 / 只导可用 / 一键复制 / 分享 */
public class ExportSheet {

    public static void show(final Activity a) {
        if (App.store.providers.isEmpty()) {
            U.toast(a, "还没有配置可导出");
            return;
        }
        ScrollView sv = new ScrollView(a);
        final LinearLayout root = U.col(a);
        int pad = U.dp(a, 16);
        root.setPadding(pad, pad, pad, pad);
        sv.addView(root);

        root.addView(U.tv(a, "选择要导出的配置（可多选）：", 12, U.TEXT3));
        final LinkedHashSet<String> selected = new LinkedHashSet<>();
        for (Model.Provider p : App.store.providers) selected.add(p.id);

        for (final Model.Provider p : App.store.providers) {
            final CheckBox cb = new CheckBox(a);
            int ok = 0, total = 0;
            for (Model.Key k : App.store.keys) if (k.providerId.equals(p.id)) { total++; if (k.status == Model.Key.ST_OK) ok++; }
            cb.setText(p.name + "   (" + ok + "/" + total + " keys)");
            cb.setTextColor(U.TEXT);
            cb.setTextSize(13);
            cb.setChecked(true);
            cb.setOnCheckedChangeListener((b, checked) -> {
                if (checked) selected.add(p.id); else selected.remove(p.id);
            });
            root.addView(cb);
        }

        final CheckBox onlyOk = new CheckBox(a);
        onlyOk.setText("只导出「可用」的密钥");
        onlyOk.setTextColor(U.TEXT);
        onlyOk.setTextSize(13);
        root.addView(onlyOk, U.lpm(a, -1, -2, 6));

        root.addView(U.tv(a, "导出格式（点一下即复制，直接粘贴到对应 app）：", 12, U.TEXT3), U.lpm(a, -1, -2, 14));

        for (final Exporter.Fmt f : Exporter.formats()) {
            LinearLayout card = U.row(a);
            card.setPadding(U.dp(a, 12), U.dp(a, 10), U.dp(a, 12), U.dp(a, 10));
            card.setBackground(U.rr(U.CARD2, 12, U.STROKE, a));
            LinearLayout left = U.col(a);
            left.addView(U.bold(a, f.title, 13, U.TEXT));
            left.addView(U.tv(a, f.desc, 11, U.TEXT3), U.lpm(a, -1, -2, 2));
            card.addView(left, U.lp(0, -2, 1f));
            card.addView(U.chip(a, f.lang, U.ACCENT, U.alpha(U.ACCENT, 0.15f)));
            card.setClickable(true);
            card.setOnClickListener(v -> {
                List<Model.Provider> ps = new ArrayList<>();
                for (Model.Provider p : App.store.providers) if (selected.contains(p.id)) ps.add(p);
                if (ps.isEmpty()) { U.toast(a, "请至少选择一个配置"); return; }
                List<Exporter.Row> rows = Exporter.rows(ps, App.store.keys, onlyOk.isChecked(), true);
                if (rows.isEmpty()) { U.toast(a, "没有可导出的密钥"); return; }
                String out = Exporter.build(f.id, rows);
                String fname = "gateway-" + f.id + "." + (f.lang.equals("json") ? "json" : f.lang.equals("bash") ? "sh" : f.lang.equals("markdown") ? "md" : f.lang.equals("csv") ? "csv" : "txt");
                DialogX.textBox(a, f.title + "（" + rows.size() + " 条）", out, "复制全部",
                        v2 -> {
                            if (a instanceof com.gw.app.MainActivity) ((com.gw.app.MainActivity) a).saveToFile(fname, out);
                        });
            });
            root.addView(card, U.lpm(a, -1, -2, 8));
        }

        LinearLayout actions = U.row(a);
        TextView save = Buttons.small(a, "保存备份文件", U.OK);
        save.setOnClickListener(v -> {
            if (a instanceof com.gw.app.MainActivity)
                ((com.gw.app.MainActivity) a).saveToFile("gateway-backup.json", App.store.toJsonString());
        });
        actions.addView(save);
        TextView share = Buttons.small(a, "分享到其它 app", U.TEXT2);
        share.setOnClickListener(v -> ShareKit.shareText(a, App.store.toJsonString(), "gateway-backup.json"));
        LinearLayout.LayoutParams l = U.lp(-2, -2); l.leftMargin = U.dp(a, 8);
        actions.addView(share, l);
        root.addView(actions, U.lpm(a, -2, -2, 14));

        DialogX.custom(a, "导出 / 分享", sv, null, null, null, null);
    }
}
