package com.sunejqk.automacro;

import android.os.IBinder;
import android.os.Process;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.MotionEvent;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

/**
 * Tiến trình phụ chạy bằng {@code app_process} dưới uid root/shell, nói chuyện
 * với app qua stdin/stdout.
 *
 * <h3>Vì sao phải là tiến trình riêng</h3>
 * <p>App không thể tự gọi {@code InputManager.injectInputEvent} vì API đó chỉ
 * cho uid shell (2000) hoặc root. Cách rẻ nhất là chạy đúng lớp
 * {@link ShellService} (đã có sẵn logic inject) trong một tiến trình
 * {@code app_process} do {@code su} khởi động — không cần thư viện Shizuku,
 * không cần AIDL, không cần app phụ.</p>
 *
 * <h3>Giao thức</h3>
 * <p>Mỗi dòng một lệnh, mỗi lệnh một dòng trả lời. Giữ nguyên một tiến trình
 * cho cả phiên chạy nên mỗi cú chạm chỉ tốn đúng chi phí inject (1–3 ms), không
 * phải 150–400 ms khởi tạo tiến trình như {@code input tap} lặp lại.</p>
 *
 * <p>Lớp này chạy trong tiến trình khác nên <b>không được</b> chạm vào
 * {@code Context}, tài nguyên, hay bất cứ API chỉ dành cho app.</p>
 */
public final class ShellMain {

    private static Method injectMethod;
    private static Object inputManager;

    public static void main(String[] args) {
        PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        try {
            prepareInjector();
        } catch (Throwable ignored) {
        }
        String who = describeUser();
        out.println("READY " + who + (injectMethod == null ? " (không inject được)" : " inject"));

        try (BufferedReader in = new BufferedReader(
                new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                if (line.equals("QUIT")) break;
                if (line.equals("PING")) {
                    out.println("OK pong");
                    continue;
                }
                out.println(handle(line));
            }
        } catch (Throwable t) {
            out.println("ERR " + t.getClass().getSimpleName());
        }
        out.println("BYE");
        System.exit(0);
    }

    private static String handle(String line) {
        String[] p = line.split(" ", 3);
        try {
            switch (p[0]) {
                case "TAP": {
                    String[] xy = (p.length > 1 ? p[1] + " " + (p.length > 2 ? p[2] : "") : "")
                            .trim().split(" ");
                    if (xy.length < 2) return "ERR thiếu toạ độ";
                    int x = Integer.parseInt(xy[0]);
                    int y = Integer.parseInt(xy[1]);
                    int ms = xy.length > 2 ? Integer.parseInt(xy[2]) : 40;
                    return tap(x, y, ms) ? "OK" : "ERR inject bị từ chối";
                }
                case "SWIPE": {
                    String[] a = line.substring(6).trim().split(" ");
                    if (a.length < 5) return "ERR thiếu toạ độ";
                    return swipe(Integer.parseInt(a[0]), Integer.parseInt(a[1]),
                            Integer.parseInt(a[2]), Integer.parseInt(a[3]),
                            Integer.parseInt(a[4])) ? "OK" : "ERR inject bị từ chối";
                }
                case "EXEC": {
                    String cmd = p.length > 1 ? line.substring(5) : "";
                    if (!allowed(cmd)) return "ERR lệnh không được phép";
                    return "OK " + runShell(cmd);
                }
                default:
                    return "ERR lệnh lạ";
            }
        } catch (Throwable t) {
            return "ERR " + t.getClass().getSimpleName() + ": " + t.getMessage();
        }
    }

    /** Cùng logic lấy InputManager như {@link ShellService#prepareInjector}. */
    private static void prepareInjector() {
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            Method getService = sm.getDeclaredMethod("getService", String.class);
            IBinder binder = (IBinder) getService.invoke(null, "input");
            if (binder == null) return;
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
        } catch (Throwable ignored) {
        }
    }

    private static boolean inject(int action, int x, int y, long downTime) {
        if (injectMethod == null) {
            prepareInjector();
            if (injectMethod == null) return false;
        }
        try {
            MotionEvent ev = MotionEvent.obtain(downTime,
                    action == MotionEvent.ACTION_UP ? SystemClock.uptimeMillis() : downTime,
                    action, x, y, 0);
            ev.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            injectMethod.invoke(inputManager, ev, 0);
            ev.recycle();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean tap(int x, int y, int durationMs) {
        long down = SystemClock.uptimeMillis();
        if (!inject(MotionEvent.ACTION_DOWN, x, y, down)) return false;
        int hold = Math.max(1, Math.min(2000, durationMs));
        if (hold > 4) SystemClock.sleep(hold);
        return inject(MotionEvent.ACTION_UP, x, y, down);
    }

    private static boolean swipe(int x1, int y1, int x2, int y2, int durationMs) {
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
                ev.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                injectMethod.invoke(inputManager, ev, 0);
                ev.recycle();
            } catch (Throwable ignored) {
            }
        }
        return inject(MotionEvent.ACTION_UP, x2, y2, down);
    }

    /** Danh sách lệnh giống ShellService để không mở rộng quyền ngoài ý muốn. */
    private static boolean allowed(String cmd) {
        String c = cmd == null ? "" : cmd.trim();
        return c.startsWith("settings ") || c.startsWith("cmd ")
                || c.startsWith("dumpsys ") || c.startsWith("wm ")
                || c.startsWith("am ") || c.startsWith("pm ")
                || c.startsWith("input ") || c.startsWith("getprop ")
                || c.startsWith("id ");
    }

    private static String runShell(String cmd) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"sh", "-c", cmd});
            StringBuilder sb = new StringBuilder();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
            r.close();
            p.waitFor();
            return sb.toString().replace("\n", "\\n").replace("\r", "");
        } catch (Throwable t) {
            return "";
        }
    }

    private static String describeUser() {
        try {
            // uid 0 = root, 2000 = shell.
            return "uid=" + Process.myUid();
        } catch (Throwable t) {
            return "uid=?";
        }
    }
}
