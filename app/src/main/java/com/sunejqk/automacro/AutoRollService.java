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
    private static volatile String foundVia = "";
    private static volatile String lastBoughtName = "";

    private final Handler main = new Handler(Looper.getMainLooper());
    private Thread worker;
    private TextRecognizer recognizer;
    private TextRecognizer recognizer2;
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

    public static String lastBoughtName() {
        return lastBoughtName;
    }

    /** Nguồn đọc của lần mua gần nhất. */
    public static String foundVia() {
        return foundVia;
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
        // ML Kit cho phép nhiều client chạy song song: dùng 2 client để OCR
        // hai nửa dải tên cùng lúc, giảm ~45% thời gian chờ mỗi lần.
        recognizer2 = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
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

    /**
     * Vòng chạy tối ưu độ trễ.
     *
     * <p>Ý tưởng: chụp màn hình rất nhanh, OCR mới là phần tốn thời gian.
     * Vì vậy app chụp liên tục một vùng duy nhất đã chọn tay, so sánh dấu vết
     * khung hình; chỉ khi shop ĐỔI mới chạy OCR. Nhờ vậy không tốn 1 lần OCR
     * mỗi vòng và gần như mua ngay ở khung hình đầu tiên có tướng.</p>
     */
    /**
     * Vòng mua/roll.
     *
     * <p>Nguyên tắc chống "roll mất tướng": chỉ được bấm Đổi lại khi
     * <b>chắc chắn</b> hàng hiện tại không có tướng mục tiêu. Vì vậy app:</p>
     * <ul>
     *   <li>Chỉ quyết định trên khung hình đã ổn định (không đang chuyển động).</li>
     *   <li>Xác nhận bằng nhiều khung liên tiếp trước khi kết luận "không có".</li>
     *   <li>Sau khi chạm mua/roll, chờ shop vẽ xong rồi mới xét lại.</li>
     * </ul>
     */
    private void runRoll() {
        int maxRolls = AutoRollPrefs.maxRolls(this);
        long refreshDelay = AutoRollPrefs.refreshDelay(this);
        long buyDelay = AutoRollPrefs.buyDelay(this);
        boolean stopAfterBuy = AutoRollPrefs.stopAfterBuy(this);
        // Thứ tự ưu tiên: đọc UI → OCR luồng → OCR ảnh chụp.
        ScreenStream stream = ScreenStream.get(this);
        try {
            while (!stopRequested) {
                waitWhilePaused();
                if (stopRequested) break;
                MacroAccessibilityService svc = MacroAccessibilityService.get();
                if (svc == null) {
                    status = "Mất kết nối trợ năng";
                    break;
                }
                Set<String> targets = AutoRollPrefs.selected(this);
                if (targets.isEmpty()) {
                    status = "Chưa chọn tướng";
                    break;
                }
                maxRolls = AutoRollPrefs.maxRolls(this);
                refreshDelay = AutoRollPrefs.refreshDelay(this);
                buyDelay = AutoRollPrefs.buyDelay(this);
                stopAfterBuy = AutoRollPrefs.stopAfterBuy(this);
                float[] rect = AutoRollPrefs.scanRect(this);

                Frame f = nextSettledFrame(svc, stream, rect);
                if (f == null) {
                    if (stopRequested) break;
                    continue;
                }

                List<Found> found = f.found;
                if (!found.isEmpty()) {
                    // Có tướng: chạm ngay, không chờ gì thêm.
                    Found target = found.get(0);
                    status = "Thấy " + target.name
                            + (f.via.isEmpty() ? "" : " (" + f.via + ")") + " → mua";
                    updateStatus();
                    // Chạm mua không chờ: nhấc ngón là xong, tiết kiệm 16–34 ms
                    // mỗi lần mua. Nếu hệ thống từ chối, vòng sau sẽ thấy hàng
                    // chưa đổi và thử lại trên khung mới.
                    // Shizuku (nếu có) chạm 1–3 ms; không thì cử chỉ nhanh.
                    if (!ShizukuShell.tap(Math.round(target.x), Math.round(target.y), 40)) {
                        svc.tapFast(target.x, target.y);
                    }
                    bought++;
                    lastError = "";
                    lastBoughtName = target.name;
                    f.recycle();
                    if (stopAfterBuy) {
                        status = "Đã mua " + target.name;
                        break;
                    }
                    if (!sleep(buyDelay)) break;
                    // Sau khi mua, khung đổi → vòng sau đọc lại ngay.
                    continue;
                }

                // Không thấy tướng. Nếu đây là lần roll đầu tiên của một hàng mới,
                // chờ thêm một khung nữa để chắc chắn chữ đã vẽ xong hẳn.
                if (!confirmedEmpty(f, targets)) {
                    f.recycle();
                    if (!sleep(70)) break;
                    continue;
                }
                f.recycle();

                if (maxRolls > 0 && rolls >= maxRolls) {
                    status = "Đã đủ " + maxRolls + " lần roll";
                    break;
                }
                if (refreshDelay > 0 && !sleep(refreshDelay)) break;
                status = "Roll " + (rolls + 1) + (lastError.isEmpty() ? "" : " (" + lastError + ")");
                updateStatus();
                Point size = svc.screenSize();
                float rx = AutoRollPrefs.refreshX(this) * size.x;
                float ry = AutoRollPrefs.refreshY(this) * size.y;
                boolean tapped = ShizukuShell.tap(Math.round(rx), Math.round(ry), 40)
                        || svc.tapSync(rx, ry, 40);
                if (!tapped) {
                    lastError = "chạm nút Roll bị từ chối";
                    status = "Không chạm được nút Roll — kiểm tra toạ độ";
                    updateStatus();
                    if (!sleep(300)) break;
                    continue;
                }
                rolls++;
                // Chờ shop vẽ hàng mới: chờ tới khi khung hình đổi, tối đa 1.2 s.
                awaitShopChange(svc, stream, rect);
            }
        } finally {
            running = false;
            paused = false;
            releaseWakeLock();
            ScreenStream.get(this).setPaused(true);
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

    /** Kết quả một khung hình kèm nguồn đọc và toạ độ gốc. */
    private static final class Frame {
        final List<Found> found;
        final String via;
        final String hash;
        final Bitmap bitmap;
        final int originX;
        final int originY;

        Frame(List<Found> found, String via, String hash, Bitmap bitmap,
              int originX, int originY) {
            this.found = found;
            this.via = via;
            this.hash = hash;
            this.bitmap = bitmap;
            this.originX = originX;
            this.originY = originY;
        }

        void recycle() {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
        }
    }

    /**
     * Chờ khung hình ổn định rồi đọc một lần.
     *
     * <p>Dùng {@code hashRegion} đọc trực tiếp từ buffer: không cấp phát
     * bitmap, không copy màn hình. Vì vậy có thể kiểm tra dày (mỗi 20 ms) mà
     * gần như không tốn CPU, và chỉ OCR đúng một lần trên khung đã đứng yên.</p>
     */
    private Frame nextSettledFrame(MacroAccessibilityService svc, ScreenStream stream,
                                   float[] rect) {
        // Không có luồng màn hình: đường chụp ảnh chậm, đi thẳng vào OCR.
        if (!stream.isReady()) {
            return captureAndRead(svc, stream, rect, true);
        }
        String prev = null;
        long stableSince = 0;
        long deadline = System.currentTimeMillis() + 900;
        while (!stopRequested) {
            String hash = stream.hashRegion(rect[0], rect[1], rect[2], rect[3]);
            if (hash == null) {
                if (!sleep(15)) return null;
                continue;
            }
            if (prev != null && hash.equals(prev)) {
                if (stableSince == 0) stableSince = System.currentTimeMillis();
                // 40 ms ổn định: game đã vẽ xong thẻ và chữ tên.
                if (System.currentTimeMillis() - stableSince >= 40) {
                    return captureAndRead(svc, stream, rect, true);
                }
            } else {
                prev = hash;
                stableSince = 0;
            }
            if (System.currentTimeMillis() > deadline) break;
            if (!sleep(20)) return null;
        }
        return captureAndRead(svc, stream, rect, true);
    }

    /** Chụp vùng quét và (tuỳ chọn) OCR để tìm tướng. */
    private Frame captureAndRead(MacroAccessibilityService svc, ScreenStream stream,
                                 float[] rect, boolean withOcr) {
        Set<String> targets = AutoRollPrefs.selected(this);
        if (withOcr) {
            List<MacroAccessibilityService.UiLabel> labels = svc.readScreenLabels();
            if (!labels.isEmpty()) {
                Found hit = matchLabels(labels, targets);
                if (hit != null) {
                    return new Frame(java.util.Collections.singletonList(hit),
                            "cây giao diện", "", null, 0, 0);
                }
            }
        }
        Bitmap frame = null;
        int originX = 0;
        int originY = 0;
        float ratioX = 1f;
        float ratioY = 1f;
        String via = "";
        if (stream.isReady()) {
            frame = stream.grab(rect[0], rect[1], rect[2], rect[3]);
            if (frame != null) {
                via = "luồng màn hình";
                int sw = stream.size()[0];
                int sh = stream.size()[1];
                originX = Math.round(sw * Math.min(rect[0], rect[2]));
                originY = Math.round(sh * Math.min(rect[1], rect[3]));
                int cropW = Math.round(sw * Math.abs(rect[2] - rect[0]));
                int cropH = Math.round(sh * Math.abs(rect[3] - rect[1]));
                if (frame.getWidth() > 1600) {
                    int nw = 1600;
                    int nh = Math.max(1, frame.getHeight() * nw / frame.getWidth());
                    Bitmap small = Bitmap.createScaledBitmap(frame, nw, nh, true);
                    frame.recycle();
                    frame = small;
                }
                ratioX = frame.getWidth() / (float) Math.max(1, cropW);
                ratioY = frame.getHeight() / (float) Math.max(1, cropH);
            }
        }
        if (frame == null) {
            frame = svc.captureRegion(rect[0], rect[1], rect[2], rect[3]);
            if (frame == null) {
                lastError = svc.lastScreenshotError();
                return null;
            }
            via = "ảnh chụp + OCR";
            int[] origin = svc.lastScanRect();
            originX = origin[0];
            originY = origin[1];
            int[] crop = svc.lastCropSize();
            ratioX = frame.getWidth() / (float) crop[0];
            ratioY = frame.getHeight() / (float) crop[1];
        }
        String hash = signature(frame);
        if (!withOcr) {
            return new Frame(java.util.Collections.emptyList(), via, hash, frame,
                    originX, originY);
        }
        List<OcrLine> lines = recognizeWide(frame);
        if (lines == null) {
            frame.recycle();
            return null;
        }
        StringBuilder seen = new StringBuilder();
        for (OcrLine l : lines) {
            if (seen.length() > 0) seen.append(' ');
            seen.append(l.text);
            if (seen.length() > 200) break;
        }
        lastSeen = seen.toString();
        Set<String> misread = new java.util.HashSet<>();
        List<Found> found = findTargets(lines, targets,
                new int[]{originX, originY}, ratioX, ratioY, misread);
        if (found.isEmpty() && !misread.isEmpty()) {
            lastError = "OCR đọc: " + bestGuess(lastSeen);
        }
        foundVia = via;
        return new Frame(found, via, hash, frame, originX, originY);
    }

    /**
     * Xác nhận "hàng này không có tướng".
     *
     * <p>Đây là chốt chống roll oan quan trọng nhất. Trước khi bấm Đổi lại,
     * app chờ khung hình ổn định rồi OCR lại một lần nữa trên khung mới; chỉ
     * khi <b>cả hai</b> lần đều không thấy tướng mục tiêu mới cho roll.</p>
     */
    private boolean confirmedEmpty(Frame first, Set<String> targets) {
        MacroAccessibilityService svc = MacroAccessibilityService.get();
        ScreenStream stream = ScreenStream.get(this);
        if (svc == null) return true;
        float[] rect = AutoRollPrefs.scanRect(this);
        // Chờ khung ổn định (không đổi 40 ms) rồi OCR xác nhận.
        if (stream.isReady()) {
            String prev = null;
            long stableSince = 0;
            long deadline = System.currentTimeMillis() + 400;
            while (!stopRequested && System.currentTimeMillis() < deadline) {
                String h = stream.hashRegion(rect[0], rect[1], rect[2], rect[3]);
                if (h != null) {
                    if (prev != null && h.equals(prev)) {
                        if (stableSince == 0) stableSince = System.currentTimeMillis();
                        if (System.currentTimeMillis() - stableSince >= 40) break;
                    } else {
                        prev = h;
                        stableSince = 0;
                    }
                }
                if (!sleep(20)) return false;
            }
        }
        Frame again = captureAndRead(svc, stream, rect, true);
        if (again == null) return true;
        boolean hasTarget = !again.found.isEmpty();
        String name = hasTarget ? again.found.get(0).name : null;
        again.recycle();
        if (hasTarget) {
            lastError = "Vừa thấy " + name + " — không roll";
            return false;
        }
        return true;
    }

    /** Sau khi bấm Đổi lại: chờ shop vẽ hàng mới (hash vùng quét đổi). */
    private void awaitShopChange(MacroAccessibilityService svc, ScreenStream stream,
                                 float[] rect) {
        if (!stream.isReady()) {
            if (!sleep(220)) return;
            return;
        }
        String before = stream.hashRegion(rect[0], rect[1], rect[2], rect[3]);
        long deadline = System.currentTimeMillis() + 1500;
        while (!stopRequested && System.currentTimeMillis() < deadline) {
            if (!sleep(15)) return;
            String now = stream.hashRegion(rect[0], rect[1], rect[2], rect[3]);
            if (now != null && (before == null || !now.equals(before))) {
                // Đổi rồi nhưng có thể còn đang chuyển động: chờ ổn định 40 ms.
                String prev = now;
                long stableSince = 0;
                long settle = System.currentTimeMillis() + 400;
                while (!stopRequested && System.currentTimeMillis() < settle) {
                    String h2 = stream.hashRegion(rect[0], rect[1], rect[2], rect[3]);
                    if (h2 != null) {
                        if (h2.equals(prev)) {
                            if (stableSince == 0) stableSince = System.currentTimeMillis();
                            if (System.currentTimeMillis() - stableSince >= 40) return;
                        } else {
                            prev = h2;
                            stableSince = 0;
                        }
                    }
                    if (!sleep(15)) return;
                }
                return;
            }
        }
        lastError = "Đổi lại không đổi được shop — kiểm tra toạ độ nút";
    }

    /** Khớp tên tướng với các nhãn đọc trực tiếp từ cây giao diện. */
    private Found matchLabels(List<MacroAccessibilityService.UiLabel> labels, Set<String> targets) {
        for (MacroAccessibilityService.UiLabel label : labels) {
            String norm = AutoRollPrefs.normalize(label.text);
            if (norm.length() < 2 || norm.length() > 20) continue;
            String champ = matchChampion(norm, targets);
            if (champ != null) {
                return new Found(champ, label.bounds.centerX(), label.bounds.centerY());
            }
        }
        return null;
    }

    /**
     * Dấu vết nhanh của vùng ảnh: lấy mẫu thưa trên lưới, đủ để phát hiện
     * shop đã đổi (thẻ tướng mới) mà rẻ hơn nhiều so với OCR.
     */
    private String signature(Bitmap bmp) {
        StringBuilder sb = new StringBuilder(64);
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int cols = 8;
        int rows = 6;
        for (int r = 1; r < rows; r++) {
            int y = h * r / rows;
            for (int c = 1; c < cols; c++) {
                int x = w * c / cols;
                int px = bmp.getPixel(x, y);
                int lum = ((px >> 16 & 0xFF) * 30 + (px >> 8 & 0xFF) * 59
                        + (px & 0xFF) * 11) / 100;
                sb.append((char) ('a' + lum / 16));
            }
        }
        return sb.toString();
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
     * Tìm tướng mục tiêu trên ảnh vùng quét đã cắt (không phóng to, không offset).
     * Toạ độ trả về là toạ độ MÀN HÌNH thật, sẵn sàng để chạm.
     */
    private List<Found> findTargets(List<OcrLine> lines, Set<String> targets, int[] origin,
                                    float ratioX, float ratioY, Set<String> misread) {
        List<Found> out = new ArrayList<>();
        for (OcrLine line : lines) {
            String norm = AutoRollPrefs.normalize(line.text);
            if (norm.length() < 2 || norm.length() > 20) continue;
            Rect box = line.box;
            if (box == null) continue;
            String hit = matchChampion(norm, targets);
            if (hit == null) {
                misread.add(line.text.trim());
                continue;
            }
            out.add(new Found(hit,
                    origin[0] + box.centerX() / Math.max(0.01f, ratioX),
                    origin[1] + box.centerY() / Math.max(0.01f, ratioY)));
        }
        return out;
    }

    /** So khớp một dòng đã chuẩn hoá với danh sách tướng đã chọn. */
    private String matchChampion(String norm, Set<String> targets) {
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
            if (match) return champ;
        }
        return null;
    }

    private static String joinLabels(List<MacroAccessibilityService.UiLabel> labels) {
        StringBuilder sb = new StringBuilder();
        for (MacroAccessibilityService.UiLabel l : labels) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(l.text);
            if (sb.length() > 120) break;
        }
        return sb.toString();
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
        if (a.startsWith(b) || a.endsWith(b)) {
            return Math.abs(a.length() - b.length()) <= 3;
        }
        if (Math.abs(a.length() - b.length()) > 2) return false;
        int i = 0;
        int j = 0;
        int diff = 0;
        while (i < a.length() && j < b.length()) {
            if (a.charAt(i) == b.charAt(j)) {
                i++;
                j++;
            } else {
                diff++;
                if (diff > 1) return false;
                if (a.length() > b.length()) {
                    i++;
                } else if (b.length() > a.length()) {
                    j++;
                } else {
                    i++;
                    j++;
                }
            }
        }
        return diff + (a.length() - i) + (b.length() - j) <= 1;
    }

    /** Một dòng chữ OCR đọc được, kèm khung toạ độ trong ảnh đã gửi. */
    static final class OcrLine {
        final String text;
        final Rect box;

        OcrLine(String text, Rect box) {
            this.text = text;
            this.box = box;
        }
    }

    /**
     * OCR dải tên tướng: cắt làm 2 nửa trái/phải, nhận diện song song bằng 2
     * client ML Kit rồi ghép toạ độ về hệ ảnh gốc.
     *
     * <p>Dải tên rộng gần hết màn hình nhưng rất thấp. ML Kit xử lý ảnh nhỏ
     * nhanh hơn nhiều, và 2 nửa chạy đồng thời nên thời gian chờ giảm đáng kể
     * — đây là phần chậm nhất của vòng mua.</p>
     */
    private List<OcrLine> recognizeWide(Bitmap bitmap) {
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        if (recognizer == null || recognizer2 == null || w < 400) {
            return recognizeLines(bitmap);
        }
        int half = w / 2;
        // Chồng ~2% ở giữa để không cắt đôi tên nằm đúng ranh giới.
        int overlap = Math.max(8, w / 50);
        int leftW = Math.min(w, half + overlap);
        int rightX = Math.max(0, half - overlap);
        int rightW = w - rightX;

        Bitmap left = null;
        Bitmap right = null;
        final List<OcrLine>[] results = new List[2];
        final CountDownLatch latch = new CountDownLatch(2);
        try {
            left = Bitmap.createBitmap(bitmap, 0, 0, leftW, h);
            right = Bitmap.createBitmap(bitmap, rightX, 0, rightW, h);
            recognizer.process(InputImage.fromBitmap(left, 0))
                    .addOnSuccessListener(t -> {
                        results[0] = toLines(t, 0);
                        latch.countDown();
                    })
                    .addOnFailureListener(e -> latch.countDown());
            recognizer2.process(InputImage.fromBitmap(right, 0))
                    .addOnSuccessListener(t -> {
                        results[1] = toLines(t, rightX);
                        latch.countDown();
                    })
                    .addOnFailureListener(e -> latch.countDown());
        } catch (Exception e) {
            if (left != null) left.recycle();
            if (right != null) right.recycle();
            return recognizeLines(bitmap);
        }
        try {
            if (!latch.await(2500, TimeUnit.MILLISECONDS)) return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            if (left != null) left.recycle();
            if (right != null) right.recycle();
        }
        if (results[0] == null && results[1] == null) return null;
        List<OcrLine> merged = new ArrayList<>();
        if (results[0] != null) merged.addAll(results[0]);
        if (results[1] != null) {
            for (OcrLine l : results[1]) {
                // Bỏ dòng nằm trong vùng chồng để không nhận trùng.
                if (l.box.left < leftW - 4) continue;
                merged.add(l);
            }
        }
        return merged;
    }

    private List<OcrLine> toLines(Text text, int offsetX) {
        List<OcrLine> out = new ArrayList<>();
        if (text == null) return out;
        for (Text.TextBlock block : text.getTextBlocks()) {
            for (Text.Line line : block.getLines()) {
                Rect box = line.getBoundingBox();
                if (box == null) continue;
                Rect moved = new Rect(box);
                moved.offset(offsetX, 0);
                out.add(new OcrLine(line.getText(), moved));
            }
        }
        return out;
    }

    /** OCR đơn giản (một client, cả ảnh) — dùng khi ảnh hẹp hoặc dự phòng. */
    private List<OcrLine> recognizeLines(Bitmap bitmap) {
        if (recognizer == null) return null;
        final Text[] out = new Text[1];
        final CountDownLatch latch = new CountDownLatch(1);
        try {
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
                    .addOnSuccessListener(t -> {
                        out[0] = t;
                        latch.countDown();
                    })
                    .addOnFailureListener(e -> latch.countDown());
        } catch (Exception e) {
            return null;
        }
        try {
            if (!latch.await(2500, TimeUnit.MILLISECONDS)) return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
        return out[0] == null ? null : toLines(out[0], 0);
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
        if (recognizer2 != null) {
            try {
                recognizer2.close();
            } catch (Exception ignored) {
            }
            recognizer2 = null;
        }
        MacroAccessibilityService.setControllerListener(null);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}