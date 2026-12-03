# Auto Roll TFT hoạt động thế nào

Tài liệu này mô tả đúng những gì code đang làm (không phải ý tưởng).

## 1. Dữ liệu nhận diện: chỉ TEXT, không phải hình ảnh tướng

App **không** nhận diện chân dung, icon, màu khung, hay giá vàng. Nó đọc **chữ (text) trên màn hình** bằng ML Kit Text Recognition (model nhúng trong APK, chạy offline, không gửi ảnh đi đâu).

Chuỗi nhận được là danh sách dòng + toạ độ khung chữ. Mỗi dòng được chuẩn hoá:

- chữ thường, bỏ dấu cách, dấu nháy, ký tự đặc biệt (`Kai'Sa` → `kaisa`, `Dr. Mundo` → `drmundo`)
- bỏ qua dòng < 2 ký tự hoặc > 24 ký tự (loại rác như số tiền, "Mua", "Bán")

Lưu ý: game tiếng Việt hiển thị tên tướng theo bản dịch thì OCR đọc tên tiếng Việt — phải thêm tên đó bằng **＋ Tướng**, app không tự dịch.

## 2. Ảnh đưa vào OCR

1. `takeScreenshot` (API trợ năng Android 11+) chụp toàn màn hình.
2. Cắt dải theo **vùng quét** cấu hình (mặc định 62%–90% chiều cao), giữ nguyên toàn bộ chiều rộng.
3. Nếu ảnh rộng < 900 px thì phóng to 2× để chữ nhỏ dễ đọc.
4. Gửi ảnh đó cho ML Kit, chờ tối đa 8 giây.

Không thấy tướng trong vùng đã cấu hình thì app **tự thử mở rộng**: 62–90% → 55–95% → 45–100% trước khi kết luận "không thấy".

> **Cập nhật:** vùng quét giờ chọn bằng **kéo khung** trên ảnh chụp shop (không còn nhập %), và vòng chạy đã được tối ưu để gần như không trễ.

## 2a. Preset theo shop TFT VN (mặc định mới)

Đo từ ảnh chụp thật (2772×1280, shop 5 thẻ ở dải trên):

| Thành phần | Vị trí |
|---|---|
| Vùng quét | x **33% → 100%**, y **29.5% → 36.5%** (đúng hàng ghi tên: Varus, Kayn, Sett, Yunara, Lillia + giá) |
| Nút **Đổi lại** | **(93%, 74.6%)** — nút tròn "Đổi lại / 2" góc phải dưới |
| Nút **Mua XP** | (11%, 87%) — không dùng cho auto roll |

![Vùng quét và nút Đổi lại](img/vung-quet-tft.png)

Ảnh đưa vào OCR chỉ là dải tên cao ~90 px; app phóng to 2–3× để ML Kit đọc
chữ tốt hơn. Nhờ cắt đúng hàng tên, OCR **không đọc lẫn** các dòng tộc/hệ
(Rock, Heartsteel, Hát Chính, Collab, Đồ Tể, Tốc Kích, K/D-A, Vệ Sĩ…).

![Ảnh OCR thực tế](img/ocr-input-tft.png)

Nút **↺ Về mặc định TFT** trong app đặt lại đúng 2 giá trị trên; **🔍 Tự nhận
diện vùng shop** dò lại vùng theo ảnh chụp hiện tại nếu bạn đổi máy/tỉ lệ màn hình.

## 2b. Chọn vùng quét bằng kéo khung

1. Trong **Auto Roll** bấm **✥ Kéo khung chọn vùng quét** (hoặc menu nổi → **✥ Đổi vùng quét**).
2. App chụp màn hình hiện tại và hiện ảnh đó; kéo **góc/cạnh** để chỉnh, kéo **trong khung** để dời, nút **×1/×2** để phóng to khi cần chính xác.
3. Vùng ngoài khung bị làm tối — chỉ phần sáng trong khung được đưa vào OCR.
4. **Lưu vùng quét** → áp dụng ngay cho cả Auto Roll lẫn lệnh “xem vùng quét”.

Vùng lưu theo tỉ lệ % màn hình nên đổi độ phân giải không lệch.

## 2c. Tối ưu tốc độ

