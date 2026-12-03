package com.sunejqk.automacro;

import android.app.Activity;
import android.app.AlertDialog;
import android.Manifest;
import android.content.Intent;
import android.graphics.Bitmap;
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
        try {
            buildUi();
        } catch (Throwable t) {
            CrashScreen.show(this, t);
        }
    }

    private void buildUi() {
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
        findViewById(R.id.enableStream).setOnClickListener(v -> toggleStream());
        findViewById(R.id.checkDirectRead).setOnClickListener(v -> checkDirectRead());
        findViewById(R.id.resetTftPreset).setOnClickListener(v -> resetTftPreset());
        findViewById(R.id.autoDetectShop).setOnClickListener(v -> autoDetectShop());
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
        ScreenStream stream = ScreenStream.get(this);
        if (stream.isReady()) stream.setPaused(false);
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
    /** Kéo khung trên ảnh chụp hiện tại, lưu luôn vùng quét. */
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
        if (requestCode == REQ_CAPTURE) {
            if (resultCode != RESULT_OK || data == null) {
                Toast.makeText(this, "Bạn chưa cấp quyền chia sẻ màn hình", Toast.LENGTH_LONG).show();
                return;
            }
            // Android 14+: phải có foreground service loại mediaProjection
            // đang chạy TRƯỚC khi gọi getMediaProjection → giao cho service.
            ScreenCaptureService.start(this, resultCode, data);
            Toast.makeText(this, "Đang bật luồng màn hình…", Toast.LENGTH_SHORT).show();
            handler.postDelayed(() -> {
                ScreenStream stream = ScreenStream.get(this);
                if (stream.isReady()) {
                    Toast.makeText(this, "Luồng màn hình đã bật — Auto Roll đọc liên tục",
                            Toast.LENGTH_LONG).show();
                } else {
                    String why = stream.lastError();
                    new AlertDialog.Builder(this)
                            .setTitle("Không bật được luồng màn hình")
                            .setMessage((why.isEmpty() ? "Service không khởi động được." : why)
                                    + "\n\nAuto Roll vẫn chạy bằng ảnh chụp trợ năng "
                                    + "(~2–4 ảnh/giây).")
                            .setPositiveButton("Dùng ảnh chụp", null)
                            .setNeutralButton("Thử lại", (d, w) -> toggleStream())
                            .show();
                }
            }, 1200);
            return;
        }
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

    /**
     * Tự dò vùng shop trên ảnh chụp hiện tại: tìm 5 thẻ tướng dạng dải sáng
     * trên nền tối, suy ra hình chữ nhật vùng quét, rồi lưu. Người dùng vẫn
     * có thể kéo khung để chỉnh lại sau đó.
     */
    private void autoDetectShop() {
        MacroAccessibilityService svc = MacroAccessibilityService.get();
        if (svc == null) {
            Toast.makeText(this, "Bật trợ năng AutoMacro trước", Toast.LENGTH_LONG).show();
            return;
        }
        final Bitmap shot = svc.screenshotSync();
        if (shot == null) {
            Toast.makeText(this, "Không chụp được màn hình", Toast.LENGTH_LONG).show();
            return;
        }
        final int w = shot.getWidth();
        final int h = shot.getHeight();
        final int[] px = new int[w];
        final int[] out = new int[4];
        final boolean[] ok = new boolean[1];
        new Thread(() -> {
            try {
                findShopRect(shot, out, ok);
            } finally {
                shot.recycle();
            }
            runOnUiThread(() -> {
                if (!ok[0]) {
                    Toast.makeText(this, "Không thấy khung shop — hãy kéo khung tay",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                AutoRollPrefs.saveScanRect(this,
                        out[0] / (float) w, out[1] / (float) h,
                        out[2] / (float) w, out[3] / (float) h);
                // Đổi lại nằm ở nửa phải, thấp hơn shop một chút.
                AutoRollPrefs.saveRefresh(this, 0.93f, 0.79f);
                loadConfig();
                Toast.makeText(this, "Đã nhận diện vùng shop — kiểm tra bằng 👁",
                        Toast.LENGTH_LONG).show();
            });
        }, "shop-detect").start();
    }

    /** Dò dải chứa 5 thẻ shop: vùng sáng hơn nền, cao ~25–40% màn hình. */
    private void findShopRect(Bitmap shot, int[] out, boolean[] ok) {
        int w = shot.getWidth();
        int h = shot.getHeight();
        int cols = 64;
        int rows = Math.min(400, h / 4);
        float[] rowLum = new float[rows];
        int stepX = Math.max(1, w / cols);
        for (int ry = 0; ry < rows; ry++) {
            int y = ry * h / rows;
            double sum = 0;
            int n = 0;
            for (int x = 0; x < w; x += stepX) {
                int px = shot.getPixel(x, y);
                sum += 0.299 * (px >> 16 & 0xFF) + 0.587 * (px >> 8 & 0xFF)
                        + 0.114 * (px & 0xFF);
                n++;
            }
            rowLum[ry] = (float) (sum / Math.max(1, n));
        }
        // Tìm run các hàng sáng đáng kể trong nửa trên màn hình.
        int bestStart = -1;
        int bestEnd = -1;
        int bestLen = 0;
        for (int ry = 0; ry < rows / 2; ry++) {
            if (rowLum[ry] < 55) continue;
            int start = ry;
            int end = ry;
            while (end + 1 < rows / 2 && rowLum[end + 1] >= 55) end++;
            int len = end - start;
            if (len > bestLen && len > rows / 30) {
                bestLen = len;
                bestStart = start;
                bestEnd = end;
            }
            ry = end;
        }
        if (bestStart < 0 || bestLen < rows / 30) return;
        int y0 = Math.max(0, bestStart * h / rows - h / 100);
        int y1 = Math.min(h, (bestEnd + 1) * h / rows + h / 100);
        // Tìm biên trái/phải của dải: cột có độ sáng cao hơn nền.
        int top = (y0 + y1) / 2;
        int bandH = Math.max(8, (y1 - y0) / 3);
        int left = 0;
        int right = w - 1;
        for (int x = 0; x < w / 2; x += 2) {
            double s = 0;
            for (int y = top - bandH / 2; y < top + bandH / 2; y += 3) {
                int px = shot.getPixel(x, Math.max(0, Math.min(h - 1, y)));
                s += 0.299 * (px >> 16 & 0xFF) + 0.587 * (px >> 8 & 0xFF)
                        + 0.114 * (px & 0xFF);
            }
            if (s / Math.max(1, bandH / 3) > 45) {
                left = Math.max(0, x - 4);
                break;
            }
        }
        for (int x = w - 1; x > w / 2; x -= 2) {
            double s = 0;
            for (int y = top - bandH / 2; y < top + bandH / 2; y += 3) {
                int px = shot.getPixel(x, Math.max(0, Math.min(h - 1, y)));
                s += 0.299 * (px >> 16 & 0xFF) + 0.587 * (px >> 8 & 0xFF)
                        + 0.114 * (px & 0xFF);
            }
            if (s / Math.max(1, bandH / 3) > 45) {
                right = Math.min(w - 1, x + 4);
                break;
            }
        }
        out[0] = left;
        out[1] = y0;
        out[2] = right;
        out[3] = y1;
        ok[0] = true;
    }

    /**
     * Cho biết game đang mở có cung cấp text cho trợ năng hay không.
     * Có → Auto Roll đọc trực tiếp, không cần chụp/OCR. Không → buộc phải OCR.
     */
    private void checkDirectRead() {
        MacroAccessibilityService svc = MacroAccessibilityService.get();
        if (svc == null) {
            Toast.makeText(this, "Bật trợ năng AutoMacro trước", Toast.LENGTH_LONG).show();
            return;
        }
        moveTaskToBack(true);
        handler.postDelayed(() -> {
            String summary = svc.describeUiLabels();
            String msg;
            if (summary.isEmpty()) {
                msg = "Game KHÔNG cung cấp nội dung cho trợ năng "
                        + "(engine tự vẽ). Auto Roll phải chụp màn hình + OCR.";
            } else {
                msg = "Game CÓ cho đọc trực tiếp. " + summary
                        + "\n\nAuto Roll sẽ ưu tiên đọc trực tiếp, chỉ OCR khi cần.";
            }
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            new AlertDialog.Builder(this)
                    .setTitle("Đọc trực tiếp từ game")
                    .setMessage(msg)
                    .setPositiveButton("OK", null)
                    .show();
        }, 800);
    }

    private static final int REQ_CAPTURE = 40;

    /** Bật/tắt luồng khung hình MediaProjection. */
    private void toggleStream() {
        ScreenStream stream = ScreenStream.get(this);
        if (stream.isReady() && stream.frames() == 0) {
            // Có quyền nhưng chưa nhận được khung nào: thường do secure flag.
            stream.stop();
            new AlertDialog.Builder(this)
                    .setTitle("Luồng không nhận được khung hình")
                    .setMessage("Đã cấp quyền nhưng không có khung nào. Nguyên nhân thường gặp:\n\n"
                            + "• App đang mở có bật chống chụp màn hình (FLAG_SECURE).\n"
                            + "• Một app khác đang giữ MediaProjection.\n"
                            + "• Android 14+ chặn chia sẻ lại hình ảnh.\n\n"
                            + "Auto Roll vẫn chạy bằng ảnh chụp trợ năng.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        if (stream.isReady()) {
            stream.stop();
            ScreenCaptureService.stop(this);
            Toast.makeText(this, "Đã tắt luồng màn hình", Toast.LENGTH_SHORT).show();
            return;
        }
        ScreenStream.requestPermission(this, REQ_CAPTURE);
    }

    /** Đưa vùng quét và nút Roll về đúng bố cục shop TFT VN (5 thẻ, dải trên). */
    private void resetTftPreset() {
        AutoRollPrefs.saveScanRect(this, 0.33f, 0.295f, 1.0f, 0.365f);
        AutoRollPrefs.saveRefresh(this, 0.93f, 0.746f);
        loadConfig();
        Toast.makeText(this, "Đã đặt lại vùng quét + nút Đổi lại theo mẫu TFT",
                Toast.LENGTH_LONG).show();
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
        String boughtName = AutoRollService.lastBoughtName();
        String lỗi = AutoRollService.lastError();
        String via = AutoRollService.foundVia();
        String text = seen == null || seen.isEmpty()
                ? "Đọc được gần nhất: (chưa có)"
                : (via.isEmpty() ? "OCR gần nhất: " : "Đọc trực tiếp: ") + seen;
        if (boughtName != null && !boughtName.isEmpty()) {
            text += "\nĐã mua gần nhất: " + boughtName;
        }
        if (lỗi != null && !lỗi.isEmpty()) text += "\nLỗi: " + lỗi;
        ScreenStream stream = ScreenStream.get(this);
        long readMs = AutoRollService.readMs();
        String src = stream.isReady()
                ? "Nguồn: luồng màn hình (" + stream.frames() + " khung)"
                  + (readMs > 0 ? " • OCR gần nhất " + readMs + " ms" : "")
                  + " • chạm: " + RootShell.activeMode()
                : "Nguồn: ảnh chụp trợ năng (~2–4 ảnh/s)";
        lastSeen.setText(src + "\n" + text);
        refreshScanFields();
    }
}