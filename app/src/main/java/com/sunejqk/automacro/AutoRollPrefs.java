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
    private static final String K_SCAN_LEFT = "scan_left";
    private static final String K_SCAN_RIGHT = "scan_right";
    private static final String K_USE_UI_TREE = "use_ui_tree";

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

    /** Nút "Đổi lại" của shop TFT VN: góc phải dưới. */
    public static float refreshX(Context ctx) {
        return p(ctx).getFloat(K_REFRESH_X, 0.930f);
    }

    public static float refreshY(Context ctx) {
        return p(ctx).getFloat(K_REFRESH_Y, 0.746f);
    }

    public static void saveRefresh(Context ctx, float x, float y) {
        p(ctx).edit().putFloat(K_REFRESH_X, MacroAction.clamp01(x))
                .putFloat(K_REFRESH_Y, MacroAction.clamp01(y)).apply();
    }

    public static int maxRolls(Context ctx) {
        return p(ctx).getInt(K_MAX_ROLLS, 0);
    }

    /** Độ trễ tối thiểu giữa 2 lần roll; mặc định 250ms để roll nhanh. */
    public static long refreshDelay(Context ctx) {
        return p(ctx).getLong(K_REFRESH_DELAY, 180);
    }

    public static long buyDelay(Context ctx) {
        return p(ctx).getLong(K_BUY_DELAY, 90);
    }

    public static boolean stopAfterBuy(Context ctx) {
        return p(ctx).getBoolean(K_STOP_AFTER_BUY, true);
    }

    public static float scanLeft(Context ctx) {
        // Shop bắt đầu sau mép trái (khoảng 34% bề ngang trên máy 20:9).
        return p(ctx).getFloat(K_SCAN_LEFT, 0.33f);
    }

    public static float scanRight(Context ctx) {
        return p(ctx).getFloat(K_SCAN_RIGHT, 1f);
    }

    /** Vùng quét dạng {left, top, right, bottom} theo tỉ lệ 0..1. */
    public static float[] scanRect(Context ctx) {
        return new float[]{scanLeft(ctx), scanTop(ctx), scanRight(ctx), scanBottom(ctx)};
    }

    /** Vùng quét kèm gợi ý khi chưa từng chọn tay. */
    public static float[] scanRect(Context ctx, float top, float bottom) {
        float[] r = scanRect(ctx);
        if (r[2] - r[0] < 0.02f) return new float[]{0f, top, 1f, bottom};
        return r;
    }

    /** Lưu vùng quét kéo tay; tự đảo/giới hạn để luôn hợp lệ. */
    public static void saveScanRect(Context ctx, float left, float top, float right, float bottom) {
        float l = MacroAction.clamp01(Math.min(left, right));
        float r = MacroAction.clamp01(Math.max(left, right));
        float t = MacroAction.clamp01(Math.min(top, bottom));
        float b = MacroAction.clamp01(Math.max(top, bottom));
        if (r - l < 0.05f) r = Math.min(1f, l + 0.05f);
        if (b - t < 0.03f) b = Math.min(1f, t + 0.03f);
        p(ctx).edit()
                .putFloat(K_SCAN_LEFT, l)
                .putFloat(K_SCAN_RIGHT, r)
                .putFloat(K_SCAN_TOP, t)
                .putFloat(K_SCAN_BOTTOM, b)
                .apply();
    }

    /**
     * Shop TFT VN nằm ở dải trên màn hình; chỉ lấy hàng chân thẻ nơi ghi
     * tên tướng (Varus, Kayn, Sett…) + giá, tránh dòng tộc/hệ phía trên.
     */
    public static float scanTop(Context ctx) {
        return p(ctx).getFloat(K_SCAN_TOP, 0.295f);
    }

    public static float scanBottom(Context ctx) {
        return p(ctx).getFloat(K_SCAN_BOTTOM, 0.365f);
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

    /**
     * Có đọc cây giao diện (accessibility node) trước khi OCR không.
     *
     * <p>Mặc định TẮT: TFT chạy bằng Unity nên gần như không có nhãn nào, còn
     * mỗi lần hỏi tốn 20–80 ms (phải chờ main thread dựng danh sách node). Tắt
     * đi là giảm hẳn một vòng chờ trong mỗi lần mua/roll.</p>
     */
    public static boolean useUiTree(Context ctx) {
        return p(ctx).getBoolean(K_USE_UI_TREE, false);
    }

    public static void saveUseUiTree(Context ctx, boolean value) {
        p(ctx).edit().putBoolean(K_USE_UI_TREE, value).apply();
    }

    /** Chuẩn hoá để so khớp OCR: bỏ dấu cách, dấu nháy, ký tự đặc biệt. */
    public static String normalize(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.US).replaceAll("[^a-z0-9]", "");
    }
}