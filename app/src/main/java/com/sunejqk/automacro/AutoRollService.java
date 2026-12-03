package com.sunejqk.automacro;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.widget.Toast;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Tự roll shop TFT, OCR tên tướng đã chọn và bấm mua. */
public class AutoRollService extends Service {
    public static final String ACTION_START = "com.sunejqk.automacro.ROLL_START";
    public static final String ACTION_TOGGLE = "com.sunejqk.automacro.ROLL_TOGGLE";
    public static final String ACTION_STOP = "com.sunejqk.automacro.ROLL_STOP";

    private static final String CHANNEL_ID = "autoroll";
    private static final int NOTIF_ID = 43;

    private static volatile boolean running = false;
    private static volatile boolean paused = false;
    private static volatile boolean stopRequested = false;
    private static volatile String status = "Sẵn sàng";
    private static volatile int rolls = 0;
    private static volatile int bought = 0;
    private static volatile String lastSeen = "";
    private static volatile String lastError = "";

    private final Handler main = new Handler(Looper.getMainLooper());
    private Thread worker;
    private TextRecognizer recognizer;
    private PowerManager.WakeLock wakeLock;

    public static boolean isRunning() {
        return running;
    }

    public static String status() {
        return status;
    }

    public static int rolls() {
        return rolls;
    }

    public static int bought() {
        return bought;
    }

    public static String lastSeen() {
        return lastSeen;
    }

    public static String lastError() {
        return lastError;
    }

    public static void start(Context ctx) {
        Intent i = new Intent(ctx, AutoRollService.class).setAction(ACTION_START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.startForegroundService(i);
        } else {
            ctx.startService(i);
        }
    }

    public static void stop(Context ctx) {
        Intent i = new Intent(ctx, AutoRollService.class).setAction(ACTION_STOP);
        ctx.startService(i);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        startForegroundCompat();
        recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        installController();
    }

