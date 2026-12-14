package com.gw.app.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.gw.app.App;
import com.gw.app.FmtExt;
import com.gw.app.Model;

/**
 * v2.16 的各类设置面板（全部自绘 M3 弹层，无原生控件）。
 * 由 MainActivity 调用，逻辑落回 Store / FmtExt，界面只负责收集。
 */
public final class ToolsSheet {

    private ToolsSheet() {}

    /** 主色上的深色文字（M3 filled 按钮的 on-primary） */
    static int DARK() { return U.onPrimary(); }

    /* ================== 外观（主题 / 深浅色） ================== */

    /**
     * 外观面板：深浅色三选一（跟随系统 / 深色 / 浅色）+ 4 个主题色。
     * 选完立刻生效（重绘当前页面），不需要重启。
     */
    public static void appearance(final Activity a, final Runnable onChanged) {
        LinearLayout box = U.group(a);
        box.addView(U.tv(a, "深色 / 浅色可以跟随系统，也可以固定下来。主题色会改变按钮、进度条和选中态。",
                11.5f, U.faintText()));

        box.addView(U.tv(a, "深浅色", 12f, U.faintText()), U.lpm(a, -1, -2, 12));
        final String[] modes = {"跟随系统", "深色", "浅色"};
        final TextView[] modeChips = new TextView[modes.length];
        LinearLayout modeRow = U.row(a);
        for (int i = 0; i < modes.length; i++) {
            final int idx = i;
            final TextView chip = segmentChip(a, modes[i], App.store.settings.themeMode == i);
            modeChips[i] = chip;
            chip.setOnClickListener(v -> {
                App.store.settings.themeMode = idx;
                for (int j = 0; j < modeChips.length; j++) paintSegment(modeChips[j], j == idx);
                App.saveAsync();
                App.applyTheme();
                if (onChanged != null) onChanged.run();
                restartForTheme(a);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.rightMargin = U.dp(a, i == modes.length - 1 ? 0 : 6);
            modeRow.addView(chip, lp);
        }
        box.addView(modeRow, U.lpm(a, -1, -2, 6));

        box.addView(U.tv(a, "主题色", 12f, U.faintText()), U.lpm(a, -1, -2, 14));
        final LinearLayout colorRow = U.row(a);
        final TextView[] colorNames = new TextView[U.THEME_NAMES.length];
        box.addView(colorRow, U.lpm(a, -1, -2, 6));

        final LinearLayout preview = U.col(a);
        preview.setPadding(U.dp(a, 12), U.dp(a, 12), U.dp(a, 12), U.dp(a, 12));
        preview.setBackground(U.rr(U.CARD2, 12, U.STROKE, a));
        preview.addView(U.bold(a, "预览：这里是卡片标题", 12.5f, U.TEXT));
        preview.addView(U.tv(a, "正文文字 / 次要信息 / 状态色", 11f, U.faintText()), U.lpm(a, -1, -2, 4));
        LinearLayout chips = U.row(a);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        chips.addView(U.chip(a, "可用", U.OK, U.OK_BG));
        chips.addView(gap(a, 6));
        chips.addView(U.chip(a, "警告", U.WARN, U.WARN_BG));
        chips.addView(gap(a, 6));
        chips.addView(U.chip(a, "失败", U.BAD, U.BAD_BG));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.topMargin = U.dp(a, 10);
        preview.addView(chips, clp);
        TextView btn = U.bold(a, "主要按钮", 12f, U.onPrimary());
        btn.setGravity(Gravity.CENTER);
        btn.setBackground(U.rr(U.PRIMARY, 10, a));
        btn.setPadding(0, U.dp(a, 9), 0, U.dp(a, 9));
        preview.addView(btn, U.lpm(a, -1, -2, 10));
        preview.setTag(btn);
        for (int i = 0; i < U.THEME_NAMES.length; i++) {
            final int idx = i;
            LinearLayout cell = U.col(a);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setClickable(true);
            View dot = new View(a);
            android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
            gd.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            gd.setColor(U.THEME_COLORS[i]);
            dot.setBackground(gd);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(U.dp(a, 34), U.dp(a, 34));
            dlp.topMargin = U.dp(a, 4);
            cell.addView(dot, dlp);
            colorNames[i] = U.tv(a, "", 10.5f, U.faintText());
            colorNames[i].setGravity(Gravity.CENTER);
            cell.addView(colorNames[i], U.lpm(a, -1, -2, 6));
            cell.setOnClickListener(v -> {
                App.store.settings.themeColor = idx;
                App.saveAsync();
                App.applyTheme();
                // 只保留一个「当前」，并让预览跟着变
                for (int j = 0; j < colorNames.length; j++) paintColorName(colorNames[j], j, idx);
                paintPreview(preview);
                if (onChanged != null) onChanged.run();
                restartForTheme(a);
            });
            colorRow.addView(cell, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        for (int j = 0; j < colorNames.length; j++)
            paintColorName(colorNames[j], j, App.store.settings.themeColor);
        box.addView(U.tv(a, "预览", 12f, U.faintText()), U.lpm(a, -1, -2, 14));
        box.addView(preview, U.lpm(a, -1, -2, 6));

        M3.Sheet sh = M3.Sheet.build(a).limitHeight().title("外观").scrollBody(box);
        sh.actions("", null, "完成", sh::dismiss);
        sh.show();
    }

    /** 主题色名字 + 是否当前 */
    private static void paintColorName(TextView t, int index, int current) {
        boolean on = index == current;
        t.setText(U.THEME_NAMES[index] + (on ? " · 当前" : ""));
        t.setTextColor(on ? U.PRIMARY : U.faintText());
        t.setTypeface(on ? android.graphics.Typeface.DEFAULT_BOLD : android.graphics.Typeface.DEFAULT);
    }

    /** 换主题色后刷新预览里的按钮 */
    private static void paintPreview(LinearLayout preview) {
        Object tag = preview.getTag();
        if (tag instanceof TextView) {
            TextView btn = (TextView) tag;
            btn.setBackground(U.rr(U.PRIMARY, 10, btn.getContext()));
            btn.setTextColor(U.onPrimary());
        }
    }

    /**
     * 外观变了以后重建 Activity：XML 里的 @color/@drawable 只有在资源重建时才会换成另一套，
     * 只改静态字段会留下「卡片还是深色、文字已经变深」这种半截状态。
     */
    static void restartForTheme(Activity a) {
        if (!(a instanceof com.gw.app.MainActivity)) return;
        final com.gw.app.MainActivity m = (com.gw.app.MainActivity) a;
        android.content.Intent i = new android.content.Intent(a, com.gw.app.MainActivity.class);
        i.addFlags(android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION);
        a.startActivity(i);
        a.overridePendingTransition(0, 0);
        m.finish();
        a.overridePendingTransition(0, 0);
    }

    private static TextView segmentChip(Activity a, String text, boolean on) {
        TextView t = U.bold(a, text, 12f, U.TEXT);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, U.dp(a, 9), 0, U.dp(a, 9));
        paintSegment(t, on);
        return t;
    }

    private static void paintSegment(TextView t, boolean on) {
        t.setBackground(on ? U.rr(U.ACCENT2, 10, t.getContext())
                : U.rr(U.CARD2, 10, U.STROKE, t.getContext()));
        t.setTextColor(on ? U.PRIMARY : U.TEXT2);
    }

    private static View gap(Activity a, int dp) {
        View v = new View(a);
        v.setLayoutParams(new LinearLayout.LayoutParams(U.dp(a, dp), 1));
        return v;
    }

    /* ================== 签到 ================== */

    public interface OnCheckin {
        void runAll();
        void runOne(Model.Account a);
    }

    public static void checkin(Activity a, OnCheckin cb) {
        LinearLayout box = U.group(a);
        box.addView(U.tv(a, "勾选要自动签到的账号，然后点「一键签到」。结果会写回账号卡片，"
                + "连续天数按本机日期计算。", 11.5f, U.faintText()));
        int on = 0;
        for (Model.Account acc : App.store.accounts) if (acc.checkin) on++;
        box.addView(U.tv(a, "启用的账号：" + on + " / " + App.store.accounts.size(), 11.5f, U.faintText()),
                U.lpm(a, -1, -2, 6));

        M3.Sheet sh = M3.Sheet.build(a).limitHeight().title("每日签到");
        LinearLayout rows = U.col(a);
        for (final Model.Account acc : App.store.accounts) {
            LinearLayout r = U.row(a);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, U.dp(a, 10), 0, U.dp(a, 10));
            r.setClickable(true);
            final TextView box1 = checkBox(a, acc.checkin);
            r.addView(box1);
            LinearLayout col = U.col(a);
            col.addView(U.tv(a, acc.label(), 13f, U.TEXT));
            boolean done = FmtExt.checkedToday(acc.checkinDay);
            col.addView(U.tv(a, done ? "今天已签到 · 连续 " + acc.checkinStreak + " 天"
                    : (acc.checkinStreak > 0 ? "连续 " + acc.checkinStreak + " 天 · 今天未签到" : "今天未签到"),
                    11f, done ? U.OK : U.faintText()), U.lpm(a, -1, -2, 2));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
            clp.leftMargin = U.dp(a, 10);
            r.addView(col, clp);
            r.setOnClickListener(v -> {
                acc.checkin = !acc.checkin;
                paintCheck(box1, acc.checkin);
                App.saveAsync();
            });
            rows.addView(r);
        }
        if (App.store.accounts.isEmpty()) {
            rows.addView(U.tv(a, "还没有账号", 12, U.faintText()));
        }
        sh.scrollBody(rows);
        sh.actions("一键签到", () -> { sh.dismiss(); cb.runAll(); }, "关闭", sh::dismiss);
        sh.show();
    }

    /* ================== 故障切换 ================== */

    public static void fallback(Activity a) {
        LinearLayout box = U.group(a);
        box.addView(prefRow(a, "主密钥失败时提示切换", App.store.settings.autoFallback, b -> {
            App.store.settings.autoFallback = b;
            App.saveAsync();
        }));
        box.addView(U.tv(a, "规则：主密钥检测失败时，按「可用 + 延迟最低」推荐一个备用密钥；"
                + "密钥顺序与优先级不变，不会自动修改站点设置。", 11.5f, U.faintText()),
                U.lpm(a, 12, 8, 12));

        Model.Key main = null;
        for (Model.Key k : App.store.keys) {
            if (k.status == Model.Key.ST_OK && (main == null || k.latency < main.latency)) main = k;
        }
        LinearLayout info = U.col(a);
        info.setPadding(U.dp(a, 12), U.dp(a, 12), U.dp(a, 12), U.dp(a, 12));
        info.setBackground(U.rr(U.CARD2, 12, a));
        if (main == null) {
            info.addView(U.tv(a, "还没有检测可用的主密钥", 12f, U.faintText()));
        } else {
            Model.Key fb = FmtExt.nextCandidate(new java.util.ArrayList<>(App.store.keys), main.id);
            info.addView(U.tv(a, "主密钥：" + keyLabel(main) + " · " + FmtExt.shortId(main)
                    + " · " + U.fmtMs(main.latency), 12f, U.TEXT2));
            info.addView(U.tv(a, FmtExt.fallbackNote(main, fb), 12f,
                    fb == null ? U.BAD : U.OK), U.lpm(a, -1, -2, 6));
            if (fb != null) {
                info.addView(U.tv(a, "备用：" + keyLabel(fb) + " · " + FmtExt.shortId(fb)
                        + " · " + U.fmtMs(fb.latency), 12f, U.faintText()), U.lpm(a, -1, -2, 6));
            }
        }
        box.addView(info, U.lpm(a, -1, -2, 12));

        M3.Sheet sh = M3.Sheet.build(a).title("故障切换").body(box);
        sh.actions("", null, "关闭", sh::dismiss);
        sh.show();
    }

    /* ================== 客户端接入（网关地址 + 口令） ================== */

    public static void gateway(Activity a) {
        LinearLayout box = U.group(a);
        box.addView(U.tv(a, "把下面两个地址填到客户端（Claude Code / Codex / 任意 OpenAI 兼容工具），"
                + "网关口令当作 API Key 使用。口令只保存在本机。", 11.5f, U.faintText()));

        final int port = App.store.settings.gatewayPort;
        final String base = "http://127.0.0.1:" + port;
        // 显示时省掉 http:// 以便一行放下；复制的是完整地址
        String[] shortAddrs = {
                "OpenAI 兼容  \u00b7  " + "127.0.0.1:" + port + "/v1",
                "Anthropic 根  \u00b7  " + "127.0.0.1:" + port
        };
        final String[] fullUrls = {base + "/v1", base};
        for (int i = 0; i < shortAddrs.length; i++) {
            final String full = fullUrls[i];
            LinearLayout r = U.row(a);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(U.dp(a, 12), U.dp(a, 12), U.dp(a, 8), U.dp(a, 12));
            r.setBackground(U.rr(U.CARD2, 12, U.STROKE, a));
            r.addView(U.mono(a, shortAddrs[i], 11.5f, U.TEXT2), U.lp(0, -2, 1f));
            TextView copy = U.tv(a, "复制", 12f, U.PRIMARY);
            copy.setPadding(U.dp(a, 8), U.dp(a, 4), U.dp(a, 4), U.dp(a, 4));
            copy.setClickable(true);
            copy.setOnClickListener(v -> U.copy(a, full, "已复制地址"));
            r.addView(copy);
            box.addView(r, U.lpm(a, -1, -2, 8));
        }

        box.addView(U.tv(a, "网关口令", 12f, U.faintText()), U.lpm(a, -1, -2, 8));
        final EditText tok = DialogX.field(a, "留空则用内置口令", App.store.settings.gatewayToken, false);
        box.addView(tok, U.lpm(a, -1, -2, 6));
        LinearLayout act = U.row(a);
        TextView gen = U.tv(a, "随机生成", 12f, U.PRIMARY);
        gen.setBackground(U.rr(U.CARD2, 10, U.STROKE, a));
        gen.setGravity(Gravity.CENTER);
        gen.setPadding(0, U.dp(a, 9), 0, U.dp(a, 9));
        gen.setClickable(true);
        gen.setOnClickListener(v -> tok.setText(randomToken()));
        TextView cp = U.tv(a, "复制口令", 12f, U.TEXT2);
        cp.setBackground(U.rr(U.CARD2, 10, U.STROKE, a));
        cp.setGravity(Gravity.CENTER);
        cp.setPadding(0, U.dp(a, 9), 0, U.dp(a, 9));
        cp.setClickable(true);
        cp.setOnClickListener(v -> U.copy(a, tok.getText().toString().trim(), "已复制口令"));
        act.addView(gen, U.lp(0, -2, 1f));
        LinearLayout.LayoutParams lp2 = U.lp(0, -2, 1f);
        lp2.leftMargin = U.dp(a, 8);
        act.addView(cp, lp2);
        box.addView(act, U.lpm(a, -1, -2, 8));

        box.addView(U.tv(a, "端口", 12f, U.faintText()), U.lpm(a, -1, -2, 8));
        final TextView portV = U.bold(a, String.valueOf(App.store.settings.gatewayPort), 13f, U.PRIMARY);
        TextView portRow = U.tv(a, "", 12f, U.TEXT2);
        portRow.setText("默认 3425 · 当前 " + App.store.settings.gatewayPort + " ›");
        portRow.setPadding(0, U.dp(a, 10), 0, U.dp(a, 10));
        portRow.setClickable(true);
        portRow.setOnClickListener(v -> M3.singleChoice(a, "网关端口",
                new String[]{"3425（默认）", "8080", "8787", "11434"}, 0, i -> {
                    App.store.settings.gatewayPort = new int[]{3425, 8080, 8787, 11434}[i];
                    App.saveAsync();
                    portRow.setText("默认 3425 · 当前 " + App.store.settings.gatewayPort + " ›");
                    U.toast(a, "端口已改为 " + App.store.settings.gatewayPort);
                }).show());
        box.addView(portRow);

        M3.Sheet sh = M3.Sheet.build(a).title("客户端接入").body(box);
        sh.actions("保存口令", () -> {
            App.store.settings.gatewayToken = tok.getText().toString().trim();
            App.saveAsync();
            sh.dismiss();
            U.toast(a, "网关口令已保存");
        }, "取消", sh::dismiss);
        sh.show();
    }

    private static String randomToken() {
        String chars = "abcdefghijkmnpqrstuvwxyz23456789";
        StringBuilder sb = new StringBuilder("gw-");
        java.util.Random r = new java.util.Random();
        for (int i = 0; i < 28; i++) sb.append(chars.charAt(r.nextInt(chars.length())));
        return sb.toString();
    }

    /* ================== 脱敏 ================== */

    public static void mask(Activity a, Runnable onChanged) {
        LinearLayout box = U.group(a);
        box.addView(U.tv(a, "复制、导出的内容会先按下面规则脱敏，避免把密钥贴到聊天窗口。"
                + "规则只在本机生效，不影响实际请求。", 11.5f, U.faintText()));

        final long[] mask = {App.store.maskMask()};
        for (int i = 0; i < FmtExt.RULE_NAMES.length; i++) {
            final int idx = i;
            final boolean on = FmtExt.ruleOn(mask[0], i);
            View r = prefRow(a, FmtExt.RULE_NAMES[i], on, b -> {
                mask[0] = FmtExt.toggleRule(mask[0], idx);
                App.store.settings.maskRules = mask[0];
                App.saveAsync();
            });
            box.addView(r, U.lpm(a, -1, -2, 8));
        }

        box.addView(U.tv(a, "预览（按当前开关实时脱敏）", 12f, U.faintText()), U.lpm(a, -1, -2, 12));
        final TextView pv = U.mono(a, App.store.maskText(SAMPLE), 11f, U.TEXT2);
        pv.setPadding(U.dp(a, 10), U.dp(a, 10), U.dp(a, 10), U.dp(a, 10));
        pv.setBackground(U.rr(U.CARD2, 10, a));
        pv.setLineSpacing(U.dp(a, 2), 1f);
        box.addView(pv, U.lpm(a, -1, -2, 6));

        box.addView(U.tv(a, "自定义正则（可选，配合上面的开关一起用）", 12f, U.faintText()),
                U.lpm(a, -1, -2, 12));
        final EditText re = DialogX.field(a, "例如 [0-9]{6,}", App.store.settings.maskRegex, false);
        box.addView(re, U.lpm(a, -1, -2, 6));
        box.addView(U.tv(a, "替换成", 12f, U.faintText()), U.lpm(a, -1, -2, 10));
        final EditText rep = DialogX.field(a, "***",
                App.store.settings.maskReplace.isEmpty() ? "***" : App.store.settings.maskReplace, false);
        box.addView(rep, U.lpm(a, -1, -2, 6));

        M3.Sheet sh = M3.Sheet.build(a).limitHeight().title("隐私脱敏").scrollBody(box);
        sh.actions("保存", () -> {
            String r1 = re.getText().toString().trim();
            if (!r1.isEmpty() && !FmtExt.validRegex(r1)) {
                U.toast(a, "正则不合法，换一个写法");
                return;
            }
            App.store.settings.maskRules = mask[0];
            App.store.settings.maskRegex = r1;
            String rp = rep.getText().toString().trim();
            App.store.settings.maskReplace = rp.isEmpty() ? "***" : rp;
            App.saveAsync();
            sh.dismiss();
            U.toast(a, "脱敏规则已保存");
            if (onChanged != null) onChanged.run();
        }, "取消", sh::dismiss);
        sh.show();
    }

    public static final String SAMPLE = "Authorization: Bearer sk-abcdefghijklmnop1234\n"
            + "账号 bal@keyruo.com · 密钥 sk-9f8e7d6c5b4a3210zyxw\n"
            + "phone 13812345678 · 备注：客户 A 的测试号";

    /* ================== 用量上限 ================== */

    public static void usageLimit(Activity a, Runnable onSaved) {
        LinearLayout box = U.group(a);
        box.addView(U.tv(a, "所有账号的 Token 合计超过上限时，治理页标红提醒。填 0 关闭。",
                11.5f, U.faintText()));
        final EditText et = DialogX.field(a, "例如 5000000（5M Token）",
                App.store.settings.usageLimit <= 0 ? "" : String.valueOf(App.store.settings.usageLimit),
                false);
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        box.addView(et, U.lpm(a, -1, -2, 10));

        LinearLayout quick = U.row(a);
        String[] labels = {"关闭", "1M", "5M", "20M"};
        final long[] vals = {0, 1_000_000L, 5_000_000L, 20_000_000L};
        for (int i = 0; i < labels.length; i++) {
            final long v = vals[i];
            TextView b = U.tv(a, labels[i], 11.5f, U.PRIMARY);
            b.setGravity(Gravity.CENTER);
            b.setBackground(U.rr(U.CARD2, 9, a));
            b.setPadding(0, U.dp(a, 8), 0, U.dp(a, 8));
            b.setClickable(true);
            b.setOnClickListener(v2 -> et.setText(v <= 0 ? "0" : String.valueOf(v)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.leftMargin = U.dp(a, i == 0 ? 0 : 6);
            quick.addView(b, lp);
        }
        box.addView(quick, U.lpm(a, -1, -2, 8));
        box.addView(U.tv(a, "预警水位 " + (int) (App.store.settings.usageWarn * 100) + "%（达到后变黄）",
                11f, U.faintText()), U.lpm(a, -1, -2, 10));

        M3.Sheet sh = M3.Sheet.build(a).title("用量上限").body(box);
        sh.actions("保存", () -> {
            try {
                App.store.settings.usageLimit = Long.parseLong(et.getText().toString().trim());
            } catch (Exception e) {
                App.store.settings.usageLimit = 0;
            }
            App.saveAsync();
            sh.dismiss();
            U.toast(a, App.store.settings.usageLimit <= 0 ? "已关闭用量上限"
                    : "上限 " + com.gw.app.Fmt.tok(App.store.settings.usageLimit));
            if (onSaved != null) onSaved.run();
        }, "取消", sh::dismiss);
        sh.show();
    }

    private static String keyLabel(Model.Key k) {
        return GovView.keyLabel(k);
    }

    /* ================== 小部件（面板内复用） ================== */

    interface OnBool { void on(boolean on); }

    private static TextView checkBox(Activity a, boolean on) {
        TextView t = new TextView(a);
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(U.dp(a, 22), U.dp(a, 22));
        t.setLayoutParams(lp);
        paintCheck(t, on);
        return t;
    }

    private static void paintCheck(TextView t, boolean on) {
        t.setText(on ? "\u2713" : "");
        t.setTextSize(12);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(DARK());
        t.setBackground(on ? U.rr(U.PRIMARY, 7, t.getContext())
                : U.rr(0x00000000, 7, U.STROKE, t.getContext()));
    }

    private static View prefRow(Activity a, String label, boolean value, final OnBool cb) {
        LinearLayout row = U.row(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(U.dp(a, 12), U.dp(a, 12), U.dp(a, 12), U.dp(a, 12));
        row.setBackground(U.rr(U.CARD2, 12, U.STROKE, a));
        row.setClickable(true);
        row.addView(U.tv(a, label, 13f, U.TEXT), U.lp(0, -2, 1f));
        final TextView sw = new TextView(a);
        sw.setGravity(Gravity.CENTER);
        sw.setLayoutParams(new LinearLayout.LayoutParams(U.dp(a, 42), U.dp(a, 24)));
        paintSwitch(sw, value);
        row.addView(sw);
        final boolean[] on = {value};
        row.setOnClickListener(v -> {
            on[0] = !on[0];
            paintSwitch(sw, on[0]);
            cb.on(on[0]);
        });
        return row;
    }

    /** 自绘开关：轨道 + 圆点，开时圆点靠右且轨道变主色 */
    private static void paintSwitch(TextView t, boolean on) {
        t.setBackground(on ? U.rr(U.PRIMARY, 11, t.getContext())
                : U.rr(U.SURFACE_3, 11, t.getContext()));
        t.setText("\u25cf");
        t.setTextSize(9);
        t.setTextColor(on ? DARK() : U.faintText());
        t.setGravity((on ? Gravity.END : Gravity.START) | Gravity.CENTER_VERTICAL);
        t.setPadding(U.dp(t.getContext(), 5), 0, U.dp(t.getContext(), 5), 0);
    }
}
