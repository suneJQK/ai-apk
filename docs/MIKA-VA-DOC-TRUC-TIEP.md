# Mika lấy dữ liệu từ app khác thế nào — và TFT có cho đọc trực tiếp không

Tài liệu này trả lời 2 câu hỏi dựa trên **mã nguồn Mika thật** (clone tại `/tmp/mika`
từ https://github.com/wangzan101/mika) và **cơ chế của Android**, không phải phỏng đoán.

## 1. Mika thao tác app khác bằng gì

Mika dùng **AccessibilityService** của Android, và lấy dữ liệu theo 2 đường:

| Đường | Lấy gì | Nguồn trong Mika |
|---|---|---|
| **Cây accessibility (chính)** | text, contentDescription, resource id, toạ độ, trạng thái click/scroll của từng view trong app đang mở | `cap/phone/a11y/ScreenReader.kt`, `A11yNodes.kt`, `ScreenAccessibility.kt` |
| **Ảnh + OCR (bổ sung)** | chữ vẽ bằng hình, app tự vẽ không có view thật | `cap/phone/a11y/PhoneOcr.kt` (ML Kit, chạy máy), `ScreenCapture.readVisibleText()` |

Cấu hình quyền của Mika khai báo rõ:

```xml
android:accessibilityFlags="flagRetrieveInteractiveWindows|flagReportViewIds|flagIncludeNotImportantViews"
android:canRetrieveWindowContent="true"   <!-- đọc nội dung app khác -->
android:canPerformGestures="true"          <!-- chạm/vuốt -->
android:canTakeScreenshot="true"           <!-- chụp màn hình -->
```

Thao tác thì Mika làm 2 lớp:

1. **Ưu tiên bấm node**: tìm view theo text/id rồi `ACTION_CLICK` (chính xác, không lệch toạ độ).
2. **Fallback chạm theo toạ độ / gesture** (`TouchInjector.kt`, `dispatchGesture`), và có cả
   đường shell/root riêng (`cap/phone/shell/`) cho máy đã cấp quyền cao hơn.

Điểm quan trọng: Mika **đọc chữ trực tiếp từ app**, không phải "nhìn ảnh rồi đoán".
Ảnh + OCR chỉ dùng khi app không cung cấp gì (giao diện tự vẽ). Hàm
`readVisibleText()` và `PhoneOcr` là đường dự phòng, không phải đường chính.

## 2. Có đọc trực tiếp được TFT không?

Về mặt Android: **được, nếu app cung cấp nội dung cho trợ năng.** Cơ chế là
`AccessibilityService.getRootInActiveWindow()` → duyệt cây → đọc `text` /
`contentDescription` / `boundsInScreen`. Không cần chụp màn hình, không cần OCR,
không root, không ADB.

Nhưng TFT (Liên Minh Huyền Thoại: Đấu Trường Chân Lý, gói `com.riotgames.league.teamfighttacticsvn`)
là game **engine tự vẽ** (Unity). Toàn bộ shop, thẻ tướng, tên tướng là **pixel trong
một surface**, không phải view Android. Hệ quả:

- Cây accessibility của TFT gần như chỉ có **1 view rỗng** phủ toàn màn hình.
- Không có node nào mang chữ "Varus", "Kayn", "Sett"… để đọc.
- Không có node nào bấm được để mua — phải chạm theo **toạ độ**.

Đây là lý do AutoMacro phải chụp màn hình + OCR cho shop. Không có API công khai nào
của Riot để đọc shop khi đang chơi (chỉ có Riot API cho dữ liệu trận/người chơi, không
phải nội dung UI trong game).

Muốn đọc **trực tiếp** dữ liệu trong game thì phải một trong các cách sau, và cả 3 đều
có vấn đề:

| Cách | Thực tế |
|---|---|
| Đọc bộ nhớ tiến trình game | cần root hoặc Frida; vi phạm ToS, rủi ro khoá tài khoản cao |
| Bắt gói tin mạng | shop là dữ liệu server; cần root/VPN chặn TLS + giải mã, vi phạm ToS |
| Can thiệp engine (mod/hook) | sửa app = vi phạm ToS, có thể bị chống gian lận phát hiện |

AutoMacro **không** làm 3 cách trên. Nó chỉ dùng quyền trợ năng hợp lệ mà người dùng tự bật.

## 3. Đọc trực tiếp dữ liệu màn hình: có 4 mức, đã áp dụng 3

| Mức | Cách | Tốc độ / giới hạn | AutoMacro |
|---|---|---|---|
| 1 | **Cây accessibility** (`getRootInActiveWindow`) | nhanh nhất, không tốn pin; app phải cung cấp view | ✅ đã bật (`readScreenLabels`) |
| 2 | **MediaProjection** (luồng khung hình) | ~60 fps, không giới hạn tần suất; cần người dùng cấp quyền 1 lần | ✅ đã thêm (`ScreenStream`) |
| 3 | `AccessibilityService.takeScreenshot` | ~2–4 ảnh/giây (hệ thống giới hạn), không cần quyền thêm | ✅ dự phòng |
| 4 | Đọc bộ nhớ tiến trình / hook engine | đọc được cả biến nội bộ game, nhưng **cần root/Frida và vi phạm ToS** | ❌ không làm |

**MediaProjection** là câu trả lời đúng cho "đọc trực tiếp dữ liệu màn hình": nó không
đọc được biến trong game, nhưng nó cho app một **dòng khung hình liên tục**, nên app
không còn bị nghẽn ở 2–4 ảnh/giây. Kèm bộ lọc "khung chưa đổi thì bỏ qua", thời gian
phản ứng khi shop hiện tướng giảm xuống còn khoảng **1 khung hình (~16–50 ms) + thời
gian OCR**.

### Bẫy Android 14+ (đã sửa trong bản này)

Android 14 (API 34) **yêu cầu một foreground service kiểu `mediaProjection` phải đang
chạy TRƯỚC khi gọi `getMediaProjection()`**. Gọi từ Activity khi chưa có service sẽ nhận:

```
SecurityException: Media projections require a foreground service of
type ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
```

Bản trước gọi trực tiếp từ Activity → không bật được. Bản này tách riêng
`ScreenCaptureService` (khai báo `android:foregroundServiceType="mediaProjection"`,
đã kiểm tra trong APK: giá trị `0x20`), thứ tự đúng là:

```
xin quyền (hộp thoại hệ thống)
  → startForegroundService(ScreenCaptureService)
  → service gọi startForeground(NOTIF, FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
  → rồi mới MediaProjectionManager.getMediaProjection()
  → tạo VirtualDisplay + ImageReader
```

Quyền MediaProjection bắt buộc người dùng đồng ý qua hộp thoại hệ thống mỗi lần cấp;
Android 14+ còn chặn chia sẻ lại hình ảnh. App không lưu, không truyền khung hình đi đâu.

## 4. Đã thêm gì vào AutoMacro để tận dụng đường "đọc trực tiếp"

Dù TFT không cho, một số app khác (kể cả các app shop/giả lập) lại cho. Vì vậy bản mới:

1. Bật `canRetrieveWindowContent="true"` + `flagIncludeNotImportantViews` trong
   `accessibility_service.xml` (giống Mika).
2. Thêm `MacroAccessibilityService.readScreenLabels()`: duyệt cây, trả text + toạ độ.
3. **Auto Roll thử đọc trực tiếp trước**: nếu thấy tên tướng trong cây UI thì bấm mua
   ngay (không chụp, không OCR → trễ gần như bằng 0). Không thấy mới rơi xuống OCR.
4. Nút **🔎 Kiểm tra game có cho đọc trực tiếp không**: chạy khi đang mở game, báo
   "Game CÓ cho đọc trực tiếp — N nhãn: …" hoặc "Game KHÔNG cung cấp nội dung cho trợ năng".

Với TFT bạn sẽ thấy thông báo **không** cho đọc trực tiếp, và Auto Roll sẽ dùng OCR.
Đó là kết quả đúng theo thiết kế của game, không phải lỗi app.
