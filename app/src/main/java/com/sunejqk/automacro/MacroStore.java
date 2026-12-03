package com.sunejqk.automacro;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Lưu mỗi macro thành một file JSON trong bộ nhớ riêng của app. */
public final class MacroStore {
    private static final String DIR = "macros";

    private MacroStore() {
    }

    private static File dir(Context ctx) {
        File d = new File(ctx.getFilesDir(), DIR);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static File file(Context ctx, String id) {
        String safe = id.replaceAll("[^A-Za-z0-9_-]", "_");
        return new File(dir(ctx), safe + ".json");
    }

    public static List<Macro> list(Context ctx) {
        List<Macro> out = new ArrayList<>();
        File[] files = dir(ctx).listFiles();
        if (files != null) {
            for (File f : files) {
                if (!f.getName().endsWith(".json")) continue;
                Macro m = read(f);
                if (m != null) out.add(m);
            }
        }
        Collections.sort(out, Comparator.comparingLong((Macro m) -> m.updatedAt).reversed());
        return out;
    }

    public static Macro load(Context ctx, String id) {
        if (id == null) return null;
        return read(file(ctx, id));
    }

    private static Macro read(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] data = new byte[(int) f.length()];
            int off = 0;
            while (off < data.length) {
                int n = in.read(data, off, data.length - off);
                if (n < 0) break;
                off += n;
            }
            return Macro.fromJson(new JSONObject(new String(data, StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return null;
        }
    }

    public static void save(Context ctx, Macro m) {
        m.updatedAt = System.currentTimeMillis();
        try {
            File tmp = new File(dir(ctx), "tmp.json");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(m.toJson().toString(2).getBytes(StandardCharsets.UTF_8));
            }
            File target = file(ctx, m.id);
            if (!tmp.renameTo(target)) {
                try (FileOutputStream out = new FileOutputStream(target)) {
                    out.write(m.toJson().toString(2).getBytes(StandardCharsets.UTF_8));
                }
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        } catch (Exception ignored) {
        }
    }

    public static void delete(Context ctx, String id) {
        //noinspection ResultOfMethodCallIgnored
        file(ctx, id).delete();
    }

    public static String exportAll(Context ctx) {
        JSONArray arr = new JSONArray();
        try {
            for (Macro m : list(ctx)) arr.put(m.toJson());
            JSONObject root = new JSONObject();
            root.put("app", "AutoMacro");
            root.put("version", 1);
            root.put("macros", arr);
            return root.toString(2);
        } catch (Exception e) {
            return "{\"macros\":[]}";
        }
    }

    /** Trả về số macro nhập được. */
    public static int importJson(Context ctx, String json) {
        int count = 0;
        try {
            JSONObject root = new JSONObject(json);
            JSONArray arr = root.optJSONArray("macros");
            if (arr == null) {
                // Cho phép nhập trực tiếp một macro đơn.
                if (root.has("actions")) arr = new JSONArray().put(root);
            }
            if (arr == null) return 0;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Macro m = Macro.fromJson(o);
                m.id = java.util.UUID.randomUUID().toString();
                m.name = m.name + " (nhập)";
                save(ctx, m);
                count++;
            }
        } catch (Exception ignored) {
        }
        return count;
    }
}