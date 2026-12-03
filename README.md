# AutoMacro — macro tự động cho Android

App Android (không root) chạy macro thao tác: **mở app → chạm/chạm giữ/vuốt → chờ → Back/Home/Đa nhiệm**, lặp theo vòng, có **bảng điều khiển nổi trên game** và **chọn toạ độ trực tiếp trên màn hình**. Có sẵn 2 mẫu cho **TFT / Đấu Trường Chân Lý** và chế độ **Auto Roll nhận diện + mua tướng**.

> Tham khảo cách tiếp cận điều khiển điện thoại của dự án [Mika](https://github.com/wangzan101/mika) (Apache-2.0). AutoMacro là code mới, gọn nhẹ. Auto Roll dùng OCR ngay trên máy để đọc tên tướng trong shop; ảnh chụp không được gửi đi đâu.

## Tải APK

APK debug được build tự động trong tab **Actions** của repo (artifact `AutoMacro-debug-apk`). Hoặc build tại máy:

```bash
./gradlew :app:assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Yêu cầu: JDK 17, Android SDK (compileSdk 35), Gradle 8.11.1 (đã kèm wrapper).

## Cách dùng

1. Cài APK, mở app.
2. Bấm dòng trạng thái **Trợ năng** → trong Cài đặt, bật **AutoMacro - điều khiển macro**.
3. Tạo macro:
   - **Macro mới**: thêm từng bước. Bước **Mở ứng dụng** chọn từ danh sách app đã cài.
   - **Mẫu TFT**: chọn *Vòng trận* (mở game → chờ → bấm Sẵn sàng/Chiến đấu) hoặc *Vòng shop* (quét 5 ô tướng → refresh). Toạ độ mẫu chỉ là ước lượng.
4. Chỉnh toạ độ:
   - Trong game, bấm **🎯** trên bảng nổi rồi chạm vào vị trí cần lấy; hoặc
   - Trong màn hình sửa bước, bấm **Chọn trên màn hình** — app tự về nền 4 giây để bạn mở game rồi chạm chọn.
   - Toạ độ lưu theo **% màn hình**, không phải pixel nên đỡ lệch khi đổi độ phân giải.
5. Bấm **Chạy**. Bảng nổi có **▶/⏸**, **■ dừng**, **🎯 chọn toạ độ**, **✕ đóng**. Notification cũng có Tạm dừng/Dừng.

### Auto Roll tướng TFT

1. Ở màn hình chính bấm **Auto Roll TFT**.
2. Tick các tướng muốn mua (có tìm kiếm, **Chọn hết/Bỏ chọn**, **＋ Tướng** để thêm tên ngoài danh sách).
3. Chọn toạ độ **nút Roll** bằng 🎯 hoặc nhập % thủ công. Mặc định quét vùng 62–90% chiều dọc; chỉnh nếu shop nằm khác.
4. Bấm **Bắt đầu Auto Roll** rồi mở TFT. App chụp vùng shop, OCR tên tướng:
   - Thấy tướng đã chọn → bấm vào tên để mua.
   - Không thấy → bấm nút Roll, lặp lại.
5. Có thể giới hạn số lần roll, chỉnh độ trễ, chọn **dừng sau khi mua 1 tướng**.

> Nhận diện cần **Android 11+** (API chụp màn hình của Accessibility). Máy thấp hơn vẫn dùng macro thường được.

### Đọc trực tiếp hay OCR?

- AutoMacro ưu tiên **đọc text trực tiếp từ cây accessibility** của app đang mở (giống Mika) — không chụp, không OCR. Không đọc được mới chụp ảnh + OCR.
- **⚡ Bật luồng màn hình (MediaProjection)** — chạy qua `ScreenCaptureService` (Android 14+ bắt buộc service foreground loại `mediaProjection` trước khi xin quyền): khung hình liên tục ~60 fps thay vì 2–4 ảnh/giây của `takeScreenshot` → phản ứng gần như tức thì. Cấp quyền một lần bằng hộp thoại hệ thống.
- Game engine tự vẽ như **TFT** thường **không** cung cấp nội dung cho trợ năng → bắt buộc OCR. Bấm **🔎 Kiểm tra game có cho đọc trực tiếp không** để xem máy bạn báo gì.
- Chi tiết + dẫn chứng mã nguồn Mika: [`docs/MIKA-VA-DOC-TRUC-TIEP.md`](docs/MIKA-VA-DOC-TRUC-TIEP.md).

### Xem vùng quét / chẩn đoán

- **Preset TFT có sẵn**: vùng quét mặc định ôm đúng hàng tên tướng (y 29.5–36.5%) và nút **Đổi lại** ở (93%, 74.6%) — bấm **↺ Về mặc định TFT** để áp lại.
- **✥ Kéo khung chọn vùng quét**: chụp màn hình shop rồi kéo góc/cạnh để chọn đúng dải thẻ tướng (×2 để chỉnh chính xác), lưu theo % màn hình.
- **👁 Xem vùng quét trên màn hình** (trong Auto Roll) hoặc **👁 Vùng quét Auto Roll** (menu nổi): khoanh khung đỏ + nhãn % lên trên game.
- **💾 Lưu ảnh vùng quét OCR**: lưu đúng ảnh đã đưa vào OCR vào `Pictures/AutoMacro/`.
- Chi tiết cơ chế (nhận diện gì, khớp thế nào, mua ra sao): [`docs/AUTO-ROLL-CACH-HOAT-DONG.md`](docs/AUTO-ROLL-CACH-HOAT-DONG.md).

### Phím trợ năng nổi (AssistiveTouch)

1. Ở màn hình chính bấm **Bật phím trợ năng nổi** (cần đã bật dịch vụ trợ năng).
2. Bong bóng **A** hiện trên mọi app: kéo để di chuyển, chạm để mở menu.
3. Menu có: **Chọn tướng Auto Roll** (tick tìm kiếm/thêm tướng, bấm **▶ Roll** ngay trong menu, không cần mở app), chạy macro gần nhất, dừng, lấy toạ độ, Back/Home/Đa nhiệm, mở AutoMacro, tắt phím nổi.

## Cấu trúc

| File | Vai trò |
|---|---|
| `MacroAccessibilityService` | `dispatchGesture` chạm/giữ/vuốt; `performGlobalAction` Back/Home/Recents; bảng nổi & picker qua `TYPE_ACCESSIBILITY_OVERLAY` |
| `MacroRunnerService` | Foreground service chạy macro, wake lock, vòng lặp/tạm dừng/dừng |
| `Macro`, `MacroAction`, `MacroStore` | Model + lưu JSON trong bộ nhớ riêng; nhập/xuất JSON |
| `MainActivity`, `MacroEditActivity` | UI quản lý và soạn macro |
| `AutoRollActivity`, `AutoRollService`, `AutoRollPrefs` | Chọn tướng, cấu hình và vòng lặp roll/mua |
| `MacroAccessibilityService#screenshotSync` | Chụp màn hình (Android 11+) cho OCR |
| `MacroAccessibilityService` phím nổi + `FloatingMenuPrefs` | Bong bóng AssistiveTouch, menu thao tác nhanh và vị trí bong bóng |
| `ChampionData` | Danh sách tên tướng phổ biến; người dùng thêm được tên mới |

Không cần quyền hiển thị trên app khác: bảng nổi dùng accessibility overlay. Không cần root, không cần ADB.

## Giới hạn & lưu ý

- Macro lặp thao tác cố định; Auto Roll chỉ nhận diện **tên tướng trong shop**, không hiểu trận đấu, không tự ra quyết định đội hình/kinh tế/augments.
- OCR có thể sai hoặc không thấy tên nếu độ phân giải/ngôn ngữ game khác; cần chỉnh vùng quét, độ trễ và toạ độ nút Roll theo máy.
- Toạ độ/% là theo thiết bị; mỗi máy cần hiệu chỉnh lại. Chạy sai có thể bấm nhầm.
- **Tự động chơi game online có thể vi phạm điều khoản của Riot/Garena và có nguy cơ bị khoá tài khoản. Bạn tự chịu trách nhiệm khi dùng.**
- App không có cơ chế vượt anti-cheat, không can thiệp tiến trình game; chỉ mô phỏng thao tác cảm ứng qua Accessibility API công khai.

## Giấy phép

Apache-2.0. Xem `LICENSE` (bổ sung khi phát hành).