- Chụp màn hình **và cắt vùng quét trong một lần** (`captureRegion`), không chụp cả màn rồi mới cắt.
- **Chỉ OCR khi khung hình đổi**: mỗi vòng lấy mẫu thưa 8×6 điểm sáng để tạo “dấu vết” vùng quét; dấu vết trùng thì bỏ qua OCR (tiết kiệm 100–400 ms mỗi vòng).
- Sau khi bấm roll/mua, app **không ngủ cố định** mà chụp lại liên tục cho tới khi khung hình đổi → mua ngay ở khung đầu tiên có tướng.
- Không còn thử 3 vùng quét mở rộng; chỉ OCR đúng vùng đã kéo chọn.
- OCR timeout 3 giây, ảnh chỉ phóng to khi rộng dưới 720 px.
- Mặc định mới: nghỉ roll **180 ms**, nghỉ sau mua **90 ms** (chỉnh được trong app; `0` = nhanh nhất).
- **OCR song song 2 nửa**: dải tên rộng gần hết màn hình nhưng thấp, nên app cắt đôi
  trái/phải (chồng 2% ở giữa) và chạy 2 client ML Kit đồng thời, ghép lại toạ độ. Đây
  là phần chậm nhất của vòng mua nên giảm được khoảng 40–50% thời gian chờ.
- **Ảnh lớn được thu về 1600 px ngang** trước khi OCR (ML Kit xử lý ảnh nhỏ nhanh hơn
  nhiều; ảnh quá lớn chỉ làm chậm chứ không tăng độ chính xác).
- **Không phóng to vô ích**: chỉ phóng to khi vùng quét thấp dưới 150 px.

### Đường đi tối ưu của một lần "thấy tướng → mua"

```
khung mới (MediaProjection, ~16–40 ms)
  → cắt đúng dải tên
  → OCR song song 2 nửa (~70–150 ms trên máy tầm trung)
  → khớp tên (≈0 ms)
  → dispatchGesture chạm thẻ (~30–60 ms)
```
Tức khoảng **0.12–0.25 s** từ lúc game vẽ xong tới lúc thẻ được chạm, thay vì 0.5–1.2 s
như bản chỉ dùng `takeScreenshot` + OCR một lần.

## 3. Trùng khớp với tướng yêu cầu

Với mỗi dòng OCR và mỗi tướng đã tick:

| Trường hợp | Cách so |
|---|---|
| Tên ≤ 3 ký tự (`Vi`, `Lux`, `Zoe`) | phải gần như trùng: bằng, hoặc bắt đầu/kết thúc bằng tên và dài hơn không quá 2 ký tự — để `Vi` không khớp `Viego` |
| Tên ≥ 4 ký tự | bằng, chứa, hoặc **khớp mờ 1 ký tự** (`KaiSa` ~ `Kai'Sa`, `Braun` ~ `Braum`) |
| Tên rất dài | vẫn dùng "chứa" nên `AurelionSol` khớp `Aurelion Sol` |

Khớp đầu tiên là mua. Toạ độ chạm = **tâm khung chữ** của dòng đó, đã chia lại cho tỉ lệ phóng to ảnh rồi cộng offset vùng cắt → quy về toạ độ màn hình thật.

## 4. Cơ chế tự mua

```
lặp:
  chụp → cắt vùng quét → OCR
  nếu có dòng khớp tướng đã chọn:
      chạm tâm dòng đó (90 ms)
      đợi 160 ms, chạm lại lần 2 (một số máy/game bỏ cú chạm đầu)
      mua++ ; nếu bật "Dừng sau khi mua" → kết thúc
      nếu không → nghỉ buyDelay rồi quét tiếp
  nếu không khớp:
      nếu đã đủ maxRolls → dừng
      chạm nút Roll tại (refreshX%, refreshY%)
      rolls++ ; nghỉ refreshDelay
```

- Mỗi vòng đọc lại danh sách tướng từ bộ nhớ → sửa trong menu nổi có hiệu lực ngay.
- Chạm không được hệ thống chấp nhận → ghi lỗi "chạm mua bị từ chối".
- `maxRolls = 0` là roll vô hạn.

## 5. Hiển thị và kiểm tra vùng quét (mới)

