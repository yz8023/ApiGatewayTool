package com.gw.app.ui;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.view.LayoutInflater;
import android.widget.ScrollView;
import android.widget.TextView;

import com.gw.app.App;
import com.gw.app.R;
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
        // 面板高度限在屏幕 62%，内容超出就在面板内滚动，避免底部按钮被裁掉
        int maxH = (int) (a.getResources().getDisplayMetrics().heightPixels * 0.62f);
        sv.setLayoutParams(new android.view.ViewGroup.LayoutParams(-1, maxH));
        View rootView = LayoutInflater.from(a).inflate(R.layout.sheet_export, sv, false);
        sv.addView(rootView);
        LinearLayout checks = rootView.findViewById(R.id.provider_checks);
        LinearLayout formatsBox = rootView.findViewById(R.id.formats);
        final CheckBox onlyOk = rootView.findViewById(R.id.cb_only_ok);

        final LinkedHashSet<String> selected = new LinkedHashSet<>();
        for (final Model.Provider p : App.store.providers) {
            selected.add(p.id);
            android.widget.Switch cb = new android.widget.Switch(a);
            int ok = 0, total = 0;
            for (Model.Key k : App.store.keys)
                if (k.providerId.equals(p.id)) { total++; if (k.status == Model.Key.ST_OK) ok++; }
            cb.setText(p.name + "   " + ok + "/" + total + " 密钥可用");
            cb.setTextColor(U.TEXT2);
            cb.setTextSize(13);
            cb.setShowText(false);
            cb.setButtonDrawable(null);
            cb.setThumbDrawable(a.getDrawable(R.drawable.bg_switch_thumb));
            cb.setTrackDrawable(a.getDrawable(R.drawable.bg_switch_track));
            cb.setChecked(true);
            cb.setOnCheckedChangeListener((b, checked) -> {
                if (checked) selected.add(p.id); else selected.remove(p.id);
            });
            checks.addView(cb);
        }

        for (final Exporter.Fmt f : Exporter.formats()) {
            final View card = LayoutInflater.from(a).inflate(R.layout.sheet_format_item, formatsBox, false);
            ((TextView) card.findViewById(R.id.tv_title)).setText(f.title);
            ((TextView) card.findViewById(R.id.tv_desc)).setText(f.desc + " · " + f.lang);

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
            formatsBox.addView(card);
        }

        rootView.findViewById(R.id.btn_save_backup).setOnClickListener(v -> {
            if (a instanceof com.gw.app.MainActivity)
                ((com.gw.app.MainActivity) a).saveToFile("gateway-backup.json", App.store.toJsonString());
        });
        rootView.findViewById(R.id.btn_share_backup).setOnClickListener(v ->
                ShareKit.shareText(a, App.store.toJsonString(), "gateway-backup.json"));

        M3.Sheet sheet = M3.Sheet.build(a).title("导出 / 分享").body(sv);
        sheet.actions("关闭", null, null, null);
        sheet.show();
    }
}
