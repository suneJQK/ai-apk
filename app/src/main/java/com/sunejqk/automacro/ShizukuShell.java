package com.sunejqk.automacro;

import android.content.Context;
import android.content.pm.PackageManager;

/**
 * Cầu nối Shizuku **không phụ thuộc thư viện nào**.
 *
 * <p>Bản trước nhúng cả thư viện Shizuku (`dev.rikka.shizuku:api/provider/...`)
 * và khai báo `ShizukuProvider` trong manifest. Provider đó được hệ thống khởi
 * tạo <b>trước cả Activity</b>, nên bất kỳ lỗi nào bên trong nó đều làm app tắt
 * ngay khi mở mà không kịp hiện gì — chính là sự cố đã gặp. Vì vậy bản này bỏ
 * hoàn toàn thư viện và provider.</p>
 *
 * <p>Những gì còn lại: dùng Shizuku <b>như một công cụ</b> — kiểm tra đã cài
 * chưa, mở app Shizuku để người dùng bật, và hướng dẫn dùng lệnh `adb shell` khi
 * cần chạm siêu nhanh. Không có lớp lạ nào chạy lúc khởi động.</p>
 */
public final class ShizukuShell {

    public static final String SHIZUKU_PACKAGE = "moe.shizuku.privileged.api";

    private ShizukuShell() {
    }

    /** Shizuku không còn được dùng trực tiếp trong app này. */
    public static boolean isReady() {
        return false;
    }

    public static String lastError() {
        return "";
    }

    public static boolean isShizukuInstalled(Context ctx) {
        try {
            ctx.getPackageManager().getPackageInfo(SHIZUKU_PACKAGE, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Mở ứng dụng Shizuku để người dùng bật dịch vụ. */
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

    /**
     * Chạm: luôn dùng dịch vụ trợ năng.
     * Giữ chữ ký để các nơi gọi không phải sửa.
     */
    public static boolean tap(int x, int y, int durationMs) {
        return false;
    }

    public static boolean swipe(int x1, int y1, int x2, int y2, int durationMs) {
        return false;
    }

    public static String exec(String command) {
        return "";
    }

    /** Chạm qua trợ năng. */
    public static boolean smartTap(float x, float y, int durationMs) {
        MacroAccessibilityService svc = MacroAccessibilityService.get();
        if (svc == null) return false;
        return svc.tapSync(x, y, durationMs);
    }

    public static boolean smartSwipe(float x1, float y1, float x2, float y2, long ms) {
        MacroAccessibilityService svc = MacroAccessibilityService.get();
        if (svc == null) return false;
        return svc.swipeSync(x1, y1, x2, y2, ms);
    }
}
