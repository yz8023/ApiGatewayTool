package com.gw.app.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.gw.app.App;
import com.gw.app.MainActivity;
import com.gw.app.Model;
import com.gw.app.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 「模型」页的并列密钥列表（v2.14）。
 *
 * 需求：不再按网关/分组归类，而是把所有密钥（手动导入的 + 账号页同步来的）并列排序；
 * 点开一条密钥就在它下面展开该密钥的模型列表，可以一键测速（点即测）：
 * 顶部搜索框支持搜索密钥（备注/密钥）与模型名，命中项高亮，多个命中可用「上一个/下一个」跳转。
 */
public class ModelList {

    /** 一条密钥 + 它属于哪个网关 */
    public static class Item {
        public Model.Provider provider;
        public Model.Key key;
        public boolean fromAccount;   // true = 账号页同步来的
        public String host;           // 站点域名，用来展示「来源」
        /** 来源标签：手动 / 账号备注 / 邮箱前缀 */
        public String source = "手动";
        /** 来源账号（手动导入为 null） */
        public Model.Account account;
    }

    /** 搜索状态（由 MainActivity 持有，保证输入时不丢） */
    public static class Search {
        /** 复用的搜索框 View（避免每敲一个字就重建，导致输入法被收起） */
        public LinearLayout barView;
        public EditText ed;
        public TextView countTv, clearTv, hintTv;
        public LinearLayout navRow;
        public OnSearch cb;
        public String q = "";
        public int hitIndex = 0;
        public final List<Integer> hits = new ArrayList<>();   // 命中的密钥下标
    }

    public static List<Item> items() {
        List<Item> out = new ArrayList<>();
        for (Model.Provider p : App.store.providers) {
            boolean acc = p.accountId != null && !p.accountId.isEmpty();
            for (Model.Key k : App.store.keysOf(p.id)) {
                Item it = new Item();
                it.provider = p;
                it.key = k;
                it.fromAccount = acc;
                it.host = p.url == null ? "" : p.url.replaceFirst("^https?://", "")
                        .replaceFirst("/.*$", "");
                it.account = acc && p.accountId != null ? App.store.account(p.accountId) : null;
                it.source = it.fromAccount ? SourceText.accountName(it.account) : "手动";
                out.add(it);
            }
        }
        // 并列排序：先可用、再按延迟、再按名字（没有分组概念）
        out.sort((a, b) -> {
            int sa = rank(a.key), sb = rank(b.key);
            if (sa != sb) return sa - sb;
            long la = a.key.latency > 0 ? a.key.latency : Long.MAX_VALUE;
            long lb = b.key.latency > 0 ? b.key.latency : Long.MAX_VALUE;
            if (la != lb) return Long.compare(la, lb);
            return label(a).compareToIgnoreCase(label(b));
        });
        return out;
    }

    private static int rank(Model.Key k) {
        return k.status == Model.Key.ST_OK ? 0
                : k.status == Model.Key.ST_WARN ? 1
                : k.status == Model.Key.ST_UNKNOWN ? 2 : 3;
    }

    public static String label(Item it) {
        Model.Key k = it.key;
        if (k.note != null && !k.note.isEmpty()) return k.note;
        return k.shortValue();
    }

    /** 命中判断：密钥（备注/明文/分组）与模型名都能搜 */
    public static boolean keyMatches(Item it, String q) {
        if (q == null || q.trim().isEmpty()) return false;
        String s = q.trim().toLowerCase(Locale.ROOT);
        Model.Key k = it.key;
        if (k.note != null && k.note.toLowerCase(Locale.ROOT).contains(s)) return true;
        if (k.value != null && k.value.toLowerCase(Locale.ROOT).contains(s)) return true;
        if (k.groupName != null && k.groupName.toLowerCase(Locale.ROOT).contains(s)) return true;
        if (it.provider.name != null && it.provider.name.toLowerCase(Locale.ROOT).contains(s)) return true;
        if (it.host != null && it.host.toLowerCase(Locale.ROOT).contains(s)) return true;
        for (String m : models(it.provider.id)) {
            if (m.toLowerCase(Locale.ROOT).contains(s)) return true;
        }
        return false;
    }

    public static List<String> models(String providerId) {
        List<String> l = App.store.models.get(providerId);
        return l == null ? new ArrayList<>() : l;
    }

