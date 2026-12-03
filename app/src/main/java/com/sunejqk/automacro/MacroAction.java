package com.sunejqk.automacro;

import org.json.JSONException;
import org.json.JSONObject;

/** Một bước trong macro. Toạ độ luôn lưu theo tỉ lệ 0..1 của màn hình. */
public class MacroAction {
    public enum Type {
        LAUNCH_APP, TAP, LONG_PRESS, SWIPE, WAIT, BACK, HOME, RECENTS;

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
            default:
                durationMs = 0;
        }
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