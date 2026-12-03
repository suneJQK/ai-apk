package com.sunejqk.automacro;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.drawable.GradientDrawable;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Cầu nối duy nhất tới hệ thống để thực hiện thao tác.
 * Chỉ chạy cử chỉ do người dùng bấm trong macro; không đọc/gửi nội dung màn hình.
 */
public class MacroAccessibilityService extends AccessibilityService {

    public interface ControllerListener {
        void onStartPause();

        void onStop();

        void onPick();

        void onClose();
    }

    private static MacroAccessibilityService instance;
    private static ControllerListener controllerListener;

    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;

    private LinearLayout controllerView;
    private TextView controllerStatus;
    private Button controllerStartPause;
    private String lastStatus = "Sẵn sàng";
    private boolean lastRunning = false;
    private boolean lastPaused = false;

    private View pickerView;
    private boolean picking = false;
    private String pickerOrigin = PickStore.ORIGIN_CONTROLLER;

    private LinearLayout floatingView;
    private LinearLayout floatingMenu;
    private boolean floatingExpanded = false;

    private View scanOverlayView;
    private FrameLayout championPanel;
    private LinearLayout championList;
    private EditText championSearchBox;
    private TextView championHint;
    private final Set<String> championPicked = new HashSet<>();
    private String championFilter = "";

    public static MacroAccessibilityService get() {
        return instance;
    }

    public static boolean isConnected() {
        return instance != null;
    }

    public static void setControllerListener(ControllerListener listener) {
        controllerListener = listener;
    }

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (FloatingMenuPrefs.enabled(this)) showFloatingMenu();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Không cần đọc sự kiện cho macro toạ độ cố định.
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public boolean onUnbind(Intent intent) {
        cleanup();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        cleanup();
        super.onDestroy();
    }

    private void cleanup() {
        hideController();
        hideFloatingMenu();
        hideChampionPicker();
        hideScanArea();
        cancelPicker();
        instance = null;
    }

    // ------------------------- Cử chỉ -------------------------

    public boolean tapSync(float x, float y, long durationMs) {
        return gestureSync(x, y, x, y, durationMs);
    }

    /**
     * Chạm mua nhanh: giữ ngón ngắn nhất có thể (game chỉ cần nhận ACTION_UP)
     * và không chờ callback hoàn tất — chờ callback tốn thêm cả một chu kỳ
     * vsync (~16–34 ms) sau khi ngón đã nhấc.
     */
    public boolean tapSync(float x, float y) {
        return gestureSync(x, y, x, y, 40);
    }

