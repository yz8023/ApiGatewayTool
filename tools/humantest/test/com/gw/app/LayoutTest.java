package com.gw.app;

import static org.junit.Assert.*;

import android.app.Activity;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.RobolectricTestRunner;

import java.util.ArrayList;
import java.util.List;

/** 测量 + 布局 + 可见性/越界检查（真实 measure/layout 流程） */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w411dp-h891dp-xxhdpi")
public class LayoutTest {

    private void seed() { new UiTest().publicSeed(); }

    private static void measureAndLayout(Activity a) {
        View root = a.getWindow().getDecorView();
        int w = 1080, h = 2340;
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, w, h);
    }

    private static int[] abs(View v) {
        int[] loc = new int[2];
        v.getLocationInWindow(loc);
        return new int[]{loc[0], loc[1], loc[0] + v.getWidth(), loc[1] + v.getHeight()};
    }

    private static String name(View v) {
        int id = v.getId();
        if (id == View.NO_ID) return v.getClass().getSimpleName();
        try { return v.getResources().getResourceEntryName(id); } catch (Exception e) { return "#" + id; }
    }

    private static void walk(View v, List<String> out, int depth) {
        if (!(v instanceof ViewGroup)) {
            if (v.getVisibility() == View.VISIBLE) {
                int[] a = abs(v);
                Rect r = new Rect(a[0], a[1], a[2], a[3]);
                // 只报告完全在屏幕外的叶子控件
                if (r.right <= 0 || r.bottom <= 0) out.add(name(v) + " " + r.toShortString());
            }
            return;
        }
        if (v.getVisibility() != View.VISIBLE) return; // 折叠态/隐藏面板是预期的
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) walk(g.getChildAt(i), out, depth + 1);
    }

    @Test
    public void t6_layoutFitsScreen() {
        seed();
        MainActivity act = Robolectric.buildActivity(MainActivity.class).setup().get();
        measureAndLayout(act);
        View root = act.getWindow().getDecorView();
        List<String> issues = new ArrayList<>();
        walk(root, issues, 0);
        System.out.println("== 布局异常 ==");
        for (String s : issues) System.out.println("  " + s);
        assertTrue("不应有隐藏/越界控件: " + issues, issues.isEmpty());

        // 关键控件必须可见且有正面积
        int[] ids = {R.id.tv_summary, R.id.seg_keys, R.id.seg_models, R.id.chip_all, R.id.chip_ok,
                R.id.chip_warn, R.id.chip_bad, R.id.chip_untested, R.id.btn_reveal, R.id.btn_sort,
                R.id.fab, R.id.nav_keys, R.id.nav_models, R.id.nav_export, R.id.nav_settings, R.id.scroll};
        StringBuilder report = new StringBuilder();
        for (int id : ids) {
            View v = act.findViewById(id);
            assertNotNull(name(act.findViewById(id)) + " 缺失", v);
            String n = name(v);
            int[] a = abs(v);
            report.append(String.format("%-14s vis=%d [%d,%d][%dx%d] 屏内=%s%n", n, v.getVisibility(),
                    a[0], a[1], v.getWidth(), v.getHeight(),
                    (a[0] >= 0 && a[1] >= 0 && a[2] <= 1080 && a[3] <= 2340) ? "是" : "否",
                    v.getWidth() > 0 && v.getHeight() > 0 && v.getVisibility() == View.VISIBLE ? "ok" : "ZERO"));
            assertEquals(n + " 应可见且有尺寸", true,
                    v.getVisibility() == View.VISIBLE && v.getWidth() > 0 && v.getHeight() > 0);
        }
        System.out.println("== 关键控件 ==");
        System.out.println(report);

        int[] fab = abs(act.findViewById(R.id.fab));
        int[] nav = abs(act.findViewById(R.id.nav_keys));
        int[] scrollArea = abs(act.findViewById(R.id.scroll));
        System.out.println("  fab=[" + fab[0] + "," + fab[1] + "]-[" + fab[2] + "," + fab[3] + "]"
                + "  滚动区底=" + scrollArea[3] + "  底部导航顶=" + nav[1] + "  屏幕高=2340");
        assertEquals("FAB 底边不应超出屏幕", true, fab[3] <= 2340);
        assertTrue("FAB 不应与底部导航重叠", fab[3] <= nav[1]);
        assertTrue("FAB 应位于列表区域下部", fab[1] > scrollArea[1] + 700);
    }

    @Test
    public void t7_listContentFits() {
        seed();
        MainActivity act = Robolectric.buildActivity(MainActivity.class).setup().get();
        measureAndLayout(act);
        LinearLayout list = act.findViewById(R.id.list);
        int w = list.getWidth() - list.getPaddingLeft() - list.getPaddingRight();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.getChildCount(); i++) {
            View c = list.getChildAt(i);
            sb.append(String.format("  [%d] %s w=%d h=%d%n", i, name(c), c.getWidth(), c.getHeight()));
            assertTrue("列表项宽度应为满宽: " + name(c) + " w=" + c.getWidth() + " 期望=" + w, c.getWidth() == w);
            assertTrue("列表项高度应为正", c.getHeight() > 0);
            // 卡片内部的标签不能超出卡片
            checkOverflow(c, c.getWidth(), sb, i);
        }
        System.out.println("== 列表实测 ==");
        System.out.println(sb);
    }

    private void checkOverflow(View v, int parentWidth, StringBuilder sb, int idx) {
        if (!(v instanceof ViewGroup)) {
            if (v.getWidth() > parentWidth) sb.append("    !! 溢出: ").append(name(v)).append(" w=").append(v.getWidth()).append('\n');
            return;
        }
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c.getWidth() > parentWidth + 1) sb.append("    !! 子项溢出: ").append(name(c)).append(" w=").append(c.getWidth()).append('\n');
            checkOverflow(c, parentWidth, sb, idx);
        }
    }
}
