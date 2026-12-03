package com.sunejqk.automacro;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.DisplayMetrics;
import android.view.WindowManager;

/**
 * Khung hình màn hình liên tục qua MediaProjection.
 *
 * <p>So với {@code AccessibilityService.takeScreenshot}, đường này không bị
 * giới hạn tần suất (takeScreenshot mất ~250–500 ms mỗi lần trên nhiều máy)
 * và không cần OCR lại khi màn hình không đổi. Nhờ vậy Auto Roll phản ứng
 * gần như tức thì khi shop hiện tướng.</p>
 *
 * <p>Cần người dùng cấp quyền một lần qua hộp thoại hệ thống
 * ({@link #requestPermission(Activity)}). Quyền này tồn tại tới khi tiến
 * trình bị huỷ hoặc người dùng thu hồi.</p>
 */
public final class ScreenStream {

    private static final String VIRTUAL_DISPLAY = "AutoMacroCapture";

    private static volatile ScreenStream instance;

    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private HandlerThread thread;
    private Handler handler;

    private int width;
    private int height;
    private int density;

    /** Số khung đã nhận, dùng để biết luồng còn sống. */
    private volatile long frames;

    /** Bật/tắt chụp liên tục để tiết kiệm pin khi không chạy Auto Roll. */
    private volatile boolean paused;
    private volatile long lastGrabAt;

    /** Lỗi gần nhất khi bật luồng, để hiển thị cho người dùng. */
    private volatile String lastError = "";

    /** Gọi khi luồng bị dừng (người dùng tắt từ thanh trạng thái, khoá màn hình…). */
    private volatile Runnable onStopped;

    public void setOnStopped(Runnable r) {
        onStopped = r;
    }

    public String lastError() {
        return lastError == null ? "" : lastError;
    }

    private ScreenStream() {
    }

    public static ScreenStream get(Context ctx) {
        ScreenStream s = instance;
        if (s == null) {
            synchronized (ScreenStream.class) {
                s = instance;
                if (s == null) {
                    s = new ScreenStream();
                    instance = s;
                }
            }
        }
        return s;
    }

    /** Quyền đang có và luồng đang chạy. */
    public boolean isReady() {
        return projection != null && reader != null;
    }

    public long frames() {
        return frames;
    }

    public long lastGrabAt() {
        return lastGrabAt;
    }

    public void setPaused(boolean value) {
        paused = value;
    }

    /** Mở hộp thoại xin quyền chụp màn hình của hệ thống. */
    public static void requestPermission(Activity activity, int requestCode) {
        MediaProjectionManager mgr = (MediaProjectionManager)
                activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        if (mgr == null) return;
        try {
            activity.startActivityForResult(mgr.createScreenCaptureIntent(), requestCode);
        } catch (Exception ignored) {
        }
    }