- **Trong app Auto Roll**: nút **👁 Xem vùng quét trên màn hình** → khoanh khung đỏ có nhãn `VÙNG OCR 62% – 90%` lên trên game, app tự thu nhỏ xuống nền.
- **Menu nổi**: mục **👁 Vùng quét Auto Roll** → bật/tắt khung đó ngay khi đang chơi.
- **💾 Lưu ảnh vùng quét OCR** → lưu đúng ảnh đã đưa vào OCR vào `Pictures/AutoMacro/scan-….png` (Android 10+ dùng MediaStore). Mở ảnh này so với dòng "OCR gần nhất" để biết app đọc đúng chỗ chưa.

## 5b. Vì sao app từng "roll mất" tướng vừa hiện

Trước đây sau khi bấm **Đổi lại**, app chụp lại vùng shop **ngay lập tức**. Lúc đó game
chưa vẽ xong hàng mới, nên ảnh vẫn là hàng cũ → không thấy tướng mục tiêu → app bấm
Đổi lại lần nữa và **xoá mất đúng hàng vừa ra**. Với tướng hiếm/cost cao, cảm giác là
"thấy nó rồi mà vẫn roll".

Bản mới dùng 3 chốt:

1. **Sau khi roll phải thấy khung hình đổi** (`awaitingShopChange`) mới được xét tiếp.
   Shop chưa đổi thì chỉ chờ, không bấm thêm.
2. **Khung vừa đổi trong 120 ms** → chờ thêm 120 ms cho game vẽ xong chữ rồi mới OCR,
   tránh đọc phải ảnh nửa vời (thẻ hiện nhưng chữ chưa ra).
3. Nếu quá **900 ms** mà shop không đổi, app báo "Đổi lại không đổi được shop — kiểm
   tra toạ độ" thay vì bấm liên tục.

Thêm: toạ độ chạm giờ chia đúng cả **trục dọc** khi ảnh bị phóng to (trước chỉ chia trục
ngang → chạm lệch xuống dưới), và mặc định nghỉ sau mua giảm 180 → **90 ms**, nghỉ roll
250 → **180 ms**. Các mức này đọc lại mỗi vòng nên chỉnh lúc đang chạy có hiệu lực ngay.

## 6. Vì sao có thể vẫn không mua

| Hiện tượng | Nguyên nhân thường gặp | Cách xử lý |
|---|---|---|
| "Không khớp — OCR đọc: …" | tên bị đọc sai / tên tiếng Việt | thêm tên đúng như chuỗi OCR bằng **＋ Tướng** |
| "Không chụp được màn hình (…)" | chụp quá nhanh, mất quyền trợ năng | xem mã lỗi, bật lại trợ năng |
| "Thấy … nhưng không chạm được" | hệ thống từ chối gesture | kiểm tra quyền trợ năng, tắt bảo vệ chạm của hãng |
| Chạm đúng thẻ mà không mua | shop cần bấm nút xác nhận riêng | gửi toạ độ nút đó để thêm bước xác nhận |
| Roll mà shop không đổi | sai toạ độ nút Roll | pick lại toạ độ nút Roll |

Không có OCR nào đúng 100%: chữ nhỏ, hiệu ứng, nền sáng, ngôn ngữ đều ảnh hưởng. Vì vậy màn hình chẩn đoán là phần bắt buộc để chỉnh theo máy.


## 7. Shizuku (tuỳ chọn) và nhận diện ảnh

Bản 1.1 thêm hai khối chức năng lớn.

### 7.1 Shizuku — chạm nhanh 1–3 ms

`ShizukuShell` chạy `ShellService` trong tiến trình Shizuku (uid shell 2000) qua
`Shizuku.bindUserService`. Trong đó `InputManager.injectInputEvent` được gọi bằng
reflection (API ẩn, chỉ uid shell/root gọi được).

| | Trợ năng (`dispatchGesture`) | Shizuku (`injectInputEvent`) |
| --- | --- | --- |
| Độ trễ | 30–60 ms | 1–3 ms |
| Huỷ cử chỉ khác đang chạm | **Có** (ACTION_CANCEL) | Không |
| Cần cài thêm | Không | Shizuku + gỡ lỗi không dây |
| Sau khi khởi động máy | Tự bật | Phải bật lại Shizuku |

