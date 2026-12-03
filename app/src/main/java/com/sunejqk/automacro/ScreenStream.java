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
            // 3 buffer: vừa đọc (grab/hash) vừa nhận khung mới, không rơi khung.
            reader = ImageReader.newInstance(width, height,
                    android.graphics.PixelFormat.RGBA_8888, 3);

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

            // Không acquire trong listener: để grab()/hashRegion() luôn lấy
            // được khung mới nhất mà không tranh buffer.
            reader.setOnImageAvailableListener(r -> {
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
     *
     * <p>Chỉ đọc đúng các dòng pixel cần thiết từ buffer của ImageReader thay
     * vì copy cả màn hình (14 MB ở 2772×1280) rồi mới cắt — đây là chi phí
     * lớn nhất trong mỗi vòng trước đây.</p>
     */
    public Bitmap grab(float left, float top, float right, float bottom) {
        if (reader == null || paused) return null;
        Image img = acquire();
        if (img == null) return null;
        try {
            Image.Plane plane = img.getPlanes()[0];
            java.nio.ByteBuffer buf = plane.getBuffer();
            int pixelStride = plane.getPixelStride();
            int rowStride = plane.getRowStride();

            int l = clampPx(Math.round(width * Math.min(left, right)), width - 2);
            int r = clampPx(Math.round(width * Math.max(left, right)), width);
            int t = clampPx(Math.round(height * Math.min(top, bottom)), height - 2);
            int b = clampPx(Math.round(height * Math.max(top, bottom)), height);
            if (r - l < 8) r = Math.min(width, l + 8);
            if (b - t < 8) b = Math.min(height, t + 8);

            int cw = r - l;
            int ch = b - t;
            return readRegion(buf, pixelStride, rowStride, l, t, cw, ch);
        } catch (Exception e) {
            return null;
        } finally {
            img.close();
        }
    }

    /**
     * Chép một vùng pixel từ buffer của ImageReader ra Bitmap theo đường nhanh
     * nhất có thể.
     *
     * <p>Khi {@code pixelStride == 4} (luôn đúng với RGBA_8888 của MediaProjection)
     * ta không đọc từng byte bằng {@code ByteBuffer.get} nữa — cách đó tốn
     * ~4 lần số lệnh gọi và là chi phí lớn nhất của mỗi vòng trước đây. Thay vào
     * đó: cắt đúng các dòng cần, chép nguyên khối bằng {@code ByteBuffer.get}
     * một lần (JNI bulk copy), rồi {@code copyPixelsFromBuffer} để Bitmap tự
     * sao chép trong native.</p>
     */
    /**
     * Chỉ đo dấu vết + độ sáng, KHÔNG cắt bitmap.
     *
     * <p>Đây là lệnh rẻ nhất trong vòng lặp (32×10 điểm đọc, cấp phát 0 byte),
     * dùng để phát hiện "shop có đổi không" trước khi quyết định trả giá bằng
     * một lần OCR. Khi vùng quét đứng yên, cả vòng chỉ tốn ~1 ms.</p>
     */
    public long probe(float left, float top, float right, float bottom) {
        if (reader == null || paused) return 0L;
        Image img = acquire();
        if (img == null) return 0L;
        try {
            Image.Plane plane = img.getPlanes()[0];
            java.nio.ByteBuffer buf = plane.getBuffer();
            int pixelStride = plane.getPixelStride();
            int rowStride = plane.getRowStride();
            int l = clampPx(Math.round(width * Math.min(left, right)), width - 2);
            int r = clampPx(Math.round(width * Math.max(left, right)), width);
            int t = clampPx(Math.round(height * Math.min(top, bottom)), height - 2);
            int b = clampPx(Math.round(height * Math.max(top, bottom)), height);
            if (r - l < 8 || b - t < 8) return 0L;
            int base = buf.position();
            long hash = 0xcbf29ce484222325L;
            long sum = 0;
            int n = 0;
            for (int ry = 0; ry < 10; ry++) {
                int y = t + (b - t) * ry / 10 + (b - t) / 20;
                int rowStart = base + y * rowStride;
                for (int cx = 0; cx < 32; cx++) {
                    int x = l + (r - l) * cx / 32 + (r - l) / 64;
                    int p = rowStart + x * pixelStride;
                    int rr = buf.get(p) & 0xFF;
                    int gg = buf.get(p + 1) & 0xFF;
                    int bb = buf.get(p + 2) & 0xFF;
                    int code = (rr >> 6) * 16 + (gg >> 6) * 4 + (bb >> 6);
                    hash ^= code;
                    hash *= 0x100000001b3L;
                    sum += (rr * 30 + gg * 59 + bb * 11) / 100;
                    n++;
                }
            }
            frames++;
            lastLuma = n == 0 ? -1 : (int) (sum / n);
            return hash;
        } catch (Exception e) {
            return 0L;
        } finally {
            img.close();
        }
    }

    /** Độ sáng của lần {@link #probe} gần nhất (0..255), -1 nếu không đọc được. */
    public int lastLuma() {
        return lastLuma;
    }

    private volatile int lastLuma = -1;

    /** Một khung cắt kèm dấu vết và độ sáng — đọc từ cùng một buffer. */
    public static final class Snapshot {
        public final Bitmap bitmap;
        public final long hash;
        public final int luma;

        Snapshot(Bitmap bitmap, long hash, int luma) {
            this.bitmap = bitmap;
            this.hash = hash;
            this.luma = luma;
        }
    }

    /**
     * Cắt vùng quét, đồng thời tính dấu vết 64-bit và độ sáng trung bình —
     * tất cả trong MỘT lần lấy khung.
     *
     * <p>Trước đây Auto Roll lấy khung 3 lần cho cùng một vòng (hash, độ sáng,
     * cắt ảnh) nên ba lần đó có thể rơi vào ba khung khác nhau; gộp lại vừa
     * nhanh hơn vừa nhất quán.</p>
     */
    public Snapshot snapshot(float left, float top, float right, float bottom) {
        if (reader == null || paused) return null;
        Image img = acquire();
        if (img == null) return null;
        try {
            Image.Plane plane = img.getPlanes()[0];
            java.nio.ByteBuffer buf = plane.getBuffer();
            int pixelStride = plane.getPixelStride();
            int rowStride = plane.getRowStride();

            int l = clampPx(Math.round(width * Math.min(left, right)), width - 2);
            int r = clampPx(Math.round(width * Math.max(left, right)), width);
            int t = clampPx(Math.round(height * Math.min(top, bottom)), height - 2);
            int b = clampPx(Math.round(height * Math.max(top, bottom)), height);
            if (r - l < 8) r = Math.min(width, l + 8);
            if (b - t < 8) b = Math.min(height, t + 8);
            int cw = r - l;
            int ch = b - t;

            int base = buf.position();
            long hash = 0xcbf29ce484222325L;
            long sum = 0;
            int n = 0;
            for (int ry = 0; ry < 10; ry++) {
                int y = t + (b - t) * ry / 10 + (b - t) / 20;
                int rowStart = base + y * rowStride;
                for (int cx = 0; cx < 32; cx++) {
                    int x = l + (r - l) * cx / 32 + (r - l) / 64;
                    int p = rowStart + x * pixelStride;
                    int rr = buf.get(p) & 0xFF;
                    int gg = buf.get(p + 1) & 0xFF;
                    int bb = buf.get(p + 2) & 0xFF;
                    int code = (rr >> 6) * 16 + (gg >> 6) * 4 + (bb >> 6);
                    hash ^= code;
                    hash *= 0x100000001b3L;
                    sum += (rr * 30 + gg * 59 + bb * 11) / 100;
                    n++;
                }
            }
            Bitmap crop = readRegion(buf, pixelStride, rowStride, l, t, cw, ch);
            if (crop == null) return null;
            lastGrabAt = System.currentTimeMillis();
            frames++;
            return new Snapshot(crop, hash, n == 0 ? -1 : (int) (sum / n));
        } catch (Exception e) {
            return null;
        } finally {
            img.close();
        }
    }

    private static Bitmap readRegion(java.nio.ByteBuffer buf, int pixelStride, int rowStride,
                                     int l, int t, int cw, int ch) {
        if (pixelStride != 4) {
            // Đường dự phòng: pixel lạ (một số máy dùng RGBA_1010102).
            int[] px = new int[cw * ch];
            int base = buf.position();
            for (int y = 0; y < ch; y++) {
                int rowStart = base + (t + y) * rowStride + l * pixelStride;
                int outIdx = y * cw;
                for (int x = 0; x < cw; x++) {
                    int p = rowStart + x * pixelStride;
                    int rr = buf.get(p) & 0xFF;
                    int gg = buf.get(p + 1) & 0xFF;
                    int bb = buf.get(p + 2) & 0xFF;
                    px[outIdx + x] = 0xFF000000 | (rr << 16) | (gg << 8) | bb;
                }
            }
            Bitmap out = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888);
            out.setPixels(px, 0, cw, 0, 0, cw, ch);
            return out;
        }

        // RGBA_8888: mỗi pixel 4 byte liền nhau.
        Bitmap out = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888);
        if (rowStride == cw * 4) {
            // Vùng chiếm trọn bề ngang nguồn: chép một khối duy nhất.
            int need = cw * ch * 4;
            java.nio.ByteBuffer slice = buf.duplicate();
            slice.position(buf.position() + t * rowStride + l * 4);
            slice.limit(slice.position() + need);
            out.copyPixelsFromBuffer(slice);
            return out;
        }
        // Có padding cuối dòng: chép từng dòng nhưng mỗi dòng chỉ một lệnh bulk.
        java.nio.ByteBuffer packed = java.nio.ByteBuffer.allocateDirect(cw * ch * 4);
        java.nio.ByteBuffer src = buf.duplicate();
        int base = buf.position();
        for (int y = 0; y < ch; y++) {
            src.position(base + (t + y) * rowStride + l * 4);
            src.limit(src.position() + cw * 4);
            packed.put(src);
        }
        packed.position(0);
        out.copyPixelsFromBuffer(packed);
        return out;
    }

    /**
     * Dấu vết 64-bit của vùng quét, đọc thẳng từ buffer — không cấp phát bitmap.
     *
     * <p>Lấy mẫu 32×10 điểm và băm thành một {@code long}: so sánh chỉ là một
     * phép {@code ==} thay vì so chuỗi 200 ký tự như bản trước, đồng thời
     * không tạo rác cho GC trong vòng lặp chạy 50 lần/giây.</p>
     */
    public long hashRegion(float left, float top, float right, float bottom) {
        if (reader == null || paused) return 0L;
        Image img = acquire();
        if (img == null) return 0L;
        try {
            Image.Plane plane = img.getPlanes()[0];
            java.nio.ByteBuffer buf = plane.getBuffer();
            int pixelStride = plane.getPixelStride();
            int rowStride = plane.getRowStride();
            int l = clampPx(Math.round(width * Math.min(left, right)), width - 2);
            int r = clampPx(Math.round(width * Math.max(left, right)), width);
            int t = clampPx(Math.round(height * Math.min(top, bottom)), height - 2);
            int b = clampPx(Math.round(height * Math.max(top, bottom)), height);
            if (r - l < 8 || b - t < 8) return 0L;
            int base = buf.position();
            long h = 0xcbf29ce484222325L;
            for (int ry = 0; ry < 10; ry++) {
                int y = t + (b - t) * ry / 10 + (b - t) / 20;
                int rowStart = base + y * rowStride;
                for (int cx = 0; cx < 32; cx++) {
                    int x = l + (r - l) * cx / 32 + (r - l) / 64;
                    int p = rowStart + x * pixelStride;
                    int rr = buf.get(p) & 0xFF;
                    int gg = buf.get(p + 1) & 0xFF;
                    int bb = buf.get(p + 2) & 0xFF;
                    // 4 mức mỗi kênh: đủ nhạy với việc đổi thẻ tướng, bỏ nhiễu nén.
                    int code = (rr >> 6) * 16 + (gg >> 6) * 4 + (bb >> 6);
                    h ^= code;
                    h *= 0x100000001b3L;
                }
            }
            frames++;
            return h;
        } catch (Exception e) {
            return 0L;
        } finally {
            img.close();
        }
    }

    /**
     * Độ sáng trung bình của vùng quét (0..255), đọc thẳng buffer.
     *
     * <p>Dùng để phát hiện màn hình đang chuyển cảnh (fade trắng/đen) mà không
     * phải chờ hash ổn định hai khung — rẻ hơn nhiều so với grab + OCR.</p>
     */
    public int meanLuma(float left, float top, float right, float bottom) {
        if (reader == null || paused) return -1;
        Image img = acquire();
        if (img == null) return -1;
        try {
            Image.Plane plane = img.getPlanes()[0];
            java.nio.ByteBuffer buf = plane.getBuffer();
            int pixelStride = plane.getPixelStride();
            int rowStride = plane.getRowStride();
            int l = clampPx(Math.round(width * Math.min(left, right)), width - 2);
            int r = clampPx(Math.round(width * Math.max(left, right)), width);
            int t = clampPx(Math.round(height * Math.min(top, bottom)), height - 2);
            int b = clampPx(Math.round(height * Math.max(top, bottom)), height);
            if (r - l < 8 || b - t < 8) return -1;
            int base = buf.position();
            long sum = 0;
            int n = 0;
            for (int ry = 0; ry < 6; ry++) {
                int y = t + (b - t) * ry / 6 + (b - t) / 12;
                int rowStart = base + y * rowStride;
                for (int cx = 0; cx < 16; cx++) {
                    int x = l + (r - l) * cx / 16 + (r - l) / 32;
                    int p = rowStart + x * pixelStride;
                    int rr = buf.get(p) & 0xFF;
                    int gg = buf.get(p + 1) & 0xFF;
                    int bb = buf.get(p + 2) & 0xFF;
                    sum += (rr * 30 + gg * 59 + bb * 11) / 100;
                    n++;
                }
            }
            return n == 0 ? -1 : (int) (sum / n);
        } catch (Exception e) {
            return -1;
        } finally {
            img.close();
        }
    }

    private Image acquire() {
        try {
            return reader.acquireLatestImage();
        } catch (Exception e) {
            return null;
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
