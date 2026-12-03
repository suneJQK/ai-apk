package com.sunejqk.automacro;

import android.content.Context;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Chạm qua root (Magisk / KernelSU / APatch) — đường nhanh nhất, không cần app
 * phụ như Shizuku.
 *
 * <h3>Vì sao cần cả Shizuku lẫn Root</h3>
 * <p>Hai đường này bù trừ cho nhau:</p>
 * <ul>
 *   <li><b>Shizuku</b>: máy không root vẫn dùng được, nhưng phải cài thêm app
 *       và bật gỡ lỗi không dây.</li>
 *   <li><b>Root</b>: nhanh hơn (không qua binder của Shizuku), không cần app
 *       phụ, nhưng máy phải root và người dùng phải cấp quyền su một lần.</li>
 * </ul>
 * <p>Cả hai đều cho app quyền uid 2000/0 để gọi
 * {@code InputManager.injectInputEvent} → 1–3 ms mỗi cú chạm thay vì 30–60 ms
 * của dịch vụ trợ năng.</p>
 *
 * <h3>Cách hoạt động</h3>
 * <p>Không dùng {@code su -c input tap ...} cho từng cú chạm: mỗi lệnh như vậy
 * tốn 150–400 ms chỉ để khởi tạo tiến trình. Thay vào đó app đẩy
 * {@code shell.jar} (chính là {@link ShellService}) ra bộ nhớ tạm rồi chạy
 * <b>một</b> tiến trình {@code app_process} giữ kết nối qua stdin/stdout. Từ đó
 * mỗi cú chạm chỉ là vài byte qua ống — chi phí thật nằm ở
 * {@code injectInputEvent}, tức 1–3 ms.</p>
 *
 * <p>Giao thức ống (mỗi dòng một lệnh, mỗi lệnh một dòng trả lời):</p>
 * <pre>
 *   TAP x y ms      -> OK | ERR ...
 *   SWIPE x1 y1 x2 y2 ms
 *   EXEC cmd...
 *   PING
 *   QUIT
 * </pre>
 *
 * <p>Lớp này <b>không bao giờ ném lỗi ra ngoài</b>: máy không root chỉ là
 * {@link #isReady()} = false và app chạy tiếp bằng trợ năng.</p>
 */
public final class RootShell {

    private static final String LOG = "AutoMacro";

    /** Đường dẫn jar trên máy (được đẩy ra cache của app). */
    private static final String JAR_NAME = "shell.jar";
    private static final String REMOTE_JAR = "/data/local/tmp/automacro-shell.jar";

    private static volatile boolean ready;
    private static volatile boolean connecting;
    private static volatile String lastError = "";
    private static volatile String version = "";

    private static java.lang.Process process;
    private static OutputStream toProcess;
    private static BufferedReader fromProcess;

    private RootShell() {
    }

    public interface Callback {
        void onResult(boolean ok, String message);
    }

    public static boolean isReady() {
        return ready;
    }

    public static boolean isConnecting() {
        return connecting;
    }

    public static String lastError() {
        return lastError == null ? "" : lastError;
    }

    /** Đoạn mô tả phiên bản / quyền, hiện ở bảng chẩn đoán. */
    public static String version() {
        return version;
    }

    /**
     * Kiểm tra máy có chạy được root hay không, KHÔNG cần người dùng bấm gì.
     * Rẻ: một lệnh {@code su -v}, chỉ chạy khi màn hình chính mở.
     */
    public static boolean hasRoot() {
        String out = runOnce("su -v", 1500);
        return out != null && !out.trim().isEmpty() && !out.contains("not found");
    }

    /** Kết nối: xin quyền su (hộp thoại của Magisk hiện ra), rồi mở ống lệnh. */
    public static void connect(Context ctx, Callback cb) {
        if (ready) {
            cb.onResult(true, "Root đã sẵn sàng");
            return;
        }
        if (connecting) {
            cb.onResult(false, "Đang kết nối root…");
            return;
        }
        connecting = true;
        lastError = "";
        new Thread(() -> {
            boolean ok = false;
            String message;
            try {
                ok = start(ctx);
                message = ok ? "Đã kết nối root (" + version + ")"
                        : (lastError.isEmpty() ? "Không kết nối được root" : lastError);
            } catch (Throwable t) {
                message = "Lỗi root: " + t.getClass().getSimpleName();
            } finally {
                connecting = false;
            }
            final boolean done = ok;
            final String msg = message;
            try {
                cb.onResult(done, msg);
            } catch (Throwable ignored) {
            }
        }, "root-connect").start();
    }

    /** Mở tiến trình shell bằng su. Trả true nếu đã sẵn sàng. */
    private static boolean start(Context ctx) {
        // 1) Tạo shell.jar ngay trên máy: chép các classes.dex/classesN.dex của
        //    chính APK vào một zip rồi đẩy cho app_process chạy. Không cần task
        //    Gradle phụ, không cần thư viện ngoài, và jar luôn khớp đúng code
        //    đang chạy (kể cả bản debug vừa sửa).
        String localJar;
        try {
            localJar = buildJar(ctx);
        } catch (Throwable t) {
            lastError = "Không tạo được shell.jar: " + t.getClass().getSimpleName();
            return false;
        }

        // 2) su: chép jar + bật tiến trình trong MỘT lần gọi duy nhất để chỉ
        //    phải hỏi quyền root một lần.
        String cmd = "cp " + quote(localJar) + " " + REMOTE_JAR
                + " && chmod 644 " + REMOTE_JAR
                + " && CLASSPATH=" + REMOTE_JAR
                + " app_process /system/bin com.sunejqk.automacro.ShellMain &";
        try {
            process = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            toProcess = process.getOutputStream();
            fromProcess = new BufferedReader(new InputStreamReader(
                    process.getInputStream(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            lastError = "Không chạy được su: " + e.getClass().getSimpleName()
                    + " (máy chưa root hoặc bạn chưa cấp quyền)";
            return false;
        }

        // 3) Bắt tay: chờ dòng READY. Không có thì báo lỗi kèm lý do thật.
        String line = readLine(8000);
        if (line == null) {
            lastError = "su không trả lời — mở Magisk cấp quyền cho AutoMacro rồi thử lại";
            stop();
            return false;
        }
        if (!line.startsWith("READY")) {
            lastError = "Root trả lời: " + trim(line);
            stop();
            return false;
        }
        version = line.substring(5).trim();
        ready = true;
        lastError = "";
        return true;
    }

    /**
     * Gom các file dex của chính APK thành một jar.
     *
     * <p>APK này có nhiều dex (ML Kit + Shizuku đẩy qua giới hạn 64K phương
     * thức), nên app_process không thể chỉ trỏ tới {@code classes.dex} như
     * các bản jar đơn giản. Chép đủ mọi {@code classes*.dex} vào zip, giữ tên,
     * là đủ để {@code PathClassLoader} nạp như một jar thường.</p>
     */
    private static String buildJar(Context ctx) throws Exception {
        String apkPath = ctx.getApplicationInfo().sourceDir;
        java.io.File outFile = new java.io.File(ctx.getCacheDir(), JAR_NAME);
        boolean upToDate = outFile.exists()
                && outFile.lastModified() >= new java.io.File(apkPath).lastModified();
        if (upToDate) return outFile.getAbsolutePath();

        java.util.zip.ZipFile apk = new java.util.zip.ZipFile(apkPath);
        java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(
                new java.io.FileOutputStream(outFile));
        try {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = apk.entries();
            byte[] buf = new byte[64 * 1024];
            while (en.hasMoreElements()) {
                java.util.zip.ZipEntry e = en.nextElement();
                String name = e.getName();
                boolean isDex = name.equals("classes.dex")
                        || (name.startsWith("classes") && name.endsWith(".dex")
                        && name.indexOf('/') < 0);
                if (!isDex) continue;
                zip.putNextEntry(new java.util.zip.ZipEntry(name));
                java.io.InputStream in = apk.getInputStream(e);
                int n;
                while ((n = in.read(buf)) > 0) zip.write(buf, 0, n);
                in.close();
                zip.closeEntry();
            }
        } finally {
            try {
                zip.close();
            } catch (Exception ignored) {
            }
            apk.close();
        }
        return outFile.getAbsolutePath();
    }

    private static String readLine(int timeoutMs) {
        final String[] out = new String[1];
        final CountDownLatch latch = new CountDownLatch(1);
        Thread t = new Thread(() -> {
            try {
                out[0] = fromProcess.readLine();
            } catch (Exception ignored) {
            } finally {
                latch.countDown();
            }
        }, "root-read");
        t.setDaemon(true);
        t.start();
        try {
            if (!latch.await(timeoutMs, TimeUnit.MILLISECONDS)) return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
        return out[0];
    }

    /**
     * Chạm bằng {@code InputManager.injectInputEvent} chạy dưới uid root.
     * Trả false nếu chưa kết nối hoặc lệnh lỗi (app tự chuyển sang trợ năng).
     */
    public static boolean tap(int x, int y, int durationMs) {
        return command("TAP " + x + " " + y + " " + Math.max(1, durationMs));
    }

    public static boolean swipe(int x1, int y1, int x2, int y2, int durationMs) {
        return command("SWIPE " + x1 + " " + y1 + " " + x2 + " " + y2 + " "
                + Math.max(1, durationMs));
    }

    /** Chạy một lệnh shell bất kỳ bằng root. Trả stdout (rỗng nếu lỗi). */
    public static String exec(String shellCommand) {
        if (!ready) return "";
        synchronized (RootShell.class) {
            try {
                toProcess.write(("EXEC " + shellCommand + "\n").getBytes(StandardCharsets.UTF_8));
                toProcess.flush();
                String reply = readLine(4000);
                if (reply == null) return "";
                return reply.startsWith("OK ") ? reply.substring(3) : "";
            } catch (Exception e) {
                fail(e);
                return "";
            }
        }
    }

    private static boolean command(String line) {
        if (!ready || toProcess == null) return false;
        synchronized (RootShell.class) {
            try {
                toProcess.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                toProcess.flush();
                String reply = readLine(2000);
                if (reply == null) {
                    fail(null);
                    return false;
                }
                if (reply.startsWith("OK")) return true;
                lastError = trim(reply);
                return false;
            } catch (Exception e) {
                fail(e);
                return false;
            }
        }
    }

    private static void fail(Exception e) {
        lastError = e == null
                ? "Mất kết nối root (tiến trình shell đã dừng)"
                : "Lỗi root: " + e.getClass().getSimpleName();
        stop();
    }

    /** Chạy một lệnh duy nhất bằng su, không giữ tiến trình. Dùng để dò máy. */
    static String runOnce(String cmd, int timeoutMs) {
        try {
            java.lang.Process p = new ProcessBuilder("su", "-c", cmd)
                    .redirectErrorStream(true).start();
            StringBuilder sb = new StringBuilder();
            BufferedReader r = new BufferedReader(new InputStreamReader(
                    p.getInputStream(), StandardCharsets.UTF_8));
            String line;
            long deadline = System.currentTimeMillis() + timeoutMs;
            while ((line = r.readLine()) != null) {
                sb.append(line).append('\n');
                if (System.currentTimeMillis() > deadline) break;
            }
            p.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            return sb.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    public static void stop() {
        ready = false;
        try {
            if (toProcess != null) {
                toProcess.write("QUIT\n".getBytes(StandardCharsets.UTF_8));
                toProcess.flush();
            }
        } catch (Exception ignored) {
        }
        try {
            if (process != null) process.destroy();
        } catch (Exception ignored) {
        }
        process = null;
        toProcess = null;
        fromProcess = null;
    }

    private static String quote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    private static String trim(String s) {
        if (s == null) return "";
        s = s.trim();
        return s.length() > 120 ? s.substring(0, 120) + "…" : s;
    }

    /**
     * Điểm vào chung: đường nào nhanh nhất đang sẵn sàng thì dùng.
     *
     * <p>Thứ tự ưu tiên: <b>Root</b> (1–2 ms) → <b>Shizuku</b> (1–3 ms) →
     * <b>trợ năng</b> (30–60 ms). Người dùng chỉ cần có MỘT trong ba.</p>
     */
    public static boolean tapAny(int x, int y, int durationMs) {
        if (ready && tap(x, y, durationMs)) return true;
        if (ShizukuShell.tap(x, y, durationMs)) return true;
        MacroAccessibilityService svc = MacroAccessibilityService.get();
        return svc != null && svc.tapSync(x, y, durationMs);
    }

    public static boolean swipeAny(float x1, float y1, float x2, float y2, long ms) {
        if (ready && swipe(Math.round(x1), Math.round(y1),
                Math.round(x2), Math.round(y2), (int) ms)) {
            return true;
        }
        if (ShizukuShell.swipe(Math.round(x1), Math.round(y1),
                Math.round(x2), Math.round(y2), (int) ms)) {
            return true;
        }
        MacroAccessibilityService svc = MacroAccessibilityService.get();
        return svc != null && svc.swipeSync(x1, y1, x2, y2, ms);
    }

    /** Chế độ đang dùng, để hiện trên giao diện: "root" / "shizuku" / "trợ năng". */
    public static String activeMode() {
        if (ready) return "root";
        if (ShizukuShell.isReady()) return "shizuku";
        return "trợ năng";
    }
}
