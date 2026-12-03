package com.sunejqk.automacro;

import android.os.IBinder;
import android.os.SystemClock;
import android.view.InputEvent;
import android.view.MotionEvent;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;

/**
 * Chạy trong tiến trình Shizuku với uid shell (2000) hoặc root.
 *
 * <p>Chạm bằng {@code InputManager.injectInputEvent} — API ẩn chỉ uid shell/root
 * gọi được. Khác với {@code dispatchGesture}: không phát ACTION_CANCEL lên các
 * cử chỉ đang có, và độ trễ chỉ 1–3 ms thay vì 30–60 ms.</p>
 */
public class ShellService extends IShellService.Stub {

    private Object inputManager;
    private Method injectMethod;
    private boolean injectReady;
    private boolean injectBroken;

    public ShellService() {
        prepareInjector();
    }

    /**
     * Lấy đối tượng InputManager và phương thức injectInputEvent qua reflection.
     * {@code ServiceManager.getService("input")} trả về IInputManager; phương
     * thức nhận (InputEvent, int mode) ổn định giữa các bản Android.
     */
    private void prepareInjector() {
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            Method getService = sm.getDeclaredMethod("getService", String.class);
            IBinder binder = (IBinder) getService.invoke(null, "input");
            if (binder == null) return;
            // InputManager có thể là interface: lấy instance qua Stub.asInterface.
            Class<?> stubClass = Class.forName("android.hardware.input.IInputManager$Stub");
            Method asInterface = stubClass.getDeclaredMethod("asInterface", IBinder.class);
            inputManager = asInterface.invoke(null, binder);
            for (Method m : inputManager.getClass().getMethods()) {
                if (!"injectInputEvent".equals(m.getName())) continue;
                Class<?>[] params = m.getParameterTypes();
                if (params.length == 2 && InputEvent.class.isAssignableFrom(params[0])
                        && (params[1] == int.class || params[1] == Integer.class)) {
                    injectMethod = m;
                    break;
                }
            }
            injectReady = injectMethod != null;
        } catch (Throwable t) {
            injectReady = false;
        }
    }

    /**
     * Gửi một sự kiện chạm. Dùng MODE_ASYNC (0) để không chặn chờ InputDispatcher.
     */
    private boolean inject(int action, int x, int y, long downTime) {
        if (injectBroken) return false;
        if (!injectReady) {
            prepareInjector();
            if (!injectReady) {
                injectBroken = true;
                return false;
            }
        }
        try {
            MotionEvent ev = MotionEvent.obtain(downTime,
                    action == MotionEvent.ACTION_UP ? SystemClock.uptimeMillis() : downTime,
                    action, x, y, 0);
            ev.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
            injectMethod.invoke(inputManager, ev, 0);
            ev.recycle();
            return true;
        } catch (Throwable t) {
            injectBroken = true;
            return false;
        }
    }

    @Override
    public boolean tap(int x, int y, int durationMs) {
        long down = SystemClock.uptimeMillis();
        boolean ok = inject(MotionEvent.ACTION_DOWN, x, y, down);
        if (!ok) return false;
        long hold = Math.max(1, Math.min(2000, durationMs));
        if (hold > 4) SystemClock.sleep(hold);
        return inject(MotionEvent.ACTION_UP, x, y, down);
    }

    @Override
    public boolean swipe(int x1, int y1, int x2, int y2, int durationMs) {
        long down = SystemClock.uptimeMillis();
        long dur = Math.max(10, Math.min(4000, durationMs));
        int steps = Math.max(2, (int) (dur / 8));
        if (!inject(MotionEvent.ACTION_DOWN, x1, y1, down)) return false;
        for (int i = 1; i <= steps; i++) {
            long t = down + dur * i / steps;
            while (SystemClock.uptimeMillis() < t) {
                // Giữ nhịp gửi điểm theo thời gian thật.
            }
            int x = x1 + (x2 - x1) * i / steps;
            int y = y1 + (y2 - y1) * i / steps;
            try {
                MotionEvent ev = MotionEvent.obtain(down, t, MotionEvent.ACTION_MOVE, x, y, 0);
                ev.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                injectMethod.invoke(inputManager, ev, 0);
                ev.recycle();
            } catch (Throwable ignored) {
            }
        }
        return inject(MotionEvent.ACTION_UP, x2, y2, down);
    }

    @Override
    public String exec(String command) {
        if (command == null) return "";
        // Chỉ cho phép các lệnh đọc/điều khiển mà AutoMacro cần.
        String c = command.trim();
        boolean allowed = c.startsWith("settings ")
                || c.startsWith("cmd ")
                || c.startsWith("dumpsys ")
                || c.startsWith("wm ")
                || c.startsWith("am ")
                || c.startsWith("pm ")
                || c.startsWith("input ")
                || c.startsWith("getprop ")
                || c.startsWith("id ");
        if (!allowed) return "";
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"sh", "-c", c});
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line).append('\n');
            }
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(p.getErrorStream()))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line).append('\n');
            }
            p.waitFor();
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    @Override
    public void destroy() {
        System.exit(0);
    }
}
