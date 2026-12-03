package com.sunejqk.automacro;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Application ghi lại mọi lần crash ra file, để lần mở sau người dùng đọc được
 * ngay trong app "Lịch sử lỗi".
 *
 * <p>Lý do cần: app tự tắt lúc khởi động thì người dùng không thấy được log —
 * Android chỉ hiện "ứng dụng bị dừng" rồi biến mất. Ghi file ở đây cho phép
 * chẩn đoán mà không cần cắm cáp/adb.</p>
 */
public class App extends Application {

    private static final String TAG = "AutoMacro";
    private static final String CRASH_FILE = "last-crash.txt";
    /** Đánh dấu đã vào tới onCreate — dùng để phát hiện vòng lặp khởi động. */
    private static final String PREF = "app";
    private static final String KEY_BOOT_OK = "boot_ok";

    @Override
    public void onCreate() {
        super.onCreate();
        AppContext.init(this);
        Thread.setDefaultUncaughtExceptionHandler(new Handler(
                Thread.getDefaultUncaughtExceptionHandler()));
        getSharedPreferences(PREF, MODE_PRIVATE).edit().putBoolean(KEY_BOOT_OK, true).apply();
        Log.i(TAG, "AutoMacro khởi động, phiên bản " + versionName());
    }

    public String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    /** Nội dung lỗi gần nhất, hoặc rỗng. */
    public static String lastCrash(Context ctx) {
        File f = new File(ctx.getFilesDir(), CRASH_FILE);
        if (!f.exists()) return "";
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            byte[] data = new byte[(int) f.length()];
            int off = 0;
            while (off < data.length) {
                int n = in.read(data, off, data.length - off);
                if (n < 0) break;
                off += n;
            }
            return new String(data, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    public static void clearCrash(Context ctx) {
        //noinspection ResultOfMethodCallIgnored
        new File(ctx.getFilesDir(), CRASH_FILE).delete();
    }

    private static class Handler implements Thread.UncaughtExceptionHandler {
        private final Thread.UncaughtExceptionHandler previous;

        Handler(Thread.UncaughtExceptionHandler previous) {
            this.previous = previous;
        }

        @Override
        public void uncaughtException(Thread t, Throwable e) {
            try {
                Context ctx = AppContext.get();
                if (ctx != null) {
                    write(ctx, t, e);
                }
            } catch (Throwable ignored) {
                // Không để chính handler này làm app chết thêm.
            }
            if (previous != null) previous.uncaughtException(t, e);
        }

        private void write(Context ctx, Thread t, Throwable e) {
            StringWriter sw = new StringWriter();
            PrintWriter pw = new PrintWriter(sw);
            pw.println("Thời điểm: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss",
                    Locale.US).format(new Date()));
            pw.println("Thiết bị: " + Build.MANUFACTURER + " " + Build.MODEL
                    + " • Android " + Build.VERSION.RELEASE
                    + " (API " + Build.VERSION.SDK_INT + ")");
            try {
                pw.println("Phiên bản app: " + ctx.getPackageManager()
                        .getPackageInfo(ctx.getPackageName(), 0).versionName);
            } catch (Exception ignored) {
            }
            pw.println("Luồng: " + t.getName());
            pw.println();
            e.printStackTrace(pw);
            pw.flush();
            try (BufferedWriter w = new BufferedWriter(
                    new FileWriter(new File(ctx.getFilesDir(), CRASH_FILE)))) {
                w.write(sw.toString());
            } catch (Exception ignored) {
            }
        }
    }
}
