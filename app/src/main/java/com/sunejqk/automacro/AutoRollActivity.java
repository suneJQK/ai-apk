package com.sunejqk.automacro;

import android.app.Activity;
import android.app.AlertDialog;
import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class AutoRollActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Set<String> selected = new HashSet<>();
    private final List<String> all = new ArrayList<>();
    private final List<String> shown = new ArrayList<>();

    private ArrayAdapter<String> adapter;
    private ListView list;
    private EditText search;
    private TextView statusText;
    private TextView lastSeen;
    private EditText refreshX;
    private EditText refreshY;
    private EditText maxRolls;
    private EditText refreshDelay;
    private EditText buyDelay;
    private EditText scanTop;
    private EditText scanBottom;
    private CheckBox stopAfterBuy;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            refreshStatus();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_autoroll);

        statusText = findViewById(R.id.rollStatus);
        lastSeen = findViewById(R.id.lastSeen);
        search = findViewById(R.id.championSearch);
        list = findViewById(R.id.championList);
        refreshX = findViewById(R.id.refreshX);
        refreshY = findViewById(R.id.refreshY);
        maxRolls = findViewById(R.id.maxRolls);
        refreshDelay = findViewById(R.id.refreshDelay);
        buyDelay = findViewById(R.id.buyDelay);
        scanTop = findViewById(R.id.scanTop);
        scanBottom = findViewById(R.id.scanBottom);
        stopAfterBuy = findViewById(R.id.stopAfterBuy);

        selected.addAll(AutoRollPrefs.selected(this));
        adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_multiple_choice, shown);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            String name = adapter.getItem(position);
            if (name == null) return;
            if (list.isItemChecked(position)) {
                selected.add(name);
            } else {
                selected.remove(name);
            }
            AutoRollPrefs.saveSelected(this, selected);
        });

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                applyFilter();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        findViewById(R.id.selectAll).setOnClickListener(v -> {
            for (int i = 0; i < adapter.getCount(); i++) {
                String name = adapter.getItem(i);
                if (name != null) selected.add(name);
            }
            AutoRollPrefs.saveSelected(this, selected);
            syncChecks();
        });
        findViewById(R.id.selectNone).setOnClickListener(v -> {
            selected.clear();
            AutoRollPrefs.saveSelected(this, selected);
            syncChecks();
        });
        findViewById(R.id.addChampion).setOnClickListener(v -> showAddChampion());
        // Vùng quét giờ chọn bằng kéo khung; 2 ô % chỉ còn để xem giá trị.
        scanTop.setEnabled(false);
        scanBottom.setEnabled(false);
        scanTop.setText(String.format(java.util.Locale.US, "%.0f",
                AutoRollPrefs.scanTop(this) * 100));
        scanBottom.setText(String.format(java.util.Locale.US, "%.0f",
                AutoRollPrefs.scanBottom(this) * 100));
        findViewById(R.id.dragScanArea).setOnClickListener(v -> dragScanArea());
        findViewById(R.id.showScanArea).setOnClickListener(v -> showScanArea());
        findViewById(R.id.saveScanShot).setOnClickListener(v -> saveScanShot());
        findViewById(R.id.pickRefresh).setOnClickListener(v -> beginPick());
        findViewById(R.id.startRoll).setOnClickListener(v -> startRoll());
        findViewById(R.id.stopRoll).setOnClickListener(v -> {
            AutoRollService.stop(this);
            Toast.makeText(this, "Đã gửi lệnh dừng", Toast.LENGTH_SHORT).show();
        });

        loadConfig();
        reloadChampions();
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyPendingPick();
        handler.post(ticker);
    }

    @Override
    protected void onPause() {
        saveConfig();
        handler.removeCallbacks(ticker);
        super.onPause();
    }

    private void reloadChampions() {
        all.clear();
        all.addAll(AutoRollPrefs.allChampions(this));
        applyFilter();
    }

    private void applyFilter() {
        String q = search.getText().toString().trim().toLowerCase();
        shown.clear();
        for (String name : all) {
            if (q.isEmpty() || name.toLowerCase().contains(q)) shown.add(name);
        }
        adapter.notifyDataSetChanged();
        syncChecks();
    }

    private void syncChecks() {
        for (int i = 0; i < adapter.getCount(); i++) {
            String name = adapter.getItem(i);
            list.setItemChecked(i, name != null && selected.contains(name));
        }
    }

    private void showAddChampion() {
        EditText input = new EditText(this);
        input.setHint("Tên tướng trong game, ví dụ: Caitlyn");
        input.setSingleLine(true);
        int pad = Math.round(16 * getResources().getDisplayMetrics().density);
        input.setPadding(pad, pad, pad, pad);
        new AlertDialog.Builder(this)
                .setTitle("Thêm tướng")
                .setView(input)
                .setPositiveButton("Thêm", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) return;
                    Set<String> custom = AutoRollPrefs.custom(this);
                    custom.add(name);
                    AutoRollPrefs.saveCustom(this, custom);
                    selected.add(name);
                    AutoRollPrefs.saveSelected(this, selected);
                    reloadChampions();
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    private void loadConfig() {
        refreshX.setText(String.valueOf(MacroAction.pct(AutoRollPrefs.refreshX(this))));
        refreshY.setText(String.valueOf(MacroAction.pct(AutoRollPrefs.refreshY(this))));
        maxRolls.setText(String.valueOf(AutoRollPrefs.maxRolls(this)));
        refreshDelay.setText(String.valueOf(AutoRollPrefs.refreshDelay(this)));
        buyDelay.setText(String.valueOf(AutoRollPrefs.buyDelay(this)));
        refreshScanFields();
        stopAfterBuy.setChecked(AutoRollPrefs.stopAfterBuy(this));
    }

    private void saveConfig() {
        AutoRollPrefs.saveRefresh(this, parsePct(refreshX, 0.86f), parsePct(refreshY, 0.93f));
        float[] rect = AutoRollPrefs.scanRect(this);
        // Ô % bị khoá; vùng quét do màn hình kéo khung lưu, ở đây chỉ giữ nguyên.
        AutoRollPrefs.saveConfig(this,
                (int) Math.min(100000, parseLong(maxRolls, 0)),
                Math.max(0, parseLong(refreshDelay, 250)),
                Math.max(0, parseLong(buyDelay, 180)),
                stopAfterBuy.isChecked(),
                rect[1], rect[3]);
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

    private void beginPick() {
        saveConfig();
        if (MacroAccessibilityService.get() == null) {
            Toast.makeText(this, "Hãy bật dịch vụ trợ năng AutoMacro trước",
                    Toast.LENGTH_LONG).show();
            return;
        }
        PickStore.setPending(this, AutoRollPrefs.TARGET, 0, "refresh",
                PickStore.ORIGIN_EDITOR);
        MacroAccessibilityService.get().startPick(this, PickStore.ORIGIN_EDITOR, 4000);
        moveTaskToBack(true);
    }

    private void applyPendingPick() {
        if (!PickStore.hasPending(this)) return;
        if (!AutoRollPrefs.TARGET.equals(PickStore.pendingMacro(this))) return;
        if (PickStore.lastTime(this) < PickStore.pendingTime(this)) return;
        float x = PickStore.lastX(this);
        float y = PickStore.lastY(this);
        AutoRollPrefs.saveRefresh(this, x, y);
        refreshX.setText(String.valueOf(MacroAction.pct(x)));
        refreshY.setText(String.valueOf(MacroAction.pct(y)));
        PickStore.clearPending(this);
        Toast.makeText(this, "Đã đặt nút Roll: X=" + MacroAction.pct(x)
                + "% Y=" + MacroAction.pct(y) + "%", Toast.LENGTH_LONG).show();
    }

    private void startRoll() {
        saveConfig();
        if (selected.isEmpty()) {
            Toast.makeText(this, "Hãy chọn ít nhất 1 tướng", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Toast.makeText(this, "Nhận diện shop cần Android 11 trở lên", Toast.LENGTH_LONG).show();
            return;
        }
        if (MacroRunnerService.isRunning()) {
            Toast.makeText(this, "Dừng macro đang chạy trước", Toast.LENGTH_SHORT).show();
            return;
        }
        if (AutoRollService.isRunning()) {
            Toast.makeText(this, "Auto Roll đang chạy — bấm Dừng trước", Toast.LENGTH_SHORT).show();
            return;
        }
        if (MacroAccessibilityService.get() == null) {
            new AlertDialog.Builder(this)
                    .setTitle("Cần bật trợ năng")
                    .setMessage("Auto Roll cần dịch vụ trợ năng để chụp shop và bấm mua.")
                    .setPositiveButton("Mở Cài đặt", (d, w) -> {
                        try {
                            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                        } catch (Exception ignored) {
                        }
                    })
                    .setNegativeButton(R.string.btn_cancel, null)
                    .show();
            return;
        }
        AutoRollService.start(this);
        Toast.makeText(this, "Auto Roll đang chạy — mở TFT", Toast.LENGTH_SHORT).show();
        moveTaskToBack(true);
    }

    private static final int REQ_SCAN_AREA = 30;

    /** Mở màn hình kéo khung trên ảnh chụp màn hình để chọn vùng quét. */
    private void dragScanArea() {
        if (MacroAccessibilityService.get() == null) {
            Toast.makeText(this, "Bật trợ năng AutoMacro trước khi chọn vùng quét",
                    Toast.LENGTH_LONG).show();
            return;
        }
        saveConfig();
        startActivityForResult(new Intent(this, ScanAreaActivity.class), REQ_SCAN_AREA);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SCAN_AREA && resultCode == RESULT_OK && data != null) {
            AutoRollPrefs.saveScanRect(this,
                    data.getFloatExtra(ScanAreaActivity.EXTRA_LEFT, 0f) / 100f,
                    data.getFloatExtra(ScanAreaActivity.EXTRA_TOP, 0.62f) / 100f,
                    data.getFloatExtra(ScanAreaActivity.EXTRA_RIGHT, 1f) / 100f,
                    data.getFloatExtra(ScanAreaActivity.EXTRA_BOTTOM, 0.90f) / 100f);
            loadConfig();
            Toast.makeText(this, "Đã lưu vùng quét mới", Toast.LENGTH_SHORT).show();
        }
    }

    /** Khoanh vùng OCR lên trên game để người dùng thấy app đang đọc chỗ nào. */
    private void showScanArea() {
        MacroAccessibilityService svc = MacroAccessibilityService.get();
        if (svc == null) {
            Toast.makeText(this, "Chưa bật trợ năng AutoMacro", Toast.LENGTH_LONG).show();
            return;
        }
        saveConfig();
        float top = parsePct(scanTop, AutoRollPrefs.scanTop(this));
        float bottom = parsePct(scanBottom, AutoRollPrefs.scanBottom(this));
        float[] rect = AutoRollPrefs.scanRect(this);
        svc.showScanRect(rect[0], rect[1], rect[2], rect[3]);
        Toast.makeText(this, "Đã khoanh vùng quét: mở game để xem. Bấm lại để cập nhật.",
                Toast.LENGTH_LONG).show();
        moveTaskToBack(true);
    }

    /** Lưu ảnh đúng vùng được đưa vào OCR để đối chiếu với text nhận được. */
    private void saveScanShot() {
        if (Build.VERSION.SDK_INT <= 28
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 20);
        }
        MacroAccessibilityService svc = MacroAccessibilityService.get();
        if (svc == null) {
            Toast.makeText(this, "Chưa bật trợ năng AutoMacro", Toast.LENGTH_LONG).show();
            return;
        }
        saveConfig();
        moveTaskToBack(true);
        handler.postDelayed(() -> {
            float top = parsePct(scanTop, AutoRollPrefs.scanTop(this));
            float bottom = parsePct(scanBottom, AutoRollPrefs.scanBottom(this));
            float[] rect = AutoRollPrefs.scanRect(this);
            String path = svc.saveScanCrop(rect[0], rect[1], rect[2], rect[3]);
            Toast.makeText(this, path == null
                    ? "Không lưu được ảnh (cần Android 11+ và quyền lưu ảnh)"
                    : "Đã lưu: " + path, Toast.LENGTH_LONG).show();
        }, 700);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == 20) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                saveScanShot();
            } else {
                Toast.makeText(this, "Không có quyền lưu ảnh", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void refreshScanFields() {
        if (scanTop == null || scanBottom == null) return;
        float[] r = AutoRollPrefs.scanRect(this);
        scanTop.setText(String.format(java.util.Locale.US, "%.0f", r[1] * 100));
        scanBottom.setText(String.format(java.util.Locale.US, "%.0f", r[3] * 100));
    }

    private void refreshStatus() {
        statusText.setText("Trạng thái: " + AutoRollService.status()
                + " • Roll " + AutoRollService.rolls()
                + " • Mua " + AutoRollService.bought());
        String seen = AutoRollService.lastSeen();
        String lỗi = AutoRollService.lastError();
        String text = seen == null || seen.isEmpty()
                ? "OCR gần nhất: (chưa có)"
                : "OCR gần nhất: " + seen;
        if (lỗi != null && !lỗi.isEmpty()) text += "\nLỗi: " + lỗi;
        lastSeen.setText(text);
        refreshScanFields();
    }
}