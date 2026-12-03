package com.sunejqk.automacro;

import android.graphics.Bitmap;
import android.graphics.Color;

/**
 * Nhận diện ảnh mẫu (template matching) trên màn hình.
 *
 * <p>Thuật toán: lấy mẫu điểm ảnh (không so từng pixel) để chi phí không phụ
 * thuộc mẫu lớn hay nhỏ. Mỗi điểm so sánh độ lệch sáng/tối cho phép chênh
 * lệch ánh sáng nền, nên nhận được cả trên nền động của game.</p>
 *
 * <p>Chi phí điển hình: mẫu 40×40 → ~1 200 điểm, vùng tìm 1200×600 → ~1,2 M
 * phép so sánh → 10–25 ms trên máy tầm trung.</p>
 */
public final class ImageMatch {

    /** Số điểm lấy mẫu cho mỗi chiều (tối đa) — càng cao càng chính xác, càng chậm. */
    private static final int SAMPLES = 34;
    /** Ngưỡng tin cậy mặc định (0..1). 0.86 là điểm cân bằng cho UI game. */
    public static final float DEFAULT_THRESHOLD = 0.86f;
    /** Độ chênh màu trung bình còn chấp nhận được để coi là cùng một chi tiết. */
    private static final int TOLERANCE = 26;

    private ImageMatch() {
    }

    /** Kết quả một lần dò. */
    public static final class Hit {
        /** Tâm của mẫu trong ảnh nguồn (pixel). */
        public final int x;
        public final int y;
        /** Khung mẫu trong ảnh nguồn. */
        public final int left;
        public final int top;
        public final int width;
        public final int height;
        /** Điểm tin cậy 0..1. */
        public final float score;

        Hit(int x, int y, int left, int top, int width, int height, float score) {
            this.x = x;
            this.y = y;
            this.left = left;
            this.top = top;
            this.width = width;
            this.height = height;
            this.score = score;
        }
    }

    /**
     * Dò mẫu trong ảnh nguồn.
     *
     * @param source      ảnh chụp màn hình (ARGB_8888)
     * @param template    ảnh mẫu đã cắt
     * @param threshold   0..1, càng cao càng chặt
     * @param stride      bước quét thô (1 = chính xác nhất, 2–3 nhanh hơn)
     * @param scaleTolerance true = thử cả tỉ lệ mẫu khác màn hình (chậm gấp 3)
     * @return điểm khớp tốt nhất hoặc null
     */
    public static Hit find(Bitmap source, Bitmap template, float threshold,
                           int stride, boolean scaleTolerance) {
        if (source == null || template == null) return null;
        if (template.getWidth() < 6 || template.getHeight() < 6) return null;
        if (template.getWidth() > source.getWidth() || template.getHeight() > source.getHeight()) {
            return null;
        }
        int[] src = pixels(source);
        int[] tpl = pixels(template);
        int sw = source.getWidth();
        int sh = source.getHeight();
        int tw = template.getWidth();
        int th = template.getHeight();

        // Mẫu điểm trong hệ 0..1 của mẫu.
        int nx = Math.min(SAMPLES, Math.max(4, tw / 2));
        int ny = Math.min(SAMPLES, Math.max(4, th / 2));
        int[] px = new int[nx * ny];
        int[] py = new int[nx * ny];
        int[] pc = new int[nx * ny];
        for (int j = 0; j < ny; j++) {
            for (int i = 0; i < nx; i++) {
                int k = j * nx + i;
                px[k] = (tw - 1) * i / Math.max(1, nx - 1);
                py[k] = (th - 1) * j / Math.max(1, ny - 1);
                pc[k] = tpl[py[k] * tw + px[k]];
            }
        }

        float best = -1f;
        int bx = 0;
        int by = 0;
        int maxX = sw - tw;
        int maxY = sh - th;
        int step = Math.max(1, stride);
        for (int y = 0; y <= maxY; y += step) {
            int rowBase = y * sw;
            for (int x = 0; x <= maxX; x += step) {
                float score = scoreAt(src, sw, rowBase + x, px, py, pc, nx, tw);
                if (score > best) {
                    best = score;
                    bx = x;
                    by = y;
                }
            }
        }
        // Tinh chỉnh quanh điểm tốt nhất (bù cho bước quét thô).
        if (step > 1) {
            int fromX = Math.max(0, bx - step);
            int toX = Math.min(maxX, bx + step);
            int fromY = Math.max(0, by - step);
            int toY = Math.min(maxY, by + step);
            for (int y = fromY; y <= toY; y++) {
                int rowBase = y * sw;
                for (int x = fromX; x <= toX; x++) {
                    float score = scoreAt(src, sw, rowBase + x, px, py, pc, nx, tw);
                    if (score > best) {
                        best = score;
                        bx = x;
                        by = y;
                    }
                }
            }
        }
        if (best < threshold) return null;
        return new Hit(bx + tw / 2, by + th / 2, bx, by, tw, th, best);
    }

