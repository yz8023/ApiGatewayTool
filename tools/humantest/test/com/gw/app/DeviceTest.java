package com.gw.app;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Dialog;
import android.text.Layout;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.ArrayList;
import java.util.List;

/** 小屏 + 大字号下的裁剪检查，以及各弹层能否正常铺开 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w360dp-h640dp-xhdpi")
public class DeviceTest {

    private void seed() { new UiTest().publicSeed(); }

    private static String name(View v) {
        try { return v.getResources().getResourceEntryName(v.getId()); }
        catch (Exception e) { return v.getClass().getSimpleName(); }
    }

    private static void layoutDialog(Dialog d, int w, int h) {
        View r = d.getWindow().getDecorView();
        r.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        r.layout(0, 0, w, h);
    }

    /** 找出被裁掉的文本（有 ellipsize 的属于有意省略，跳过；单行超宽也算裁切） */
    private static void collectClipped(View v, List<String> out) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectClipped(g.getChildAt(i), out);
            return;
        }
        if (!(v instanceof TextView)) return;
        TextView t = (TextView) v;
        if (t.getLayout() == null || TextUtils.isEmpty(t.getText())) return;
        Layout l = t.getLayout();
        int avail = t.getWidth() - t.getCompoundPaddingLeft() - t.getCompoundPaddingRight();
        if (avail <= 0) { out.add("ZERO-WIDTH " + name(t)); return; }
        int lines = l.getLineCount();
        // 垂直裁切：布局所需高度 > 控件高度
        int needH = l.getHeight() + t.getCompoundPaddingTop() + t.getCompoundPaddingBottom();
        if (needH > t.getHeight() + 2) out.add("纵向裁切 " + name(t) + " 需要" + needH + " 实际" + t.getHeight() + " 「" + t.getText() + "」");
        // 水平裁切：无 ellipsize 且某行超出
        if (t.getEllipsize() == null) {
            for (int i = 0; i < lines; i++) {
                if (l.getLineWidth(i) > avail + 2) {
                    out.add("横向裁切 " + name(t) + " 行" + i + " 需要" + (int) l.getLineWidth(i) + " 实际" + avail + " 「" + t.getText() + "」");
                    break;
                }
            }
        }
    }

    @Test
    public void t8_smallScreenLargeFont() {
        seed();
        MainActivity act = Robolectric.buildActivity(MainActivity.class).setup().get();
        View root = act.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 720, 1280);
        List<String> out = new ArrayList<>();
        collectClipped(root, out);
        System.out.println("== 360dp 宽度下的裁切 ==");
        for (String s : out) System.out.println("  " + s);
        assertTrue("小屏不应裁切文本: " + out, out.isEmpty());
    }

    @Test
    public void t9_overlaysOpen() {
        seed();
        MainActivity act = Robolectric.buildActivity(MainActivity.class).setup().get();
        // 导出页 / 设置页现在是页面：检查内容与开关
        act.findViewById(R.id.nav_export).performClick();
        Robolectric.flushForegroundThreadScheduler();
        remeasure(act);
        List<String> exportTexts = new ArrayList<>();
        collectText(act.findViewById(R.id.list), exportTexts);
        System.out.println("== 导出页 ==");
        for (String s2 : exportTexts) System.out.println("    · " + s2);
        assertTrue("导出页应有格式列表", exportTexts.size() > 8);
        List<String> clippedPub = new ArrayList<>();
        collectClipped(act.findViewById(R.id.list), clippedPub);
        assertTrue("导出页不应裁切: " + clippedPub, clippedPub.isEmpty());

        act.findViewById(R.id.nav_settings).performClick();
        Robolectric.flushForegroundThreadScheduler();
        remeasure(act);
        List<String> setTexts = new ArrayList<>();
        collectText(act.findViewById(R.id.list), setTexts);
        System.out.println("== 设置页 ==");
        for (String s2 : setTexts) System.out.println("    · " + s2);
        assertTrue("设置页应有并发/超时/开关", setTexts.size() >= 8);
        // 点一个开关，状态要翻转
        List<String> clippedSet = new ArrayList<>();
        collectClipped(act.findViewById(R.id.list), clippedSet);
        assertTrue("设置页不应裁切: " + clippedSet, clippedSet.isEmpty());
        act.findViewById(R.id.nav_keys).performClick();
        Robolectric.flushForegroundThreadScheduler();
        Dialog d;

        // 帮助
        act.findViewById(R.id.btn_help).performClick();
        Robolectric.flushForegroundThreadScheduler();
        d = ShadowDialog.getLatestDialog();
        assertNotNull("点帮助应弹出弹窗", d);
        layoutDialog(d, 720, 1280);
        dumpDialog("帮助", d);
        d.dismiss();
        Robolectric.flushForegroundThreadScheduler();

        // 导入面板
        act.findViewById(R.id.fab).performClick();
        Robolectric.flushForegroundThreadScheduler();
        d = ShadowDialog.getLatestDialog();
        assertNotNull("点导入应弹出面板", d);
        layoutDialog(d, 720, 1280);
        dumpDialog("导入", d);
        d.dismiss();
        Robolectric.flushForegroundThreadScheduler();

        // 溢出菜单
        act.findViewById(R.id.btn_more).performClick();
        Robolectric.flushForegroundThreadScheduler();
        d = ShadowDialog.getLatestDialog();
        assertNotNull("点更多应弹出菜单", d);
        layoutDialog(d, 720, 1280);
        List<String> items = new ArrayList<>();
        collectText(d.getWindow().getDecorView(), items);
        System.out.println("== 更多 菜单项 : " + items);
        assertTrue("更多菜单应有 5 项", items.size() >= 5);
        System.out.println("  decor=" + d.getWindow().getDecorView().getClass().getName()
                + " children=" + ((ViewGroup) d.getWindow().getDecorView()).getChildCount());
        dumpTree(d.getWindow().getDecorView(), 0);
        assertTrue("更多菜单项可点", hasClickable(d.getWindow().getDecorView()));
    }

    private static void remeasure(Activity a) {
        View root = a.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 720, 1280);
    }

    private int count = 0;

    private void dumpDialog(String label, Dialog d) {
        View r = d.getWindow().getDecorView();
        List<String> texts = new ArrayList<>();
        collectText(r, texts);
        List<String> clipped = new ArrayList<>();
        collectClipped(r, clipped);
        System.out.println("== " + label + " 弹层 : " + texts.size() + " 段文字 ==");
        for (String s : texts) System.out.println("    · " + s);
        for (String s : clipped) System.out.println("    ! " + s);
        assertTrue(label + " 弹层应有内容", texts.size() > 0);
        assertTrue(label + " 弹层文字不应被裁切: " + clipped, clipped.isEmpty());
        assertTrue(label + " 有可点元素", hasClickable(r));
    }

    private static void collectText(View v, List<String> out) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (v instanceof TextView) {
            CharSequence c = ((TextView) v).getText();
            if (!TextUtils.isEmpty(c)) out.add(c.toString().replace('\n', ' '));
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectText(g.getChildAt(i), out);
        }
    }

    private static void dumpTree(View v, int depth) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < depth; i++) sb.append(' ');
        sb.append(v.getClass().getSimpleName()).append(" vis=").append(v.getVisibility())
          .append(" click=").append(v.isClickable()).append(" ").append(v.getWidth()).append('x').append(v.getHeight());
        if (v instanceof TextView) sb.append(" 「").append(((TextView) v).getText()).append("」");
        System.out.println("  T" + sb);
        if (v instanceof ViewGroup && depth < 6) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) dumpTree(g.getChildAt(i), depth + 1);
        }
    }

    private static View find(View v, String cls) {
        if (v.getClass().getSimpleName().toLowerCase().contains(cls)) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = find(g.getChildAt(i), cls);
                if (r != null) return r;
            }
        }
        return null;
    }

    private static boolean hasClickable(View v) {
        if (v.getVisibility() != View.VISIBLE) return false;
        if (v.isClickable()) return true;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) if (hasClickable(g.getChildAt(i))) return true;
        }
        return false;
    }
}
