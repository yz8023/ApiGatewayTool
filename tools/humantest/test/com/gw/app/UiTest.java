package com.gw.app;

import static org.junit.Assert.*;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

/** 真正在 JVM 里跑 Android 布局与点击事件 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class UiTest {

    @SuppressWarnings("unchecked")
    private <T extends View> T v(Activity a, int id) { return (T) a.findViewById(id); }

    public void publicSeed() { seed(); }

    private void seed() {
        Model.Store st = App.store;
        st.providers.clear(); st.keys.clear(); st.models.clear(); st.pings.clear();
        Model.Provider p1 = new Model.Provider("p1", "omniai", "https://sub.omniai.cc/v1");
        p1.hostGroup = "sub.omniai.cc";
        Model.Provider p2 = new Model.Provider("p2", "keyruo", "https://api.keyruo.com/v1");
        p2.hostGroup = "api.keyruo.com";
        st.providers.add(p1); st.providers.add(p2);
        for (int i = 0; i < 3; i++) {
            Model.Key k = new Model.Key("k" + i, "p1", "sk-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa" + i);
            k.status = i == 0 ? Model.Key.ST_OK : (i == 1 ? Model.Key.ST_WARN : Model.Key.ST_BAD);
            k.latency = 120 + i * 90;
            k.message = i == 0 ? "模型 12 个" : "HTTP 401 认证失败";
            k.checkedAt = System.currentTimeMillis();
            st.keys.add(k);
        }
        st.keys.add(new Model.Key("k9", "p2", "sk-bbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"));
        st.models.put("p1", java.util.Arrays.asList("gpt-5.5", "gpt-5.5-mini", "gpt-6"));
        Model.Ping pg = new Model.Ping();
        pg.providerId = "p1"; pg.model = "gpt-5.5"; pg.status = Model.Key.ST_OK; pg.latency = 880;
        st.pings.add(pg);
    }

    private View findProviderCard(LinearLayout list) {
        for (int i = 0; i < list.getChildCount(); i++) {
            View c = list.getChildAt(i);
            if (c.findViewById(R.id.head) != null) return c;
        }
        return null;
    }

    private String dump(LinearLayout list) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.getChildCount(); i++) {
            View c = list.getChildAt(i);
            TextView name = c.findViewById(R.id.tv_name);
            TextView header = c.findViewById(R.id.tv_header);
            sb.append("  [").append(i).append("] ");
            if (name != null) sb.append("卡片:").append(name.getText()).append(" 子view=").append(((ViewGroup) c).getChildCount());
            else if (header != null) sb.append("分组:").append(header.getText());
            else sb.append(c.getClass().getSimpleName());
            sb.append('\n');
        }
        return sb.toString();
    }

    @Test
    public void t1_launchAndRender() {
        seed();
        MainActivity act = Robolectric.buildActivity(MainActivity.class).setup().get();
        assertNotNull(act);
        assertNotNull("摘要控件存在", act.findViewById(R.id.tv_summary));
        System.out.println("  摘要: " + ((TextView) v(act, R.id.tv_summary)).getText());
        LinearLayout list = v(act, R.id.list);
        assertTrue("列表应有内容", list.getChildCount() > 0);
        System.out.println("列表结构:\n" + dump(list));

        View card = findProviderCard(list);
        assertNotNull("应有网关卡片", card);
        System.out.println("  首张卡片: " + ((TextView) card.findViewById(R.id.tv_name)).getText()
                + " 可用=" + ((TextView) card.findViewById(R.id.tv_stat_ok)).getText()
                + ((TextView) card.findViewById(R.id.tv_stat_total)).getText());
    }

    @Test
    public void t2_tabSwitchKeysModels() {
        seed();
        MainActivity act = Robolectric.buildActivity(MainActivity.class).setup().get();
        LinearLayout list = v(act, R.id.list);
        View card = findProviderCard(list);
        assertNotNull(card);

        // 展开卡片（密钥视图）
        card.findViewById(R.id.head).performClick();
        Robolectric.flushForegroundThreadScheduler();
        list = v(act, R.id.list);
        View body = null;
        for (int i = 0; i < list.getChildCount(); i++) {
            View b = list.getChildAt(i).findViewById(R.id.body);
            if (b != null && b.getVisibility() == View.VISIBLE) { body = b; break; }
        }
        assertNotNull("展开后应显示 body", body);
        System.out.println("  密钥视图 body 子项=" + ((LinearLayout) body).getChildCount());
        assertTrue("密钥行应出现", ((LinearLayout) body).getChildCount() >= 3);

        // 切到「模型」页（底部导航）
        v(act, R.id.nav_models).performClick();
        Robolectric.flushForegroundThreadScheduler();
        list = v(act, R.id.list);
        body = null;
        for (int i = 0; i < list.getChildCount(); i++) {
            View b = list.getChildAt(i).findViewById(R.id.body);
            if (b != null && b.getVisibility() == View.VISIBLE) { body = b; break; }
        }
        assertNotNull("模型视图 body 应存在", body);
        boolean hasModelRow = false;
        for (int i = 0; i < ((LinearLayout) body).getChildCount(); i++) {
            if (((LinearLayout) body).getChildAt(i).findViewById(R.id.tv_model) != null) hasModelRow = true;
        }
        assertTrue("切换到模型视图后应出现模型行", hasModelRow);
        System.out.println("  模型视图 OK, body 子项=" + ((LinearLayout) body).getChildCount());
    }

    @Test
    public void t3_filters() {
        seed();
        MainActivity act = Robolectric.buildActivity(MainActivity.class).setup().get();
        int[] chips = {R.id.chip_all, R.id.chip_ok, R.id.chip_warn, R.id.chip_bad, R.id.chip_untested};
        for (int id : chips) {
            v(act, id).performClick();
            Robolectric.flushForegroundThreadScheduler();
            LinearLayout list = v(act, R.id.list);
            assertTrue("筛选后仍有内容(含页脚)", list.getChildCount() > 0);
            System.out.println("  chip#" + id + " -> 子项 " + list.getChildCount());
        }

    }

    @Test
    public void t4_revealAndSort() {
        seed();
        MainActivity act = Robolectric.buildActivity(MainActivity.class).setup().get();
        v(act, R.id.btn_reveal).performClick();
        Robolectric.flushForegroundThreadScheduler();
        v(act, R.id.chip_all).performClick();
        Robolectric.flushForegroundThreadScheduler();
        LinearLayout list = v(act, R.id.list);
        View card = findProviderCard(list);
        card.findViewById(R.id.head).performClick();
        Robolectric.flushForegroundThreadScheduler();
        list = v(act, R.id.list);
        String full = "";
        for (int i = 0; i < list.getChildCount(); i++) {
            View b = list.getChildAt(i).findViewById(R.id.body);
            if (b == null) continue;
            ViewGroup g = (ViewGroup) b;
            for (int j = 0; j < g.getChildCount(); j++) {
                TextView k = g.getChildAt(j).findViewById(R.id.tv_key);
                if (k != null) { full = k.getText().toString(); break; }
            }
        }
        assertTrue("显示密钥后应为完整 key（含 sk- 且较长）", full.startsWith("sk-") && full.length() > 20);
        System.out.println("  明文密钥: " + full);

        for (int i = 0; i < 3; i++) {
            v(act, R.id.btn_sort).performClick();
            Robolectric.flushForegroundThreadScheduler();
            System.out.println("  排序 " + (i + 1) + " -> toast: " + ShadowToast.getTextOfLatestToast());
        }
    }

    /** 底部导航必须是页面切换：密钥 / 模型 / 导出 / 设置 都要有自己的内容 */
    @Test
    public void t12_bottomNavPages() {
        seed();
        MainActivity act = Robolectric.buildActivity(MainActivity.class).setup().get();
        TextView title = act.findViewById(R.id.tv_title);
        assertNotNull(title);
        org.junit.Assert.assertEquals("密钥", title.getText().toString());

        // 模型页：整页只有模型视图
        act.findViewById(R.id.nav_models).performClick();
        Robolectric.flushForegroundThreadScheduler();
        org.junit.Assert.assertEquals("模型", title.getText().toString());
        assertTrue("模型页应有内容", ((LinearLayout) act.findViewById(R.id.list)).getChildCount() > 0);
        assertTrue("模型页不应显示密钥状态筛选",
                act.findViewById(R.id.filter_row).getVisibility() != View.VISIBLE);

        // 导出页
        act.findViewById(R.id.nav_export).performClick();
        Robolectric.flushForegroundThreadScheduler();
        org.junit.Assert.assertEquals("导出", title.getText().toString());
        assertTrue("导出页应隐藏筛选行",
                act.findViewById(R.id.filter_row).getVisibility() != View.VISIBLE);
        assertTrue("导出页不应显示 FAB", act.findViewById(R.id.fab).getVisibility() != View.VISIBLE);
        LinearLayout list = act.findViewById(R.id.list);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.getChildCount(); i++) sb.append(list.getChildAt(i).getClass().getSimpleName()).append(' ');
        System.out.println("  导出页节点: " + sb);

        // 设置页
        act.findViewById(R.id.nav_settings).performClick();
        Robolectric.flushForegroundThreadScheduler();
        org.junit.Assert.assertEquals("设置", title.getText().toString());
        assertNotNull("设置页应有开关行", act.findViewById(R.id.list));

        // 回到密钥页
        act.findViewById(R.id.nav_keys).performClick();
        Robolectric.flushForegroundThreadScheduler();
        org.junit.Assert.assertEquals("密钥", title.getText().toString());
        assertTrue("回到密钥页应显示筛选行",
                act.findViewById(R.id.filter_row).getVisibility() == View.VISIBLE);
        assertTrue("回到密钥页应显示 FAB",
                act.findViewById(R.id.fab).getVisibility() == View.VISIBLE);
    }

    @Test
    public void t5_emptyState() {
        App.store.providers.clear();
        App.store.keys.clear();
        App.store.models.clear();
        MainActivity act = Robolectric.buildActivity(MainActivity.class).setup().get();
        LinearLayout list = v(act, R.id.list);
        assertTrue("空状态应有提示", list.getChildCount() > 0);
        assertNotNull("空状态应显示引导", list.getChildAt(0));
        System.out.println("  空状态节点=" + list.getChildCount());
    }
}
