package com.gw.app;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.FileOutputStream;
import java.io.File;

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

        act.findViewById(R.id.list).post(() -> {});
        View list = act.findViewById(R.id.list);
        // 展开第一张卡片
        View card = null;
        for (int i = 0; i < ((android.view.ViewGroup) list).getChildCount(); i++) {
            if (((android.view.ViewGroup) list).getChildAt(i).findViewById(R.id.head) != null) {
                card = ((android.view.ViewGroup) list).getChildAt(i); break;
            }
        }
        card.findViewById(R.id.head).performClick();
        org.robolectric.Robolectric.flushForegroundThreadScheduler();
        shot(act, "02_keys_expanded.png");

        act.findViewById(R.id.seg_models).performClick();
        org.robolectric.Robolectric.flushForegroundThreadScheduler();
        shot(act, "03_models.png");

        act.findViewById(R.id.nav_export).performClick();
        org.robolectric.Robolectric.flushForegroundThreadScheduler();
        android.app.Dialog d = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        if (d != null) {
            View r = d.getWindow().getDecorView();
            r.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY));
            r.layout(0, 0, 1080, 2340);
            Bitmap b = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888);
            r.draw(new Canvas(b));
            try (FileOutputStream o = new FileOutputStream(new File("/home/user/humantest/shots/04_export.png"))) {
                b.compress(Bitmap.CompressFormat.PNG, 100, o);
            }
        }
    }
}