    /** 把命中片段标亮（背景 + 前景），返回可用于 setText 的 Spannable */
    public static CharSequence highlight(String text, String q, int bg, int fg) {
        if (text == null) return "";
        if (q == null || q.trim().isEmpty()) return text;
        String s = q.trim();
        String lower = text.toLowerCase(Locale.ROOT);
        String needle = s.toLowerCase(Locale.ROOT);
        SpannableString sp = new SpannableString(text);
        int from = 0;
        boolean any = false;
        while (true) {
            int i = lower.indexOf(needle, from);
            if (i < 0) break;
            sp.setSpan(new BackgroundColorSpan(bg), i, i + s.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            sp.setSpan(new ForegroundColorSpan(fg), i, i + s.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            any = true;
            from = i + Math.max(1, s.length());
        }
        return any ? sp : text;
    }

    /* ================== 顶部：搜索 + 上一个/下一个 ================== */

    public interface OnSearch {
        void onQuery(String q);
        void onPrev();
        void onNext();
    }

    public static View searchBar(final Activity a, final Search st, int hitCount,
                                 final OnSearch cb) {
        // 复用上一次的搜索框 View：
        // 原来每敲一个字都重建整棵列表（连带新建 EditText），输入框被销毁 → 焦点丢失、
        // 输入法被收起，只能一个字一个字重新点。现在 EditText 只有一份，列表重建时把它
        // 从旧父容器上摘下来复用，光标与输入法都保持。
        LinearLayout cached = st.barView;
        // 只要建过一次就复用（它可能一直挂在列表里，那更不能删）
        if (cached != null) {
            bindSearchBar(cached, a, st, hitCount, cb);
            return cached;
        }
        LinearLayout box = new LinearLayout(a);
        st.barView = box;
        bindSearchBar(box, a, st, hitCount, cb);
        return box;
    }

    /**
     * 绑定搜索框。
     * 第一次调用时建好整棵结构；之后每次只更新「命中数 / 清除按钮 / 上下跳转」，
     * **绝不再去动里面的 EditText**——把输入框从树上摘下来重挂会让它丢焦点、
     * 输入法被收起，那正是之前「每敲一个字就被关掉输入法」的原因。
     */
    private static void bindSearchBar(final LinearLayout box, final Activity a, final Search st,
                                      int hitCount, final OnSearch cb) {
        st.cb = cb;
        if (box.getChildCount() > 0) {
            // 已建好：只刷新可变文案
            if (st.countTv != null) {
                st.countTv.setText(hitCount == 0 ? ""
                        : (Math.min(st.hitIndex + 1, hitCount) + "/" + hitCount));
                st.countTv.setTextColor(hitCount == 0 ? U.faintText() : U.PRIMARY);
            }
            boolean has = !st.q.isEmpty();
            if (st.clearTv != null) st.clearTv.setVisibility(has ? View.VISIBLE : View.GONE);
            if (st.navRow != null) st.navRow.setVisibility(has ? View.VISIBLE : View.GONE);
            if (st.hintTv != null) {
                st.hintTv.setText(hitCount == 0 ? "没有命中" : "命中 " + hitCount + " 条");
                st.hintTv.setTextColor(hitCount == 0 ? U.BAD : U.faintText());
            }
            return;
        }

        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(U.rr(U.CARD, 12, a));
        box.setPadding(U.dp(a, 10), U.dp(a, 9), U.dp(a, 10), U.dp(a, 9));

        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(U.tv(a, "\u2315", 15f, U.faintText()));

        final EditText ed = DialogX.field(a, "搜索密钥备注 / 密钥 / 模型名", st.q, false);
        ed.setSingleLine(true);
        ed.setTextSize(12.5f);
        st.ed = ed;
        ed.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus && box.getParent() != null && box.getParent() instanceof android.view.ViewGroup) {
                ((android.view.ViewGroup) box.getParent()).scrollTo(0, box.getTop());
            }
        });
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        elp.leftMargin = U.dp(a, 6);
        row.addView(ed, elp);

        st.countTv = U.tv(a, hitCount == 0 ? "" : (Math.min(st.hitIndex + 1, hitCount) + "/" + hitCount),
                11f, hitCount == 0 ? U.faintText() : U.PRIMARY);
        row.addView(st.countTv);

