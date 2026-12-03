package com.sunejqk.automacro;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;

/**
 * Cắt ảnh mẫu để nhận diện.
 *
 * <p>Hai nguồn ảnh:</p>
 * <ul>
 *   <li>Ảnh chụp màn hình hiện tại (trợ năng hoặc luồng MediaProjection) —
 *       tiện nhất khi đang mở đúng màn hình cần nhận diện.</li>
 *   <li>Ảnh chọn từ thư viện (ảnh người dùng chụp sẵn).</li>
 * </ul>
 * Kéo khung chữ nhật trên ảnh để chọn đúng chi tiết cần tìm, đặt tên rồi lưu.
 */
public class CropActivity extends Activity {

    /** id mẫu được lưu, trả về qua EXTRA_RESULT_ID. */
    public static final String EXTRA_RESULT_ID = "result_id";
    /** Gọi từ MacroEditActivity: sau khi lưu thì quay lại và điền id vào bước. */
    public static final String EXTRA_FOR_STEP = "for_step";

    private Bitmap image;
    private CropView cropView;
    private EditText nameInput;
    private Button saveButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        Bitmap fromLib = decode(getIntent().getData());
        if (fromLib != null) {
            setImage(fromLib);
        } else {
            captureScreen();
        }
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF101418);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setBackgroundColor(0xFF1B2229);
        TextView title = new TextView(this);
        title.setText("Cắt ảnh cần nhận diện");
        title.setTextColor(0xFFE8EDF2);
        title.setTextSize(16);
        title.setPadding(dp(12), dp(10), 0, dp(10));
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        top.addView(title, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button recapture = new Button(this);
        recapture.setText("Chụp lại");
        recapture.setTextSize(12);
        recapture.setOnClickListener(v -> captureScreen());
        top.addView(recapture);
        root.addView(top, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        cropView = new CropView();
        FrameLayout holder = new FrameLayout(this);
        holder.addView(cropView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.addView(holder, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setBackgroundColor(0xFF1B2229);
        bottom.setPadding(dp(10), dp(6), dp(10), dp(10));

        TextView hint = new TextView(this);
        hint.setText("Kéo một khung quanh đúng chi tiết không đổi (icon, chữ, nút). "
                + "Đừng lấy vùng có số/thanh máu thay đổi.");
        hint.setTextColor(0xFF9FB0BF);
        hint.setTextSize(11);
        bottom.addView(hint);

        nameInput = new EditText(this);
        nameInput.setHint("Tên mẫu, ví dụ: nút Mua");
        nameInput.setSingleLine(true);
        nameInput.setTextColor(0xFFE8EDF2);
        nameInput.setHintTextColor(0xFF6C7B87);
        bottom.addView(nameInput);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);

        Button pick = new Button(this);
        pick.setText("Chọn ảnh");
        pick.setOnClickListener(v -> chooseImage());

        Button cancel = new Button(this);
        cancel.setText("Huỷ");
        cancel.setOnClickListener(v -> finish());

        saveButton = new Button(this);
        saveButton.setText("Lưu mẫu");
        saveButton.setEnabled(false);
        saveButton.setOnClickListener(v -> save());

        bar.addView(pick, weight(1));
        bar.addView(cancel, weight(1));
        bar.addView(saveButton, weight(1.4f));
        bottom.addView(bar);
        root.addView(bottom, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        setContentView(root);
    }

    private LinearLayout.LayoutParams weight(float w) {
        return new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, w);
    }

    private void captureScreen() {
        Bitmap bmp = null;
        ScreenStream stream = ScreenStream.get(this);
        if (stream.isReady()) {
            bmp = stream.grab(0f, 0f, 1f, 1f);
        }
        if (bmp == null) {
            MacroAccessibilityService svc = MacroAccessibilityService.get();
            if (svc != null) bmp = svc.screenshotSync();
        }
        if (bmp == null) {
            Toast.makeText(this,
                    "Chưa chụp được màn hình. Hãy bật trợ năng (và luồng màn hình nếu có), "
                            + "hoặc bấm \"Chọn ảnh\" để lấy ảnh từ thư viện.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        setImage(bmp);
    }

    private void chooseImage() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        startActivityForResult(i, 77);
    }

    private static Bitmap decode(Uri uri) {
        if (uri == null) return null;
        try (InputStream in = null) {
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private void setImage(Bitmap bmp) {
        image = bmp;
        cropView.setImage(bmp);
        saveButton.setEnabled(false);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 77 && resultCode == RESULT_OK && data != null
                && data.getData() != null) {
            try (InputStream in = getContentResolver().openInputStream(data.getData())) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inPreferredConfig = Bitmap.Config.ARGB_8888;
                Bitmap bmp = BitmapFactory.decodeStream(in, null, o);
                if (bmp == null) {
                    Toast.makeText(this, "Không đọc được ảnh", Toast.LENGTH_SHORT).show();
                    return;
                }
                setImage(bmp);
            } catch (Exception e) {
                Toast.makeText(this, "Không mở được ảnh: " + e.getMessage(),
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private void save() {
        if (image == null || cropView.rect == null) return;
        RectF r = cropView.rect;
        int x = Math.max(0, Math.round(r.left));
        int y = Math.max(0, Math.round(r.top));
        int w = Math.min(image.getWidth() - x, Math.round(r.width()));
        int h = Math.min(image.getHeight() - y, Math.round(r.height()));
        if (w < 8 || h < 8) {
            Toast.makeText(this, "Khung quá nhỏ — kéo rộng hơn một chút", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Bitmap crop = Bitmap.createBitmap(image, x, y, w, h);
            String label = nameInput.getText().toString().trim();
            String id = TemplateStore.save(this, crop, label);
            crop.recycle();
            if (id == null) {
                Toast.makeText(this, "Lưu thất bại", Toast.LENGTH_SHORT).show();
                return;
            }
            Intent out = getIntent();
            out.putExtra(EXTRA_RESULT_ID, id);
            setResult(RESULT_OK, out);
            Toast.makeText(this, "Đã lưu mẫu " + w + "×" + h, Toast.LENGTH_SHORT).show();
            finish();
        } catch (Exception e) {
            Toast.makeText(this, "Lỗi: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onDestroy() {
        if (image != null && !image.isRecycled()) image.recycle();
        super.onDestroy();
    }

    private int dp(int v) {
        return Math.round(getResources().getDisplayMetrics().density * v);
    }

    /** Ảnh + khung kéo chọn, có thể kéo góc để chỉnh. */
    private class CropView extends View {
        private final Paint border = new Paint();
        private final Paint dark = new Paint();
        private final Paint handle = new Paint();
        RectF rect;
        private int mode;  // 0 = chưa, 1 = tạo mới, 2 = dời, 3..6 = kéo góc
        private float dx, dy;

        CropView() {
            super(CropActivity.this);
            border.setColor(0xFF4FC3F7);
            border.setStyle(Paint.Style.STROKE);
            border.setStrokeWidth(3f);
            dark.setColor(0x99000000);
            handle.setColor(0xFF4FC3F7);
        }

        void setImage(Bitmap bmp) {
            rect = null;
            saveButton.setEnabled(false);
            invalidate();
        }

        private RectF fit() {
            if (image == null) return new RectF();
            float vw = getWidth();
            float vh = getHeight();
            float scale = Math.min(vw / image.getWidth(), vh / image.getHeight());
            float w = image.getWidth() * scale;
            float h = image.getHeight() * scale;
            float l = (vw - w) / 2f;
            float t = (vh - h) / 2f;
            return new RectF(l, t, l + w, t + h);
        }

        private float scale() {
            if (image == null) return 1f;
            RectF f = fit();
            return f.width() / image.getWidth();
        }

        @Override
        protected void onDraw(Canvas c) {
            if (image == null) {
                Paint p = new Paint();
                p.setColor(0xFF9FB0BF);
                p.setTextSize(dp(14));
                c.drawText("Chưa có ảnh", dp(20), dp(40), p);
                return;
            }
            RectF f = fit();
            c.drawBitmap(image, null, f, null);
            if (rect == null) return;
            // Làm tối ngoài khung.
            c.drawRect(f.left, f.top, f.right, rect.top, dark);
            c.drawRect(f.left, rect.bottom, f.right, f.bottom, dark);
            c.drawRect(f.left, rect.top, rect.left, rect.bottom, dark);
            c.drawRect(rect.right, rect.top, f.right, rect.bottom, dark);
            c.drawRect(rect, border);
            float r = dp(7);
            c.drawCircle(rect.left, rect.top, r, handle);
            c.drawCircle(rect.right, rect.top, r, handle);
            c.drawCircle(rect.left, rect.bottom, r, handle);
            c.drawCircle(rect.right, rect.bottom, r, handle);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (image == null) return false;
            float x = e.getX();
            float y = e.getY();
            float grab = dp(28);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    if (rect == null) {
                        mode = 1;
                        rect = new RectF(x, y, x + 1, y + 1);
                    } else if (near(x, y, rect.left, rect.top, grab)) {
                        mode = 3;
                    } else if (near(x, y, rect.right, rect.top, grab)) {
                        mode = 4;
                    } else if (near(x, y, rect.left, rect.bottom, grab)) {
                        mode = 5;
                    } else if (near(x, y, rect.right, rect.bottom, grab)) {
                        mode = 6;
                    } else if (rect.contains(x, y)) {
                        mode = 2;
                        dx = x - rect.left;
                        dy = y - rect.top;
                    } else {
                        mode = 1;
                        rect = new RectF(x, y, x + 1, y + 1);
                    }
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    if (rect == null) return true;
                    if (mode == 1) {
                        rect.right = x;
                        rect.bottom = y;
                    } else if (mode == 2) {
                        float w = rect.width();
                        float h = rect.height();
                        rect.offsetTo(x - dx, y - dy);
                        clampInto(rect, w, h);
                    } else if (mode == 3) {
                        rect.left = x;
                        rect.top = y;
                    } else if (mode == 4) {
                        rect.right = x;
                        rect.top = y;
                    } else if (mode == 5) {
                        rect.left = x;
                        rect.bottom = y;
                    } else if (mode == 6) {
                        rect.right = x;
                        rect.bottom = y;
                    }
                    normalize();
                    saveButton.setEnabled(rect.width() > dp(12) && rect.height() > dp(12));
                    invalidate();
                    return true;
                }
                case MotionEvent.ACTION_UP: {
                    normalize();
                    saveButton.setEnabled(rect != null && rect.width() > dp(12)
                            && rect.height() > dp(12));
                    invalidate();
                    return true;
                }
                default:
                    return super.onTouchEvent(e);
            }
        }

        private void clampInto(RectF r, float w, float h) {
            RectF f = fit();
            if (r.left < f.left) r.offset(f.left - r.left, 0);
            if (r.top < f.top) r.offset(0, f.top - r.top);
            if (r.right > f.right) r.offset(f.right - r.right, 0);
            if (r.bottom > f.bottom) r.offset(0, f.bottom - r.bottom);
            if (r.width() != w || r.height() != h) {
                r.right = r.left + w;
                r.bottom = r.top + h;
            }
        }

        /** Đảm bảo trái < phải, trên < dưới và nằm trong vùng ảnh. */
        private void normalize() {
            if (rect == null) return;
            float l = Math.min(rect.left, rect.right);
            float r = Math.max(rect.left, rect.right);
            float t = Math.min(rect.top, rect.bottom);
            float b = Math.max(rect.top, rect.bottom);
            RectF f = fit();
            rect.set(Math.max(f.left, l), Math.max(f.top, t),
                    Math.min(f.right, r), Math.min(f.bottom, b));
        }

        private boolean near(float x, float y, float tx, float ty, float r) {
            return Math.hypot(x - tx, y - ty) < r;
        }
    }
}
