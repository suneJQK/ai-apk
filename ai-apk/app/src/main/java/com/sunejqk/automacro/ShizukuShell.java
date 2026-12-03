package com.sunejqk.automacro;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.RemoteException;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import rikka.shizuku.Shizuku;

/**
 * Cầu nối Shizuku: chạy {@link ShellService} trong tiến trình Shizuku để có
 * quyền uid shell (2000).
 *
 * <p>Nhờ đó app chạm bằng {@code InputManager.injectInputEvent} — 1–3 ms thay vì
 * 30–60 ms của {@code dispatchGesture}, và không phát ACTION_CANCEL lên cử chỉ
 * khác đang chạm.</p>
 *
 * <p>Không bắt buộc: nếu người dùng không cài/không bật Shizuku, mọi lời gọi
 * đều trả false và app tự quay lại dùng dịch vụ trợ năng.</p>
 */
public final class ShizukuShell {

    public static final String SHIZUKU_PACKAGE = "moe.shizuku.privileged.api";
    public static final int REQ_PERMISSION = 2001;

    private static volatile IShellService service;
    private static volatile boolean connecting;
    private static volatile String lastError = "";
    /** Giữ tham chiếu để không bị GC trong lúc bind. */
    private static ServiceConnection connection;

    private ShizukuShell() {
    }

    public interface Callback {
        void onResult(boolean ok, String message);
    }

    // ------------------------------------------------------------- trạng thái

    public static boolean isShizukuInstalled(Context ctx) {
        try {
            ctx.getPackageManager().getPackageInfo(SHIZUKU_PACKAGE, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Đã bắt tay được với tiến trình shell chưa. */
    public static boolean isReady() {
        return service != null;
    }

    public static boolean isConnecting() {
        return connecting;
    }

    public static String lastError() {
        return lastError;
    }

    public static IShellService raw() {
        return service;
    }

    /** Shizuku đã chạy (đang giữ binder) chưa. */
    public static boolean isServerRunning() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Người dùng đã cấp quyền Shizuku cho app chưa. */
    public static boolean hasPermission() {
        try {
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Mở hộp thoại xin quyền của Shizuku. */
    public static void requestPermission() {
        try {
            Shizuku.requestPermission(REQ_PERMISSION);
        } catch (Throwable t) {
            lastError = "Không mở được hộp thoại xin quyền";
        }
    }

    // -------------------------------------------------------------- kết nối

    /**
     * Khởi động {@link ShellService} trong tiến trình Shizuku.
     * Callback được gọi trên luồng của người gọi.
     */
    public static void connect(Context ctx, Callback cb) {
        if (service != null) {
            if (cb != null) cb.onResult(true, "Đã kết nối");
            return;
        }
        if (connecting) {
            if (cb != null) cb.onResult(false, "Đang kết nối…");
            return;
        }
        if (!isShizukuInstalled(ctx)) {
            lastError = "Chưa cài Shizuku";
            if (cb != null) cb.onResult(false, lastError);
            return;
        }
        if (!isServerRunning()) {
            lastError = "Shizuku chưa chạy — mở Shizuku và bấm Bắt đầu";
            if (cb != null) cb.onResult(false, lastError);
            return;
        }
        if (!hasPermission()) {
            lastError = "Chưa cấp quyền Shizuku cho AutoMacro";
            requestPermission();
            if (cb != null) cb.onResult(false, lastError);
            return;
        }

        connecting = true;
        final Callback done = cb;
        final CountDownLatch latch = new CountDownLatch(1);
        connection = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder binder) {
                try {
                    service = IShellService.Stub.asInterface(binder);
                    lastError = "";
                    if (done != null) done.onResult(true, "Shizuku sẵn sàng");
                } catch (Throwable t) {
                    lastError = "Không đọc được shell service";
                    if (done != null) done.onResult(false, lastError);
                } finally {
                    connecting = false;
                    latch.countDown();
                }
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                service = null;
                connecting = false;
                latch.countDown();
            }
        };
        try {
            Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(
                    new ComponentName(ctx.getPackageName(), ShellService.class.getName()))
                    .daemon(false)
                    .processNameSuffix("shell")
                    .debuggable(false)
                    .version(1);
            Shizuku.bindUserService(args, connection);
        } catch (Throwable t) {
            connecting = false;
            lastError = "Không khởi động được shell: " + t.getClass().getSimpleName();
            if (cb != null) cb.onResult(false, lastError);
            return;
        }
        // Nếu Shizuku không phản hồi trong 6 giây, báo lỗi rõ ràng.
        new Thread(() -> {
            try {
                if (!latch.await(6, TimeUnit.SECONDS) && connecting) {
                    connecting = false;
                    lastError = "Shizuku không phản hồi (quá 6 giây)";
                    if (done != null) done.onResult(false, lastError);
                }
            } catch (InterruptedException ignored) {
            }
        }, "shizuku-timeout").start();
    }

    public static void disconnect() {
        try {
            if (connection != null) Shizuku.unbindUserService(connection, true);
        } catch (Throwable ignored) {
        }
        connection = null;
        service = null;
        lastError = "";
    }

    // ------------------------------------------------------------- thao tác

    public static boolean tap(int x, int y, int durationMs) {
        IShellService s = service;
        if (s == null) return false;
        try {
            return s.tap(x, y, durationMs);
        } catch (RemoteException e) {
            return false;
        }
    }

    public static boolean swipe(int x1, int y1, int x2, int y2, int durationMs) {
        IShellService s = service;
        if (s == null) return false;
        try {
            return s.swipe(x1, y1, x2, y2, durationMs);
        } catch (RemoteException e) {
            return false;
        }
    }

    public static String exec(String command) {
        IShellService s = service;
        if (s == null) return "";
        try {
            return s.exec(command);
        } catch (RemoteException e) {
            return "";
        }
    }

    /** Bật dịch vụ trợ năng của chính app mà không cần người dùng bấm tay. */
    public static boolean enableAccessibility(Context ctx) {
        if (service == null) return false;
        String me = ctx.getPackageName() + "/" + MacroAccessibilityService.class.getName();
        exec("settings put secure enabled_accessibility_services " + me);
        exec("settings put secure accessibility_enabled 1");
        return true;
    }

    /** Miễn trừ tối ưu pin để service không bị giết khi đang chạy macro. */
    public static boolean whitelistBattery(Context ctx) {
        if (service == null) return false;
        String pkg = ctx.getPackageName();
        exec("cmd deviceidle whitelist +" + pkg);
        exec("cmd appops set " + pkg + " RUN_IN_BACKGROUND allow");
        exec("cmd appops set " + pkg + " RUN_ANY_IN_BACKGROUND allow");
        return true;
    }

    /**
     * Chạm thông minh: Shizuku trước (nhanh, không huỷ cử chỉ khác),
     * không được thì trợ năng.
     */
    public static boolean smartTap(float x, float y, int durationMs) {
        if (service != null && tap(Math.round(x), Math.round(y), durationMs)) {
            return true;
        }
        MacroAccessibilityService svc = MacroAccessibilityService.get();
        if (svc == null) return false;
        return svc.tapSync(x, y, durationMs);
    }

    public static boolean smartSwipe(float x1, float y1, float x2, float y2, long ms) {
        if (service != null && swipe(Math.round(x1), Math.round(y1),
                Math.round(x2), Math.round(y2), (int) ms)) {
            return true;
        }
        MacroAccessibilityService svc = MacroAccessibilityService.get();
        if (svc == null) return false;
        return svc.swipeSync(x1, y1, x2, y2, ms);
    }
}
