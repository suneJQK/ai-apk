package com.sunejqk.automacro;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public class MacroEditActivity extends Activity {
    public static final String EXTRA_MACRO_ID = "macro_id";

    private Macro macro;
    private EditText nameInput;
    private EditText loopInput;
    private EditText stepDelayInput;
    private EditText loopDelayInput;
    private LinearLayout actionsContainer;
    private static final int REQ_CROP = 91;
    private int pendingCropIndex = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            buildUi();
        } catch (Throwable t) {
            CrashScreen.show(this, t);
        }
    }

    private void buildUi() {
        setContentView(R.layout.activity_edit);

        nameInput = findViewById(R.id.nameInput);
        loopInput = findViewById(R.id.loopInput);
        stepDelayInput = findViewById(R.id.stepDelayInput);
        loopDelayInput = findViewById(R.id.loopDelayInput);
        actionsContainer = findViewById(R.id.actionsContainer);

        String id = getIntent().getStringExtra(EXTRA_MACRO_ID);
        macro = MacroStore.load(this, id);
        if (macro == null) {
            macro = Macro.blank();
            MacroStore.save(this, macro);
        }

        nameInput.setText(macro.name);
        loopInput.setText(String.valueOf(macro.loopCount));
        stepDelayInput.setText(String.valueOf(macro.stepDelayMs));
        loopDelayInput.setText(String.valueOf(macro.loopDelayMs));

        findViewById(R.id.addAction).setOnClickListener(v -> showAddAction());
        findViewById(R.id.saveMacro).setOnClickListener(v -> {
            if (persistDraft()) {
                Toast.makeText(this, "Đã lưu", Toast.LENGTH_SHORT).show();
                finish();
            }
        });

        renderActions();
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyPendingPick();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_CROP && resultCode == RESULT_OK && data != null) {
            String id = data.getStringExtra(CropActivity.EXTRA_RESULT_ID);
            if (id != null && pendingCropIndex >= 0 && pendingCropIndex < macro.actions.size()) {
                MacroAction a = macro.actions.get(pendingCropIndex);
                a.templateId = id;
                MacroStore.save(this, macro);
                renderActions();
                int idx = pendingCropIndex;
                pendingCropIndex = -1;
                openActionEditor(idx);
            }
        }
    }

    @Override
    protected void onPause() {
        persistDraft();
        super.onPause();
    }

    private boolean persistDraft() {
        if (macro == null) return false;
        String name = nameInput.getText().toString().trim();
        macro.name = name.isEmpty() ? "Macro chưa đặt tên" : name;
        macro.loopCount = (int) Math.min(100000, parseLong(loopInput, macro.loopCount));
        macro.stepDelayMs = parseLong(stepDelayInput, macro.stepDelayMs);
        macro.loopDelayMs = parseLong(loopDelayInput, macro.loopDelayMs);
        MacroStore.save(this, macro);
        return true;
    }

    private static long parseLong(EditText e, long fallback) {
        try {
            return Math.max(0, Long.parseLong(e.getText().toString().trim()));
        } catch (Exception ex) {
            return fallback;
        }
    }

    private static float parsePct(EditText e, float fallback) {
        try {
            return MacroAction.clamp01(Float.parseFloat(e.getText().toString().trim()) / 100f);
        } catch (Exception ex) {
            return fallback;
        }
    }

    private static long parseDuration(EditText e, long fallback) {
        try {
            return Math.max(0, Long.parseLong(e.getText().toString().trim()));
        } catch (Exception ex) {
            return fallback;
        }
    }

    private void renderActions() {
        actionsContainer.removeAllViews();
        for (int i = 0; i < macro.actions.size(); i++) {
            final int index = i;
            MacroAction a = macro.actions.get(i);

            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setBackgroundColor(0xFFF5F5F5);
            int pad = dp(10);
            box.setPadding(pad, pad, pad, pad);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            bp.bottomMargin = dp(8);
            box.setLayoutParams(bp);

            TextView title = new TextView(this);
            title.setText((i + 1) + ". " + actionTitle(a));
            title.setTextSize(15);
            title.setTextColor(Color.BLACK);
            title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
            box.addView(title);

            String detail = actionDetail(a);
            if (!detail.isEmpty()) {
                TextView sub = new TextView(this);
                sub.setText(detail);
                sub.setTextSize(13);
                sub.setTextColor(0xFF555555);
                box.addView(sub);
            }

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            Button up = smallButton("▲");
            Button down = smallButton("▼");
            Button edit = smallButton("Sửa");
            Button del = smallButton("Xoá");
            row.addView(up);
            row.addView(down);
            row.addView(edit);
            row.addView(del);
            box.addView(row);

            up.setOnClickListener(v -> {
                if (index > 0) {
                    Collections.swap(macro.actions, index, index - 1);
                    renderActions();
                }
            });
            down.setOnClickListener(v -> {
                if (index < macro.actions.size() - 1) {
                    Collections.swap(macro.actions, index, index + 1);
                    renderActions();
                }
            });
            edit.setOnClickListener(v -> openActionEditor(index));
            del.setOnClickListener(v -> {
                macro.actions.remove(index);
                renderActions();
            });
            actionsContainer.addView(box);
        }
        if (macro.actions.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Chưa có bước nào. Bấm \"Thêm bước\" để thêm mở app, chạm, vuốt, chờ…");
            empty.setPadding(0, dp(8), 0, dp(8));
            actionsContainer.addView(empty);
        }
    }

    private String actionTitle(MacroAction a) {
        switch (a.type) {
            case LAUNCH_APP:
                return "Mở app: " + (a.appLabel.isEmpty() ? "(chưa chọn)" : a.appLabel);
            case TAP:
                return "Chạm X=" + MacroAction.pct(a.x) + "% Y=" + MacroAction.pct(a.y) + "%";
            case LONG_PRESS:
                return "Chạm giữ X=" + MacroAction.pct(a.x) + "% Y=" + MacroAction.pct(a.y) + "%";
            case SWIPE:
                return "Vuốt (" + MacroAction.pct(a.x) + "%," + MacroAction.pct(a.y) + "%) → ("
                        + MacroAction.pct(a.x2) + "%," + MacroAction.pct(a.y2) + "%)";
            case WAIT:
                return "Chờ " + a.durationMs + " ms";
            case BACK:
                return "Bấm Back";
            case HOME:
                return "Về Home";
            case RECENTS:
                return "Mở đa nhiệm";
            case TAP_IMAGE:
                return "Chạm vào ảnh: " + templateName(a);
            case TAP_IMAGE_IF:
                return "Chạm ảnh nếu có: " + templateName(a);
            case WAIT_IMAGE:
                return "Chờ ảnh: " + templateName(a);
            case TAP_COLOR:
                return "Chạm theo màu #" + String.format("%06X", a.color & 0xFFFFFF);
        }
        return a.type.name();
    }

    private String actionDetail(MacroAction a) {
        StringBuilder sb = new StringBuilder();
        if (a.type == MacroAction.Type.LAUNCH_APP && !a.packageName.isEmpty()) {
            sb.append(a.packageName);
        }
        if (a.type == MacroAction.Type.TAP || a.type == MacroAction.Type.LONG_PRESS
                || a.type == MacroAction.Type.SWIPE) {
            if (sb.length() > 0) sb.append(" • ");
            sb.append("thời lượng ").append(a.durationMs).append("ms");
        }
        if (a.usesImage()) {
            if (sb.length() > 0) sb.append(" • ");
            sb.append("độ khớp ").append(Math.round(a.threshold * 100)).append("%")
                    .append(" • chờ ").append(a.waitMs).append("ms");
            if (a.threshold < 0.7f) sb.append("\n⚠ Ngưỡng thấp, dễ chạm nhầm");
        }
        if (a.type == MacroAction.Type.TAP_COLOR) {
            if (sb.length() > 0) sb.append(" • ");
            sb.append("dung sai ").append(a.colorTolerance);
        }
        if (!a.note.isEmpty()) {
            if (sb.length() > 0) sb.append("\n");
            sb.append("Ghi chú: ").append(a.note);
        }
        return sb.toString();
    }

    private String templateName(MacroAction a) {
        if (a.templateId == null || a.templateId.isEmpty()) return "(chưa chọn mẫu)";
        return TemplateStore.label(this, a.templateId);
    }

    private Button smallButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(13);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        int p = dp(8);
        b.setPadding(p, 0, p, 0);
        return b;
    }

    private void showAddAction() {
        final String[] labels = {
                "🔍 Chạm vào ảnh (tự dò vị trí)",
                "⏳ Chờ ảnh xuất hiện",
                "🔍 Chạm vào ảnh nếu có (bỏ qua nếu không)",
                "🎨 Chạm theo màu điểm ảnh",
                "Chạm theo toạ độ",
                "Chạm giữ theo toạ độ",
                "Vuốt",
                "Chờ",
                "Mở ứng dụng",
                "Back", "Home", "Đa nhiệm"
        };
        final MacroAction.Type[] types = {
                MacroAction.Type.TAP_IMAGE,
                MacroAction.Type.WAIT_IMAGE,
                MacroAction.Type.TAP_IMAGE_IF,
                MacroAction.Type.TAP_COLOR,
                MacroAction.Type.TAP, MacroAction.Type.LONG_PRESS,
                MacroAction.Type.SWIPE, MacroAction.Type.WAIT,
                MacroAction.Type.LAUNCH_APP,
                MacroAction.Type.BACK, MacroAction.Type.HOME, MacroAction.Type.RECENTS
        };
        new AlertDialog.Builder(this)
                .setTitle("Thêm bước")
                .setItems(labels, (d, which) -> {
                    MacroAction a = new MacroAction(types[which]);
                    macro.actions.add(a);
                    renderActions();
                    if (types[which] != MacroAction.Type.BACK
                            && types[which] != MacroAction.Type.HOME
                            && types[which] != MacroAction.Type.RECENTS) {
                        openActionEditor(macro.actions.size() - 1);
                    }
                })
                .show();
    }

    private void openActionEditor(int index) {
        if (index < 0 || index >= macro.actions.size()) return;
        MacroAction a = macro.actions.get(index);
        LinearLayout box = dialogBox();
        final EditText[] fields = new EditText[6];
        final EditText note;

        switch (a.type) {
            case LAUNCH_APP: {
                TextView current = new TextView(this);
                current.setText("App hiện tại: " + (a.appLabel.isEmpty()
                        ? "(chưa chọn)" : a.appLabel + "\n" + a.packageName));
                current.setPadding(0, 0, 0, dp(8));
                box.addView(current);
                Button pickApp = new Button(this);
                pickApp.setText("Chọn ứng dụng đã cài");
                box.addView(pickApp);
                pickApp.setOnClickListener(v -> showAppPicker(a, current));
                note = addField(box, "Ghi chú", a.note, false);
                buildActionDialog(a, box, index, () -> a.note = note.getText().toString());
                return;
            }
            case TAP:
            case LONG_PRESS: {
                fields[0] = addField(box, "X (% chiều ngang, 0-100)",
                        String.valueOf(MacroAction.pct(a.x)), true);
                fields[1] = addField(box, "Y (% chiều dọc, 0-100)",
                        String.valueOf(MacroAction.pct(a.y)), true);
                fields[2] = addField(box, "Thời lượng chạm (ms)",
                        String.valueOf(a.durationMs), true);
                Button pick = new Button(this);
                pick.setText(R.string.btn_pick);
                box.addView(pick);
                Button useLast = new Button(this);
                useLast.setText(R.string.btn_use_last_pick);
                box.addView(useLast);
                useLast.setOnClickListener(v -> {
                    if (!PickStore.hasLast(this)) {
                        Toast.makeText(this, "Chưa có toạ độ nào được chọn", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    fields[0].setText(String.valueOf(MacroAction.pct(PickStore.lastX(this))));
                    fields[1].setText(String.valueOf(MacroAction.pct(PickStore.lastY(this))));
                });
                note = addField(box, "Ghi chú", a.note, false);
                final AlertDialog[] holder = new AlertDialog[1];
                pick.setOnClickListener(v -> {
                    a.x = parsePct(fields[0], a.x);
                    a.y = parsePct(fields[1], a.y);
                    a.durationMs = parseDuration(fields[2], a.durationMs);
                    a.note = note.getText().toString();
                    if (holder[0] != null) holder[0].dismiss();
                    beginPick(index, "xy");
                });
                AlertDialog d = buildActionDialog(a, box, index, () -> {
                    a.x = parsePct(fields[0], a.x);
                    a.y = parsePct(fields[1], a.y);
                    a.durationMs = parseDuration(fields[2], a.durationMs);
                    a.note = note.getText().toString();
                });
                holder[0] = d;
                return;
            }
            case SWIPE: {
                fields[0] = addField(box, "X bắt đầu (%)", String.valueOf(MacroAction.pct(a.x)), true);
                fields[1] = addField(box, "Y bắt đầu (%)", String.valueOf(MacroAction.pct(a.y)), true);
                fields[2] = addField(box, "X kết thúc (%)", String.valueOf(MacroAction.pct(a.x2)), true);
                fields[3] = addField(box, "Y kết thúc (%)", String.valueOf(MacroAction.pct(a.y2)), true);
                fields[4] = addField(box, "Thời lượng vuốt (ms)", String.valueOf(a.durationMs), true);
                Button pickStart = new Button(this);
                pickStart.setText("Chọn điểm bắt đầu trên màn hình");
                box.addView(pickStart);
                Button pickEnd = new Button(this);
                pickEnd.setText("Chọn điểm kết thúc trên màn hình");
                box.addView(pickEnd);
                Button useLast = new Button(this);
                useLast.setText(R.string.btn_use_last_pick);
                box.addView(useLast);
                useLast.setOnClickListener(v -> {
                    if (!PickStore.hasLast(this)) {
                        Toast.makeText(this, "Chưa có toạ độ nào được chọn", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    fields[2].setText(String.valueOf(MacroAction.pct(PickStore.lastX(this))));
                    fields[3].setText(String.valueOf(MacroAction.pct(PickStore.lastY(this))));
                });
                note = addField(box, "Ghi chú", a.note, false);
                final AlertDialog[] holder = new AlertDialog[1];
                pickStart.setOnClickListener(v -> {
                    saveSwipeFields(a, fields, note);
                    if (holder[0] != null) holder[0].dismiss();
                    beginPick(index, "xy");
                });
                pickEnd.setOnClickListener(v -> {
                    saveSwipeFields(a, fields, note);
                    if (holder[0] != null) holder[0].dismiss();
                    beginPick(index, "x2y2");
                });
                AlertDialog d = buildActionDialog(a, box, index, () -> saveSwipeFields(a, fields, note));
                holder[0] = d;
                return;
            }
            case TAP_IMAGE:
            case TAP_IMAGE_IF:
            case WAIT_IMAGE: {
                imageStepEditor(a, box, index);
                return;
            }
            case TAP_COLOR: {
                colorStepEditor(a, box, index);
                return;
            }
            case WAIT: {
                fields[0] = addField(box, "Thời gian chờ (ms)", String.valueOf(a.durationMs), true);
                note = addField(box, "Ghi chú", a.note, false);
                buildActionDialog(a, box, index, () -> {
                    a.durationMs = parseDuration(fields[0], a.durationMs);
                    a.note = note.getText().toString();
                });
                return;
            }
            default: {
                note = addField(box, "Ghi chú", a.note, false);
                buildActionDialog(a, box, index, () -> a.note = note.getText().toString());
            }
        }
    }

    /** Cấu hình bước nhận diện ảnh: chọn mẫu / cắt mẫu ngay trong dialog. */
    private void imageStepEditor(MacroAction a, LinearLayout box, int index) {
        TextView current = new TextView(this);
        current.setTextSize(13);
        current.setPadding(0, 0, 0, dp(6));
        box.addView(current);
        Runnable showCurrent = () -> current.setText(
                "Ảnh mẫu: " + templateName(a)
                        + (a.templateId.isEmpty() ? "" : "\n(độ khớp "
                        + Math.round(a.threshold * 100) + "%, chờ tối đa " + a.waitMs + "ms)"));
        showCurrent.run();

        Button pickExisting = new Button(this);
        pickExisting.setText("Chọn mẫu có sẵn");
        box.addView(pickExisting);

        Button cropNew = new Button(this);
        cropNew.setText("✂ Cắt ảnh mẫu mới");
        box.addView(cropNew);

        final EditText threshold = addField(box, "Độ khớp yêu cầu (%, 70–99 — cao hơn = chặt hơn)",
                String.valueOf(Math.round(a.threshold * 100)), true);
        final EditText wait = addField(box, "Chờ tối đa bao lâu (ms)",
                String.valueOf(a.waitMs), true);
        final EditText stride = addField(box, "Tốc độ quét (1 chính xác – 4 nhanh)",
                String.valueOf(a.stride), true);
        if (a.type != MacroAction.Type.WAIT_IMAGE) {
            addField(box, "Chạm lệch X (% kích thước mẫu, 0 = giữa)",
                    String.valueOf(Math.round(a.offsetX * 100)), true);
            addField(box, "Chạm lệch Y (% kích thước mẫu)",
                    String.valueOf(Math.round(a.offsetY * 100)), true);
        }
        final EditText note = addField(box, "Ghi chú", a.note, false);

        final AlertDialog[] holder = new AlertDialog[1];
        pickExisting.setOnClickListener(v -> {
            saveImageFields(a, threshold, wait, stride, note);
            if (holder[0] != null) holder[0].dismiss();
            chooseTemplate(a, index);
        });
        cropNew.setOnClickListener(v -> {
            saveImageFields(a, threshold, wait, stride, note);
            if (holder[0] != null) holder[0].dismiss();
            pendingCropIndex = index;
            startActivityForResult(new Intent(this, CropActivity.class), REQ_CROP);
        });

        holder[0] = buildActionDialog(a, box, index,
                () -> saveImageFields(a, threshold, wait, stride, note));
    }

    private void saveImageFields(MacroAction a, EditText threshold, EditText wait,
                                 EditText stride, EditText note) {
        a.threshold = parsePct(threshold, a.threshold);
        if (a.threshold < 0.3f) a.threshold = 0.3f;
        a.waitMs = parseDuration(wait, a.waitMs);
        try {
            a.stride = Math.max(1, Math.min(6,
                    Integer.parseInt(stride.getText().toString().trim())));
        } catch (Exception ignored) {
        }
        a.note = note.getText().toString();
    }

    /** Chọn một ảnh mẫu đã lưu. */
    private void chooseTemplate(MacroAction a, int index) {
        List<String> ids = TemplateStore.list(this);
        if (ids.isEmpty()) {
            Toast.makeText(this, "Chưa có mẫu — hãy cắt ảnh mẫu trước", Toast.LENGTH_SHORT).show();
            pendingCropIndex = index;
            startActivityForResult(new Intent(this, CropActivity.class), REQ_CROP);
            return;
        }
        String[] labels = new String[ids.size()];
        for (int i = 0; i < ids.size(); i++) labels[i] = TemplateStore.label(this, ids.get(i));
        new AlertDialog.Builder(this)
                .setTitle("Chọn ảnh mẫu")
                .setItems(labels, (d, which) -> {
                    a.templateId = ids.get(which);
                    renderActions();
                    openActionEditor(index);
                })
                .setNeutralButton("＋ Cắt mẫu mới", (d, w) -> {
                    pendingCropIndex = index;
                    startActivityForResult(new Intent(this, CropActivity.class), REQ_CROP);
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    /** Cấu hình bước chạm theo màu điểm ảnh. */
    private void colorStepEditor(MacroAction a, LinearLayout box, int index) {
        TextView hint = new TextView(this);
        hint.setTextSize(12);
        hint.setText("Tìm một điểm ảnh có đúng màu này trong vùng chỉ định rồi chạm vào đó. "
                + "Dùng khi cần bấm vào thứ đổi vị trí nhưng màu cố định.");
        hint.setPadding(0, 0, 0, dp(8));
        box.addView(hint);

        final EditText hex = addField(box, "Màu cần tìm (#RRGGBB)",
                String.format("#%06X", a.color & 0xFFFFFF), false);
        final EditText tol = addField(box, "Dung sai màu (0–255, cao = dễ khớp)",
                String.valueOf(a.colorTolerance), true);
        final EditText wait = addField(box, "Chờ tối đa (ms)", String.valueOf(a.waitMs), true);
        final EditText[] region = new EditText[4];
        region[0] = addField(box, "Vùng dò: X trái (%)",
                String.valueOf(MacroAction.pct(a.regionLeft)), true);
        region[1] = addField(box, "Vùng dò: Y trên (%)",
                String.valueOf(MacroAction.pct(a.regionTop)), true);
        region[2] = addField(box, "Vùng dò: X phải (%)",
                String.valueOf(MacroAction.pct(a.regionRight)), true);
        region[3] = addField(box, "Vùng dò: Y dưới (%)",
                String.valueOf(MacroAction.pct(a.regionBottom)), true);
        final EditText note = addField(box, "Ghi chú", a.note, false);

        buildActionDialog(a, box, index, () -> {
            a.color = parseColor(hex.getText().toString(), a.color);
            a.colorTolerance = (int) Math.max(0, Math.min(255,
                    parseDuration(tol, a.colorTolerance)));
            a.waitMs = parseDuration(wait, a.waitMs);
            a.regionLeft = parsePct(region[0], a.regionLeft);
            a.regionTop = parsePct(region[1], a.regionTop);
            a.regionRight = parsePct(region[2], a.regionRight);
            a.regionBottom = parsePct(region[3], a.regionBottom);
            a.note = note.getText().toString();
        });
    }

    private static int parseColor(String s, int fallback) {
        try {
            String t = s.trim();
            if (!t.startsWith("#")) t = "#" + t;
            return (int) (0xFF000000L | (Long.parseLong(t.substring(1), 16) & 0xFFFFFFL));
        } catch (Exception e) {
            return fallback;
        }
    }

    private void saveSwipeFields(MacroAction a, EditText[] fields, EditText note) {
        a.x = parsePct(fields[0], a.x);
        a.y = parsePct(fields[1], a.y);
        a.x2 = parsePct(fields[2], a.x2);
        a.y2 = parsePct(fields[3], a.y2);
        a.durationMs = parseDuration(fields[4], a.durationMs);
        a.note = note.getText().toString();
    }

    private AlertDialog buildActionDialog(MacroAction a, LinearLayout box, int index,
                                          Runnable onSave) {
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(actionTitle(a))
                .setView(box)
                .setPositiveButton(R.string.btn_save, (dlg, w) -> {
                    onSave.run();
                    renderActions();
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .create();
        d.show();
        return d;
    }

    private LinearLayout dialogBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = dp(20);
        box.setPadding(p, p, p, 0);
        return box;
    }

    private EditText addField(LinearLayout box, String label, String value, boolean numeric) {
        TextView l = new TextView(this);
        l.setText(label);
        l.setTextSize(13);
        l.setPadding(0, dp(6), 0, 0);
        box.addView(l);
        EditText e = new EditText(this);
        e.setText(value);
        e.setSingleLine(true);
        if (numeric) {
            e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        }
        box.addView(e);
        return e;
    }

    private void showAppPicker(MacroAction action, TextView current) {
        PackageManager pm = getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> infos = pm.queryIntentActivities(launcher, 0);
        List<ResolveInfo> sorted = new ArrayList<>(infos);
        Collections.sort(sorted, Comparator.comparing(ri ->
                ri.loadLabel(pm).toString().toLowerCase()));
        if (sorted.isEmpty()) {
            Toast.makeText(this, "Không tìm thấy app nào", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[sorted.size()];
        for (int i = 0; i < sorted.size(); i++) {
            ResolveInfo ri = sorted.get(i);
            labels[i] = ri.loadLabel(pm) + "\n" + ri.activityInfo.packageName;
        }
        new AlertDialog.Builder(this)
                .setTitle("Chọn ứng dụng")
                .setItems(labels, (d, which) -> {
                    ResolveInfo ri = sorted.get(which);
                    action.packageName = ri.activityInfo.packageName;
                    action.appLabel = ri.loadLabel(pm).toString();
                    current.setText("App hiện tại: " + action.appLabel + "\n" + action.packageName);
                    renderActions();
                })
                .show();
    }

    private void beginPick(int actionIndex, String field) {
        persistDraft();
        if (MacroAccessibilityService.get() == null) {
            Toast.makeText(this, "Hãy bật dịch vụ trợ năng AutoMacro trước", Toast.LENGTH_LONG).show();
            return;
        }
        PickStore.setPending(this, macro.id, actionIndex, field, PickStore.ORIGIN_EDITOR);
        MacroAccessibilityService.get().startPick(this, PickStore.ORIGIN_EDITOR, 4000);
        moveTaskToBack(true);
    }

    private void applyPendingPick() {
        if (!PickStore.hasPending(this)) return;
        if (!macro.id.equals(PickStore.pendingMacro(this))) return;
        if (PickStore.lastTime(this) < PickStore.pendingTime(this)) return;
        int index = PickStore.pendingIndex(this);
        String field = PickStore.pendingField(this);
        Macro fresh = MacroStore.load(this, macro.id);
        if (fresh != null) macro = fresh;
        if (index >= 0 && index < macro.actions.size()) {
            MacroAction a = macro.actions.get(index);
            float x = PickStore.lastX(this);
            float y = PickStore.lastY(this);
            if ("x2y2".equals(field)) {
                a.x2 = x;
                a.y2 = y;
            } else {
                a.x = x;
                a.y = y;
            }
            PickStore.clearPending(this);
            MacroStore.save(this, macro);
            nameInput.setText(macro.name);
            loopInput.setText(String.valueOf(macro.loopCount));
            stepDelayInput.setText(String.valueOf(macro.stepDelayMs));
            loopDelayInput.setText(String.valueOf(macro.loopDelayMs));
            renderActions();
            Toast.makeText(this, "Đã áp dụng toạ độ X=" + MacroAction.pct(x)
                    + "% Y=" + MacroAction.pct(y) + "%", Toast.LENGTH_LONG).show();
        } else {
            PickStore.clearPending(this);
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}