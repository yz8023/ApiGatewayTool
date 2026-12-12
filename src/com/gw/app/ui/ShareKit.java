package com.gw.app.ui;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;

/** 分享 / 接收文本 */
public class ShareKit {

    public static File writeTemp(Activity a, String text, String name) {
        try {
            File dir = new File(a.getCacheDir(), "share");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, name);
            FileOutputStream out = new FileOutputStream(f);
            out.write(text.getBytes("UTF-8"));
            out.flush();
            out.close();
            return f;
        } catch (Exception e) {
            return null;
        }
    }

    public static void shareText(Activity a, String text, String filename) {
        try {
            if (filename != null && filename.endsWith(".json")) {
                File f = writeTemp(a, text, filename);
                if (f != null) {
                    Uri uri = Uri.parse("content://com.gw.app.file/" + Uri.encode(f.getAbsolutePath()));
                    // 简单起见：同时复制到剪贴板并分享文本
                    U.copy(a, text, "内容较大，已复制到剪贴板");
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType("text/plain");
                    i.putExtra(Intent.EXTRA_TEXT, text);
                    a.startActivity(Intent.createChooser(i, "分享导出内容"));
                    return;
                }
            }
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, text);
            a.startActivity(Intent.createChooser(i, "分享导出内容"));
        } catch (Exception e) {
            U.copy(a, text, "已复制到剪贴板");
        }
    }
}
