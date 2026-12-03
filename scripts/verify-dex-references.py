#!/usr/bin/env python3
"""Kiểm tra APK không còn lớp nào "treo" (referenced nhưng không tồn tại).

d8 biên dịch bình thường dù tham chiếu tới class không có trong APK. Khi lớp
đó được nạp lúc chạy (ví dụ ShizukuProvider.onCreate gọi Shizuku), Android ném
NoClassDefFoundError và đóng app ngay khi mở — không log, không màn hình lỗi.

Lỗi này đã từng xảy ra: `dev.rikka.shizuku:api` khai báo `moe.shizuku.server.*`
trong POM nhưng cần thêm artifact `aidl` + `shared` thì mới có thật trong APK.

Script đọc dex, lấy danh sách type được tham chiếu, rồi báo những type thuộc
package của app hoặc của thư viện bên thứ ba mà không hề được định nghĩa và
cũng không có trong android.jar.
"""
import sys
import zipfile

# Type thuộc các package này là của nền tảng Android — có sẵn trên máy.
PLATFORM_PREFIXES = (
    "Landroid/", "Ljava/", "Ljavax/", "Ldalvik/", "Lorg/json/", "Lorg/xml/",
    "Lorg/apache/http/", "Lorg/w3c/", "Ljunit/", "Lsun/", "Lkotlin/",
)
# Thư viện bên thứ ba: nếu thiếu thì cũng chết app, nên phải kiểm cả.
VENDOR_PREFIXES = ("Lmoe/shizuku/", "Lrikka/shizuku/", "Lcom/google/mlkit/",
                   "Lcom/google/android/gms/", "Lcom/google/android/odml/",
                   "Lcom/google/android/libraries/", "Lcom/google/firebase/",
                   "Lorg/tensorflow/", "Lcom/google/protobuf/", "Lcom/google/common/",
                   "Lcom/google/gson/", "Lorg/intellij/", "Lio/grpc/")
APP_PREFIX = "Lcom/sunejqk/automacro/"


def read_uleb128(data, pos):
    result = 0
    shift = 0
    while True:
        b = data[pos]
        pos += 1
        result |= (b & 0x7F) << shift
        if b < 0x80:
            return result, pos
        shift += 7


def dex_types(data):
    """Trả (set type đã định nghĩa, set type được tham chiếu)."""
    if data[:4] != b"dex\n":
        return set(), set()
    # string_ids
    (string_ids_size,) = int.from_bytes(data[56:60], "little"),
    string_ids_off = int.from_bytes(data[60:64], "little")
    (type_ids_size,) = int.from_bytes(data[64:68], "little"),
    type_ids_off = int.from_bytes(data[68:72], "little")
    class_defs_size = int.from_bytes(data[96:100], "little")
    class_defs_off = int.from_bytes(data[100:104], "little")

    strings = []
    for i in range(string_ids_size):
        off = int.from_bytes(data[string_ids_off + i * 4: string_ids_off + i * 4 + 4], "little")
        # string_data_item: uleb128 utf16_length, rồi MUTF-8 kết thúc bằng 0x00
        _, p = read_uleb128(data, off)
        end = data.index(b"\x00", p)
        strings.append(data[p:end].decode("utf-8", "replace"))

    types = []
    for i in range(type_ids_size):
        idx = int.from_bytes(data[type_ids_off + i * 4: type_ids_off + i * 4 + 4], "little")
        types.append(strings[idx])  # type_ids trỏ vào string dạng descriptor sẵn

    defined = set()
    for i in range(class_defs_size):
        base = class_defs_off + i * 32
        idx = int.from_bytes(data[base: base + 4], "little")
        if idx < len(types):
            defined.add(types[idx])

    # Toàn bộ type được tham chiếu = mọi entry trong type_ids (gần đúng, đủ dùng).
    return defined, set(types)