    private void installController() {
        MacroAccessibilityService.setControllerListener(
                new MacroAccessibilityService.ControllerListener() {
                    @Override
                    public void onStartPause() {
                        if (!running) {
                            startWorker();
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
                        toast("Mở màn hình Auto Roll để chọn toạ độ nút Roll");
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
        if (MacroRunnerService.isRunning()) {
            toast("Dừng macro đang chạy trước khi Auto Roll");
            requestStop();
            return START_NOT_STICKY;
        }
        paused = false;
        stopRequested = false;
        rolls = 0;
        bought = 0;
        lastSeen = "";
        startWorker();
        return START_NOT_STICKY;
    }

    private void startWorker() {
        if (worker != null && worker.isAlive()) return;
        if (AutoRollPrefs.selected(this).isEmpty()) {
            toast("Chưa chọn tướng nào để roll");
            status = "Chưa chọn tướng";
            updateNotification();
            stopSoon();
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            toast("Nhận diện shop cần Android 11 trở lên");
            status = "Cần Android 11+";
            updateNotification();
            stopSoon();
            return;
        }
        if (!MacroAccessibilityService.isConnected()) {
            toast("Chưa bật trợ năng AutoMacro");
            status = "Chưa bật trợ năng";
            updateNotification();
            stopSoon();
            return;
        }
        MacroAccessibilityService svc = MacroAccessibilityService.get();
        installController();
        if (svc != null) svc.showController();
        acquireWakeLock();
        running = true;
        paused = false;
        worker = new Thread(this::runRoll, "autoroll");
        worker.start();
        updateStatus();
    }

    private void runRoll() {
        // Đọc lại mỗi vòng để tướng chọn từ menu nổi có hiệu lực ngay.
        Set<String> targets = AutoRollPrefs.selected(this);
        int maxRolls = AutoRollPrefs.maxRolls(this);
        long refreshDelay = AutoRollPrefs.refreshDelay(this);
        long buyDelay = AutoRollPrefs.buyDelay(this);
        boolean stopAfterBuy = AutoRollPrefs.stopAfterBuy(this);
        float scanTop = AutoRollPrefs.scanTop(this);
        float scanBottom = AutoRollPrefs.scanBottom(this);
        try {
            while (!stopRequested) {
                waitWhilePaused();
                if (stopRequested) break;
                MacroAccessibilityService svc = MacroAccessibilityService.get();
                if (svc == null) {
                    status = "Mất kết nối trợ năng";
                    break;
                }
                // Đọc lại mỗi vòng để tướng chọn từ menu nổi có hiệu lực ngay.
                targets = AutoRollPrefs.selected(this);
                if (targets.isEmpty()) {
                    status = "Chưa chọn tướng";
                    break;
                }
                Bitmap full = svc.screenshotSync();
                if (full == null) {
                    lastError = svc.lastScreenshotError();
                    if (lastError.isEmpty()) lastError = "chụp null, không rõ mã lỗi";
                    status = "Không chụp được màn hình (" + lastError + ")";
                    updateStatus();
                    if (!sleep(1200)) break;
                    continue;
                }
                // Thử vùng quét đã cấu hình trước; nếu không thấy thì mở rộng
                // dần (nhiều máy tỉ lệ 20:9 khiến hàng shop cao/thấp hơn mặc định).
                Set<String> misread = new java.util.HashSet<>();
                List<Found> found = new ArrayList<>();
                lastSeen = "";
                for (float[] range : scanRanges(scanTop, scanBottom)) {
                    int[] region = new int[2];
                    Bitmap crop = cropAuto(full, range[0], range[1], region);
                    if (crop == null) continue;
                    Text text = recognize(crop);
                    if (text == null) {
                        lastError = "OCR không trả kết quả (quá 8s)";
                        continue;
                    }
                    if (lastSeen.isEmpty()) {
                        lastSeen = text.getText().replace('\n', ' ');
                        if (lastSeen.length() > 200) lastSeen = lastSeen.substring(0, 200);
                    }
                    found = findTargets(text, targets, region[0], region[1], misread);
                    if (!found.isEmpty()) {
                        lastError = "";
                        break;
                    }
                    if (lastError.isEmpty() && !misread.isEmpty()) {
                        lastError = "OCR đọc: " + bestGuess(text.getText());
                    }
                }
                if (!found.isEmpty()) {
                    lastError = "";
                    boolean boughtOne = false;
                    for (Found f : found) {
                        if (stopRequested) break;
                        status = "Thấy " + f.name + " → mua";
                        updateStatus();
                        boolean ok = svc.tapSync(f.x, f.y);
                        if (ok) {
                            // Chạm lần 2 sau một nhịp: một số máy/game bỏ qua
                            // cú chạm đầu khi overlay vừa đóng hoặc khung hình đang đổi.
                            ok = sleep(160) && svc.tapSync(f.x, f.y);
                        }
                        if (!ok) {
                            lastError = "chạm mua bị từ chối";
                            status = "Thấy " + f.name + " nhưng không chạm được";
                            updateStatus();
                            continue;
                        }
                        bought++;
                        boughtOne = true;
                        if (!sleep(buyDelay)) break;
                        if (stopAfterBuy) break;
                    }
                    if (stopAfterBuy && boughtOne) {
                        status = "Đã mua " + found.get(0).name;
                        break;
                    }
                    if (!sleep(300)) break;
                } else {
                    if (maxRolls > 0 && rolls >= maxRolls) {
                        status = "Đã đủ " + maxRolls + " lần roll";
                        break;
                    }
                    status = "Không thấy tướng chọn → roll " + (rolls + 1)
                            + (lastError.isEmpty() ? "" : " (" + lastError + ")");
                    updateStatus();
                    Point size = svc.screenSize();
                    boolean rolled = svc.tapSync(AutoRollPrefs.refreshX(this) * size.x,
                            AutoRollPrefs.refreshY(this) * size.y, 90);
                    if (!rolled) {
                        lastError = "chạm nút Roll bị từ chối";
                        status = "Không chạm được nút Roll — kiểm tra toạ độ";
                        updateStatus();
                    }
                    rolls++;
                    if (!sleep(refreshDelay)) break;
                }
            }
        } finally {
            running = false;
            paused = false;
            releaseWakeLock();
            MacroAccessibilityService svc = MacroAccessibilityService.get();
            if (svc != null) {
                svc.updateController(stopRequested ? "Đã dừng" : status, false, false);
                main.postDelayed(svc::hideController, 1500);
            }
            updateNotification();
            main.postDelayed(() -> {
                stopForeground(false);
                stopSelf();
            }, 300);
        }
    }

    private static class Found {
        final String name;
        final float x;
        final float y;

        Found(String name, float x, float y) {
            this.name = name;
            this.x = x;
            this.y = y;
        }
    }

    /**
     * Tìm tướng mục tiêu theo từng dòng OCR.
     *
     * <p>Toạ độ trả về là toạ độ MÀN HÌNH: ảnh crop có thể bị phóng to
     * nên phải chia lại cho cropScale rồi cộng offsetY, nếu không sẽ chạm
     * lệch xuống dưới/vào ô khác.</p>
     */
    private List<Found> findTargets(Text text, Set<String> targets, int offsetY,
                                    int cropScale, Set<String> misread) {
        List<Found> out = new ArrayList<>();
        int scale = Math.max(1, cropScale);
        for (Text.TextBlock block : text.getTextBlocks()) {
            // Không ghép text của cả block: block có thể chứa nhiều ô tướng,
            // ghép lại sẽ tạo chuỗi khổng lồ không bao giờ khớp.
            for (Text.Line line : block.getLines()) {
                String norm = AutoRollPrefs.normalize(line.getText());
                if (norm.length() < 2 || norm.length() > 24) continue;
                Rect box = line.getBoundingBox();
                if (box == null) continue;
                String hit = null;
                for (String champ : targets) {
                    String c = AutoRollPrefs.normalize(champ);
                    if (c.isEmpty()) continue;
                    boolean match;
                    if (c.length() <= 3) {
                        // Tên ngắn dễ dính số vàng/cost: chỉ nhận khi gần như trùng,
                        // tránh "Vi" khớp nhầm trong "Viego".
                        match = norm.equals(c)
                                || ((norm.startsWith(c) || norm.endsWith(c))
                                && norm.length() <= c.length() + 2);
                    } else {
                        match = norm.equals(c) || norm.contains(c) || fuzzyMatch(norm, c);
                    }
                    if (match) {
                        hit = champ;
                        break;
                    }
                }
                if (hit == null) {
                    misread.add(line.getText().trim());
                    continue;
                }
                float cx = box.centerX() / (float) scale;
                float cy = box.centerY() / (float) scale + offsetY;
                out.add(new Found(hit, cx, cy));
            }
        }
        return out;
    }

    /**
     * Vùng shop có thể cao/thấp khác nhau tuỳ máy và tỉ lệ khung hình
     * (khung 16:9 cũ không khớp mặc định 62–90%). Không thấy tướng nào thì
     * tự thử mở rộng vùng quét thay vì báo "không thấy" rồi roll liên tục.
     */
    /** Vùng quét: cấu hình trước, rồi mở rộng nếu cấu hình hụt. */
    private List<float[]> scanRanges(float scanTop, float scanBottom) {
        List<float[]> out = new ArrayList<>();
        float top = Math.min(scanTop, scanBottom);
        float bottom = Math.max(scanTop, scanBottom);
        out.add(new float[]{top, bottom});
        if (top > 0.56f) out.add(new float[]{0.55f, Math.max(bottom, 0.95f)});
        if (top > 0.46f) out.add(new float[]{0.45f, 1f});
        return out;
    }

    private Bitmap cropAuto(Bitmap full, float scanTop, float scanBottom, int[] region) {
        int h = full.getHeight();
        int top = Math.round(h * Math.min(scanTop, scanBottom));
        int bottom = Math.round(h * Math.max(scanTop, scanBottom));
        top = Math.max(0, Math.min(top, h - 2));
        bottom = Math.max(top + 1, Math.min(bottom, h));
        if (bottom - top < 40) return null;
        try {
            Bitmap crop = Bitmap.createBitmap(full, 0, top, full.getWidth(), bottom - top);
            int scale = crop.getWidth() < 900 ? 2 : 1;
            if (scale > 1) {
                Bitmap big = Bitmap.createScaledBitmap(crop,
                        crop.getWidth() * scale, crop.getHeight() * scale, true);
                if (big != crop) crop = big;
            }
            region[0] = top;
            region[1] = scale;
            return crop;
        } catch (Exception e) {
            return null;
        }
    }

    /** Tên gần đúng đọc được, để hiện chẩn đoán khi không khớp tướng nào. */
    private String bestGuess(String raw) {
        String flat = raw == null ? "" : raw.replace('\n', ' ').trim();
        if (flat.isEmpty()) return "(trống)";
        return flat.length() > 80 ? flat.substring(0, 80) + "…" : flat;
    }

    /** So khớp sai 1 ký tự cho tên ≥5 ký tự: "KaiSa"/"Kai'Sa", "Braum"/"Braun". */
    private static boolean fuzzyMatch(String a, String b) {
        if (a.equals(b)) return true;
        if (b.length() < 5) return false;
        if (a.startsWith(b) || a.endsWith(b) || b.startsWith(a) && a.length() >= b.length() - 1) {
            return Math.abs(a.length() - b.length()) <= 3;
        }
        if (Math.abs(a.length() - b.length()) > 2) return false;
        int i = 0, j = 0, diff = 0;
        while (i < a.length() && j < b.length()) {
            if (a.charAt(i) == b.charAt(j)) {
                i++;
                j++;
            } else {
                diff++;
                if (diff > 1) return false;
                if (a.length() > b.length()) i++;
                else if (b.length() > a.length()) j++;
                else {
                    i++;
                    j++;
                }
            }
        }
        return diff + (a.length() - i) + (b.length() - j) <= 1;
    }

    private Text recognize(Bitmap bitmap) {
        if (recognizer == null) return null;
        final AtomicReference<Text> ref = new AtomicReference<>();
        final CountDownLatch latch = new CountDownLatch(1);
        try {
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
                    .addOnSuccessListener(text -> {
                        ref.set(text);
                        latch.countDown();
                    })
                    .addOnFailureListener(e -> latch.countDown());
        } catch (Exception e) {
            return null;
        }
        try {
            if (!latch.await(8000, TimeUnit.MILLISECONDS)) return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
        return ref.get();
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
        String s = paused ? "Tạm dừng" : status;
        MacroAccessibilityService svc = MacroAccessibilityService.get();
        if (svc != null) svc.updateController(s + " • Roll " + rolls + " • Mua " + bought,
                running, paused);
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

    private void stopSoon() {
        main.postDelayed(() -> {
            stopForeground(false);
            stopSelf();
        }, 1200);
    }

    private void toast(String msg) {
        main.post(() -> Toast.makeText(getApplicationContext(), msg,
                Toast.LENGTH_SHORT).show());
    }

    private void acquireWakeLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AutoMacro:autoroll");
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

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "Auto Roll TFT", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Trạng thái tự roll và mua tướng");
            getSystemService(NotificationManager.class).createNotificationChannel(ch);
        }
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, AutoRollActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 10, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Intent toggleIntent = new Intent(this, AutoRollService.class).setAction(ACTION_TOGGLE);
        PendingIntent togglePi = PendingIntent.getService(this, 11, toggleIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Intent stopIntent = new Intent(this, AutoRollService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 12, stopIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return b.setContentTitle("Auto Roll TFT")
                .setContentText(status + " • Roll " + rolls + " • Mua " + bought)
                .setSmallIcon(android.R.drawable.ic_menu_search)
                .setOngoing(true)
                .setContentIntent(pi)
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_media_pause,
                        paused ? "Tiếp tục" : "Tạm dừng", togglePi).build())
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_menu_close_clear_cancel, "Dừng", stopPi).build())
                .build();
    }

    private void startForegroundCompat() {
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    private void updateNotification() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.notify(NOTIF_ID, buildNotification());
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onDestroy() {
        stopRequested = true;
        if (worker != null) worker.interrupt();
        releaseWakeLock();
        if (recognizer != null) {
            try {
                recognizer.close();
            } catch (Exception ignored) {
            }
            recognizer = null;
        }
        MacroAccessibilityService.setControllerListener(null);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}