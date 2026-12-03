package com.sunejqk.automacro;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * Hiện lỗi khởi tạo ngay trong Activity thay vì để app tắt.
 *
 * <p>Bọc phần dựng giao diện trong try/catch ở mỗi Activity, rồi đưa lỗi vào đây.
 * Nhờ vậy "mở app là tự tắt" biến thành một màn hình đọc được, có nút Sao chép.</p>
 */
public final class CrashScreen {

    private CrashScreen() {
    }

    public static String describe(Throwable t) {
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        pw.println("Lỗi khi mở màn hình");
        pw.println("Thiết bị: " + android.os.Build.MANUFACTURER + " "
                + android.os.Build.MODEL + " • Android "
                + android.os.Build.VERSION.RELEASE
                + " (API " + android.os.Build.VERSION.SDK_INT + ")");
        pw.println();
        t.printStackTrace(pw);
        pw.flush();
        return sw.toString();
    }

    public static void show(Activity activity, Throwable t) {
        String detail = describe(t);
        // Ghi lại để mở app lần sau vẫn đọc được.
        try {
            android.content.Context ctx = activity.getApplicationContext();
            try (java.io.FileWriter w = new java.io.FileWriter(
                    new java.io.File(ctx.getFilesDir(), "last-crash.txt"))) {
                w.write(detail);
            }
        } catch (Throwable ignored) {
        }

        ScrollView scroll = new ScrollView(activity);
        scroll.setBackgroundColor(Color.parseColor("#2B1111"));

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 60, 40, 40);
        box.setGravity(Gravity.TOP);

        TextView title = new TextView(activity);
        title.setText("Không mở được màn hình");
        title.setTextColor(Color.parseColor("#FF8A80"));
        title.setTextSize(21);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(title);

        TextView hint = new TextView(activity);
        hint.setText("Đây là lỗi của app, không phải do bạn làm sai. Bấm Sao chép "
                + "rồi gửi nội dung cho tôi để sửa.");
        hint.setTextColor(Color.parseColor("#E8EDF2"));
        hint.setTextSize(13);
        hint.setPadding(0, 14, 0, 18);
        box.addView(hint);

        TextView code = new TextView(activity);
        code.setText(detail);
        code.setTextColor(Color.parseColor("#D7DEE5"));
        code.setTextSize(10);
        code.setTypeface(Typeface.MONOSPACE);
        box.addView(code);

        Button copy = new Button(activity);
        copy.setText("Sao chép log");
        copy.setOnClickListener(v -> {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    activity.getSystemService(Activity.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("AutoMacro", detail));
            android.widget.Toast.makeText(activity, "Đã sao chép",
                    android.widget.Toast.LENGTH_SHORT).show();
        });
        box.addView(copy);

        Button close = new Button(activity);
        close.setText("Đóng");
        close.setOnClickListener(v -> activity.finish());
        box.addView(close);

        scroll.addView(box);
        activity.setContentView(scroll);
    }
}
