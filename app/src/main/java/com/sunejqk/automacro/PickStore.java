package com.sunejqk.automacro;

import android.content.Context;
import android.content.SharedPreferences;

/** Toạ độ vừa chọn trên màn hình + đích đang chờ áp dụng trong trình sửa macro. */
public final class PickStore {
    private static final String PREFS = "picks";
    private static final String K_X = "last_x";
    private static final String K_Y = "last_y";
    private static final String K_W = "last_w";
    private static final String K_H = "last_h";
    private static final String K_TIME = "last_time";

    private static final String P_SET = "pending_set";
    private static final String P_MACRO = "pending_macro";
    private static final String P_INDEX = "pending_index";
    private static final String P_FIELD = "pending_field";
    private static final String P_TIME = "pending_time";
    private static final String P_ORIGIN = "pending_origin";

    public static final String ORIGIN_EDITOR = "editor";
    public static final String ORIGIN_CONTROLLER = "controller";

    private PickStore() {
    }

    private static SharedPreferences p(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static void saveResult(Context ctx, float x, float y, int w, int h) {
        p(ctx).edit()
                .putFloat(K_X, MacroAction.clamp01(x))
                .putFloat(K_Y, MacroAction.clamp01(y))
                .putInt(K_W, w)
                .putInt(K_H, h)
                .putLong(K_TIME, System.currentTimeMillis())
                .apply();
    }

    public static boolean hasLast(Context ctx) {
        return p(ctx).contains(K_TIME);
    }

    public static float lastX(Context ctx) {
        return p(ctx).getFloat(K_X, 0.5f);
    }

    public static float lastY(Context ctx) {
        return p(ctx).getFloat(K_Y, 0.5f);
    }

    public static int lastW(Context ctx) {
        return p(ctx).getInt(K_W, 0);
    }

    public static int lastH(Context ctx) {
        return p(ctx).getInt(K_H, 0);
    }

    public static long lastTime(Context ctx) {
        return p(ctx).getLong(K_TIME, 0);
    }

    public static void setPending(Context ctx, String macroId, int actionIndex,
                                  String field, String origin) {
        p(ctx).edit()
                .putBoolean(P_SET, true)
                .putString(P_MACRO, macroId)
                .putInt(P_INDEX, actionIndex)
                .putString(P_FIELD, field)
                .putString(P_ORIGIN, origin)
                .putLong(P_TIME, System.currentTimeMillis())
                .apply();
    }

    public static boolean hasPending(Context ctx) {
        return p(ctx).getBoolean(P_SET, false);
    }

    public static String pendingMacro(Context ctx) {
        return p(ctx).getString(P_MACRO, "");
    }

    public static int pendingIndex(Context ctx) {
        return p(ctx).getInt(P_INDEX, -1);
    }

    public static String pendingField(Context ctx) {
        return p(ctx).getString(P_FIELD, "xy");
    }

    public static String pendingOrigin(Context ctx) {
        return p(ctx).getString(P_ORIGIN, ORIGIN_EDITOR);
    }

    public static long pendingTime(Context ctx) {
        return p(ctx).getLong(P_TIME, 0);
    }

    public static void clearPending(Context ctx) {
        p(ctx).edit().putBoolean(P_SET, false).apply();
    }
}