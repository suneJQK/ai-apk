package com.sunejqk.automacro;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.RemoteException;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Cầu nối Shizuku: chạy {@link ShellService} trong tiến trình Shizuku để có
 * quyền uid shell (2000).
 *
 * <p>Shizuku dùng reflection để không bắt buộc có thư viện khi người dùng không
 * cài. Mọi chỗ gọi đều có fallback về {@link MacroAccessibilityService} nên app
 * vẫn chạy được khi không có Shizuku.</p>
 */
public final class ShizukuShell {

    public static final String SHIZUKU_PACKAGE = "moe.shizuku.privileged.api";

    private static volatile IShellService service;
    private static volatile boolean bound;
    private static volatile String lastError = "";
    private static volatile boolean connecting;
    private static final CountDownLatch unused = new CountDownLatch(1);

    private ShizukuShell() {
    }

    public interface Callback {
        void onResult(boolean ok, String message);
    }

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

    public static String lastError() {
        return lastError;
    }

    public static IShellService raw() {
        return service;
    }

    // ---------------------------------------------------------------- Shizuku

    /** Gọi một hàm tĩnh của Shizuku qua reflection; trả null nếu không có. */
    private static Object shizuku(String method, Class<?>[] sig, Object... args) {
        try {
            Class<?> c = Class.forName("rikka.shizuku.Shizuku");
            java.lang.reflect.Method m = c.getDeclaredMethod(method, sig);
            return m.invoke(null, args);
        } catch (Throwable t) {
            return null;
        }
    }

    public static boolean isApiAvailable() {
        Object v = shizuku("pingBinder", new Class[0]);
        return v instanceof Boolean && (Boolean) v;
    }

    /** Đã được người dùng cấp quyền Shizuku cho app chưa. */
    public static boolean hasPermission() {
        Object v = shizuku("checkSelfPermission", new Class[0]);
        return v instanceof Integer && (Integer) v == PackageManager.PERMISSION_GRANTED;
    }

    public static void requestPermission() {
        try {
            Class<?> c = Class.forName("rikka.shizuku.Shizuku");
            java.lang.reflect.Method m = c.getDeclaredMethod("requestPermission",
                    int.class);
            m.invoke(null, 2001);
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------ kết nối

    /**
     * Khởi động {@link ShellService} trong tiến trình Shizuku. Kết quả trả về
     * qua callback trên luồng gọi.
     */
    public static void connect(Context ctx, Callback cb) {
        if (isReady()) {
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
        if (!isApiAvailable()) {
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
        final Context app = ctx.getApplicationContext();
        try {
            Class<?> argsClass = Class.forName("rikka.shizuku.Shizuku$UserServiceArgs");
            Object builder = argsClass.getDeclaredConstructor(ComponentName.class)
                    .newInstance(new ComponentName(app.getPackageName(), ShellService.class.getName()));
            // builder.daemon(false).version(1).processNameSuffix("shell")
            Class<?> bClass = builder.getClass();
            builder = invoke(builder, "daemon", new Class[]{boolean.class}, false);
            builder = invoke(builder, "version", new Class[]{int.class}, 1);
            builder = invoke(builder, "processNameSuffix", new Class[]{String.class}, "shell");
            builder = invoke(builder, "debuggable", new Class[]{boolean.class}, false);
            Object args = bClass.getMethod("build").invoke(builder);

            Class<?> shizukuClass = Class.forName("rikka.shizuku.Shizuku");
            java.lang.reflect.Method bind = null;
            for (java.lang.reflect.Method m : shizukuClass.getDeclaredMethods()) {
                if (!"bindUserService".equals(m.getName())) continue;
                if (m.getParameterTypes().length == 3) {
                    bind = m;
                    break;
                }
            }
            if (bind == null) {
                connecting = false;
                lastError = "Shizuku API không hỗ trợ user service";
                if (cb != null) cb.onResult(false, lastError);
                return;
            }
            final CountDownLatch done = new CountDownLatch(1);
            final Callback finalCb = cb;
            ServiceConnection conn = new ServiceConnection() {
                @Override
                public void onServiceConnected(ComponentName name, IBinder binder) {
                    service = IShellService.Stub.asInterface(binder);
                    bound = true;
                    connecting = false;
                    lastError = "";
                    done.countDown();
                    if (finalCb != null) finalCb.onResult(true, "Shizuku sẵn sàng");
                }

                @Override
                public void onServiceDisconnected(ComponentName name) {
                    service = null;
                    bound = false;
                    connecting = false;
                }
            };
            bind.invoke(null, args, conn, null);
            new Thread(() -> {
                try {
                    if (!done.await(6, TimeUnit.SECONDS)) {
                        connecting = false;
                        lastError = "Shizuku không phản hồi (quá 6 giây)";
                        if (finalCb != null) finalCb.onResult(false, lastError);
                    }
                } catch (InterruptedException ignored) {
                }
            }).start();
        } catch (Throwable t) {
            connecting = false;
            lastError = "Không khởi động được shell: " + t.getClass().getSimpleName();
            if (cb != null) cb.onResult(false, lastError);
        }
    }

    private static Object invoke(Object target, String name, Class<?>[] sig, Object... args)
            throws Exception {
        java.lang.reflect.Method m = target.getClass().getDeclaredMethod(name, sig);
        m.setAccessible(true);
        return m.invoke(target, args);
    }

    // ------------------------------------------------------------- thao tác

    /** Chạm: Shizuku trước, không có thì trả false để nơi gọi tự fallback. */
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
        if (!isReady()) return false;
        String me = ctx.getPackageName() + "/" + MacroAccessibilityService.class.getName();
        String out = exec("settings put secure enabled_accessibility_services " + me);
        exec("settings put secure accessibility_enabled 1");
        return out != null && !out.toLowerCase().contains("error");
    }

    /** Miễn trừ tối ưu pin để service không bị giết. */
    public static boolean whitelistBattery(Context ctx) {
        if (!isReady()) return false;
        exec("cmd deviceidle whitelist +" + ctx.getPackageName());
        exec("cmd appops set " + ctx.getPackageName() + " RUN_IN_BACKGROUND allow");
        return true;
    }

    /**
     * Tap thông minh: dùng Shizuku nếu có (nhanh, không huỷ cử chỉ khác),
     * không thì trợ năng.
     */
    public static boolean smartTap(float x, float y, int durationMs) {
        if (service != null && tap(Math.round(x), Math.round(y), durationMs)) return true;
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

    /** Giải phóng khi app thoát. */
    public static void disconnect() {
        service = null;
        bound = false;
    }
}
