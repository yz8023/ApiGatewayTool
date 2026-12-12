package com.gw.app;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

import java.io.FileOutputStream;
import java.io.File;
import android.app.Dialog;
import android.widget.TextView;

/** 真的把界面画成 PNG，肉眼检查 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w411dp-h891dp-xxhdpi")
public class ShotTest {

    private void seed() { new UiTest().publicSeed(); }

    private static void shot(Activity a, String file) throws Exception {
        View root = a.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 1080, 2340);
        Bitmap b = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        root.draw(c);
        File f = new File("/home/user/humantest/shots/" + file);
        f.getParentFile().mkdirs();
        try (FileOutputStream o = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
        System.out.println("  saved " + f + " " + f.length() + " bytes");
    }

    private static void shotDialog(android.app.Dialog d, String file) throws Exception {
        View r = d.getWindow().getDecorView();
        r.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY));
        r.layout(0, 0, 1080, 2340);
        Bitmap b = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888);
        r.draw(new Canvas(b));
        File f = new File("/home/user/humantest/shots/" + file);
        f.getParentFile().mkdirs();
        try (FileOutputStream o = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
        System.out.println("  saved " + f + " " + f.length() + " bytes");
    }

    @Test
    public void t11_moreShots() throws Exception {
        seed();
        MainActivity act = Robolectric.buildActivity(MainActivity.class).setup().get();
        act.findViewById(R.id.nav_settings).performClick();
        Robolectric.flushForegroundThreadScheduler();
        android.app.Dialog d = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        if (d != null) { shotDialog(d, "05_settings.png"); d.dismiss(); }
        Robolectric.flushForegroundThreadScheduler();
        act.findViewById(R.id.fab).performClick();
        Robolectric.flushForegroundThreadScheduler();
        d = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        if (d != null) shotDialog(d, "06_import.png");
    }

    @Test
    public void t10_screenshots() throws Exception {
        seed();
        MainActivity act = Robolectric.buildActivity(MainActivity.class).setup().get();
        shot(act, "01_keys.png");

        View list = act.findViewById(R.id.list);
        View card = null;
        for (int i = 0; i < ((android.view.ViewGroup) list).getChildCount(); i++) {
            if (((android.view.ViewGroup) list).getChildAt(i).findViewById(R.id.head) != null) {
                card = ((android.view.ViewGroup) list).getChildAt(i); break;
            }
        }
        card.findViewById(R.id.head).performClick();
        Robolectric.flushForegroundThreadScheduler();
        shot(act, "02_keys_expanded.png");
        card.findViewById(R.id.head).performClick();   // 收起
        Robolectric.flushForegroundThreadScheduler();

        act.findViewById(R.id.nav_models).performClick();
        Robolectric.flushForegroundThreadScheduler();
        shot(act, "03_page_models.png");

        act.findViewById(R.id.nav_export).performClick();
        Robolectric.flushForegroundThreadScheduler();
        shot(act, "04_page_export.png");

        act.findViewById(R.id.nav_settings).performClick();
        Robolectric.flushForegroundThreadScheduler();
        shot(act, "05_page_settings.png");

        act.findViewById(R.id.nav_keys).performClick();
        Robolectric.flushForegroundThreadScheduler();

        // 导入底部弹层
        act.findViewById(R.id.fab).performClick();
        Robolectric.flushForegroundThreadScheduler();
        Dialog d = ShadowDialog.getLatestDialog();
        if (d != null) { shot(d, "06_sheet_import.png"); d.dismiss(); }
        Robolectric.flushForegroundThreadScheduler();

        // 网关行菜单（底部弹层）
        list = act.findViewById(R.id.list);
        View card2 = null;
        for (int i = 0; i < ((android.view.ViewGroup) list).getChildCount(); i++) {
            if (((android.view.ViewGroup) list).getChildAt(i).findViewById(R.id.head) != null) {
                card2 = ((android.view.ViewGroup) list).getChildAt(i); break;
            }
        }
        card2.findViewById(R.id.btn_more).performClick();
        Robolectric.flushForegroundThreadScheduler();
        d = ShadowDialog.getLatestDialog();
        if (d != null) { shot(d, "07_sheet_menu.png"); d.dismiss(); }
        Robolectric.flushForegroundThreadScheduler();

        // 删除确认对话框
        card2.findViewById(R.id.btn_more).performClick();
        Robolectric.flushForegroundThreadScheduler();
        Dialog menu = ShadowDialog.getLatestDialog();
        ViewGroup menuRoot = (ViewGroup) ((ViewGroup) menu.getWindow().getDecorView()).getChildAt(0);
        // 找到「删除网关」行并点击
        View target = clickableAncestor(findText(menu.getWindow().getDecorView(), "删除网关"));
        if (target != null) {
            target.performClick();
            Robolectric.flushForegroundThreadScheduler();
            Dialog confirm = ShadowDialog.getLatestDialog();
            if (confirm != null && confirm != menu) shot(confirm, "08_dialog_confirm.png");
        }
        Robolectric.flushForegroundThreadScheduler();

        // 设置页开关：点一下（打开→关闭），再点回来，各拍一张对比
        act.findViewById(R.id.nav_settings).performClick();
        Robolectric.flushForegroundThreadScheduler();
        View swRow = null;
        View sw = findById(act.findViewById(R.id.list), R.id.sw);
        if (sw != null) {
            swRow = sw;
            while (swRow != null && !swRow.isClickable()) swRow = (View) swRow.getParent();
        }
        if (swRow != null) {
            shot(act, "10_settings_switch_on.png");
            swRow.performClick();
            Robolectric.flushForegroundThreadScheduler();
            shot(act, "11_settings_switch_off.png");
            swRow.performClick();
            Robolectric.flushForegroundThreadScheduler();
        }

        // 设置页的编号选择弹层
        act.findViewById(R.id.nav_settings).performClick();
        Robolectric.flushForegroundThreadScheduler();
        View timeout = clickableAncestor(findText(act.findViewById(R.id.list), "超时时间"));
        if (timeout != null) {
            timeout.performClick();
            Robolectric.flushForegroundThreadScheduler();
            Dialog pick = ShadowDialog.getLatestDialog();
            if (pick != null) { shot(pick, "09_sheet_choice.png"); pick.dismiss(); }
        }
    }

    private static View findById(View v, int id) {
        if (v.getId() == id) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = findById(g.getChildAt(i), id);
                if (r != null) return r;
            }
        }
        return null;
    }

    private static View clickableAncestor(View v) {
        while (v != null && !v.isClickable()) {
            if (!(v.getParent() instanceof View)) return null;
            v = (View) v.getParent();
        }
        return v;
    }

    private static View findText(View v, String text) {
        if (v instanceof TextView && text.contentEquals(((TextView) v).getText())) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = findText(g.getChildAt(i), text);
                if (r != null) return r;
            }
        }
        return null;
    }

    private static void shot(Dialog d, String file) throws Exception {
        View r = d.getWindow().getDecorView();
        r.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY));
        r.layout(0, 0, 1080, 2340);
        Bitmap b = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(0xAA000000);
        r.draw(c);
        java.io.File f = new java.io.File("/home/user/humantest/shots/" + file);
        f.getParentFile().mkdirs();
        try (FileOutputStream o = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
        System.out.println("  saved " + f + " " + f.length() + " bytes");
    }
}
