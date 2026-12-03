package com.sunejqk.automacro;

import android.content.Context;
import android.content.SharedPreferences;

/** Trạng thái phím trợ năng nổi và macro chạy gần nhất. */
public final class FloatingMenuPrefs {
    private static final String PREFS = "floating_menu";
    private static final String K_ENABLED = "enabled";
    private static final String K_LAST_MACRO = "last_macro";
    private static final String K_X = "x";
    private static final String K_Y = "y";

    private FloatingMenuPrefs() {
    }

    private static SharedPreferences p(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context ctx) {
        return p(ctx).getBoolean(K_ENABLED, false);
    }

    public static void setEnabled(Context ctx, boolean enabled) {
        p(ctx).edit().putBoolean(K_ENABLED, enabled).apply();
    }

    public static String lastMacroId(Context ctx) {
        return p(ctx).getString(K_LAST_MACRO, "");
    }

    public static void setLastMacroId(Context ctx, String id) {
        p(ctx).edit().putString(K_LAST_MACRO, id == null ? "" : id).apply();
    }

    public static int x(Context ctx) {
        return p(ctx).getInt(K_X, 24);
    }

    public static int y(Context ctx) {
        return p(ctx).getInt(K_Y, 240);
    }

    public static void savePosition(Context ctx, int x, int y) {
        p(ctx).edit().putInt(K_X, x).putInt(K_Y, y).apply();
    }
}