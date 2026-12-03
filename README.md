# AutoMacro — macro tự động cho Android

App Android (không root) chạy macro thao tác: **mở app → chạm/chạm giữ/vuốt → chờ → Back/Home/Đa nhiệm**, lặp theo vòng, có **bảng điều khiển nổi trên game** và **chọn toạ độ trực tiếp trên màn hình**. Có sẵn 2 mẫu cho **TFT / Đấu Trường Chân Lý**.

> Tham khảo cách tiếp cận điều khiển điện thoại của dự án [Mika](https://github.com/wangzan101/mika) (Apache-2.0). AutoMacro là code mới, gọn nhẹ, chỉ tập trung vào macro; không dùng AI, không đọc/gửi nội dung màn hình.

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

## Cấu trúc

| File | Vai trò |
|---|---|
| `MacroAccessibilityService` | `dispatchGesture` chạm/giữ/vuốt; `performGlobalAction` Back/Home/Recents; bảng nổi & picker qua `TYPE_ACCESSIBILITY_OVERLAY` |
| `MacroRunnerService` | Foreground service chạy macro, wake lock, vòng lặp/tạm dừng/dừng |
| `Macro`, `MacroAction`, `MacroStore` | Model + lưu JSON trong bộ nhớ riêng; nhập/xuất JSON |
| `MainActivity`, `MacroEditActivity` | UI quản lý và soạn macro |

Không cần quyền hiển thị trên app khác: bảng nổi dùng accessibility overlay. Không cần root, không cần ADB.

## Giới hạn & lưu ý

- Macro lặp thao tác cố định, **không có AI nhìn màn hình**, nên không thể tự ra quyết định như người chơi TFT (đội hình, kinh tế, augments…). Chỉ phù hợp thao tác lặp lại.
- Toạ độ/% là theo thiết bị; mỗi máy cần hiệu chỉnh lại. Chạy sai có thể bấm nhầm.
- **Tự động chơi game online có thể vi phạm điều khoản của Riot/Garena và có nguy cơ bị khoá tài khoản. Bạn tự chịu trách nhiệm khi dùng.**
- App không có cơ chế vượt anti-cheat, không can thiệp tiến trình game; chỉ mô phỏng thao tác cảm ứng qua Accessibility API công khai.

## Giấy phép

Apache-2.0. Xem `LICENSE` (bổ sung khi phát hành).