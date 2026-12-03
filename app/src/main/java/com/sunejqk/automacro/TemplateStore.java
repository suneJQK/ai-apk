package com.sunejqk.automacro;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Kho ảnh mẫu: mỗi mẫu là một file PNG trong bộ nhớ riêng của app.
 * Tên file chính là id mẫu, kèm tên hiển thị lưu trong prefs.
 */
public final class TemplateStore {
    private static final String DIR = "templates";

    private TemplateStore() {
    }

    public static File dir(Context ctx) {
        File d = new File(ctx.getFilesDir(), DIR);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static List<String> list(Context ctx) {
        List<String> out = new ArrayList<>();
        File[] files = dir(ctx).listFiles();
        if (files == null) return out;
        for (File f : files) {
            if (f.getName().endsWith(".png")) {
                out.add(f.getName().substring(0, f.getName().length() - 4));
            }
        }
        out.sort(String::compareTo);
        return out;
    }

    public static File file(Context ctx, String id) {
        return new File(dir(ctx), id + ".png");
    }

    public static String label(Context ctx, String id) {
        String s = ctx.getSharedPreferences("templates", Context.MODE_PRIVATE)
                .getString("label_" + id, id);
        return s == null || s.isEmpty() ? id : s;
    }

    public static void setLabel(Context ctx, String id, String label) {
        ctx.getSharedPreferences("templates", Context.MODE_PRIVATE)
                .edit().putString("label_" + id, label).apply();
    }

    public static String save(Context ctx, Bitmap bmp, String label) {
        String id = "tpl" + System.currentTimeMillis();
        File f = file(ctx, id);
        try (OutputStream out = new FileOutputStream(f)) {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (Exception e) {
            return null;
        }
        setLabel(ctx, id, label == null || label.isEmpty() ? "Mẫu " + id.substring(3) : label);
        return id;
    }

    public static Bitmap load(Context ctx, String id) {
        if (id == null || id.isEmpty()) return null;
        File f = file(ctx, id);
        if (!f.exists()) return null;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeFile(f.getAbsolutePath(), o);
    }

    public static void delete(Context ctx, String id) {
        //noinspection ResultOfMethodCallIgnored
        file(ctx, id).delete();
    }

    /** Số mẫu đang có — dùng để hiện trên giao diện. */
    public static int count(Context ctx) {
        return list(ctx).size();
    }
}
