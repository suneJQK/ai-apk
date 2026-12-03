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
import android.view.accessibility.AccessibilityEvent;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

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
        cancelPicker();
        instance = null;
    }

    // ------------------------- Cử chỉ -------------------------

    public boolean tapSync(float x, float y, long durationMs) {
        return gestureSync(x, y, x, y, durationMs);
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
            addMenuButton("🎯 Auto Roll TFT", v -> {
                collapseFloatingMenu();
                startAutoRoll();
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

    /** Chụp màn hình cho OCR (Android 11+). Trả về null nếu không chụp được. */
    public Bitmap screenshotSync() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null;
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
                                latch.countDown();
                            }
                        });
            } catch (Exception e) {
                latch.countDown();
            }
        }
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