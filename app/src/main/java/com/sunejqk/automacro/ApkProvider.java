package com.sunejqk.automacro;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;

/**
 * Provider tối giản chia sẻ đúng một file: APK của chính app.
 *
 * <p>Project không dùng AndroidX nên không có {@code androidx.core.FileProvider};
 * tự viết bản nhỏ này rẻ hơn là kéo cả AndroidX vào APK (đang 46 MB, phần lớn
 * là model OCR).</p>
 *
 * <p><b>Bảo mật:</b> URI chỉ dùng được với tiền tố {@code apk} và luôn trỏ tới
 * {@code sourceDir} của chính app — người nhận không đọc được file nào khác,
 * không duyệt được thư mục, và không tự chọn đường dẫn. Quyền đọc chỉ cấp tạm
 * thời qua {@code FLAG_GRANT_READ_URI_PERMISSION} của Intent chia sẻ.</p>
 */
public class ApkProvider extends ContentProvider {

    public static final String AUTHORITY_SUFFIX = ".files";

    public static Uri uriFor(Context ctx) {
        return new Uri.Builder()
                .scheme("content")
                .authority(ctx.getPackageName() + AUTHORITY_SUFFIX)
                .appendPath("apk")
                .appendPath("AutoMacro.apk")
                .build();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    /** Chỉ chấp nhận đúng một URI: content://<pkg>.files/apk/AutoMacro.apk */
    private File resolve(Uri uri) {
        Context ctx = getContext();
        if (ctx == null || uri == null) return null;
        if (!"content".equals(uri.getScheme())) return null;
        if (!(ctx.getPackageName() + AUTHORITY_SUFFIX).equals(uri.getAuthority())) return null;
        if (uri.getPathSegments().size() != 2) return null;
        if (!"apk".equals(uri.getPathSegments().get(0))) return null;
        try {
            return new File(ctx.getApplicationInfo().sourceDir);
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws java.io.FileNotFoundException {
        File f = resolve(uri);
        if (f == null || !f.isFile()) throw new java.io.FileNotFoundException(String.valueOf(uri));
        // Chỉ đọc: chia sẻ APK không bao giờ cần quyền ghi.
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        File f = resolve(uri);
        if (f == null) return null;
        String[] cols = projection != null && projection.length > 0
                ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                row[i] = "AutoMacro.apk";
            } else if (OpenableColumns.SIZE.equals(cols[i])) {
                row[i] = f.length();
            } else {
                row[i] = null;
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
