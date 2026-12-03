package com.sunejqk.automacro;

import org.json.JSONException;
import org.json.JSONObject;

/** Một bước trong macro. Toạ độ luôn lưu theo tỉ lệ 0..1 của màn hình. */
public class MacroAction {
    public enum Type {
        LAUNCH_APP, TAP, LONG_PRESS, SWIPE, WAIT, BACK, HOME, RECENTS,
        /** Chạm vào chỗ tìm thấy ảnh mẫu trên màn hình (tự dò lại mỗi lần chạy). */
        TAP_IMAGE,
        /** Chỉ chờ ảnh mẫu xuất hiện (không chạm) — dùng làm điểm đồng bộ. */
        WAIT_IMAGE,
        /** Chạm chỉ khi tìm thấy ảnh mẫu; không thấy thì bỏ qua bước. */
        TAP_IMAGE_IF,
        /** Chạm vào điểm ảnh có màu chỉ định (dò vùng màu). */
        TAP_COLOR;

        public static Type from(String s) {
            try {
                return valueOf(s);
            } catch (Exception e) {
                return WAIT;
            }
        }
    }

    public Type type = Type.WAIT;
    public String packageName = "";
    public String appLabel = "";
    public float x = 0.5f;
    public float y = 0.5f;
    public float x2 = 0.5f;
    public float y2 = 0.5f;
    public long durationMs = 1000;
    public String note = "";

    // ---- Nhận diện ảnh ----
    /** id mẫu trong {@link TemplateStore}. */
    public String templateId = "";
    /** 0..1, càng cao càng chặt. 0 = dùng mặc định. */
    public float threshold = 0.86f;
    /** Chờ tối đa bao lâu để ảnh xuất hiện (ms). */
    public long waitMs = 3000;
    /** Bước quét: 1 chính xác, 2–3 nhanh. */
    public int stride = 2;
    /** Chạm lệch so với tâm mẫu, theo tỉ lệ kích thước mẫu. */
    public float offsetX = 0f;
    public float offsetY = 0f;

    // ---- Dò màu ----
    /** 0xRRGGBB cần tìm. */
    public int color = 0xFFFF0000;
    /** Dung sai mỗi kênh (0..255). */
    public int colorTolerance = 40;
    /** Vùng dò theo tỉ lệ 0..1 (mặc định cả màn hình). */
    public float regionLeft = 0f;
    public float regionTop = 0f;
    public float regionRight = 1f;
    public float regionBottom = 1f;

    public MacroAction() {
    }

    public MacroAction(Type type) {
        this.type = type;
        switch (type) {
            case TAP:
                durationMs = 80;
                break;
            case LONG_PRESS:
                durationMs = 700;
                break;
            case SWIPE:
                durationMs = 350;
                x = 0.5f;
                y = 0.75f;
                x2 = 0.5f;
                y2 = 0.25f;
                break;
            case WAIT:
                durationMs = 2000;
                break;
            case TAP_IMAGE:
            case TAP_IMAGE_IF:
                durationMs = 80;
                waitMs = 3000;
                break;
            case WAIT_IMAGE:
                durationMs = 0;
                waitMs = 8000;
                break;
            case TAP_COLOR:
                durationMs = 80;
                waitMs = 3000;
                break;
            default:
                durationMs = 0;
        }
    }

    public boolean usesImage() {
        return type == Type.TAP_IMAGE || type == Type.WAIT_IMAGE || type == Type.TAP_IMAGE_IF;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("type", type.name());
        o.put("packageName", packageName);
        o.put("appLabel", appLabel);
        o.put("x", x);
        o.put("y", y);
        o.put("x2", x2);
        o.put("y2", y2);
        o.put("durationMs", durationMs);
        o.put("note", note);
        o.put("templateId", templateId);
        o.put("threshold", threshold);
        o.put("waitMs", waitMs);
        o.put("stride", stride);
        o.put("offsetX", offsetX);
        o.put("offsetY", offsetY);
        o.put("color", color);
        o.put("colorTolerance", colorTolerance);
        o.put("regionLeft", regionLeft);
        o.put("regionTop", regionTop);
        o.put("regionRight", regionRight);
        o.put("regionBottom", regionBottom);
        return o;
    }

    public static MacroAction fromJson(JSONObject o) {
        MacroAction a = new MacroAction();
        a.type = Type.from(o.optString("type", "WAIT"));
        a.packageName = o.optString("packageName", "");
        a.appLabel = o.optString("appLabel", "");
        a.x = clamp01((float) o.optDouble("x", 0.5));
        a.y = clamp01((float) o.optDouble("y", 0.5));
        a.x2 = clamp01((float) o.optDouble("x2", 0.5));
        a.y2 = clamp01((float) o.optDouble("y2", 0.5));
        a.durationMs = Math.max(0, o.optLong("durationMs", 0));
        a.note = o.optString("note", "");
        a.templateId = o.optString("templateId", "");
        a.threshold = (float) Math.max(0.3, Math.min(1.0, o.optDouble("threshold", 0.86)));
        a.waitMs = Math.max(0, o.optLong("waitMs", 3000));
        a.stride = Math.max(1, Math.min(6, o.optInt("stride", 2)));
        a.offsetX = (float) Math.max(-3, Math.min(3, o.optDouble("offsetX", 0)));
        a.offsetY = (float) Math.max(-3, Math.min(3, o.optDouble("offsetY", 0)));
        a.color = o.optInt("color", 0xFFFF0000);
        a.colorTolerance = Math.max(0, Math.min(255, o.optInt("colorTolerance", 40)));
        a.regionLeft = clamp01((float) o.optDouble("regionLeft", 0));
        a.regionTop = clamp01((float) o.optDouble("regionTop", 0));
        a.regionRight = clamp01((float) o.optDouble("regionRight", 1));
        a.regionBottom = clamp01((float) o.optDouble("regionBottom", 1));
        return a;
    }

    public static float clamp01(float v) {
        if (Float.isNaN(v)) return 0.5f;
        return Math.max(0f, Math.min(1f, v));
    }

    public static int pct(float v) {
        return Math.round(clamp01(v) * 100f);
    }
}