Mọi chỗ gọi đều fallback: `ShizukuShell.smartTap()` thử Shizuku trước, không được
thì gọi `tapSync`. Thiếu Shizuku app vẫn chạy đủ chức năng, chỉ chậm hơn.

### 7.2 Nhận diện ảnh (template matching)

`ImageMatch.find()` so mẫu điểm ảnh chứ không so từng pixel:

- lấy tối đa 34×34 điểm rải đều trên mẫu,
- so độ lệch màu **sau khi trừ độ sáng trung bình** → chịu được nền sáng/tối khác,
- quét thô với `stride` rồi tinh chỉnh ±stride quanh điểm tốt nhất,
- trả điểm tin cậy 0..1; ngưỡng mặc định 0.86.

Chi phí: mẫu 40×40, vùng 1200×600, stride 2 → ~150k phép so → **10–25 ms**.

Bốn loại bước macro mới:

| Bước | Việc làm |
| --- | --- |
| 🔍 Chạm vào ảnh | Dò mẫu tới khi thấy (hoặc hết `waitMs`) rồi chạm đúng tâm mẫu |
| ⏳ Chờ ảnh xuất hiện | Chỉ chờ, dùng để đồng bộ "màn hình đã tải xong" |
| 🔍 Chạm ảnh nếu có | Thấy thì chạm, không thấy thì bỏ qua bước |
| 🎨 Chạm theo màu | Tìm điểm ảnh đúng màu trong vùng chỉ định |

Ưu điểm so với toạ độ cứng: đổi máy, đổi độ phân giải, đổi ngôn ngữ UI đều không
phải chỉnh lại macro — miễn chi tiết mẫu còn giống.

### 7.3 Cắt ảnh mẫu

`CropActivity` chụp màn hình hiện tại (từ luồng MediaProjection, hoặc ảnh chụp trợ
năng) để kéo khung chọn; cũng nhận ảnh từ thư viện. Mẫu lưu thành PNG trong bộ nhớ
riêng (`TemplateStore`), kèm tên hiển thị.

Khi cắt nên chọn:

- ✅ icon, chữ cố định, viền nút, logo
- ❌ vùng có số (vàng, máu), thanh tiến trình, hiệu ứng động, nền trong suốt

Mẫu nhỏ quá (< 20×20) dễ khớp nhầm; lớn quá thì chậm và dễ lệch khi UI đổi.
Khoảng tốt nhất: **30×30 đến 160×160**.


## 8. Sự cố "mở app là tự tắt" và cách chẩn đoán

Triệu chứng: chạm icon, màn hình đen một nhịp rồi về launcher, không có thông báo
lỗi, không kịp hiện gì. Đây là crash trong lúc khởi tạo **trước khi** Activity vẽ
ra, nên không thể dùng toast/dialog để báo.

### Ba nguyên nhân đã gặp

1. **Provider của Shizuku chưa được khai báo trong manifest.** Khi đó `Shizuku.pingBinder()`
   luôn false và Shizuku không bao giờ gửi binder. Provider nằm ở source set
   `app/src/full/AndroidManifest.xml` và chỉ bản flavor `full` có nó.
2. **Thiếu artifact của thư viện.** `dev.rikka.shizuku:api` khai báo các lớp
   `moe.shizuku.server.*` trong POM nhưng d8 **không** tự kéo chúng vào APK. Phải khai
   báo đủ **api + provider + aidl + shared**. Thiếu một cái là
   `NoClassDefFoundError` đúng lúc `ShizukuProvider.onCreate` chạy → app chết ngay.
3. **Xung đột tên authority** nếu app khác trong máy dùng cùng `${applicationId}.shizuku`.

### Công cụ đã thêm

| Công cụ | Việc làm |
| --- | --- |
| `App.java` | `UncaughtExceptionHandler` ghi toàn bộ stack ra `files/last-crash.txt` |
| Lần mở sau | Dialog "Lần mở trước app bị dừng" + nút **Sao chép** |
| ⋮ Khác → Lịch sử lỗi | Xem toàn bộ log, sao chép, xoá |
| `scripts/verify-dex-references.py` | CI chặn build nếu APK thiếu lớp bắt buộc (Shizuku, App, ShellService…) |

