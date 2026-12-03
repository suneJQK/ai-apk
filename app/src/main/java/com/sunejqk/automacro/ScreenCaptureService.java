package com.sunejqk.automacro;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * Giữ foreground service loại {@code mediaProjection} cho {@link ScreenStream}.
 *
 * <p>Android 14 (API 34) trở lên <b>bắt buộc</b> một foreground service kiểu
 * {@code mediaProjection} phải đang chạy <i>trước khi</i> gọi
 * {@link android.media.projection.MediaProjectionManager#getMediaProjection}.
 * Gọi từ Activity khi chưa có service sẽ nhận {@code SecurityException}:
 * "Media projections require a foreground service of type
 * FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION".</p>
 *
 * <p>Vì vậy luồng đúng là: xin quyền → trả kết quả vào service này → service
 * gọi {@code startForeground(...)} trước → rồi mới tạo MediaProjection.</p>
 */
public class ScreenCaptureService extends Service {

    private static final String ACTION_START = "com.sunejqk.automacro.CAPTURE_START";
    private static final String ACTION_STOP = "com.sunejqk.automacro.CAPTURE_STOP";
    private static final String EXTRA_CODE = "result_code";
    private static final String EXTRA_DATA = "result_data";

    private static final String CHANNEL_ID = "capture";
    private static final int NOTIF_ID = 44;

    public static void start(Context ctx, int resultCode, Intent data) {
        Intent i = new Intent(ctx, ScreenCaptureService.class)
                .setAction(ACTION_START)
                .putExtra(EXTRA_CODE, resultCode)
                .putExtra(EXTRA_DATA, data);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.startForegroundService(i);
        } else {
            ctx.startService(i);
        }
    }

    public static void stop(Context ctx) {
        Intent i = new Intent(ctx, ScreenCaptureService.class).setAction(ACTION_STOP);
        ctx.startService(i);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        // Khi người dùng dừng chia sẻ từ thanh trạng thái, MediaProjection chết:
        // dừng service theo để không để lại thông báo treo.
        ScreenStream.get(this).setOnStopped(this::stopSelf);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) {
            ScreenStream.get(this).stop();
            stopSelf();
            return START_NOT_STICKY;
        }

        // Bước 1: phải lên foreground với đúng loại TRƯỚC khi xin projection.
        // Không truyền loại ở đây thì hệ thống tự dùng loại khai báo trong
        // manifest; ta chỉ định rõ để chắc chắn.
        boolean fgOk = startForegroundWithType();
        if (!fgOk) {
            stopSelf();
            return START_NOT_STICKY;
        }

        int code = intent != null ? intent.getIntExtra(EXTRA_CODE, 0) : 0;
        Intent data = null;
        if (intent != null) {
            try {
                data = intent.getParcelableExtra(EXTRA_DATA);
            } catch (Exception ignored) {
            }
        }

        // Bước 2: giờ mới được phép tạo MediaProjection.
        boolean ok = ScreenStream.get(this).start(this, code, data);
        if (!ok) {
            String why = ScreenStream.get(this).lastError();
            android.widget.Toast.makeText(this,
                    "Không bật được luồng màn hình: "
                            + (why.isEmpty() ? "không rõ nguyên nhân" : why),
                    android.widget.Toast.LENGTH_LONG).show();
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    private boolean startForegroundWithType() {
        Notification n = buildNotification();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, n,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, n,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            } else {
                startForeground(NOTIF_ID, n);
            }
            return true;
        } catch (Exception e) {
            android.widget.Toast.makeText(this,
                    "Không khởi động được service chụp màn hình: "
                            + e.getClass().getSimpleName(),
                    android.widget.Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, AutoRollActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 20, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Intent stopIntent = new Intent(this, ScreenCaptureService.class)
                .setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 21, stopIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return b.setContentTitle("AutoMacro — luồng màn hình")
                .setContentText("Đang đọc khung hình để Auto Roll phản hồi nhanh")
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setOngoing(true)
                .setContentIntent(pi)
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_menu_close_clear_cancel,
                        "Tắt luồng", stopPi).build())
                .build();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                    "Luồng màn hình", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Đọc khung hình màn hình cho Auto Roll");
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    @Override
    public void onDestroy() {
        ScreenStream.get(this).setOnStopped(null);
        ScreenStream.get(this).stop();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