    /** Chạm không chờ kết quả: dùng khi đã biết trước thao tác hợp lệ. */
    public void tapFast(float x, float y) {
        main.post(() -> {
            if (instance == null) return;
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(x, y);
            GestureDescription gesture = new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(path, 0, 30))
                    .build();
            try {
                dispatchGesture(gesture, null, main);
            } catch (Exception ignored) {
            }
        });
    }

    public boolean swipeSync(float x1, float y1, float x2, float y2, long durationMs) {
        return gestureSync(x1, y1, x2, y2, durationMs);
    }

    private boolean gestureSync(float x1, float y1, float x2, float y2, long durationMs) {
        if (instance == null) return false;
        final long duration = Math.max(1, durationMs);
        final CountDownLatch latch = new CountDownLatch(1);
        final boolean[] ok = {false};
        main.post(() -> {
            if (instance == null) {
                latch.countDown();
                return;
            }
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(x1, y1);
            if (x1 != x2 || y1 != y2) path.lineTo(x2, y2);
            GestureDescription gesture = new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(path, 0, duration))
                    .build();
            boolean dispatched = dispatchGesture(gesture, new GestureResultCallback() {
                @Override
                public void onCompleted(GestureDescription gestureDescription) {
                    ok[0] = true;
                    latch.countDown();
                }

                @Override
                public void onCancelled(GestureDescription gestureDescription) {
                    latch.countDown();
                }
            }, main);
            if (!dispatched) latch.countDown();
        });
        try {
            return latch.await(duration + 5000, TimeUnit.MILLISECONDS) && ok[0];
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public boolean globalSync(int action) {
        if (instance == null) return false;
        final CountDownLatch latch = new CountDownLatch(1);
        final boolean[] ok = {false};
        main.post(() -> {
            ok[0] = performGlobalAction(action);
            latch.countDown();
        });
        try {
            latch.await(2000, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return ok[0];
    }

    // ------------------------- Bảng điều khiển nổi -------------------------

    public void showController() {
        main.post(() -> {
            if (controllerView != null || wm == null) return;
            LinearLayout panel = new LinearLayout(this);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setBackgroundColor(0xE6202020);
            int pad = dp(10);
            panel.setPadding(pad, pad, pad, pad);

            controllerStatus = new TextView(this);
            controllerStatus.setTextColor(Color.WHITE);
            controllerStatus.setTextSize(13);
            controllerStatus.setText(lastStatus);
            controllerStatus.setPadding(0, 0, 0, dp(6));
            panel.addView(controllerStatus);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            controllerStartPause = smallButton("▶");
            Button stop = smallButton("■");
            Button pick = smallButton("🎯");
            Button close = smallButton("✕");
            row.addView(controllerStartPause);
            row.addView(stop);
            row.addView(pick);
            row.addView(close);
            panel.addView(row);

            controllerStartPause.setOnClickListener(v -> {
                if (controllerListener != null) controllerListener.onStartPause();
            });
            stop.setOnClickListener(v -> {
                if (controllerListener != null) controllerListener.onStop();
            });
            pick.setOnClickListener(v -> {
                if (controllerListener != null) controllerListener.onPick();
            });
            close.setOnClickListener(v -> {
                if (controllerListener != null) controllerListener.onClose();
                hideController();
            });

            // Kéo bảng bằng thanh tiêu đề.
            controllerStatus.setOnTouchListener(new DragTouch(panel));

            WindowManager.LayoutParams lp = overlayParams();
            lp.width = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.x = dp(12);
            lp.y = dp(120);
            try {
                wm.addView(panel, lp);
                controllerView = panel;
                renderController();
            } catch (Exception ignored) {
            }
        });
    }

    public void updateController(String status, boolean running, boolean paused) {
        lastStatus = status;
        lastRunning = running;
        lastPaused = paused;
        main.post(this::renderController);
    }

    private void renderController() {
        if (controllerStatus != null) controllerStatus.setText(lastStatus);
        if (controllerStartPause != null) {
            controllerStartPause.setText(lastRunning && !lastPaused ? "⏸" : "▶");
        }
    }

    public void hideController() {
        main.post(() -> {
            if (controllerView != null && wm != null) {
                try {
                    wm.removeView(controllerView);
                } catch (Exception ignored) {
                }
            }
            controllerView = null;
            controllerStatus = null;
            controllerStartPause = null;
        });
    }

    private Button smallButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(15);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        int p = dp(8);
        b.setPadding(p, p, p, p);
        return b;
    }

    private final class DragTouch implements View.OnTouchListener {
        private final View target;
        private int startX;
        private int startY;
        private float downX;
        private float downY;
        private boolean dragged;

        DragTouch(View target) {
            this.target = target;
        }

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) target.getLayoutParams();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    startX = lp.x;
                    startY = lp.y;
                    downX = e.getRawX();
                    downY = e.getRawY();
                    dragged = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    int dx = Math.round(e.getRawX() - downX);
                    int dy = Math.round(e.getRawY() - downY);
                    if (Math.abs(dx) > dp(4) || Math.abs(dy) > dp(4)) dragged = true;
                    if (dragged) {
                        lp.x = startX + dx;
                        lp.y = startY + dy;
                        try {
                            wm.updateViewLayout(target, lp);
                        } catch (Exception ignored) {
                        }
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    return true;
                default:
                    return false;
            }
        }
    }

    // ------------------------- Phím trợ năng nổi -------------------------

    /** Bong bóng + menu phím tắt nổi trên mọi app (AssistiveTouch). */
    public void showFloatingMenu() {
        main.post(() -> {
            if (floatingView != null || wm == null) return;
            LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);

            floatingMenu = new LinearLayout(this);
            floatingMenu.setOrientation(LinearLayout.VERTICAL);
            floatingMenu.setBackgroundColor(0xEE202020);
            int pad = dp(8);
            floatingMenu.setPadding(pad, pad, pad, pad);
            floatingMenu.setVisibility(View.GONE);
            LinearLayout.LayoutParams menuLp = new LinearLayout.LayoutParams(
                    dp(220), LinearLayout.LayoutParams.WRAP_CONTENT);
            root.addView(floatingMenu, menuLp);

            addMenuButton("▶ Chạy macro gần nhất", v -> {
                collapseFloatingMenu();
                runLastMacro();
            });
            addMenuButton("🎯 Chọn tướng Auto Roll", v -> {
                collapseFloatingMenu();
                showChampionPicker();
            });
            addMenuButton("▶ Bắt đầu roll", v -> {
                collapseFloatingMenu();
                startAutoRoll();
            });
            addMenuButton("✥ Đổi vùng quét (kéo khung)", v -> {
                collapseFloatingMenu();
                Intent i = new Intent(this, ScanAreaActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    startActivity(i);
                } catch (Exception e) {
                    toastShort("Không mở được màn hình chọn vùng");
                }
            });
            addMenuButton("👁 Vùng quét Auto Roll", v -> {
                collapseFloatingMenu();
                if (scanOverlayView != null) {
                    hideScanArea();
                    toastShort("Đã tắt khung vùng quét");
                } else {
                    showScanArea(AutoRollPrefs.scanTop(this), AutoRollPrefs.scanBottom(this));
                    toastShort("Đã khoanh vùng OCR — chạm lại để tắt");
                }
            });
            addMenuButton("■ Dừng macro / Auto Roll", v -> {
                collapseFloatingMenu();
                stopAllRunners();
            });
            addMenuButton("📍 Lấy toạ độ", v -> {
                collapseFloatingMenu();
                PickStore.clearPending(this);
                startPick(this, PickStore.ORIGIN_CONTROLLER, 500);
            });
            addMenuButton("◀ Back", v -> {
                collapseFloatingMenu();
                performGlobalAction(GLOBAL_ACTION_BACK);
            });
            addMenuButton("● Home", v -> {
                collapseFloatingMenu();
                performGlobalAction(GLOBAL_ACTION_HOME);
            });
            addMenuButton("▣ Đa nhiệm", v -> {
                collapseFloatingMenu();
                performGlobalAction(GLOBAL_ACTION_RECENTS);
            });
            addMenuButton("↗ Mở AutoMacro", v -> {
                collapseFloatingMenu();
                openApp();
            });
            addMenuButton("✕ Tắt phím nổi", v -> {
                FloatingMenuPrefs.setEnabled(this, false);
                hideFloatingMenu();
            });

            Button bubble = new Button(this);
            bubble.setText("A");
            bubble.setTextColor(Color.WHITE);
            bubble.setTextSize(20);
            bubble.setGravity(Gravity.CENTER);
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(0xDD3949AB);
            bg.setStroke(dp(2), 0xAAFFFFFF);
            bubble.setBackground(bg);
            LinearLayout.LayoutParams bubbleLp = new LinearLayout.LayoutParams(dp(56), dp(56));
            bubbleLp.topMargin = dp(6);
            root.addView(bubble, bubbleLp);

            bubble.setOnTouchListener(new BubbleTouch(root));

            WindowManager.LayoutParams lp = overlayParams();
            lp.width = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.x = FloatingMenuPrefs.x(this);
            lp.y = FloatingMenuPrefs.y(this);
            try {
                wm.addView(root, lp);
                floatingView = root;
            } catch (Exception ignored) {
            }
        });
    }

    private void addMenuButton(String text, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(13);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        int p = dp(8);
        b.setPadding(p, p, p, p);
        b.setOnClickListener(listener);
        floatingMenu.addView(b, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private void toggleFloatingMenu() {
        if (floatingMenu == null) return;
        floatingExpanded = !floatingExpanded;
        floatingMenu.setVisibility(floatingExpanded ? View.VISIBLE : View.GONE);
    }

    private void collapseFloatingMenu() {
        floatingExpanded = false;
        if (floatingMenu != null) floatingMenu.setVisibility(View.GONE);
    }

    public void hideFloatingMenu() {
        main.post(() -> {
            if (floatingView != null && wm != null) {
                try {
                    wm.removeView(floatingView);
                } catch (Exception ignored) {
                }
            }
            floatingView = null;
            floatingMenu = null;
            floatingExpanded = false;
        });
    }

    private void runLastMacro() {
        String id = FloatingMenuPrefs.lastMacroId(this);
        if (id == null || id.isEmpty()) {
            Toast.makeText(this, "Chưa có macro nào — mở AutoMacro để tạo/chạy macro trước",
                    Toast.LENGTH_LONG).show();
            return;
        }
        try {
            MacroRunnerService.start(this, id);
            Toast.makeText(this, "Đang chạy macro gần nhất", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Không khởi động được — hãy mở AutoMacro", Toast.LENGTH_LONG).show();
        }
    }

    private void startAutoRoll() {
        try {
            AutoRollService.start(this);
            Toast.makeText(this, "Đang bật Auto Roll", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Không khởi động được — hãy mở AutoMacro", Toast.LENGTH_LONG).show();
        }
    }

    // --------------------- Chọn tướng ngay trong menu nổi ---------------------

    /** Bảng chọn tướng Auto Roll hiện ngay trên app khác, không cần mở AutoMacro. */
    public void showChampionPicker() {
        main.post(() -> {
            if (championPanel != null || wm == null) return;
            championPicked.clear();
            championPicked.addAll(AutoRollPrefs.selected(this));
            championFilter = "";

            FrameLayout root = new FrameLayout(this);
            LinearLayout panel = new LinearLayout(this);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setBackgroundColor(0xF0181818);
            int pad = dp(10);
            panel.setPadding(pad, pad, pad, pad);

            LinearLayout titleRow = new LinearLayout(this);
            titleRow.setOrientation(LinearLayout.HORIZONTAL);
            titleRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = new TextView(this);
            title.setText("Chọn tướng Auto Roll");
            title.setTextColor(Color.WHITE);
            title.setTextSize(16);
            LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            titleRow.addView(title, titleLp);
            Button close = smallButton("✕");
            close.setOnClickListener(v -> hideChampionPicker());
            titleRow.addView(close);
            panel.addView(titleRow);

            championSearchBox = new EditText(this);
            championSearchBox.setHint("Tìm tướng…");
            championSearchBox.setTextColor(Color.WHITE);
            championSearchBox.setHintTextColor(0xFFAAAAAA);
            championSearchBox.setSingleLine(true);
            championSearchBox.setInputType(InputType.TYPE_CLASS_TEXT);
            championSearchBox.setImeOptions(EditorInfo.IME_ACTION_DONE);
            championSearchBox.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    championFilter = s == null ? "" : s.toString();
                    renderChampionRows();
                }

                @Override
                public void afterTextChanged(Editable s) {
                }
            });
            panel.addView(championSearchBox);

            championHint = new TextView(this);
            championHint.setTextColor(0xFFBBBBBB);
            championHint.setTextSize(12);
            championHint.setPadding(0, dp(4), 0, dp(4));
            panel.addView(championHint);

            ScrollView scroll = new ScrollView(this);
            championList = new LinearLayout(this);
            championList.setOrientation(LinearLayout.VERTICAL);
            scroll.addView(championList, new ScrollView.LayoutParams(
                    ScrollView.LayoutParams.MATCH_PARENT,
                    ScrollView.LayoutParams.WRAP_CONTENT));
            panel.addView(scroll, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            Button clear = smallButton("Bỏ chọn");
            clear.setOnClickListener(v -> {
                championPicked.clear();
                AutoRollPrefs.saveSelected(this, championPicked);
                renderChampionRows();
            });
            Button add = smallButton("＋ Thêm");
            add.setOnClickListener(v -> {
                String name = championSearchBox.getText().toString().trim();
                if (name.isEmpty()) {
                    toastShort("Nhập tên tướng cần thêm");
                    return;
                }
                Set<String> custom = AutoRollPrefs.custom(this);
                boolean known = false;
                for (String c : AutoRollPrefs.allChampions(this)) {
                    if (c.equalsIgnoreCase(name)) {
                        known = true;
                        championPicked.add(c);
                        break;
                    }
                }
                if (!known) {
                    custom.add(name);
                    AutoRollPrefs.saveCustom(this, custom);
                    championPicked.add(name);
                }
                AutoRollPrefs.saveSelected(this, championPicked);
                championSearchBox.setText("");
                renderChampionRows();
            });
            Button start = smallButton("▶ Roll");
            start.setOnClickListener(v -> {
                if (championPicked.isEmpty()) {
                    toastShort("Chọn ít nhất một tướng trước khi roll");
                    return;
                }
                AutoRollPrefs.saveSelected(this, championPicked);
                hideChampionPicker();
                startAutoRoll();
            });
            actions.addView(clear);
            actions.addView(add);
            actions.addView(start);
            panel.addView(actions);

            FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(
                    dp(300), FrameLayout.LayoutParams.MATCH_PARENT);
            root.addView(panel, panelLp);

            root.setFocusableInTouchMode(true);
            root.setOnKeyListener((v, keyCode, event) -> {
                if (keyCode == android.view.KeyEvent.KEYCODE_BACK
                        && event.getAction() == android.view.KeyEvent.ACTION_UP) {
                    hideChampionPicker();
                    return true;
                }
                return false;
            });

            WindowManager.LayoutParams lp = overlayParams();
            // Bỏ FLAG_NOT_FOCUSABLE để ô tìm kiếm nhận bàn phím; vẫn cho chạm ra ngoài.
            lp.flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
            lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
            lp.gravity = Gravity.CENTER;
            lp.width = dp(310);
            lp.height = Math.min(dp(460), Math.round(screenSize().y * 0.72f));
            try {
                wm.addView(root, lp);
                championPanel = root;
                renderChampionRows();
            } catch (Exception e) {
                championPanel = null;
                toastShort("Không mở được bảng chọn tướng");
            }
        });
    }

    private void renderChampionRows() {
        if (championList == null) return;
        championList.removeAllViews();
        String filter = AutoRollPrefs.normalize(championFilter);
        int shownCount = 0;
        for (String name : AutoRollPrefs.allChampions(this)) {
            if (!filter.isEmpty() && !AutoRollPrefs.normalize(name).contains(filter)) continue;
            CheckBox cb = new CheckBox(this);
            cb.setText(name);
            cb.setTextColor(Color.WHITE);
            cb.setTextSize(14);
            cb.setChecked(championPicked.contains(name));
            cb.setPadding(0, dp(2), 0, dp(2));
            cb.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (isChecked) {
                    championPicked.add(name);
                } else {
                    championPicked.remove(name);
                }
                AutoRollPrefs.saveSelected(this, championPicked);
                updateChampionHint();
            });
            championList.addView(cb);
            shownCount++;
        }
        if (shownCount == 0) {
            TextView empty = new TextView(this);
            empty.setText("Không có tướng khớp — bấm ＋ Thêm để tạo");
            empty.setTextColor(0xFFAAAAAA);
            empty.setTextSize(13);
            championList.addView(empty);
        }
        updateChampionHint();
    }

    private void updateChampionHint() {
        if (championHint == null) return;
        String names = android.text.TextUtils.join(", ", championPicked);
        if (names.length() > 60) names = names.substring(0, 60) + "…";
        championHint.setText(championPicked.isEmpty()
                ? "Chưa chọn tướng nào"
                : "Đã chọn " + championPicked.size() + ": " + names);
    }

    public void hideChampionPicker() {
        main.post(() -> {
            if (championPanel != null && wm != null) {
                try {
                    wm.removeView(championPanel);
                } catch (Exception ignored) {
                }
            }
            championPanel = null;
            championList = null;
            championSearchBox = null;
            championHint = null;
        });
    }

    private void toastShort(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private void stopAllRunners() {
        try {
            MacroRunnerService.stop(this);
        } catch (Exception ignored) {
        }
        try {
            AutoRollService.stop(this);
        } catch (Exception ignored) {
        }
        Toast.makeText(this, "Đã gửi lệnh dừng", Toast.LENGTH_SHORT).show();
    }

    private void openApp() {
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        try {
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Hãy mở AutoMacro từ màn hình chính", Toast.LENGTH_SHORT).show();
        }
    }

    private final class BubbleTouch implements View.OnTouchListener {
        private final View target;
        private int startX;
        private int startY;
        private float downX;
        private float downY;
        private boolean dragged;

        BubbleTouch(View target) {
            this.target = target;
        }

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) target.getLayoutParams();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    startX = lp.x;
                    startY = lp.y;
                    downX = e.getRawX();
                    downY = e.getRawY();
                    dragged = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    int dx = Math.round(e.getRawX() - downX);
                    int dy = Math.round(e.getRawY() - downY);
                    if (Math.abs(dx) > dp(5) || Math.abs(dy) > dp(5)) dragged = true;
                    if (dragged) {
                        lp.x = startX + dx;
                        lp.y = startY + dy;
                        try {
                            wm.updateViewLayout(target, lp);
                        } catch (Exception ignored) {
                        }
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (dragged) {
                        FloatingMenuPrefs.savePosition(MacroAccessibilityService.this,
                                lp.x, lp.y);
                    } else {
                        toggleFloatingMenu();
                    }
                    return true;
                default:
                    return false;
            }
        }
    }

    // ------------------------- Đọc trực tiếp cây giao diện -------------------------

    /** Một nhãn đọc được từ app đang mở, kèm khung toạ độ trên màn hình. */
    public static final class UiLabel {
        public final String text;
        public final android.graphics.Rect bounds;

        UiLabel(String text, android.graphics.Rect bounds) {
            this.text = text;
            this.bounds = bounds;
        }
    }

    /**
     * Đọc text trực tiếp từ cây accessibility của app đang hiện (không chụp
     * màn hình, không OCR). Trả về danh sách nhãn có toạ độ.
     *
     * <p>Chỉ hoạt động nếu app đó cung cấp nội dung cho trợ năng. Game vẽ
     * bằng engine (Unity/UE/Native) thường chỉ có một view rỗng nên danh sách
     * trả về rỗng — đó chính là câu trả lời "game có cho đọc không".</p>
     */
    public java.util.List<UiLabel> readScreenLabels() {
        java.util.List<UiLabel> out = new java.util.ArrayList<>();
        if (instance == null) return out;
        final CountDownLatch latch = new CountDownLatch(1);
        main.post(() -> {
            try {
                AccessibilityNodeInfo root = getRootInActiveWindow();
                if (root != null) {
                    walkNode(root, out, 0);
                    root.recycle();
                }
            } catch (Exception ignored) {
            }
            latch.countDown();
        });
        try {
            latch.await(1500, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return out;
    }

    private void walkNode(AccessibilityNodeInfo node,
                          java.util.List<UiLabel> out, int depth) {
        if (node == null || depth > 40 || out.size() > 300) return;
        CharSequence text = node.getText();
        CharSequence desc = node.getContentDescription();
        CharSequence label = (text != null && text.length() > 0) ? text : desc;
        if (label != null && label.length() > 0 && label.length() < 40) {
            android.graphics.Rect r = new android.graphics.Rect();
            node.getBoundsInScreen(r);
            if (r.width() > 0 && r.height() > 0) {
                out.add(new UiLabel(label.toString().trim(), r));
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                walkNode(child, out, depth + 1);
                child.recycle();
            }
        }
    }

    /** Tóm tắt nhanh: app đang mở có bao nhiêu nhãn đọc được và vài ví dụ. */
    public String describeUiLabels() {
        java.util.List<UiLabel> labels = readScreenLabels();
        if (labels.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (UiLabel l : labels) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(l.text);
            if (++n >= 8) break;
        }
        return labels.size() + " nhãn: " + sb;
    }

    // ------------------------- Hiển thị vùng quét -------------------------

    /**
     * Khoanh vùng OCR đang đọc trên màn hình thật (khung đỏ + nhãn %),
     * để người dùng đối chiếu toạ độ với shop thay vì đoán.
     */
    public void showScanArea(float topPct, float bottomPct) {
        float[] r = AutoRollPrefs.scanRect(this);
        // Tham số chỉ là gợi ý khi chưa từng chọn tay (left = right = 0).
        if (r[2] - r[0] < 0.02f) {
            r = new float[]{0f, topPct, 1f, bottomPct};
        }
        showScanRect(r[0], r[1], r[2], r[3]);
    }

    /** Khoanh đúng hình chữ nhật vùng quét (tỉ lệ 0..1) lên trên game. */
    public void showScanRect(float left, float top, float right, float bottom) {
        main.post(() -> {
            if (wm == null) return;
            hideScanAreaSync();
            Point size = screenSize();
            int l = Math.round(size.x * Math.min(left, right));
            int rr = Math.round(size.x * Math.max(left, right));
            int t = Math.round(size.y * Math.min(top, bottom));
            int b = Math.round(size.y * Math.max(top, bottom));

            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0x33FF3D00);
            bg.setStroke(dp(3), 0xFFFF3D00);
            bg.setCornerRadius(dp(4));
            box.setBackground(bg);

            TextView label = new TextView(this);
            label.setText(String.format(Locale.US, "VÙNG OCR  %.0f,%.0f%% → %.0f,%.0f%%",
                    Math.min(left, right) * 100, Math.min(top, bottom) * 100,
                    Math.max(left, right) * 100, Math.max(top, bottom) * 100));
            label.setTextColor(Color.WHITE);
            label.setTextSize(12);
            label.setBackgroundColor(0xCCFF3D00);
            label.setPadding(dp(6), dp(2), dp(6), dp(2));
            box.addView(label);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    Math.max(dp(60), rr - l),
                    Math.max(dp(40), b - t));
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.topMargin = t;
            lp.leftMargin = l;

            FrameLayout holder = new FrameLayout(this);
            holder.addView(box, lp);

            WindowManager.LayoutParams wlp = overlayParams();
            wlp.width = WindowManager.LayoutParams.MATCH_PARENT;
            wlp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            wlp.gravity = Gravity.TOP;
            wlp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            try {
                wm.addView(holder, wlp);
                scanOverlayView = holder;
            } catch (Exception ignored) {
            }
        });
    }

    public void hideScanArea() {
        main.post(this::hideScanAreaSync);
    }

    private void hideScanAreaSync() {
        if (scanOverlayView != null && wm != null) {
            try {
                wm.removeView(scanOverlayView);
            } catch (Exception ignored) {
            }
        }
        scanOverlayView = null;
    }

    // ------------------------- Chọn toạ độ -------------------------

    public void startPick(Context ctx, String origin, long delayMs) {
        if (instance == null) {
            Toast.makeText(ctx, "Hãy bật dịch vụ trợ năng AutoMacro trước", Toast.LENGTH_LONG).show();
            return;
        }
        main.post(() -> {
            if (picking) return;
            picking = true;
            pickerOrigin = origin;
            Toast.makeText(ctx, "Mở màn hình game. Sau " + Math.max(1, delayMs / 1000)
                    + " giây sẽ hiện lớp chọn toạ độ.", Toast.LENGTH_LONG).show();
            main.postDelayed(() -> showPicker(ctx, origin), Math.max(0, delayMs));
        });
    }

    private void showPicker(Context ctx, String origin) {
        if (!picking || wm == null) return;
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0x55000000);

        TextView hint = new TextView(this);
        hint.setText("Chạm vào vị trí cần lấy toạ độ\n(toạ độ lưu theo % màn hình)");
        hint.setTextColor(Color.WHITE);
        hint.setTextSize(17);
        hint.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        hp.gravity = Gravity.CENTER;
        root.addView(hint, hp);

        Button cancel = new Button(this);
        cancel.setText("Huỷ chọn toạ độ");
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        cp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        cp.topMargin = dp(48);
        root.addView(cancel, cp);
        cancel.setOnClickListener(v -> {
            cancelPicker();
            PickStore.clearPending(this);
            Toast.makeText(this, "Đã huỷ chọn toạ độ", Toast.LENGTH_SHORT).show();
        });

        root.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                int[] loc = new int[2];
                root.getLocationOnScreen(loc);
                float px = loc[0] + e.getX();
                float py = loc[1] + e.getY();
                Point size = screenSize();
                float nx = size.x > 0 ? px / size.x : 0.5f;
                float ny = size.y > 0 ? py / size.y : 0.5f;
                PickStore.saveResult(this, nx, ny, size.x, size.y);
                String msg = "Đã lưu toạ độ: X=" + MacroAction.pct(nx) + "%, Y="
                        + MacroAction.pct(ny) + "%";
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                String pendingMacro = PickStore.pendingMacro(this);
                String originValue = pickerOrigin;
                cancelPicker();
                if (PickStore.ORIGIN_EDITOR.equals(originValue) && PickStore.hasPending(this)) {
                    Class<?> target = AutoRollPrefs.TARGET.equals(pendingMacro)
                            ? AutoRollActivity.class : MacroEditActivity.class;
                    Intent i = new Intent(this, target);
                    i.putExtra(MacroEditActivity.EXTRA_MACRO_ID, pendingMacro);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                    try {
                        startActivity(i);
                    } catch (Exception ignored) {
                    }
                }
            }
            return true;
        });

        WindowManager.LayoutParams lp = overlayParams();
        lp.width = WindowManager.LayoutParams.MATCH_PARENT;
        lp.height = WindowManager.LayoutParams.MATCH_PARENT;
        lp.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        try {
            wm.addView(root, lp);
            pickerView = root;
        } catch (Exception e) {
            picking = false;
            Toast.makeText(this, "Không mở được lớp chọn toạ độ", Toast.LENGTH_SHORT).show();
        }
    }

    private void cancelPicker() {
        picking = false;
        main.post(() -> {
            if (pickerView != null && wm != null) {
                try {
                    wm.removeView(pickerView);
                } catch (Exception ignored) {
                }
            }
            pickerView = null;
        });
    }

    private WindowManager.LayoutParams overlayParams() {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        return lp;
    }

    private static volatile String screenshotError = "";

    /** Mã lỗi chụp màn hình gần nhất, để hiển thị chẩn đoán. */
    public String lastScreenshotError() {
        return screenshotError;
    }

    /** Chụp màn hình cho OCR (Android 11+). Trả về null nếu không chụp được. */
    public Bitmap screenshotSync() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            screenshotError = "cần Android 11+";
            return null;
        }
        final CountDownLatch latch = new CountDownLatch(1);
        final Bitmap[] out = new Bitmap[1];
        main.post(() -> {
            if (instance == null) {
                latch.countDown();
                return;
            }
            ScreenshotCapture30.capture(instance, main, out, latch);
        });
        try {
            if (!latch.await(4000, TimeUnit.MILLISECONDS)) return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
        return out[0];
    }

    @android.annotation.TargetApi(Build.VERSION_CODES.R)
    private static final class ScreenshotCapture30 {
        static void capture(AccessibilityService svc, Handler main, Bitmap[] out,
                            CountDownLatch latch) {
            try {
                svc.takeScreenshot(Display.DEFAULT_DISPLAY, main::post,
                        new AccessibilityService.TakeScreenshotCallback() {
                            @Override
                            public void onSuccess(AccessibilityService.ScreenshotResult result) {
                                try {
                                    HardwareBuffer buffer = result.getHardwareBuffer();
                                    Bitmap hw = Bitmap.wrapHardwareBuffer(
                                            buffer, result.getColorSpace());
                                    if (hw != null) {
                                        out[0] = hw.copy(Bitmap.Config.ARGB_8888, false);
                                        hw.recycle();
                                    }
                                    buffer.close();
                                } catch (Exception ignored) {
                                } finally {
                                    latch.countDown();
                                }
                            }

                            @Override
                            public void onFailure(int errorCode) {
                                screenshotError = describe(errorCode);
                                latch.countDown();
                            }
                        });
            } catch (Exception e) {
                screenshotError = "lỗi hệ thống: " + e.getClass().getSimpleName();
                latch.countDown();
            }
        }

        static String describe(int code) {
            switch (code) {
                case ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT:
                    return "chụp quá nhanh, thử lại";
                case ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR:
                    return "lỗi nội bộ hệ thống";
                case ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS:
                    return "mất quyền trợ năng";
                case ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY:
                    return "display không hợp lệ";
                default:
                    return "mã " + code;
            }
        }
    }

    /**
     * Chụp + cắt đúng vùng OCR đang dùng và lưu thành file PNG trong
     * Pictures/AutoMacro, để người dùng mở ảnh đối chiếu với text OCR.
     * Trả về đường dẫn file, hoặc null nếu không chụp/lưu được.
     */
    public String saveScanCrop(float left, float topPct, float right, float bottomPct) {
        Bitmap full = screenshotSync();
        if (full == null) return null;
        Bitmap crop = null;
        try {
            int w = full.getWidth();
            int h = full.getHeight();
            int l = Math.max(0, Math.min(Math.round(w * Math.min(left, right)), w - 2));
            int r = Math.max(l + 1, Math.min(Math.round(w * Math.max(left, right)), w));
            int top = Math.max(0, Math.min(Math.round(h * Math.min(topPct, bottomPct)), h - 2));
            int bottom = Math.max(top + 1, Math.min(Math.round(h * Math.max(topPct, bottomPct)), h));
            crop = Bitmap.createBitmap(full, l, top, r - l, bottom - top);
            String name = "scan-"
                    + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
                    .format(new java.util.Date()) + ".png";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                return saveViaMediaStore(crop, name);
            }
            java.io.File dir = new java.io.File(
                    android.os.Environment.getExternalStoragePublicDirectory(
                            android.os.Environment.DIRECTORY_PICTURES), "AutoMacro");
            if (!dir.exists() && !dir.mkdirs()) return null;
            java.io.File out = new java.io.File(dir, name);
            java.io.FileOutputStream fos = new java.io.FileOutputStream(out);
            crop.compress(Bitmap.CompressFormat.PNG, 100, fos);
            fos.close();
            return out.getAbsolutePath();
        } catch (Exception e) {
            return null;
        } finally {
            if (crop != null) crop.recycle();
            full.recycle();
        }
    }

    /** Android 10+ bắt buộc ghi ảnh qua MediaStore (scoped storage). */
    @android.annotation.TargetApi(Build.VERSION_CODES.Q)
    private String saveViaMediaStore(Bitmap crop, String name) {
        try {
            android.content.ContentValues values = new android.content.ContentValues();
            values.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name);
            values.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "image/png");
            values.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                    android.os.Environment.DIRECTORY_PICTURES + "/AutoMacro");
            android.net.Uri uri = getContentResolver().insert(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) return null;
            java.io.OutputStream os = getContentResolver().openOutputStream(uri);
            if (os == null) return null;
            crop.compress(Bitmap.CompressFormat.PNG, 100, os);
            os.close();
            return "Pictures/AutoMacro/" + name;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Chụp màn hình và cắt đúng vùng quét (tỉ lệ 0..1) trong một lần,
     * trả ảnh đã cắt để đưa thẳng vào OCR — nhanh hơn chụp rồi cắt ngoài.
     */
    public Bitmap captureRegion(float left, float top, float right, float bottom) {
        Bitmap full = screenshotSync();
        if (full == null) return null;
        int w = full.getWidth();
        int h = full.getHeight();
        try {
            int l = Math.round(w * Math.max(0f, Math.min(left, right)));
            int r = Math.round(w * Math.min(1f, Math.max(left, right)));
            int t = Math.round(h * Math.max(0f, Math.min(top, bottom)));
            int b = Math.round(h * Math.min(1f, Math.max(top, bottom)));
            l = Math.max(0, Math.min(l, w - 16));
            r = Math.max(l + 16, Math.min(r, w));
            t = Math.max(0, Math.min(t, h - 16));
            b = Math.max(t + 16, Math.min(b, h));
            lastScanRect[0] = l;
            lastScanRect[1] = t;
            lastScanWidth = r - l;
            lastCropHeight = b - t;
            Bitmap crop = Bitmap.createBitmap(full, l, t, r - l, b - t);
            // Dải tên tướng rất thấp (khoảng 60–110 px): phóng to để ML Kit
            // đọc chữ nhỏ chính xác hơn. Ảnh đủ lớn thì giữ nguyên cho nhanh.
            if (crop.getHeight() < 150) {
                // Đủ để chữ cao ~40–60 px sau phóng to: ML Kit đọc chính xác
                // mà không phải xử lý ảnh quá lớn.
                int scale = Math.min(3, Math.max(2, 190 / Math.max(1, crop.getHeight())));
                Bitmap big = Bitmap.createScaledBitmap(crop,
                        crop.getWidth() * scale, crop.getHeight() * scale, true);
                if (big != crop) crop = big;
            } else if (crop.getWidth() < 720) {
                Bitmap big = Bitmap.createScaledBitmap(crop, crop.getWidth() * 2,
                        crop.getHeight() * 2, true);
                if (big != crop) crop = big;
            }
            lastCaptureWidth = crop.getWidth();
            lastCaptureHeight = crop.getHeight();
            return crop;
        } catch (Exception e) {
            return null;
        } finally {
            full.recycle();
        }
    }

    /** Góc trên-trái (pixel) của vùng vừa cắt bằng {@link #captureRegion}. */
    public int[] lastScanRect() {
        return lastScanRect.clone();
    }

    private final int[] lastScanRect = new int[2];
    private int lastScanWidth = 1;
    private int lastCaptureWidth = 1;
    private int lastCaptureHeight = 1;
    private int lastCropHeight = 1;

    /** Kích thước ảnh thực tế đã trả cho OCR (sau khi phóng to). */
    public int[] lastCaptureSize() {
        return new int[]{Math.max(1, lastCaptureWidth), Math.max(1, lastCaptureHeight)};
    }

    /** Kích thước vùng cắt GỐC (trước phóng to) — mẫu số khi quy đổi toạ độ. */
    public int[] lastCropSize() {
        return new int[]{Math.max(1, lastScanWidth), Math.max(1, lastCropHeight)};
    }

    /** Chiều rộng vùng cắt trước khi phóng to (để quy đổi toạ độ OCR). */
    public int lastScanWidth() {
        return Math.max(1, lastScanWidth);
    }

    public Point screenSize() {
        Point p = new Point(1080, 1920);
        try {
            android.view.Display display = wm.getDefaultDisplay();
            display.getRealSize(p);
        } catch (Exception ignored) {
        }
        return p;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    public static long now() {
        return SystemClock.uptimeMillis();
    }
}