Script chạy trên chính file APK sau khi build, đọc bảng `type_ids` của từng
`classes*.dex`, nên phát hiện được cả trường hợp d8 "biên dịch vui vẻ" nhưng lớp
không có thật trong gói.

### Hai bản build

| Bản | Gói | Shizuku |
| --- | --- | --- |
| `AutoMacro-v1.0-debug.apk` | `com.sunejqk.automacro` | Đầy đủ — có provider, kết nối được |
| `AutoMacro-LITE-debug.apk` | `com.sunejqk.automacro.lite` | Không provider, chỉ dùng trợ năng |

Bản LITE dùng để **cài song song** và xác định nhanh lỗi có nằm ở đường Shizuku hay
không: nếu LITE mở được mà bản đầy đủ tự tắt, nguyên nhân chắc chắn ở provider/binder.

### Cách lấy log khi app vẫn không mở được

```bash
adb logcat -b crash -d | grep -A 40 automacro
```
hoặc trên máy: Cài đặt → Ứng dụng → AutoMacro → Báo cáo lỗi (tuỳ hãng).


## 9. Sự cố "You must supply a layout_width attribute"

Log thật từ máy Xiaomi (Android 16, API 36):

```
InflateException: Binary XML file line #211 in ...:layout/activity_main:
  You must supply a layout_width attribute.
  at MainActivity.buildUi(MainActivity.java:65)
```

Dòng 211 là một `TextView` dùng `style="@style/SectionTitle"` mà **không khai báo**
`android:layout_width`. Style đó cũng không có kích thước. ViewGroup không thể
tạo `LayoutParams` → ném `UnsupportedOperationException` → app tắt ngay khi mở.

Đặc điểm của lỗi này: **AAPT biên dịch vẫn thành công**, APK cài bình thường, chỉ
chết lúc `setContentView`. Không có công cụ nào báo trước.

### Đã sửa

1. Thêm `layout_width`/`layout_height` cho View đó.
2. Khai báo luôn hai thuộc tính trong style `SectionTitle` để dùng lại an toàn.
3. `scripts/check-layouts.py` — duyệt mọi file trong `res/layout`, dùng
   `xml.etree` để tìm View thiếu một trong hai thuộc tính, có tra cả style và style
   cha trong `values/styles.xml`. CI chạy script này **trước** khi build, và chạy
   lại trên APK sau khi build.

Script đã được kiểm chứng ngược: cố tình xoá `layout_width` của `row_macro.xml`
thì script báo đúng 2 lỗi; phục hồi thì báo OK.


## 10. Shizuku thêm lại an toàn (bản 1.2.0)

### Vì sao lỗi trước KHÔNG phải do Shizuku

Log thật từ máy Xiaomi 25053RT47C (Android 16):

```
InflateException: activity_main line #211: You must supply a layout_width attribute.
  at MainActivity.buildUi(MainActivity.java:65)
  at MainActivity.onCreate(MainActivity.java:57)
```

Chuỗi gọi chứng minh thứ tự: `onCreate` → `buildUi` → `setContentView` → **ném lỗi**.
Không có dòng nào chạm tới `Shizuku`, `ShizukuProvider` hay `ScreenStream`. Nguyên
nhân là `TextView` dùng `style="@style/SectionTitle"` thiếu kích thước — độc lập
hoàn toàn với Shizuku. Đã sửa ở bản 1.1.3.

### Vì sao vẫn phải cẩn thận với Shizuku

`ShizukuProvider` được hệ thống khởi tạo **trước cả Activity**, và theo tài liệu
chính thức nó *kiểm tra manifest lúc `onCreate`* rồi ném `IllegalStateException`
nếu `authorities`, `multiprocess`, `exported` hoặc `permission` sai. Một exception
ở đó = app chết trước khi vẽ gì = không log, không toast.

### Ba lớp bảo vệ trong bản 1.2.0

1. **`ShizukuShell.SafeProvider`** kế thừa `ShizukuProvider`, bọc
   `onCreate()` và `call()` trong `try/catch`; lỗi được ghi vào `lastError` và
   trả `true` thay vì làm chết tiến trình.