    /**
     * Nhận kết quả từ {@link #requestPermission} và dựng luồng khung hình.
     * Trả về true nếu luồng sẵn sàng.
     */
    public boolean start(Context ctx, int resultCode, Intent data) {
        stop();
        lastError = "";
        if (resultCode != Activity.RESULT_OK || data == null) {
            lastError = "Bạn chưa bấm \"Bắt đầu ngay\" trong hộp thoại quyền";
            return false;
        }
        try {
            MediaProjectionManager mgr = (MediaProjectionManager)
                    ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            if (mgr == null) return false;
            try {
                projection = mgr.getMediaProjection(resultCode, data);
            } catch (Exception e) {
                lastError = "Hệ thống từ chối quyền: " + describe(e);
                return false;
            }
            if (projection == null) {
                lastError = "Hệ thống không cấp MediaProjection (mã kết quả "
                        + resultCode + ")";
                return false;
            }

            WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
            DisplayMetrics metrics = new DisplayMetrics();
            if (wm != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    android.graphics.Rect b = wm.getCurrentWindowMetrics().getBounds();
                    metrics.widthPixels = b.width();
                    metrics.heightPixels = b.height();
                } else {
                    wm.getDefaultDisplay().getRealMetrics(metrics);
                }
            }
            width = metrics.widthPixels;
            height = metrics.heightPixels;
            if (width <= 0 || height <= 0) {
                lastError = "Không xác định được kích thước màn hình";
                stop();
                return false;
            }
            density = ctx.getResources().getDisplayMetrics().densityDpi;

            thread = new HandlerThread("screen-stream");
            thread.start();
            handler = new Handler(thread.getLooper());

            // 2 buffer: đủ để lấy khung mới nhất mà không trễ dây chuyền.
            reader = ImageReader.newInstance(width, height,
                    android.graphics.PixelFormat.RGBA_8888, 2);

            projection.registerCallback(new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    stop();
                    Runnable cb = onStopped;
                    if (cb != null) cb.run();
                }
            }, handler);

            display = projection.createVirtualDisplay(VIRTUAL_DISPLAY, width, height, density,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.getSurface(), null, handler);

            reader.setOnImageAvailableListener(r -> {
                frames++;
                Image img = null;
                try {
                    img = r.acquireLatestImage();
                } catch (Exception ignored) {
                } finally {
                    if (img != null) img.close();
                }
            }, handler);
            paused = false;
            return true;
        } catch (Exception e) {
            lastError = describe(e);
            stop();
            return false;
        }
    }

    private static String describe(Exception e) {
        String name = e.getClass().getSimpleName();
        String msg = e.getMessage();
        if (e instanceof SecurityException) {
            return "thiếu quyền " + (msg == null ? "" : msg);
        }
        if (e instanceof IllegalStateException) {
            return "trạng thái không hợp lệ: " + (msg == null ? name : msg);
        }
        return name + (msg == null ? "" : ": " + msg);
    }

    /**
     * Cắt vùng (tỉ lệ 0..1) của khung hình mới nhất ra bitmap, hoặc null nếu
     * chưa có khung nào. Bitmap trả về thuộc quyền người gọi.
     */
    public Bitmap grab(float left, float top, float right, float bottom) {
        if (reader == null || paused) return null;
        // Ghi lại thời điểm lấy khung để đo độ trễ khi cần chẩn đoán.
        lastGrabAt = System.currentTimeMillis();
        Image img = null;
        try {
            img = reader.acquireLatestImage();
        } catch (Exception ignored) {
        }
        if (img == null) return null;
        Bitmap full = null;
        try {
            Image.Plane plane = img.getPlanes()[0];
            java.nio.ByteBuffer buf = plane.getBuffer();
            int pixelStride = plane.getPixelStride();
            int rowStride = plane.getRowStride();
            int rowPadding = rowStride - pixelStride * width;
            int bmpW = width + rowPadding / Math.max(1, pixelStride);
            full = Bitmap.createBitmap(bmpW, height, Bitmap.Config.ARGB_8888);
            buf.rewind();
            full.copyPixelsFromBuffer(buf);

            int l = clampPx(Math.round(width * Math.min(left, right)), width - 16);
            int r = clampPx(Math.round(width * Math.max(left, right)), width);
            int t = clampPx(Math.round(height * Math.min(top, bottom)), height - 16);
            int b = clampPx(Math.round(height * Math.max(top, bottom)), height);
            if (r - l < 16) r = Math.min(width, l + 16);
            if (b - t < 16) b = Math.min(height, t + 16);

            int[] px = new int[(r - l) * (b - t)];
            full.getPixels(px, 0, r - l, l, t, r - l, b - t);
            Bitmap crop = Bitmap.createBitmap(r - l, b - t, Bitmap.Config.ARGB_8888);
            crop.setPixels(px, 0, r - l, 0, 0, r - l, b - t);
            return crop;
        } catch (Exception e) {
            return null;
        } finally {
            img.close();
            if (full != null) full.recycle();
        }
    }

    /** Kích thước màn hình mà luồng đang dùng. */
    public int[] size() {
        return new int[]{width, height};
    }

    private static int clampPx(int v, int max) {
        return Math.max(0, Math.min(v, max));
    }

    public void stop() {
        try {
            if (display != null) display.release();
        } catch (Exception ignored) {
        }
        display = null;
        try {
            if (reader != null) reader.close();
        } catch (Exception ignored) {
        }
        reader = null;
        try {
            if (projection != null) projection.stop();
        } catch (Exception ignored) {
        }
        projection = null;
        if (thread != null) {
            thread.quitSafely();
            thread = null;
        }
        handler = null;
        frames = 0;
    }

}