        st.clearTv = U.tv(a, "\u2715", 13f, U.faintText());
        st.clearTv.setPadding(U.dp(a, 8), U.dp(a, 2), U.dp(a, 4), U.dp(a, 2));
        st.clearTv.setOnClickListener(v -> {
            if (st.ed != null) st.ed.setText("");
            if (st.cb != null) st.cb.onQuery("");
        });
        st.clearTv.setVisibility(st.q.isEmpty() ? View.GONE : View.VISIBLE);
        row.addView(st.clearTv);
        box.addView(row);

        // 第二行：命中提示 + 上一个 / 下一个
        LinearLayout nav = new LinearLayout(a);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        nav.setPadding(0, U.dp(a, 7), 0, 0);
        st.hintTv = U.tv(a, hitCount == 0 ? "没有命中" : "命中 " + hitCount + " 条",
                10.5f, hitCount == 0 ? U.BAD : U.faintText());
        nav.addView(st.hintTv, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView prev = U.tv(a, "\u2039 上一个", 11.5f, U.PRIMARY);
        TextView next = U.tv(a, "下一个 \u203a", 11.5f, U.PRIMARY);
        for (TextView t : new TextView[]{prev, next}) {
            t.setGravity(Gravity.CENTER);
            t.setBackground(U.rr(U.CARD2, 9, a));
            t.setPadding(U.dp(a, 10), U.dp(a, 6), U.dp(a, 10), U.dp(a, 6));
            t.setClickable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = U.dp(a, 8);
            nav.addView(t, lp);
        }
        prev.setOnClickListener(v -> { if (st.cb != null) st.cb.onPrev(); });
        next.setOnClickListener(v -> { if (st.cb != null) st.cb.onNext(); });
        nav.setVisibility(st.q.isEmpty() ? View.GONE : View.VISIBLE);
        st.navRow = nav;
        box.addView(nav);

        // 输入即搜：监听只挂一次
        ed.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a1, int b, int c) {}
            public void onTextChanged(CharSequence s, int a1, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) {
                if (st.cb != null) st.cb.onQuery(s == null ? "" : s.toString());
            }
        });
    }

    /* ================== 一条密钥（可展开） ================== */

    /** 正在拉取模型的密钥 id（MainActivity 里设置，用来显示「拉取中…」） */
    public static String fetchingKeyId = null;

    public static View row(final Activity act, final Item it, final boolean open,
                           final String q, final boolean isCurrentHit,
                           final View.OnClickListener onToggle,
                           final View.OnClickListener onTest) {
        return row(act, it, open, q, isCurrentHit, onToggle, onTest, false, null);
    }

    /** 带勾选的版本：checked = 已选中，onSelect = 点勾选框（null 时不出勾选框） */
    public static View row(final Activity act, final Item it, final boolean open,
                           final String q, final boolean isCurrentHit,
                           final View.OnClickListener onToggle,
                           final View.OnClickListener onTest,
                           final boolean checked,
                           final View.OnClickListener onSelect) {
        return row(act, it, open, q, isCurrentHit, onToggle, onTest, checked, onSelect, null);
    }

    /** 再加长按：onLong = 长按整行（null 时不响应长按） */
    public static View row(final Activity act, final Item it, final boolean open,
                           final String q, final boolean isCurrentHit,
                           final View.OnClickListener onToggle,
                           final View.OnClickListener onTest,
                           final boolean checked,
                           final View.OnClickListener onSelect,
                           final View.OnLongClickListener onLong) {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(open ? R.drawable.bg_card_open : R.drawable.bg_card);
        card.setPadding(U.dp(act, 12), U.dp(act, 10), U.dp(act, 12), U.dp(act, 10));
        if (onLong != null) card.setOnLongClickListener(onLong);

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setClickable(true);
        head.setOnClickListener(onToggle);

        if (onSelect != null) {
            // 自绘勾选框（不用系统 CheckBox，保持 Material 观感）
            TextView box = U.tv(act, checked ? "\u2713" : "", 12f,
                    checked ? U.onPrimary() : U.faintText());
            box.setGravity(Gravity.CENTER);
            box.setTypeface(Typeface.DEFAULT_BOLD);
            box.setBackground(U.rr(checked ? U.PRIMARY : U.CARD2, 7,
                    checked ? U.PRIMARY : U.STROKE, act));
            box.setClickable(true);
            box.setContentDescription(checked ? "取消选择" : "选择这条密钥");
            box.setOnClickListener(onSelect);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(U.dp(act, 24), U.dp(act, 24));
            blp.rightMargin = U.dp(act, 9);
            head.addView(box, blp);
        }

        View dot = new View(act);
        android.graphics.drawable.GradientDrawable dg = new android.graphics.drawable.GradientDrawable();
        dg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        dg.setColor(U.statusColor(it.key.status));
        dot.setBackground(dg);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(U.dp(act, 8), U.dp(act, 8));
        dlp.rightMargin = U.dp(act, 9);
        head.addView(dot, dlp);

        LinearLayout mid = new LinearLayout(act);
        mid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        head.addView(mid, mlp);

        LinearLayout nameRow = new LinearLayout(act);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = U.bold(act, "", 12.5f, it.key.enabled ? U.TEXT : U.faintText());
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setText(highlight(label(it), q, U.ACCENT2, U.TEXT));
        nameRow.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mid.addView(nameRow);

        // 第二行：来源 chip + 站点（不再重复密钥掩码，标题就是备注或掩码）
        LinearLayout subRow = new LinearLayout(act);
        subRow.setOrientation(LinearLayout.HORIZONTAL);
        subRow.setGravity(Gravity.CENTER_VERTICAL);
        subRow.setPadding(0, U.dp(act, 3), 0, 0);
        TextView from = U.tv(act, it.fromAccount ? "来自 " + it.source : "手动导入", 9.5f,
                it.fromAccount ? U.PRIMARY : U.faintText());
        from.setMaxLines(1);
        from.setMaxWidth(U.dp(act, 120));
        from.setEllipsize(TextUtils.TruncateAt.END);
        from.setBackground(U.rr(it.fromAccount ? U.ACCENT2 : U.CARD2, 7, act));
        from.setPadding(U.dp(act, 6), U.dp(act, 2), U.dp(act, 6), U.dp(act, 2));
        subRow.addView(from);
        StringBuilder sub = new StringBuilder();
        if (it.host != null && !it.host.isEmpty()) sub.append(it.host);
        if (it.key.groupName != null && !it.key.groupName.isEmpty()) {
            if (sub.length() > 0) sub.append(" · ");
            sub.append(it.key.groupName);
        }
        if (sub.length() > 0) {
            TextView subTv = U.tv(act, "", 10f, U.faintText());
            subTv.setMaxLines(1);
            subTv.setEllipsize(TextUtils.TruncateAt.END);
            subTv.setText(highlight(sub.toString(), q, U.ACCENT2, U.TEXT2));
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            slp.leftMargin = U.dp(act, 6);
            subRow.addView(subTv, slp);
        }
        mid.addView(subRow);

        // 右侧：延迟 / 模型数 / 展开箭头
        TextView lat = U.tv(act, it.key.latency > 0 ? U.fmtMs(it.key.latency) : "",
                10.5f, U.TEXT2);
        head.addView(lat);

        int mc = models(it.provider.id).size();
        TextView modelsTag = U.tv(act, mc == 0 ? "无模型" : mc + " 模型", 10f,
                isCurrentHit ? U.PRIMARY : U.faintText());
        modelsTag.setMaxLines(1);
        modelsTag.setPadding(U.dp(act, 6), 0, 0, 0);
        head.addView(modelsTag);

        ImageView arrow = new ImageView(act);
        arrow.setImageResource(open ? R.drawable.ic_expand_less : R.drawable.ic_expand_more);
        arrow.setImageTintList(android.content.res.ColorStateList.valueOf(open ? U.PRIMARY : U.TEXT2));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(U.dp(act, 26), U.dp(act, 26));
        alp.leftMargin = U.dp(act, 4);
        head.addView(arrow, alp);

        card.addView(head);

        if (!open) return card;

        // ---------- 展开：来源 / 批量测速进度 ----------
        LinearLayout meta = new LinearLayout(act);
        meta.setOrientation(LinearLayout.HORIZONTAL);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        meta.setPadding(0, U.dp(act, 8), 0, 0);
        TextView srcLine = U.tv(act, SourceText.full(it.key, it.host), 10f, U.faintText());
        srcLine.setMaxLines(1);
        srcLine.setEllipsize(TextUtils.TruncateAt.END);
        meta.addView(srcLine, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        boolean sweeping = it.key.sweepTotal > 0;
        if (sweeping) {
            TextView prog = U.tv(act, "测速中 " + it.key.sweepDone + "/" + it.key.sweepTotal
                    + (it.key.runningModel == null || it.key.runningModel.isEmpty()
                       ? "" : " · " + it.key.runningModel), 10f, U.PRIMARY);
            prog.setMaxLines(1);
            prog.setEllipsize(TextUtils.TruncateAt.END);
            meta.addView(prog);
        }
        card.addView(meta);

        LinearLayout tools = new LinearLayout(act);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setPadding(0, U.dp(act, 9), 0, U.dp(act, 4));

        // 主按钮：一键测速（有模型才亮，没有就提示先拉取）
        TextView test = U.bold(act, "一键测速", 12f, U.onPrimary());
        test.setGravity(Gravity.CENTER);
        test.setBackground(U.rr(U.PRIMARY, 10, act));
        test.setPadding(0, U.dp(act, 9), 0, U.dp(act, 9));
        test.setClickable(true);
        test.setOnClickListener(onTest);
        tools.addView(test, new LinearLayout.LayoutParams(0, -2, 1.15f));

        // 拉取模型（用户要的：点密钥可以「拉取」）
        final boolean fetching = it.key.id.equals(fetchingKeyId);
        TextView fetch = U.bold(act, fetching ? "拉取中…" : (models(it.provider.id).isEmpty() ? "拉取模型" : "重新拉取"),
                12f, U.PRIMARY);
        fetch.setGravity(Gravity.CENTER);
        fetch.setBackground(U.rr(U.CARD2, 10, act));
        fetch.setPadding(0, U.dp(act, 9), 0, U.dp(act, 9));
        fetch.setClickable(true);
        fetch.setOnClickListener(v -> {
            if (act instanceof MainActivity) ((MainActivity) act).fetchModelsForKey(it, null);
        });
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(0, -2, 1f);
        flp.leftMargin = U.dp(act, 8);
        tools.addView(fetch, flp);
        card.addView(tools);

        // ---------- 复制区：密钥 / 地址 / curl 一键复制（用户要的「能直接拿去用」）----------
        LinearLayout copyRow = new LinearLayout(act);
        copyRow.setOrientation(LinearLayout.HORIZONTAL);
        copyRow.setPadding(0, U.dp(act, 4), 0, 0);
        final String baseUrl = it.provider == null || it.provider.url == null
                ? "" : it.provider.url.replaceAll("/+$", "");
        String firstModel = "";
        List<String> known = models(it.provider.id);
        if (!known.isEmpty()) firstModel = known.get(0);
        final String sampleModel = firstModel.isEmpty() ? "gpt-5.5" : firstModel;
        final String cont = " \\\n";
        final char Q = '"';
        final String curl = "curl " + baseUrl + "/chat/completions" + cont
                + "  -H " + Q + "Authorization: Bearer " + it.key.value + Q + cont
                + "  -H " + Q + "Content-Type: application/json" + Q + cont
                + "  -d '{" + Q + "model" + Q + ":" + Q + sampleModel + Q
                + "," + Q + "messages" + Q + ":[{" + Q + "role" + Q + ":" + Q + "user" + Q
                + "," + Q + "content" + Q + ":" + Q + "hi" + Q + "}]}'";
        copyRow.addView(copyChip(act, "复制密钥", v -> U.copy(act, it.key.value, "密钥已复制")));
        copyRow.addView(copyChip(act, "复制地址", v -> U.copy(act, baseUrl,
                baseUrl.isEmpty() ? "这个网关没有地址" : "地址已复制：" + baseUrl)));
        copyRow.addView(copyChip(act, "复制 curl", v -> U.copy(act, curl, "curl 命令已复制，可直接粘贴运行")));
        card.addView(copyRow);

        // 次级操作：只探活这条密钥 + 额度信息
        LinearLayout probeRow = new LinearLayout(act);
        probeRow.setOrientation(LinearLayout.HORIZONTAL);
        probeRow.setGravity(Gravity.CENTER_VERTICAL);
        probeRow.setPadding(0, 0, 0, U.dp(act, 2));
        TextView probe = U.tv(act, "检测此密钥 ›", 10.5f, U.PRIMARY);
        probe.setClickable(true);
        probe.setOnClickListener(v -> {
            if (act instanceof MainActivity) ((MainActivity) act).probeKeyFromModels(it);
        });
        probeRow.addView(probe, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView quota = U.tv(act, Metrics.quota(it.key), 10f, U.faintText());
        quota.setMaxLines(1);
        quota.setEllipsize(TextUtils.TruncateAt.END);
        probeRow.addView(quota);
        card.addView(probeRow);

        List<String> ms = models(it.provider.id);
        if (ms.isEmpty()) {
            TextView empty = U.tv(act, fetching
                    ? "正在通过这个网关拉取模型列表…"
                    : "还没有模型列表，点上面的「拉取模型」用它拉一次", 11f, U.faintText());
            empty.setPadding(0, U.dp(act, 8), 0, 0);
            card.addView(empty);
            return card;
        }

        // 模型列表：每行点击即测（不需要再点按钮）
        LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, U.dp(act, 4), 0, 0);
        int shown = 0;
        for (final String m : ms) {
            if (shown++ >= 400) break;
            list.addView(modelRow(act, it, m, q));
        }
        card.addView(list);
        if (ms.size() > 400) {
            card.addView(U.tv(act, "仅显示前 400 个，共 " + ms.size() + " 个", 10.5f, U.faintText()));
        }
        return card;
    }

    /** 小复制按钮：等宽三连中的一个 */
    private static TextView copyChip(final Activity act, String label, View.OnClickListener cb) {
        TextView t = U.tv(act, label, 11f, U.PRIMARY);
        t.setGravity(Gravity.CENTER);
        t.setBackground(U.rr(U.CARD2, 9, act));
        t.setPadding(0, U.dp(act, 7), 0, U.dp(act, 7));
        t.setClickable(true);
        t.setOnClickListener(cb);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.rightMargin = U.dp(act, 6);
        t.setLayoutParams(lp);
        return t;
    }

    /** 模型行：点一下就测速；命中标亮；失败时直接写出原因 */
    private static View modelRow(final Activity act, final Item it, final String m, String q) {
        LinearLayout wrap = new LinearLayout(act);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackground(U.rr(U.CARD2, 8, act));
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-1, -2);
        wlp.topMargin = U.dp(act, 4);
        wrap.setLayoutParams(wlp);

        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(U.dp(act, 8), U.dp(act, 8), U.dp(act, 8), U.dp(act, 8));
        row.setClickable(true);
        wrap.setOnClickListener(v -> {
            if (act instanceof MainActivity) ((MainActivity) act).testOneModel(it, m);
        });

        Model.Ping pg = pingOf(it.provider.id, m, it.key.id);

        TextView name = U.tv(act, "", 11.5f, U.TEXT);
        name.setTypeface(Typeface.MONOSPACE);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setText(highlight(m, q, U.ACCENT2, U.TEXT));
        row.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (pg != null) {
            TextView lat = U.bold(act, U.fmtMs(pg.latency), 10.5f, U.statusColor(pg.status));
            lat.setPadding(U.dp(act, 6), 0, U.dp(act, 6), 0);
            row.addView(lat);
        }
        boolean running = it.key.runningModel != null && it.key.runningModel.equals(m);
        String stText = running ? "测试中…"
                : (pg == null ? "点一下测" : PingText.shortReason(pg));
        TextView st = U.tv(act, stText, 10f,
                running ? U.PRIMARY : (pg == null ? U.faintText() : U.statusColor(pg.status)));
        st.setMaxLines(1);
        row.addView(st);
        wrap.addView(row);

        // 失败原因单独一行：用户要的「显示具体原因」，不点开也能看见
        if (pg != null && pg.status != Model.Key.ST_OK) {
            String detail = PingText.detail(pg);
            if (!detail.isEmpty()) {
                TextView why = U.tv(act, detail, 9.5f, U.faintText());
                why.setMaxLines(2);
                why.setEllipsize(TextUtils.TruncateAt.END);
                why.setPadding(U.dp(act, 8), 0, U.dp(act, 8), U.dp(act, 7));
                wrap.addView(why);
            }
        }
        return wrap;
    }

    /** 找一个密钥在某模型上的测速结果（优先本密钥，其次该网关任意结果） */
    public static Model.Ping pingOf(String providerId, String model, String keyId) {
        Model.Ping any = null;
        for (Model.Ping p : App.store.pings) {
            if (!providerId.equals(p.providerId) || !model.equals(p.model)) continue;
            if (keyId != null && keyId.equals(p.keyId)) return p;
            if (any == null) any = p;
        }
        return any;
    }
}
