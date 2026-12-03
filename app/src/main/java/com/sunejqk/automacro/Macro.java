package com.sunejqk.automacro;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class Macro {
    public String id;
    public String name;
    /** 0 = lặp vô hạn. */
    public int loopCount = 1;
    public long loopDelayMs = 1000;
    public long stepDelayMs = 400;
    public final List<MacroAction> actions = new ArrayList<>();
    public long updatedAt;

    public Macro() {
        this.id = UUID.randomUUID().toString();
        this.name = "Macro mới";
        this.updatedAt = System.currentTimeMillis();
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("name", name);
        o.put("loopCount", loopCount);
        o.put("loopDelayMs", loopDelayMs);
        o.put("stepDelayMs", stepDelayMs);
        o.put("updatedAt", updatedAt);
        JSONArray arr = new JSONArray();
        for (MacroAction a : actions) arr.put(a.toJson());
        o.put("actions", arr);
        return o;
    }

    public static Macro fromJson(JSONObject o) {
        Macro m = new Macro();
        m.id = o.optString("id", m.id);
        m.name = o.optString("name", "Macro");
        m.loopCount = Math.max(0, o.optInt("loopCount", 1));
        m.loopDelayMs = Math.max(0, o.optLong("loopDelayMs", 1000));
        m.stepDelayMs = Math.max(0, o.optLong("stepDelayMs", 400));
        m.updatedAt = o.optLong("updatedAt", System.currentTimeMillis());
        m.actions.clear();
        JSONArray arr = o.optJSONArray("actions");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject ao = arr.optJSONObject(i);
                if (ao != null) m.actions.add(MacroAction.fromJson(ao));
            }
        }
        return m;
    }

    public static Macro blank() {
        return new Macro();
    }

    /** Mẫu vòng trận: mở TFT, chờ, bấm sẵn sàng/chiến đấu. Người dùng phải chỉnh toạ độ theo máy. */
    public static Macro tftMatchTemplate() {
        Macro m = new Macro();
        m.name = "TFT - Vòng trận (mẫu)";
        m.loopCount = 0;
        m.loopDelayMs = 1000;
        m.stepDelayMs = 500;

        MacroAction launch = new MacroAction(MacroAction.Type.LAUNCH_APP);
        launch.note = "Chọn app TFT/Đấu Trường Chân Lý đã cài";
        m.actions.add(launch);

        MacroAction waitLoad = new MacroAction(MacroAction.Type.WAIT);
        waitLoad.durationMs = 20000;
        waitLoad.note = "Chờ game tải";
        m.actions.add(waitLoad);

        MacroAction ready = new MacroAction(MacroAction.Type.TAP);
        ready.x = 0.5f;
        ready.y = 0.88f;
        ready.note = "Nút Sẵn sàng/Chiến đấu - chỉnh lại theo màn hình";
        m.actions.add(ready);

        MacroAction waitRound = new MacroAction(MacroAction.Type.WAIT);
        waitRound.durationMs = 120000;
        waitRound.note = "Chờ trận đấu diễn ra";
        m.actions.add(waitRound);
        return m;
    }

    /** Mẫu minh hoạ bước nhận diện ảnh: chờ ảnh rồi chạm vào đúng chỗ tìm thấy. */
    public static Macro imageTemplate() {
        Macro m = new Macro();
        m.name = "Nhận diện ảnh (mẫu)";
        m.loopCount = 1;
        m.loopDelayMs = 500;
        m.stepDelayMs = 300;

        MacroAction wait = new MacroAction(MacroAction.Type.WAIT_IMAGE);
        wait.waitMs = 10000;
        wait.threshold = 0.86f;
        wait.note = "Chọn ảnh mẫu của nút cần chờ xuất hiện (ví dụ nút Sẵn sàng)";
        m.actions.add(wait);

        MacroAction tap = new MacroAction(MacroAction.Type.TAP_IMAGE);
        tap.waitMs = 3000;
        tap.threshold = 0.86f;
        tap.note = "Chọn ảnh mẫu của nút cần bấm";
        m.actions.add(tap);
        return m;
    }

    /** Mẫu vòng shop: quét 5 ô tướng rồi bấm refresh. Toạ độ là ước lượng, cần chỉnh. */
    public static Macro tftShopTemplate() {
        Macro m = new Macro();
        m.name = "TFT - Vòng shop (mẫu)";
        m.loopCount = 20;
        m.loopDelayMs = 1500;
        m.stepDelayMs = 250;

        float[] slots = {0.14f, 0.32f, 0.50f, 0.68f, 0.86f};
        for (int i = 0; i < slots.length; i++) {
            MacroAction tap = new MacroAction(MacroAction.Type.TAP);
            tap.x = slots[i];
            tap.y = 0.80f;
            tap.note = "Ô tướng " + (i + 1) + " - chỉnh lại theo máy";
            m.actions.add(tap);
        }
        MacroAction refresh = new MacroAction(MacroAction.Type.TAP);
        refresh.x = 0.86f;
        refresh.y = 0.93f;
        refresh.note = "Nút refresh shop - chỉnh lại theo máy";
        m.actions.add(refresh);
        return m;
    }
}