2. **Guard `providerReady`** — mọi lời gọi `Shizuku.pingBinder()` chỉ chạy sau khi
   `SafeProvider.onCreate()` đã chạy thành công. Trước đó trả `false` ngay, nên
   lớp thư viện không được nạp sớm.
3. **`catch (Throwable)` ở mọi API** — `connect`, `hasPermission`, `tap`, `swipe`,
   `exec`, `unbind`. Không có Shizuku, app vẫn đủ chức năng với trợ năng.

### Đối chiếu

| | `dispatchGesture` (trợ năng) | `injectInputEvent` (Shizuku) |
| --- | --- | --- |
| Độ trễ | 30–60 ms | 1–3 ms |
| Huỷ cử chỉ đang chạm khác | Có | Không |
| Rủi ro lúc khởi động | Không | Có, nếu provider lỗi |

Vì rủi ro nằm ở provider, việc bọc nó là bắt buộc — không phải tuỳ chọn.

---

## 11. Ba đường chạm và cách chọn (bản 1.2.2)

App tự chọn đường nhanh nhất đang sẵn sàng, người dùng chỉ cần **một** trong ba:

| Đường | Độ trễ/cú | Cần gì | Ghi chú |
| --- | --- | --- | --- |
| **Root** | 1–2 ms | Máy đã root (Magisk/KernelSU/APatch) | Không cần app phụ, nhanh nhất |
| **Shizuku** | 1–3 ms | Cài Shizuku + bật gỡ lỗi không dây | Không cần root |
| **Trợ năng** | 30–60 ms | Bật dịch vụ trợ năng | Luôn có, là đường dự phòng |

Thứ tự ưu tiên trong `RootShell.tapAny()`: **root → Shizuku → trợ năng**. Mỗi cú
chạm chỉ thử đường kế tiếp khi đường trước trả về lỗi, nên không cộng dồn độ trễ.

### Root hoạt động thế nào

`InputManager.injectInputEvent` chỉ cho uid shell (2000) hoặc root gọi. App không
thể tự gọi, và `su -c input tap x y` cho từng cú chạm tốn 150–400 ms vì phải khởi
tạo tiến trình mới mỗi lần. Vì vậy bản 1.2.2:

1. Gom các `classes*.dex` của chính APK thành một jar trong cache (đủ mọi dex —
   bản này có 3 dex vì ML Kit + Shizuku vượt giới hạn 64K phương thức).
2. `su` chép jar sang `/data/local/tmp` rồi chạy **một** tiến trình
   `app_process ... com.sunejqk.automacro.ShellMain` giữ nguyên cho cả phiên.
3. Giao tiếp qua stdin/stdout: `TAP x y ms`, `SWIPE ...`, `EXEC ...`, `PING`, `QUIT`.
   Mỗi cú chạm chỉ còn đúng chi phí inject.

`ShellMain` dùng lại đúng logic reflection của `ShellService` (lấy
`IInputManager$Stub.asInterface(ServiceManager.getService("input"))`, gọi
`injectInputEvent(event, 0)` với `MODE_ASYNC`). Danh sách lệnh `EXEC` bị giới hạn
giống hệt bản Shizuku (`settings`, `cmd`, `dumpsys`, `wm`, `am`, `pm`, `input`,
`getprop`, `id`) để không mở rộng quyền ngoài ý muốn.

Không chạy được root thì `RootShell.isReady()` chỉ là `false` — không exception,
không ảnh hưởng khởi động. Đây là lý do toàn bộ lớp này bọc `catch (Throwable)`.

## 12. Các thay đổi giảm độ trễ ở vòng Auto Roll (1.2.2)

Thứ tự từ chỗ tốn nhiều nhất:

1. **Bỏ OCR lặp lại khi shop không đổi.** Trước: mỗi vòng đều OCR dù vùng quét y
   nguyên (~80–200 ms lãng phí). Nay: `ScreenStream.probe()` đọc 320 điểm ảnh
   (~1 ms, 0 cấp phát) rồi so hash 64-bit; khác mới OCR, giống thì dùng lại kết quả
   trong đệm. Vòng lặp khi shop đứng yên giảm từ ~100 ms xuống ~1–3 ms.
