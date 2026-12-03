package com.sunejqk.automacro;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Màn hình chính: trạng thái ba quyền (trợ năng, Shizuku, luồng màn hình),
 * công cụ (cắt ảnh mẫu, Auto Roll, phím nổi) và danh sách macro.
 */
public class MainActivity extends Activity {
    private static final int REQ_EXPORT = 10;
    private static final int REQ_IMPORT = 11;
    private static final int REQ_CAPTURE = 12;

    private final java.util.ArrayList<Macro> macros = new java.util.ArrayList<>();
    private LinearLayout macroContainer;
    private TextView emptyText;
    private TextView macroCount;

    private View dotA11y;
    private View dotShizuku;
    private View dotRoot;
    private View dotStream;
    private TextView a11yState;
    private TextView shizukuState;
    private TextView streamState;
    private TextView shizukuAction;
    private TextView rootState;
    private TextView rootAction;
    private TextView streamAction;
    private Button floatButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Mọi lỗi khởi tạo được hiện ra dưới dạng màn hình đỏ thay vì để app
        // tắt im lặng. Trước đây một lỗi trong onCreate là "mở lên tự tắt".
        try {
            buildUi();
        } catch (Throwable t) {
            CrashScreen.show(this, t);
        }
    }

    /** Giao diện chính. */
    private void buildUi() {
        setContentView(R.layout.activity_main);

        macroContainer = findViewById(R.id.macroContainer);
        emptyText = findViewById(R.id.emptyText);
        macroCount = findViewById(R.id.macroCount);
        a11yState = findViewById(R.id.a11yState);
        shizukuState = findViewById(R.id.shizukuState);
        streamState = findViewById(R.id.streamState);
        shizukuAction = findViewById(R.id.shizukuAction);
        rootState = findViewById(R.id.rootState);
        rootAction = findViewById(R.id.rootAction);
        dotRoot = findViewById(R.id.dotRoot);
        streamAction = findViewById(R.id.streamAction);
        dotA11y = findViewById(R.id.dotA11y);
        dotShizuku = findViewById(R.id.dotShizuku);
        dotStream = findViewById(R.id.dotStream);
        floatButton = findViewById(R.id.toolFloat);

        findViewById(R.id.rowA11y).setOnClickListener(v -> {
            if (MacroAccessibilityService.isConnected()) {
                toast("Trợ năng đang chạy");
            } else {
                openAccessibilitySettings();
            }
        });
        findViewById(R.id.rowRoot).setOnClickListener(v -> showRootSheet());
        findViewById(R.id.rowShizuku).setOnClickListener(v -> showShizukuSheet());
        findViewById(R.id.rowStream).setOnClickListener(v -> toggleStream());

        findViewById(R.id.toolCrop).setOnClickListener(v ->
                startActivity(new Intent(this, CropActivity.class)));
        findViewById(R.id.toolTemplates).setOnClickListener(v -> showTemplates());
        findViewById(R.id.toolAutoRoll).setOnClickListener(v ->
                startActivity(new Intent(this, AutoRollActivity.class)));
        findViewById(R.id.toolFloat).setOnClickListener(v -> toggleFloatingMenu());
        findViewById(R.id.addMacro).setOnClickListener(v -> {
            Macro m = Macro.blank();
            MacroStore.save(this, m);
            openEditor(m.id);
        });
        findViewById(R.id.addTft).setOnClickListener(v -> showTftTemplates());
        findViewById(R.id.stopAll).setOnClickListener(v -> {
            MacroRunnerService.stop(this);
            AutoRollService.stop(this);
            toast("Đã gửi lệnh dừng");
        });
        findViewById(R.id.moreMenu).setOnClickListener(v -> showMoreMenu());

        showCrashIfAny();

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        try {
            if (macroContainer != null) refreshMacros();
            refreshPermissions();
            updateFloatButton();
        } catch (Throwable t) {
            // Không để lỗi vẽ lại danh sách làm chết app.
            android.util.Log.e("AutoMacro", "refresh lỗi", t);
        }
    }

    // ------------------------------------------------------------- trạng thái

    private void refreshPermissions() {
        try {
            refreshPermissionsInner();
        } catch (Throwable t) {
            android.util.Log.e("AutoMacro", "refreshPermissions lỗi", t);
        }
    }

    private void refreshPermissionsInner() {
        boolean a11y = isAccessibilityEnabled();
        setDot(dotA11y, a11y);
        a11yState.setText(a11y ? "Đang chạy" : "Chưa bật — bấm để bật");

        // Root: đường chạm nhanh nhất, chỉ hiện khả dụng khi máy thật sự root.
        boolean rootReady = RootShell.isReady();
        setDot(dotRoot, rootReady);
        if (rootReady) {
            rootState.setText("Đang chạm qua root (" + RootShell.version() + ")");
            rootAction.setText("Ngắt");
        } else {
            String err = RootShell.lastError();
            rootState.setText(err.isEmpty() ? "Chưa bật (không bắt buộc)" : err);
            rootAction.setText("Kiểm tra ›");
        }
        updateModeLabel();

        if (ShizukuShell.isReady()) {
            setDot(dotShizuku, true);
            shizukuState.setText("Đã kết nối — chạm 1–3 ms");
            shizukuAction.setText("Ngắt");
        } else if (!ShizukuShell.isShizukuInstalled(this)) {
            setDot(dotShizuku, null);
            shizukuState.setText("Chưa cài (không bắt buộc)");
            shizukuAction.setText("Tìm hiểu ›");
        } else {
            setDot(dotShizuku, false);
            String err = ShizukuShell.lastError();
            shizukuState.setText(err == null || err.isEmpty()
                    ? "Đã cài — chưa kết nối" : err);
            shizukuAction.setText("Kết nối ›");
        }

        ScreenStream stream = ScreenStream.get(this);
        boolean live = stream.isReady();
        setDot(dotStream, live);
        if (live) {
            streamState.setText("Đang chạy — " + stream.frames() + " khung");
            streamAction.setText("Tắt");
        } else {
            streamState.setText("Chưa bật — dùng ảnh chụp (chậm hơn)");
            streamAction.setText("Bật ›");
        }
    }

    /** null = không áp dụng, false = chưa, true = đã. */
    private void setDot(View dot, Boolean on) {
        GradientDrawable g;
        if (on == null) {
            g = circle(Color.parseColor("#55636E"));
        } else if (on) {
            g = circle(Color.parseColor("#3DDC84"));
        } else {
            g = circle(Color.parseColor("#FFB020"));
        }
        dot.setBackground(g);
    }

    private static GradientDrawable circle(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    // -------------------------------------------------------------- Shizuku

    /**
     * Bảng Root: chỉ đường nhanh nhất. Không bắt buộc — máy không root dùng
     * Shizuku hoặc trợ năng vẫn đủ chức năng.
     */
    private void showRootSheet() {
        if (RootShell.isReady()) {
            new AlertDialog.Builder(this)
                    .setTitle("Root")
                    .setMessage("Đang chạy tiến trình root riêng để chạm bằng "
                            + "InputManager.injectInputEvent: 1–2 ms mỗi cú, nhanh nhất "
                            + "trong ba đường và không huỷ cử chỉ đang chạm.\n\n"
                            + "Phiên bản: " + RootShell.version())
                    .setPositiveButton("Ngắt", (d, w) -> {
                        RootShell.stop();
                        refreshPermissions();
                    })
                    .setNegativeButton("Đóng", null)
                    .show();
            return;
        }
        // Chưa kết nối: kiểm tra máy có su không rồi mới đưa ra lời mời.
        new AlertDialog.Builder(this)
                .setTitle("Root")
                .setMessage("Root cho phép chạm 1–2 ms và không cần cài app phụ.\n\n"
                        + "Máy cần đã root (Magisk, KernelSU hoặc APatch). Nếu không có "
                        + "root, hãy dùng Shizuku — cũng 1–3 ms và không cần root.")
                .setPositiveButton("Kiểm tra", (d, w) -> connectRoot())
                .setNegativeButton("Đóng", null)
                .show();
    }

    private void connectRoot() {
        toast("Đang kiểm tra root…");
        RootShell.connect(this, (ok, msg) -> runOnUiThread(() -> {
            toast(msg);
            refreshPermissions();
        }));
    }

    /**
     * Hiện đúng một dòng "Chế độ chạm" để người dùng biết đang ở mức nào:
     * root < Shizuku < trợ năng, theo thứ tự nhanh chậm.
     */
    private void updateModeLabel() {
        try {
            TextView mode = findViewById(R.id.modeValue);
            if (mode == null) return;
            String m = RootShell.activeMode();
            String label;
            if ("root".equals(m)) label = "Root — 1–2 ms/cú";
            else if ("shizuku".equals(m)) label = "Shizuku — 1–3 ms/cú";
            else label = "Trợ năng — 30–60 ms/cú";
            mode.setText(label);
        } catch (Throwable ignored) {
        }
    }

    private void showShizukuSheet() {
        if (ShizukuShell.isReady()) {
            new AlertDialog.Builder(this)
                    .setTitle("Shizuku")
                    .setMessage("Đang chạm qua Shizuku: 1–3 ms mỗi cú, không huỷ cử chỉ đang chạm.\n\n"
                            + "Nếu ngắt, app quay lại dịch vụ trợ năng (~30–60 ms).")
                    .setPositiveButton("Ngắt", (d, w) -> {
                        ShizukuShell.disconnect();
                        refreshPermissions();
                    })
                    .setNegativeButton("Đóng", null)
                    .show();
            return;
        }
        if (!ShizukuShell.isShizukuInstalled(this)) {
            new AlertDialog.Builder(this)
                    .setTitle("Shizuku chưa được cài")
                    .setMessage("Shizuku cho phép app chạy code với quyền adb shell, nhờ đó "
                            + "chạm bằng InputManager.injectInputEvent chỉ tốn 1–3 ms thay vì "
                            + "30–60 ms, và không huỷ cử chỉ khác đang chạm.\n\n"
                            + "Cách bật (không cần root):\n"
                            + "1. Cài Shizuku từ CH Play.\n"
                            + "2. Bật Tùy chọn nhà phát triển → Gỡ lỗi không dây.\n"
                            + "3. Mở Shizuku → Bắt đầu.\n"
                            + "4. Quay lại đây bấm Kết nối → Cho phép.\n\n"
                            + "Không bắt buộc: app vẫn đủ chức năng với dịch vụ trợ năng.")
                    .setPositiveButton("Đóng", null)
                    .show();
            return;
        }
        if (!ShizukuShell.isServerRunning()) {
            new AlertDialog.Builder(this)
                    .setTitle("Shizuku chưa chạy")
                    .setMessage("Mở Shizuku và bấm Bắt đầu, sau đó quay lại đây.\n\n"
                            + "Máy không root phải bật lại Shizuku sau mỗi lần khởi động máy.")
                    .setPositiveButton("Mở Shizuku", (d, w) -> {
                        if (!ShizukuShell.openShizuku(this)) toast("Không mở được Shizuku");
                    })
                    .setNegativeButton("Đóng", null)
                    .show();
            return;
        }
        if (!ShizukuShell.hasPermission()) {
            new AlertDialog.Builder(this)
                    .setTitle("Cấp quyền Shizuku")
                    .setMessage("Khi hộp thoại hiện lên, chọn “Cho phép”.")
                    .setPositiveButton("Yêu cầu quyền", (d, w) -> {
                        ShizukuShell.requestPermission();
                        toast("Chọn Cho phép trong hộp thoại Shizuku");
                    })
                    .setNegativeButton("Đóng", null)
                    .show();
            return;
        }
        toast("Đang kết nối Shizuku…");
        ShizukuShell.connect(this, (ok, message) -> runOnUiThread(() -> {
            toast(message);
            refreshPermissions();
        }));
    }

    /** Bật luồng màn hình hoặc tắt nếu đang chạy. */
    private void toggleStream() {
        ScreenStream stream = ScreenStream.get(this);
        if (stream.isReady()) {
            ScreenCaptureService.stop(this);
            toast("Đã tắt luồng màn hình");
            new android.os.Handler(getMainLooper()).postDelayed(this::refreshPermissions, 500);
            return;
        }
        MediaProjectionManager mpm =
                (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_CAPTURE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_CAPTURE) {
            if (resultCode != RESULT_OK || data == null) {
                toast("Bạn chưa cho phép ghi màn hình");
                return;
            }
            ScreenCaptureService.start(this, resultCode, data);
            toast("Đang bật luồng màn hình…");
            new android.os.Handler(getMainLooper()).postDelayed(() -> {
                ScreenStream s = ScreenStream.get(this);
                if (s.isReady()) {
                    toast("Luồng màn hình đã chạy");
                } else {
                    String err = s.lastError();
                    toast("Không bật được luồng: " + (err == null ? "không rõ" : err));
                }
                refreshPermissions();
            }, 1200);
            return;
        }
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_EXPORT) {
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new Exception("no stream");
                out.write(MacroStore.exportAll(this).getBytes(StandardCharsets.UTF_8));
                toast("Đã xuất macro");
            } catch (Exception e) {
                toast("Xuất thất bại: " + e.getMessage());
            }
        } else if (requestCode == REQ_IMPORT) {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new Exception("no stream");
                String json = new String(readAll(in), StandardCharsets.UTF_8);
                int n = MacroStore.importJson(this, json);
                toast("Đã nhập " + n + " macro");
                refreshMacros();
            } catch (Exception e) {
                toast("Nhập thất bại: " + e.getMessage());
            }
        }
    }

    // ------------------------------------------------------------------ macro

    private void refreshMacros() {
        macros.clear();
        macros.addAll(MacroStore.list(this));
        macroContainer.removeAllViews();
        for (Macro m : macros) {
            macroContainer.addView(buildRow(m));
        }
        emptyText.setVisibility(macros.isEmpty() ? View.VISIBLE : View.GONE);
        macroCount.setText(macros.size() + " macro");
    }

    private View buildRow(Macro m) {
        View v = getLayoutInflater().inflate(R.layout.row_macro, macroContainer, false);
        ((TextView) v.findViewById(R.id.macroName)).setText(m.name);
        TextView badge = v.findViewById(R.id.macroBadge);
        badge.setText(m.loopCount == 0 ? "∞" : m.loopCount + "×");
        int images = 0;
        int taps = 0;
        for (MacroAction a : m.actions) {
            if (a.usesImage()) images++;
            else if (a.type == MacroAction.Type.TAP || a.type == MacroAction.Type.TAP_COLOR) taps++;
        }
        StringBuilder summary = new StringBuilder();
        summary.append(m.actions.size()).append(" bước");
        if (images > 0) summary.append(" • ").append(images).append(" nhận diện ảnh");
        if (taps > 0) summary.append(" • ").append(taps).append(" chạm");
        summary.append(" • nghỉ ").append(m.stepDelayMs).append("ms");
        ((TextView) v.findViewById(R.id.macroSummary)).setText(summary.toString());
        v.findViewById(R.id.runButton).setOnClickListener(x -> runMacro(m));
        v.findViewById(R.id.editButton).setOnClickListener(x -> openEditor(m.id));
        v.findViewById(R.id.deleteButton).setOnClickListener(x -> deleteMacro(m));
        return v;
    }

    private void openEditor(String id) {
        Intent i = new Intent(this, MacroEditActivity.class);
        i.putExtra(MacroEditActivity.EXTRA_MACRO_ID, id);
        startActivity(i);
    }

    private void runMacro(Macro m) {
        if (MacroRunnerService.isRunning() || AutoRollService.isRunning()) {
            toast("Đang có macro/Auto Roll chạy — bấm Dừng trước");
            return;
        }
        if (!isAccessibilityEnabled() && !ShizukuShell.isReady() && !RootShell.isReady()) {
            new AlertDialog.Builder(this)
                    .setTitle("Cần quyền thao tác")
                    .setMessage("AutoMacro cần một trong ba đường để chạm/vuốt thay bạn:\n\n"
                            + "• Trợ năng — luôn dùng được (30–60 ms/cú)\n"
                            + "• Shizuku — không cần root (1–3 ms/cú)\n"
                            + "• Root — nhanh nhất (1–2 ms/cú)")
                    .setPositiveButton("Mở Cài đặt", (d, w) -> openAccessibilitySettings())
                    .setNegativeButton("Đóng", null)
                    .show();
            return;
        }
        MacroRunnerService.start(this, m.id);
        toast("Đang chạy: " + m.name + " — chuyển sang game");
    }

    private void deleteMacro(Macro m) {
        new AlertDialog.Builder(this)
                .setTitle("Xoá macro?")
                .setMessage(m.name)
                .setPositiveButton("Xoá", (d, w) -> {
                    MacroStore.delete(this, m.id);
                    refreshMacros();
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    // ----------------------------------------------------------------- công cụ

    private void showTemplates() {
        List<String> ids = TemplateStore.list(this);
        if (ids.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("Chưa có ảnh mẫu")
                    .setMessage("Ảnh mẫu là một chi tiết nhỏ trên màn hình (icon, chữ, nút) "
                            + "mà app sẽ tự tìm rồi chạm vào.\n\n"
                            + "Bấm ✂ Cắt ảnh mẫu, kéo khung quanh chi tiết cần nhận diện, "
                            + "đặt tên và lưu.")
                    .setPositiveButton("Cắt ảnh mẫu", (d, w) ->
                            startActivity(new Intent(this, CropActivity.class)))
                    .setNegativeButton("Đóng", null)
                    .show();
            return;
        }
        String[] labels = new String[ids.size()];
        for (int i = 0; i < ids.size(); i++) {
            labels[i] = TemplateStore.label(this, ids.get(i));
        }
        new AlertDialog.Builder(this)
                .setTitle("Ảnh mẫu (" + ids.size() + ")")
                .setItems(labels, (d, which) -> showTemplateDetail(ids.get(which)))
                .setNeutralButton("＋ Tạo mẫu", (d, w) ->
                        startActivity(new Intent(this, CropActivity.class)))
                .setNegativeButton("Đóng", null)
                .show();
    }

    private void showTemplateDetail(String id) {
        new AlertDialog.Builder(this)
                .setTitle(TemplateStore.label(this, id))
                .setMessage("Mẫu này dùng trong bước “Chạm vào ảnh” của macro.\n\n"
                        + "App sẽ tự chụp màn hình, dò mẫu này rồi chạm đúng vị trí tìm thấy "
                        + "— toạ độ không bị lệch khi đổi máy hoặc đổi độ phân giải.")
                .setPositiveButton("Đổi tên", (d, w) -> renameTemplate(id))
                .setNeutralButton("Xoá", (d, w) -> {
                    TemplateStore.delete(this, id);
                    toast("Đã xoá mẫu");
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    private void renameTemplate(String id) {
        android.widget.EditText input = new android.widget.EditText(this);
        input.setText(TemplateStore.label(this, id));
        input.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this)
                .setTitle("Đổi tên mẫu")
                .setView(input)
                .setPositiveButton("Lưu", (d, w) -> {
                    TemplateStore.setLabel(this, id, input.getText().toString().trim());
                    showTemplates();
                })
                .setNegativeButton("Huỷ", null)
                .show();
    }

    private void showTftTemplates() {
        String[] items = {
                "TFT - Vòng trận (mở game, chờ, bấm Sẵn sàng)",
                "TFT - Vòng shop (quét 5 ô tướng + refresh)",
                "Nhận diện ảnh - mẫu nút bấm (ví dụ)"
        };
        new AlertDialog.Builder(this)
                .setTitle("Mẫu có sẵn")
                .setItems(items, (d, which) -> {
                    Macro m;
                    if (which == 0) m = Macro.tftMatchTemplate();
                    else if (which == 1) m = Macro.tftShopTemplate();
                    else m = Macro.imageTemplate();
                    MacroStore.save(this, m);
                    toast("Toạ độ trong mẫu chỉ là ước lượng — chỉnh theo màn hình của bạn");
                    openEditor(m.id);
                })
                .show();
    }

    private void showMoreMenu() {
        String[] items = {"Xuất macro (JSON)", "Nhập macro (JSON)", "Hướng dẫn",
                "Kiểm tra quyền", "Lịch sử lỗi", "Chia sẻ APK lên Drive"};
        new AlertDialog.Builder(this)
                .setTitle("Khác")
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0: {
                            Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                            create.addCategory(Intent.CATEGORY_OPENABLE);
                            create.setType("application/json");
                            create.putExtra(Intent.EXTRA_TITLE, "automacro-backup.json");
                            startActivityForResult(create, REQ_EXPORT);
                            break;
                        }
                        case 1: {
                            Intent open = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                            open.addCategory(Intent.CATEGORY_OPENABLE);
                            open.setType("*/*");
                            startActivityForResult(open, REQ_IMPORT);
                            break;
                        }
                        case 2:
                            showHelp();
                            break;
                        case 3:
                            showDiagnostics();
                            break;
                        case 4:
                            showCrashLog();
                            break;
                        default:
                            shareApk();
                            break;
                    }
                })
                .show();
    }

    /**
     * Chia sẻ chính APK đang chạy qua Drive/ứng dụng khác.
     *
     * <p>Lý do có mục này: lỗi cài phổ biến nhất không phải APK hỏng mà là
     * <b>tải thiếu</b> (mạng đứt giữa đường) — trình cài chỉ báo chung chung
     * "problem parsing the package (33)". Gửi thẳng file đang chạy được qua
     * Drive/Telegram/Zalo là cách chắc chắn nhất để bản sao bên kia cài được.</p>
     */
    private void shareApk() {
        try {
            android.content.pm.ApplicationInfo info = getApplicationInfo();
            java.io.File apk = new java.io.File(info.sourceDir);
            android.net.Uri uri = ApkProvider.uriFor(this);
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("application/vnd.android.package-archive");
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.putExtra(Intent.EXTRA_SUBJECT, "AutoMacro APK");
            share.putExtra(Intent.EXTRA_TEXT,
                    "AutoMacro " + versionLabel() + " — " + apk.length() + " byte");
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share, "Gửi APK qua"));
        } catch (Throwable t) {
            // Không có FileProvider (bản cũ) hoặc thiếu app nhận: nói rõ đường dẫn.
            new AlertDialog.Builder(this)
                    .setTitle("Chia sẻ APK")
                    .setMessage("Không mở được hộp chia sẻ: " + t.getClass().getSimpleName()
                            + "\n\nĐường dẫn file:\n" + getApplicationInfo().sourceDir)
                    .setPositiveButton("Đóng", null)
                    .show();
        }
    }

    private String versionLabel() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "";
        }
    }

    /** Nếu lần mở trước app bị tắt đột ngột, hiện log cho người dùng. */
    private void showCrashIfAny() {
        String crash = App.lastCrash(this);
        if (crash.isEmpty()) return;
        new AlertDialog.Builder(this)
                .setTitle("Lần mở trước app bị dừng")
                .setMessage("AutoMacro đã tắt đột ngột. Thông tin kỹ thuật bên dưới giúp "
                        + "xác định nguyên nhân:\n\n" + shortCrash(crash))
                .setPositiveButton("Xem đầy đủ", (d, w) -> showCrashLog())
                .setNeutralButton("Sao chép", (d, w) -> {
                    android.content.ClipboardManager cm =
                            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("AutoMacro", crash));
                    toast("Đã sao chép log");
                })
                .setNegativeButton("Bỏ qua", (d, w) -> App.clearCrash(this))
                .show();
    }

    /** Vài dòng quan trọng nhất: loại lỗi + 3 dòng đầu của stack. */
    private static String shortCrash(String crash) {
        String[] lines = crash.split("\n");
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        for (String line : lines) {
            if (line.startsWith("Thời điểm") || line.startsWith("Thiết bị")
                    || line.startsWith("Phiên bản")) {
                sb.append(line).append('\n');
            }
        }
        for (String line : lines) {
            String t = line.trim();
            if (t.contains("Exception") || t.contains("Error:")) {
                sb.append(t).append('\n');
                break;
            }
        }
        for (String line : lines) {
            if (line.trim().startsWith("at ") && shown < 3) {
                sb.append(line.trim()).append('\n');
                shown++;
            }
        }
        return sb.toString();
    }

    private void showCrashLog() {
        String crash = App.lastCrash(this);
        if (crash.isEmpty()) {
            toast("Không có lỗi nào được ghi lại");
            return;
        }
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        TextView tv = new TextView(this);
        tv.setText(crash);
        tv.setTextSize(11);
        tv.setTextColor(0xFFE8EDF2);
        tv.setTypeface(android.graphics.Typeface.MONOSPACE);
        tv.setPadding(28, 28, 28, 28);
        scroll.addView(tv);
        new AlertDialog.Builder(this)
                .setTitle("Lịch sử lỗi")
                .setView(scroll)
                .setPositiveButton("Sao chép", (d, w) -> {
                    android.content.ClipboardManager cm =
                            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("AutoMacro", crash));
                    toast("Đã sao chép log");
                })
                .setNeutralButton("Xoá", (d, w) -> {
                    App.clearCrash(this);
                    toast("Đã xoá log");
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    private void showDiagnostics() {
        StringBuilder sb = new StringBuilder();
        sb.append("Trợ năng: ").append(isAccessibilityEnabled() ? "bật" : "TẮT").append('\n');
        sb.append("Shizuku: ");
        if (ShizukuShell.isReady()) {
            sb.append("sẵn sàng (chạm 1–3 ms)");
        } else if (!ShizukuShell.isShizukuInstalled(this)) {
            sb.append("chưa cài");
        } else if (!ShizukuShell.isServerRunning()) {
            sb.append("chưa chạy");
        } else if (!ShizukuShell.hasPermission()) {
            sb.append("chưa cấp quyền");
        } else {
            sb.append("chưa kết nối");
        }
        sb.append('\n');
        ScreenStream s = ScreenStream.get(this);
        sb.append("Luồng màn hình: ").append(s.isReady()
                ? s.frames() + " khung, " + s.size()[0] + "×" + s.size()[1] : "tắt").append('\n');
        sb.append("Ảnh mẫu: ").append(TemplateStore.count(this)).append('\n');
        sb.append("Macro: ").append(MacroStore.list(this).size()).append('\n');
        MacroAccessibilityService svc = MacroAccessibilityService.get();
        if (svc != null) {
            android.graphics.Point p = svc.screenSize();
            sb.append("Màn hình: ").append(p.x).append("×").append(p.y);
        }
        new AlertDialog.Builder(this)
                .setTitle("Chẩn đoán")
                .setMessage(sb.toString())
                .setPositiveButton("Đóng", null)
                .show();
    }

    private void showHelp() {
        new AlertDialog.Builder(this)
                .setTitle("Cách dùng")
                .setMessage("1. Bật DỊCH VỤ TRỢ NĂNG — bắt buộc để chạm/vuốt.\n\n"
                        + "2. (Khuyến nghị) Kết nối SHIZUKU — chạm nhanh 1–3 ms thay vì 30–60 ms.\n\n"
                        + "3. (Khuyến nghị) Bật LUỒNG MÀN HÌNH — đọc màn hình nhanh hơn nhiều so "
                        + "với ảnh chụp từng lần, dùng cho cả nhận diện ảnh lẫn Auto Roll.\n\n"
                        + "4. Tạo macro: bấm ＋ Macro mới, thêm các bước:\n"
                        + "   • Chạm theo toạ độ (% màn hình)\n"
                        + "   • Chạm vào ảnh — tự tìm ảnh mẫu rồi chạm đúng chỗ (không lệch khi "
                        + "đổi máy)\n"
                        + "   • Chờ ảnh xuất hiện — dừng đúng lúc màn hình đã tải xong\n"
                        + "   • Chạm theo màu — tìm điểm ảnh có màu chỉ định\n\n"
                        + "5. Cắt ảnh mẫu: mở đúng màn hình cần nhận diện, bấm ✂ Cắt ảnh mẫu, "
                        + "kéo khung quanh chi tiết KHÔNG đổi (icon, chữ, viền nút). Tránh vùng "
                        + "có số, thanh máu hay hiệu ứng động.")
                .setPositiveButton("Đã hiểu", null)
                .show();
    }

    private void toggleFloatingMenu() {
        boolean enable = !FloatingMenuPrefs.enabled(this);
        FloatingMenuPrefs.setEnabled(this, enable);
        MacroAccessibilityService svc = MacroAccessibilityService.get();
        if (enable) {
            if (svc != null) {
                svc.showFloatingMenu();
                toast("Đã bật phím nổi");
            } else {
                toast("Bật dịch vụ trợ năng AutoMacro để dùng phím nổi");
                openAccessibilitySettings();
            }
        } else if (svc != null) {
            svc.hideFloatingMenu();
        }
        updateFloatButton();
    }

    private void updateFloatButton() {
        if (floatButton == null) return;
        floatButton.setText(FloatingMenuPrefs.enabled(this) ? "🕹 Phím nổi: BẬT" : "🕹 Phím nổi");
    }

    // ------------------------------------------------------------- trợ năng

    private boolean isAccessibilityEnabled() {
        if (MacroAccessibilityService.isConnected()) return true;
        String flat = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (flat == null) return false;
        ComponentName me = new ComponentName(this, MacroAccessibilityService.class);
        return flat.toLowerCase().contains(me.flattenToString().toLowerCase());
    }

    private void openAccessibilitySettings() {
        toast("Tìm AutoMacro và bật dịch vụ trợ năng");
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (Exception e) {
            toast("Không mở được Cài đặt trợ năng");
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        return out.toByteArray();
    }
}
