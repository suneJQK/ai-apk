package com.sunejqk.automacro;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Cấu hình Auto Roll + danh sách tướng đã chọn. */
public final class AutoRollPrefs {
    /** Id đặc biệt để màn hình Auto Roll nhận lại toạ độ vừa pick. */
    public static final String TARGET = "__autoroll__";

    private static final String PREFS = "autoroll";
    private static final String K_SELECTED = "selected";
    private static final String K_CUSTOM = "custom";
    private static final String K_REFRESH_X = "refresh_x";
    private static final String K_REFRESH_Y = "refresh_y";
    private static final String K_MAX_ROLLS = "max_rolls";
    private static final String K_REFRESH_DELAY = "refresh_delay";
    private static final String K_BUY_DELAY = "buy_delay";
    private static final String K_STOP_AFTER_BUY = "stop_after_buy";
    private static final String K_SCAN_TOP = "scan_top";
    private static final String K_SCAN_BOTTOM = "scan_bottom";

    private AutoRollPrefs() {
    }

    private static SharedPreferences p(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static Set<String> selected(Context ctx) {
        return new HashSet<>(p(ctx).getStringSet(K_SELECTED, Collections.emptySet()));
    }

    public static void saveSelected(Context ctx, Set<String> selected) {
        p(ctx).edit().putStringSet(K_SELECTED, new HashSet<>(selected)).apply();
    }

    public static Set<String> custom(Context ctx) {
        return new HashSet<>(p(ctx).getStringSet(K_CUSTOM, Collections.emptySet()));
    }

    public static void saveCustom(Context ctx, Set<String> custom) {
        p(ctx).edit().putStringSet(K_CUSTOM, new HashSet<>(custom)).apply();
    }

    public static List<String> allChampions(Context ctx) {
        java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>(ChampionData.DEFAULTS);
        all.addAll(custom(ctx));
        List<String> out = new ArrayList<>(all);
        Collections.sort(out, String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    public static float refreshX(Context ctx) {
        return p(ctx).getFloat(K_REFRESH_X, 0.86f);
    }

    public static float refreshY(Context ctx) {
        return p(ctx).getFloat(K_REFRESH_Y, 0.93f);
    }

    public static void saveRefresh(Context ctx, float x, float y) {
        p(ctx).edit().putFloat(K_REFRESH_X, MacroAction.clamp01(x))
                .putFloat(K_REFRESH_Y, MacroAction.clamp01(y)).apply();
    }

    public static int maxRolls(Context ctx) {
        return p(ctx).getInt(K_MAX_ROLLS, 0);
    }

    public static long refreshDelay(Context ctx) {
        return p(ctx).getLong(K_REFRESH_DELAY, 700);
    }

    public static long buyDelay(Context ctx) {
        return p(ctx).getLong(K_BUY_DELAY, 350);
    }

    public static boolean stopAfterBuy(Context ctx) {
        return p(ctx).getBoolean(K_STOP_AFTER_BUY, true);
    }

    public static float scanTop(Context ctx) {
        return p(ctx).getFloat(K_SCAN_TOP, 0.62f);
    }

    public static float scanBottom(Context ctx) {
        return p(ctx).getFloat(K_SCAN_BOTTOM, 0.90f);
    }

    public static void saveConfig(Context ctx, int maxRolls, long refreshDelay,
                                  long buyDelay, boolean stopAfterBuy,
                                  float scanTop, float scanBottom) {
        p(ctx).edit()
                .putInt(K_MAX_ROLLS, Math.max(0, maxRolls))
                .putLong(K_REFRESH_DELAY, Math.max(0, refreshDelay))
                .putLong(K_BUY_DELAY, Math.max(0, buyDelay))
                .putBoolean(K_STOP_AFTER_BUY, stopAfterBuy)
                .putFloat(K_SCAN_TOP, MacroAction.clamp01(scanTop))
                .putFloat(K_SCAN_BOTTOM, MacroAction.clamp01(scanBottom))
                .apply();
    }

    /** Chuẩn hoá để so khớp OCR: bỏ dấu cách, dấu nháy, ký tự đặc biệt. */
    public static String normalize(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.US).replaceAll("[^a-z0-9]", "");
    }
}