def main(apk):
    with zipfile.ZipFile(apk) as z:
        names = [n for n in z.namelist() if n.endswith(".dex")]
        if not names:
            print("error: APK không có dex")
            return 1
        defined, referenced = set(), set()
        for n in names:
            d, r = dex_types(z.read(n))
            defined |= d
            referenced |= r

    missing_app = []
    missing_vendor = []
    for t in referenced:
        if t in defined:
            continue
        if t.startswith(PLATFORM_PREFIXES):
            continue
        if t.startswith(APP_PREFIX):
            missing_app.append(t)
        elif t.startswith(VENDOR_PREFIXES):
            missing_vendor.append(t)

    print(f"Dex: {len(referenced)} type tham chiếu, {len(defined)} đã định nghĩa")
    bad = 0
    if missing_app:
        print(f"error: {len(missing_app)} lớp của app bị thiếu:")
        for t in sorted(missing_app)[:20]:
            print("  ", t)
        bad += 1
    if missing_vendor:
        print(f"error: {len(missing_vendor)} lớp thư viện bị thiếu (sẽ crash lúc chạy):")
        for t in sorted(missing_vendor)[:20]:
            print("  ", t)
        bad += 1
    if bad:
        return 1
    print("OK: không có lớp nào bị treo.")
    return 0


REQUIRED = [
    # Thư viện Shizuku: thiếu lớp nào là app chết ngay lúc mở, vì ShizukuProvider
    # được hệ thống tạo trước cả Activity.
    "Lrikka/shizuku/Shizuku;",
    "Lrikka/shizuku/ShizukuProvider;",
    "Lrikka/shizuku/Shizuku$UserServiceArgs;",
    "Lmoe/shizuku/server/IShizukuService;",
    "Lmoe/shizuku/server/IRemoteProcess;",
    # Lớp của app: nếu mất là build sai cấu hình hoặc R8 đã lọc nhầm.
    "Lcom/sunejqk/automacro/ShellService;",
    # Chạy bằng app_process dưới su: thiếu là bản root không bao giờ bật được.
    "Lcom/sunejqk/automacro/ShellMain;",
    "Lcom/sunejqk/automacro/RootShell;",
    "Lcom/sunejqk/automacro/ApkProvider;",
    "Lcom/sunejqk/automacro/IShellService$Stub;",
    "Lcom/sunejqk/automacro/ShizukuShell$SafeProvider;",
    "Lcom/sunejqk/automacro/App;",
    "Lcom/sunejqk/automacro/CrashScreen;",
    "Lcom/sunejqk/automacro/MainActivity;",
    "Lcom/sunejqk/automacro/AutoRollActivity;",
    "Lcom/sunejqk/automacro/AutoRollService;",
    "Lcom/sunejqk/automacro/MacroRunnerService;",
    "Lcom/sunejqk/automacro/MacroAccessibilityService;",
    "Lcom/sunejqk/automacro/ScreenStream;",
    "Lcom/sunejqk/automacro/ImageMatch;",
    "Lcom/sunejqk/automacro/TemplateStore;",
    "Lcom/sunejqk/automacro/CropActivity;",
]


def check_required(defined):
    missing = [t for t in REQUIRED if t not in defined]
    if missing:
        print(f"error: {len(missing)} lớp BẮT BUỘC bị thiếu trong APK:")
        for t in missing:
            print("  ", t)
        print("\nGợi ý: xem app/build.gradle và thư mục app/src/main/java — lớp phải "
              "nằm trong APK; nếu là thư viện thì kiểm tra đã khai báo đủ artifact chưa.")
        return 1
    print(f"OK: đủ {len(REQUIRED)} lớp bắt buộc.")
    return 0


if __name__ == "__main__":
    apk_path = sys.argv[1] if len(sys.argv) > 1 else \
        "app/build/outputs/apk/debug/app-debug.apk"
    code = main(apk_path)
    if code == 0:
        with zipfile.ZipFile(apk_path) as z:
            all_defined = set()
            for n in z.namelist():
                if n.endswith(".dex"):
                    d, _ = dex_types(z.read(n))
                    all_defined |= d
        code = check_required(all_defined)
    sys.exit(code)