2. **Chép pixel bằng khối native.** `grab()` cũ đọc từng byte bằng
   `ByteBuffer.get()` cho mỗi kênh — 3 lệnh gọi/pixel, cỡ 3–4 triệu lệnh cho một
   khung 1600×300. Nay `readRegion()` chép nguyên khối (`ByteBuffer` cắt đúng dòng)
   rồi `Bitmap.copyPixelsFromBuffer()` để phần native làm việc.
3. **Không hỏi cây giao diện mỗi vòng.** `readScreenLabels()` phải chờ main thread
   dựng danh sách node (20–80 ms) và trên TFT (Unity) gần như luôn rỗng. Nay chỉ
   chạy khi người dùng bật `AutoRollPrefs.useUiTree`.
4. **Một khung cho ba việc.** `snapshot()` trả cùng lúc bitmap + hash + độ sáng;
   trước đây ba lần lấy khung riêng có thể rơi vào ba khung khác nhau.
5. **Né khung chuyển cảnh** bằng độ sáng trung bình (<10 hoặc >248 và vẫn đang
   đổi) — không OCR trên khung đang fade.
6. **Hash `long` thay `String`** — hết cấp phát chuỗi 200 ký tự mỗi vòng (rác GC ở
   50 vòng/giây), so sánh còn một phép `==`.
7. **Chờ ngắn lại**: ổn định 24 ms (trước 40), poll 8–10 ms (trước 15–20), và chỉ
   chờ phần còn thiếu của `buyDelay`/`refreshDelay` sau khi trừ thời gian đã đọc.

Điều kiện để hưởng lợi: **phải bật Luồng màn hình**. Không có nó app rơi về
`takeScreenshot` (250–500 ms/lần) và các tối ưu trên gần như vô nghĩa.

## 13. Quy trình mua/roll (bản 1.2.4)

Quy tắc người dùng đặt ra: **chỉ bấm Đổi lại khi hàng hiện tại không còn tướng
mục tiêu nào chưa mua.** Bản 1.2.4 làm đúng thứ tự đó và không có đường tắt nào
được roll:

```
1. KIỂM TRA hàng  →  đọc vùng quét (có đệm, chưa đổi thì không OCR lại)
2. CÓ tướng?      →  MUA HẾT (buyAll), rồi quay lại bước 1. KHÔNG BAO GIỜ roll.
3. KHÔNG có?      →  ĐỌC LẠI trên khung MỚI (readFreshRow) để xác nhận
4. Vẫn không có?  →  ROLL (rollOnce) → chờ shop vẽ → quay lại bước 1
```

### Bốn quy tắc chống roll đè

1. **Đọc trượt ≠ hàng trống.** Nếu OCR lỗi hoặc không lấy được khung, hàm trả
   `null` và vòng lặp **không** roll — nó chờ rồi đọc lại. Trước đây chỗ này
   coi "không đọc được" là "không có tướng" nên dễ roll oan.
2. **Xác nhận hai lần trên hai khung khác nhau.** Lần thứ hai là
   `readFreshRow()` trên ảnh mới, không dùng kết quả đệm.
3. **Mua thất bại thì DỪNG, không roll.** `buyAll()` kiểm tra: nếu ô vừa chạm
   vẫn còn tướng trong lần đọc lại (hết vàng, hết ô trống trên bàn cờ) thì trả
   `false`, vòng lặp dừng với thông báo rõ. Đây chính là trường hợp "thấy tướng
   xong app đi roll mất nó" mà bạn gặp trước đây.
4. **Chống chạm trùng.** Mỗi ô đã mua được ghi toạ độ; OCR còn đọc thấy tên cũ
   trong lúc chữ chưa mờ thì cũng không chạm lại (`nearAny`, bán kính 40 px).

### Mua nhiều tướng cùng lúc

`buyAll()` chạy vòng: chạm ô đầu chưa mua → đọc lại → nếu còn ô khác thì chạm
tiếp. Hàng TFT có thể có 2–3 tướng mục tiêu cùng lúc, kể cả trùng tên ở hai ô
khác nhau; bản trước chỉ mua một ô rồi quay ra roll.
