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
import rikka.shizuku.ShizukuProvider;

/**
 * Cầu nối Shizuku: chạy {@link ShellService} trong tiến trình Shizuku để có
 * quyền uid shell (2000).
 *
 * <p>Nhờ đó app chạm bằng {@code InputManager.injectInputEvent} — 1–3 ms thay vì
 * 30–60 ms của {@code dispatchGesture}, và không phát ACTION_CANCEL lên cử chỉ
 * đang chạm khác.</p>
 *
 * <h3>Nguyên tắc an toàn bắt buộc</h3>
 * <p>{@code ShizukuProvider} được hệ thống tạo <b>trước cả Activity</b>. Nếu nó
 * ném exception thì tiến trình chết trước khi app kịp vẽ gì — đúng kiểu "mở lên
 * tự tắt" mà không có log. Vì vậy:</p>
 * <ul>
 *   <li>Provider được khai báo qua lớp con {@link SafeProvider}, bọc
 *       {@code super.onCreate()} và {@code super.call()} trong try/catch.</li>
 *   <li>Mọi lời gọi vào {@link Shizuku} đều bọc {@code catch (Throwable)} —
 *       lớp của thư viện chỉ được nạp khi thực sự gọi, không nạp lúc khởi động.</li>
 *   <li>Không có Shizuku thì app vẫn đủ chức năng, chỉ chậm hơn.</li>
 * </ul>
 */
public final class ShizukuShell {

    public static final String SHIZUKU_PACKAGE = "moe.shizuku.privileged.api";
    public static final int REQ_PERMISSION = 2001;

    private static volatile IShellService service;
    private static volatile boolean connecting;
    private static volatile String lastError = "";
    private static ServiceConnection connection;
    /** Chặn gọi API Shizuku khi chưa từng nhận binder — tránh nạp lớp sớm. */
    private static volatile boolean providerReady;

    private ShizukuShell() {
    }

    public interface Callback {
        void onResult(boolean ok, String message);
    }

    /**
     * Provider thay cho {@code rikka.shizuku.ShizukuProvider} trong manifest.
     *
     * <p>Giữ nguyên mọi hành vi của lớp gốc nhưng không bao giờ ném lỗi ra
     * ngoài: một exception ở đây sẽ giết app ngay khi mở.</p>
     */
    public static class SafeProvider extends ShizukuProvider {
        @Override
        public boolean onCreate() {
            try {
                boolean ok = super.onCreate();
                providerReady = true;
                return ok;
            } catch (Throwable t) {
                lastError = "Shizuku provider: " + t.getClass().getSimpleName();
                android.util.Log.w("AutoMacro", "ShizukuProvider.onCreate lỗi", t);
                // Trả true để hệ thống không coi provider là hỏng; app vẫn chạy
                // bình thường với dịch vụ trợ năng.
                return true;
            }
        }

        @Override
        public android.os.Bundle call(String method, String arg, android.os.Bundle extras) {
            try {
                return super.call(method, arg, extras);
            } catch (Throwable t) {
                android.util.Log.w("AutoMacro", "ShizukuProvider.call lỗi", t);
                return null;
            }
        }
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

    public static boolean isReady() {
        return service != null;
    }

    public static boolean isConnecting() {
        return connecting;
    }

    public static String lastError() {
        return lastError == null ? "" : lastError;
    }

    /** Shizuku đã chạy và đã gửi binder cho app chưa. */
    public static boolean isServerRunning() {
        if (!providerReady) return false;
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Người dùng đã cấp quyền Shizuku cho app chưa. */
    public static boolean hasPermission() {
        if (!isServerRunning()) return false;
        try {
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void requestPermission() {
        try {
            Shizuku.requestPermission(REQ_PERMISSION);
        } catch (Throwable t) {
            lastError = "Không mở được hộp thoại xin quyền";
        }
    }

    public static boolean openShizuku(Context ctx) {
        try {
            android.content.Intent i = ctx.getPackageManager()
                    .getLaunchIntentForPackage(SHIZUKU_PACKAGE);
            if (i == null) return false;
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // -------------------------------------------------------------- kết nối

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
            // Có bản Shizuku API dùng 1 tham số, bản mới dùng 2 — gọi bằng
            // reflection để biên dịch được với cả hai.
            if (connection != null) {
                java.lang.reflect.Method m = null;
                for (java.lang.reflect.Method cand : Shizuku.class.getDeclaredMethods()) {
                    if ("unbindUserService".equals(cand.getName())) {
                        m = cand;
                        break;
                    }
                }
                if (m != null) {
                    if (m.getParameterTypes().length == 2) {
                        m.invoke(null, connection, true);
                    } else {
                        m.invoke(null, connection);
                    }
                }
            }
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
        } catch (Throwable e) {
            return false;
        }
    }

    public static boolean swipe(int x1, int y1, int x2, int y2, int durationMs) {
        IShellService s = service;
        if (s == null) return false;
        try {
            return s.swipe(x1, y1, x2, y2, durationMs);
        } catch (Throwable e) {
            return false;
        }
    }

    public static String exec(String command) {
        IShellService s = service;
        if (s == null) return "";
        try {
            return s.exec(command);
        } catch (Throwable e) {
            return "";
        }
    }

    /** Bật dịch vụ trợ năng của chính app, đỡ người dùng bấm tay. */
    public static boolean enableAccessibility(Context ctx) {
        if (service == null) return false;
        String me = ctx.getPackageName() + "/" + MacroAccessibilityService.class.getName();
        exec("settings put secure enabled_accessibility_services " + me);
        exec("settings put secure accessibility_enabled 1");
        return true;
    }

    /** Miễn trừ tối ưu pin để service không bị giết khi chạy macro. */
    public static boolean whitelistBattery(Context ctx) {
        if (service == null) return false;
        String pkg = ctx.getPackageName();
        exec("cmd deviceidle whitelist +" + pkg);
        exec("cmd appops set " + pkg + " RUN_IN_BACKGROUND allow");
        exec("cmd appops set " + pkg + " RUN_ANY_IN_BACKGROUND allow");
        return true;
    }

    /**
     * Chạm thông minh: Shizuku (1–3 ms) trước, không có thì trợ năng.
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