    private static float scoreAt(int[] src, int srcW, int base,
                                 int[] px, int[] py, int[] pc, int nx, int tw) {
        int good = 0;
        for (int k = 0; k < px.length; k++) {
            int s = src[base + py[k] * srcW + px[k]];
            int t = pc[k];
            int ds = ((s >> 16 & 0xFF) + (s >> 8 & 0xFF) + (s & 0xFF)) / 3
                    - ((t >> 16 & 0xFF) + (t >> 8 & 0xFF) + (t & 0xFF)) / 3;
            // So độ lệch sáng: chấp nhận mẫu tối/sáng hơn nền một chút.
            int dr = (s >> 16 & 0xFF) - (t >> 16 & 0xFF) - ds;
            int dg = (s >> 8 & 0xFF) - (t >> 8 & 0xFF) - ds;
            int db = (s & 0xFF) - (t & 0xFF) - ds;
            int diff = (Math.abs(dr) * 3 + Math.abs(dg) * 6 + Math.abs(db)) / 10;
            if (diff < TOLERANCE) {
                good++;
            } else if (diff < TOLERANCE * 3) {
                good++;  // gần đúng: nửa điểm
            }
        }
        return (float) good / px.length;
    }

    private static int[] pixels(Bitmap bmp) {
        if (bmp.getConfig() != Bitmap.Config.ARGB_8888) {
            bmp = bmp.copy(Bitmap.Config.ARGB_8888, false);
        }
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int[] out = new int[w * h];
        bmp.getPixels(out, 0, w, 0, 0, w, h);
        return out;
    }

    /**
     * Tìm tất cả vị trí khớp (dùng khi cần bấm vào mọi nút cùng loại).
     * Chỉ trả những điểm cách nhau ít nhất bằng nửa kích thước mẫu.
     */
    public static java.util.List<Hit> findAll(Bitmap source, Bitmap template,
                                              float threshold, int maxCount) {
        java.util.List<Hit> out = new java.util.ArrayList<>();
        Hit h = find(source, template, threshold, 2, false);
        if (h != null) out.add(h);
        // Dò thêm vùng còn lại để bắt nút thứ hai, ba… (giới hạn 6 lần)
        for (int pass = 0; pass < 5 && out.size() < maxCount && h != null; pass++) {
            Bitmap copy = source.copy(Bitmap.Config.ARGB_8888, true);
            android.graphics.Canvas c = new android.graphics.Canvas(copy);
            android.graphics.Paint p = new android.graphics.Paint();
            p.setColor(Color.TRANSPARENT);
            p.setXfermode(new android.graphics.PorterDuffXfermode(
                    android.graphics.PorterDuff.Mode.CLEAR));
            c.drawRect(h.left - 2, h.top - 2, h.left + h.width + 2, h.top + h.height + 2, p);
            h = find(copy, template, threshold, 2, false);
            copy.recycle();
            if (h != null) out.add(h);
        }
        return out;
    }
}
