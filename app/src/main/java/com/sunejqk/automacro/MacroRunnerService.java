package com.sunejqk.automacro;

import android.accessibilityservice.AccessibilityService;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.widget.Toast;

import java.util.List;

/** Chạy macro trên luồng nền; bảng nổi và notification đều điều khiển được. */
public class MacroRunnerService extends Service {
    public static final String ACTION_START = "com.sunejqk.automacro.START";
    public static final String ACTION_TOGGLE = "com.sunejqk.automacro.TOGGLE";
    public static final String ACTION_STOP = "com.sunejqk.automacro.STOP";
    public static final String EXTRA_MACRO_ID = "macro_id";

    private static final String CHANNEL_ID = "macro_runner";
    private static final int NOTIF_ID = 42;

    private static volatile boolean running = false;
    private static volatile boolean paused = false;
    private static volatile boolean stopRequested = false;

    private final Handler main = new Handler(Looper.getMainLooper());
    private Thread worker;
    private Macro macro;
    private PowerManager.WakeLock wakeLock;
    private String status = "Sẵn sàng";

    public static boolean isRunning() {
        return running;
    }

    public static boolean isPaused() {
        return paused;
    }

    public static void start(Context ctx, String macroId) {
        Intent i = new Intent(ctx, MacroRunnerService.class);
        i.setAction(ACTION_START);
        i.putExtra(EXTRA_MACRO_ID, macroId);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.startForegroundService(i);
        } else {
            ctx.startService(i);
        }
    }

    public static void toggle(Context ctx) {
        Intent i = new Intent(ctx, MacroRunnerService.class).setAction(ACTION_TOGGLE);
        ctx.startService(i);
    }

    public static void stop(Context ctx) {
        Intent i = new Intent(ctx, MacroRunnerService.class).setAction(ACTION_STOP);
        ctx.startService(i);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        startForegroundCompat("Đang chuẩn bị macro…");
        installController();
    }

    private void installController() {
        MacroAccessibilityService.setControllerListener(new MacroAccessibilityService.ControllerListener() {
            @Override
            public void onStartPause() {
                if (!running) {
                    if (macro != null) startWorker();
                } else {
                    paused = !paused;
                    updateStatus();
                }
            }

            @Override
            public void onStop() {
                requestStop();
            }

            @Override
            public void onPick() {
                MacroAccessibilityService svc = MacroAccessibilityService.get();
                if (svc != null) {
                    PickStore.clearPending(MacroRunnerService.this);
                    svc.startPick(MacroRunnerService.this, PickStore.ORIGIN_CONTROLLER, 500);
                }
            }

            @Override
            public void onClose() {
                requestStop();
            }
        });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) {
            requestStop();
            return START_NOT_STICKY;
        }
        if (ACTION_TOGGLE.equals(action)) {
            if (running) {
                paused = !paused;
                updateStatus();
            }
            return START_NOT_STICKY;
        }
        String id = intent != null ? intent.getStringExtra(EXTRA_MACRO_ID) : null;
        Macro loaded = MacroStore.load(this, id);
        if (loaded == null) {
            toast("Không tìm thấy macro");
            requestStop();
            return START_NOT_STICKY;
        }
        macro = loaded;
        FloatingMenuPrefs.setLastMacroId(this, macro.id);
        paused = false;
        stopRequested = false;
        startWorker();
        return START_NOT_STICKY;
    }

    private void startWorker() {
        if (worker != null && worker.isAlive()) return;
        if (!MacroAccessibilityService.isConnected()) {
            toast("Chưa bật trợ năng AutoMacro — mở app AutoMacro để cấp quyền");
            status = "Chưa bật trợ năng";
            updateNotification();
            main.postDelayed(() -> {
                stopForeground(false);
                stopSelf();
            }, 1500);
            return;
        }
        MacroAccessibilityService svc = MacroAccessibilityService.get();
        installController();
        if (svc != null) svc.showController();
        acquireWakeLock();
        running = true;
        paused = false;
        worker = new Thread(this::runMacro, "macro-runner");
        worker.start();
        updateStatus();
    }

    private void runMacro() {
        int loop = 0;
        try {
            while (!stopRequested && (macro.loopCount == 0 || loop < macro.loopCount)) {
                List<MacroAction> actions = macro.actions;
                for (int i = 0; i < actions.size(); i++) {
                    if (stopRequested) break;
                    waitWhilePaused();
                    if (stopRequested) break;
                    MacroAction a = actions.get(i);
                    status = "Vòng " + (loop + 1) + (macro.loopCount == 0 ? "/∞" : "/" + macro.loopCount)
                            + " • " + (i + 1) + "/" + actions.size() + ": " + shortName(a);
                    updateControllerAndNotification();
                    execute(a);
                    if (!sleep(macro.stepDelayMs)) break;
                }
                loop++;
                if (!stopRequested && (macro.loopCount == 0 || loop < macro.loopCount)) {
                    if (!sleep(macro.loopDelayMs)) break;
                }
            }
        } finally {
            running = false;
            paused = false;
            releaseWakeLock();
            MacroAccessibilityService svc = MacroAccessibilityService.get();
            if (svc != null) {
                svc.updateController(stopRequested ? "Đã dừng" : "Hoàn tất", false, false);
                main.postDelayed(svc::hideController, 1500);
            }
            status = stopRequested ? "Đã dừng" : "Hoàn tất";
            updateNotification();
            main.postDelayed(() -> {
                stopForeground(false);
                stopSelf();
            }, 300);
        }
    }

    private void execute(MacroAction a) {
        MacroAccessibilityService svc = MacroAccessibilityService.get();
        switch (a.type) {
            case LAUNCH_APP:
                if (a.packageName == null || a.packageName.isEmpty()) {
                    toast("Bước mở app chưa chọn ứng dụng");
                    return;
                }
                Intent launch = getPackageManager().getLaunchIntentForPackage(a.packageName);
                if (launch == null) {
                    toast("Không tìm thấy app: " + a.packageName);
                    return;
                }
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    startActivity(launch);
                } catch (Exception e) {
                    toast("Không mở được app: " + a.packageName);
                }
                break;
            case TAP:
            case LONG_PRESS:
                if (svc == null) {
                    toast("Mất kết nối trợ năng");
                    return;
                }
                android.graphics.Point size = svc.screenSize();
                svc.tapSync(a.x * size.x, a.y * size.y, Math.max(1, a.durationMs));
                break;
            case SWIPE:
                if (svc == null) {
                    toast("Mất kết nối trợ năng");
                    return;
                }
                android.graphics.Point s2 = svc.screenSize();
                svc.swipeSync(a.x * s2.x, a.y * s2.y, a.x2 * s2.x, a.y2 * s2.y,
                        Math.max(1, a.durationMs));
                break;
            case WAIT:
                sleep(a.durationMs);
                break;
            case BACK:
                if (svc != null) svc.globalSync(AccessibilityService.GLOBAL_ACTION_BACK);
                break;
            case HOME:
                if (svc != null) svc.globalSync(AccessibilityService.GLOBAL_ACTION_HOME);
                break;
            case RECENTS:
                if (svc != null) svc.globalSync(AccessibilityService.GLOBAL_ACTION_RECENTS);
                break;
        }
    }

    private String shortName(MacroAction a) {
        switch (a.type) {
            case LAUNCH_APP:
                return "Mở " + (a.appLabel.isEmpty() ? a.packageName : a.appLabel);
            case TAP:
                return "Chạm " + MacroAction.pct(a.x) + "%/" + MacroAction.pct(a.y) + "%";
            case LONG_PRESS:
                return "Giữ " + MacroAction.pct(a.x) + "%/" + MacroAction.pct(a.y) + "%";
            case SWIPE:
                return "Vuốt";
            case WAIT:
                return "Chờ " + a.durationMs + "ms";
            case BACK:
                return "Back";
            case HOME:
                return "Home";
            case RECENTS:
                return "Đa nhiệm";
        }
        return a.type.name();
    }

    private void waitWhilePaused() {
        while (paused && !stopRequested) {
            try {
                Thread.sleep(150);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /** @return false nếu bị yêu cầu dừng. */
    private boolean sleep(long ms) {
        long end = System.currentTimeMillis() + Math.max(0, ms);
        while (!stopRequested) {
            long left = end - System.currentTimeMillis();
            if (left <= 0) return true;
            if (paused) {
                waitWhilePaused();
                end = System.currentTimeMillis() + Math.max(0, ms);
                continue;
            }
            try {
                Thread.sleep(Math.min(left, 200));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    private void updateStatus() {
        if (paused) status = "Tạm dừng";
        updateControllerAndNotification();
    }

    private void updateControllerAndNotification() {
        MacroAccessibilityService svc = MacroAccessibilityService.get();
        if (svc != null) svc.updateController(status, running, paused);
        updateNotification();
    }

    private void requestStop() {
        stopRequested = true;
        paused = false;
        if (worker != null) worker.interrupt();
        MacroAccessibilityService svc = MacroAccessibilityService.get();
        if (svc != null) {
            svc.updateController("Đã dừng", false, false);
            svc.hideController();
        }
        running = false;
        stopForeground(false);
        stopSelf();
    }

    private void acquireWakeLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AutoMacro:runner");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire(6 * 60 * 60 * 1000L);
        } catch (Exception ignored) {
        }
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (Exception ignored) {
        }
        wakeLock = null;
    }

    private void toast(String msg) {
        main.post(() -> Toast.makeText(getApplicationContext(), msg, Toast.LENGTH_SHORT).show());
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "Macro đang chạy", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Điều khiển macro đang chạy");
            NotificationManager nm = getSystemService(NotificationManager.class);
            nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification(String text) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Intent toggleIntent = new Intent(this, MacroRunnerService.class).setAction(ACTION_TOGGLE);
        PendingIntent togglePi = PendingIntent.getService(this, 1, toggleIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Intent stopIntent = new Intent(this, MacroRunnerService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 2, stopIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return b.setContentTitle("AutoMacro")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setOngoing(true)
                .setContentIntent(pi)
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_media_pause, paused ? "Tiếp tục" : "Tạm dừng", togglePi).build())
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_menu_close_clear_cancel, "Dừng", stopPi).build())
                .build();
    }

    private void startForegroundCompat(String text) {
        Notification n = buildNotification(text);
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    private void updateNotification() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.notify(NOTIF_ID, buildNotification(status));
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onDestroy() {
        stopRequested = true;
        if (worker != null) worker.interrupt();
        releaseWakeLock();
        MacroAccessibilityService.setControllerListener(null);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}