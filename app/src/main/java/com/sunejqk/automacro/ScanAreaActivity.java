package com.sunejqk.automacro;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Chọn vùng quét Auto Roll bằng cách KÉO KHUNG trên ảnh chụp màn hình shop,
 * thay vì đoán phần trăm. Kéo góc/viền để chỉnh, kéo trong khung để dời,
 * nút ×1/×2 để phóng to khi cần chỉnh chính xác.
 */
public class ScanAreaActivity extends Activity {

    /** Trả về vùng đã chọn qua Intent (phần trăm 0..100) khi bấm Lưu. */
    public static final String EXTRA_LEFT = "left";
    public static final String EXTRA_TOP = "top";
    public static final String EXTRA_RIGHT = "right";
    public static final String EXTRA_BOTTOM = "bottom";

    private Bitmap shot;
    private RectF rect;         // vùng chọn, toạ độ ảnh theo pixel thật
    private int shotW;
    private int shotH;
    private float zoom = 1f;
    private AreaView view;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF111111);
        view = new AreaView();
        root.addView(view, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(0xEE000000);

        Button zoomBtn = new Button(this);
        zoomBtn.setText("×1");
        Button cancel = new Button(this);
        cancel.setText("Huỷ");
        Button save = new Button(this);
        save.setText("Lưu vùng quét");

        bar.addView(zoomBtn, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(cancel, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(save, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1.6f));

        TextView hint = new TextView(this);
        hint.setText("Kéo viền/góc để chỉnh khung, kéo trong khung để dời. Chỉ vùng trong khung được OCR.");
        hint.setTextColor(0xFFDDDDDD);
        hint.setTextSize(12);
        hint.setPadding(12, 8, 12, 8);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.addView(hint);
        bottom.addView(bar);
        root.addView(bottom, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        setContentView(root);

        zoomBtn.setOnClickListener(v -> {
            zoom = zoom >= 2f ? 1f : 2f;
            zoomBtn.setText(zoom >= 2f ? "×2" : "×1");
            view.invalidate();
        });
        cancel.setOnClickListener(v -> finish());
        save.setOnClickListener(v -> {
            if (rect == null) {
                Toast.makeText(this, "Chưa chọn vùng", Toast.LENGTH_SHORT).show();
                return;
            }
            getIntent()
                    .putExtra(EXTRA_LEFT, rect.left / shotW * 100f)
                    .putExtra(EXTRA_TOP, rect.top / shotH * 100f)
                    .putExtra(EXTRA_RIGHT, rect.right / shotW * 100f)
                    .putExtra(EXTRA_BOTTOM, rect.bottom / shotH * 100f);
            setResult(RESULT_OK, getIntent());
            finish();
        });

        // Ảnh chụp màn hình hiện tại để kéo khung trên đúng bố cục shop.
        shot = capture();
        if (shot == null) {
            Toast.makeText(this, "Chưa chụp được màn hình — cần bật trợ năng và Android 11+",
                    Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        shotW = shot.getWidth();
        shotH = shot.getHeight();
        float[] saved = AutoRollPrefs.scanRect(this);
        if (saved[2] >= 1f && saved[0] <= 0f) {
            // Chưa từng kéo: gợi ý dải shop mặc định 55–95% để chỉnh tiếp.
            rect = new RectF(0, shotH * 0.55f, shotW, shotH * 0.95f);
        } else {
            rect = new RectF(shotW * saved[0], shotH * saved[1],
                    shotW * saved[2], shotH * saved[3]);
        }
    }

    private Bitmap capture() {
        MacroAccessibilityService svc = MacroAccessibilityService.get();
        if (svc == null) return null;
        return svc.screenshotSync();
    }

    /** Vẽ ảnh + khung chọn và xử lý kéo góc/viền. */
    private class AreaView extends View {
        private final Paint dim = new Paint();
        private final Paint border = new Paint();
        private final Paint handle = new Paint();
        private static final float HANDLE = 44f;
        private int mode = 0; // 0 none, 1 move, 2..: góc/viền
        private float lastX, lastY;

        AreaView() {
            super(ScanAreaActivity.this);
            dim.setColor(0x99000000);
            border.setColor(0xFF00E676);
            border.setStyle(Paint.Style.STROKE);
            border.setStrokeWidth(4f);
            handle.setColor(0xFF00E676);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (shot == null) return;
            Rect dst = dstRect();
            c.drawBitmap(shot, null, dst, null);
            // làm tối ngoài khung
            c.drawRect(dst.left, dst.top, dst.right, dst.top + scaled(rect.top), dim);
            c.drawRect(dst.left, dst.top + scaled(rect.bottom), dst.right, dst.bottom, dim);
            c.drawRect(dst.left, dst.top + scaled(rect.top),
                    dst.left + scaled(rect.left), dst.top + scaled(rect.bottom), dim);
            c.drawRect(dst.left + scaled(rect.right), dst.top + scaled(rect.top),
                    dst.right, dst.top + scaled(rect.bottom), dim);

            RectF r = screenRect();
            c.drawRect(r, border);
            float hs = 26f;
            c.drawCircle(r.left, r.top, hs, handle);
            c.drawCircle(r.right, r.top, hs, handle);
            c.drawCircle(r.left, r.bottom, hs, handle);
            c.drawCircle(r.right, r.bottom, hs, handle);
            c.drawCircle(r.centerX(), r.top, hs * 0.7f, handle);
            c.drawCircle(r.centerX(), r.bottom, hs * 0.7f, handle);
        }

        private float scaled(float v) {
            return v * zoom;
        }

        private Rect dstRect() {
            float w = getWidth();
            float h = getHeight();
            float scale = Math.min(w / shotW, h / shotH) * zoom;
            float dw = shotW * scale;
            float dh = shotH * scale;
            float left = (w - dw) / 2f;
            float top = (h - dh) / 2f;
            return new Rect(Math.round(left), Math.round(top),
                    Math.round(left + dw), Math.round(top + dh));
        }

        private float toX(float px) {
            Rect d = dstRect();
            float scale = (d.right - d.left) / (float) shotW;
            return d.left + px * scale;
        }

        private float toY(float py) {
            Rect d = dstRect();
            float scale = (d.bottom - d.top) / (float) shotH;
            return d.top + py * scale;
        }

        private float fromX(float sx) {
            Rect d = dstRect();
            float scale = (d.right - d.left) / (float) shotW;
            return (sx - d.left) / scale;
        }

        private float fromY(float sy) {
            Rect d = dstRect();
            float scale = (d.bottom - d.top) / (float) shotH;
            return (sy - d.top) / scale;
        }

        private RectF screenRect() {
            return new RectF(toX(rect.left), toY(rect.top), toX(rect.right), toY(rect.bottom));
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            float x = e.getX();
            float y = e.getY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    RectF r = screenRect();
                    float t = HANDLE * 1.6f;
                    // mode = cạnh trái/phải (hàng chục) + cạnh trên/dưới (hàng đơn vị)
                    if (near(x, y, r.left, r.top, t)) mode = 11;
                    else if (near(x, y, r.right, r.top, t)) mode = 21;
                    else if (near(x, y, r.left, r.bottom, t)) mode = 12;
                    else if (near(x, y, r.right, r.bottom, t)) mode = 22;
                    else if (Math.abs(y - r.top) < t) mode = 1;
                    else if (Math.abs(y - r.bottom) < t) mode = 2;
                    else if (Math.abs(x - r.left) < t) mode = 10;
                    else if (Math.abs(x - r.right) < t) mode = 20;
                    else if (r.contains(x, y)) mode = 1;
                    else mode = 0;
                    lastX = x;
                    lastY = y;
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (mode == 0) return true;
                    float dx = fromX(x) - fromX(lastX);
                    float dy = fromY(y) - fromY(lastY);
                    lastX = x;
                    lastY = y;
                    if (mode == 1) {
                        float w = rect.width();
                        float h = rect.height();
                        rect.offset(dx, dy);
                        if (rect.left < 0) rect.offset(-rect.left, 0);
                        if (rect.top < 0) rect.offset(0, -rect.top);
                        if (rect.right > shotW) rect.offset(shotW - rect.right, 0);
                        if (rect.bottom > shotH) rect.offset(0, shotH - rect.bottom);
                        if (rect.width() < 40 || rect.height() < 40) {
                            rect.set(rect.left, rect.top, rect.left + w, rect.top + h);
                        }
                    } else {
                        int l = mode / 10;
                        int t = mode % 10;
                        if (l == 1) rect.left += dx;
                        if (l == 2) rect.right += dx;
                        if (t == 1) rect.top += dy;
                        if (t == 2) rect.bottom += dy;
                        normalize();
                    }
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    mode = 0;
                    return true;
                default:
                    return false;
            }
        }

        private boolean near(float x, float y, float cx, float cy, float t) {
            return Math.abs(x - cx) < t && Math.abs(y - cy) < t;
        }

        private void normalize() {
            rect.left = Math.max(0, Math.min(rect.left, shotW - 16));
            rect.right = Math.max(rect.left + 40, Math.min(rect.right, shotW));
            rect.top = Math.max(0, Math.min(rect.top, shotH - 16));
            rect.bottom = Math.max(rect.top + 40, Math.min(rect.bottom, shotH));
            if (rect.right - rect.left < 60) rect.right = Math.min(shotW, rect.left + 60);
            if (rect.bottom - rect.top < 60) rect.bottom = Math.min(shotH, rect.top + 60);
        }
    }

    @Override
    protected void onDestroy() {
        if (shot != null) shot.recycle();
        super.onDestroy();
    }
}
