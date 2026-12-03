#!/usr/bin/env python3
"""Đọc AndroidManifest.xml dạng binary (AXML) trong APK rồi in ra dạng text.

Dùng để so sánh hai bản APK: khác nhau ở đâu mà bản này cài được, bản kia báo
"problem parsing the package (33)".

Không cần aapt — chỉ dùng cấu trúc chunk chuẩn của AXML:
  0x0001 string pool, 0x0180 resource map,
  0x0102 START_TAG với bảng attribute (ns, name, rawValue, typedValue).
"""
import struct
import sys
import zipfile

ATTR_NAMES = {
    0x01010000: "theme",
    0x01010001: "label",
    0x01010002: "icon",
    0x01010003: "name",
    0x01010006: "permission",
    0x01010010: "exported",
    0x0101000F: "debuggable",
    0x01010018: "authorities",
    0x0101001E: "enabled",
    0x01010021: "process",
    0x0101020C: "minSdkVersion",
    0x0101021B: "versionCode",
    0x0101021C: "versionName",
    0x01010270: "targetSdkVersion",
    0x01010271: "maxSdkVersion",
    0x0101056C: "foregroundServiceType",
    0x01010575: "multiprocess",
    0x01010565: "requestLegacyExternalStorage",
    0x01010572: "extractNativeLibs",
    0x01010581: "compileSdkVersion",
    0x01010582: "compileSdkVersionCodename",
    0x01010024: "value",
    0x01010025: "resource",
    0x01010026: "mimeType",
    0x01010027: "scheme",
    0x0101021A: "sharedUserId",
}

TYPE_REFERENCE = 0x01
TYPE_STRING = 0x03
TYPE_INT_DEC = 0x10
TYPE_INT_HEX = 0x11
TYPE_INT_BOOLEAN = 0x12


def uleb(buf, pos):
    r = 0
    s = 0
    while True:
        b = buf[pos]
        pos += 1
        r |= (b & 0x7F) << s
        if not (b & 0x80):
            return r, pos
        s += 7


def parse_string_pool(data, pos, chs):
    stringCount, styleCount, flags = struct.unpack("<III", data[pos + 8:pos + 20])
    stringsStart = struct.unpack("<I", data[pos + 20:pos + 24])[0]
    headerSize = struct.unpack("<H", data[pos + 2:pos + 4])[0]
    chunkSize = struct.unpack("<I", data[pos + 4:pos + 8])[0]
    utf8 = bool(flags & 0x100)
    offsets = struct.unpack("<%dI" % stringCount, data[pos + 28:pos + 28 + 4 * stringCount])
    base = pos + stringsStart
    pool_end = pos + chunkSize
    out = []
    for i, off in enumerate(offsets):
        # Biên của chuỗi = offset kế tiếp (vùng đệm 0..3 byte căn lề ở cuối).
        limit = base + offsets[i + 1] if i + 1 < len(offsets) else pool_end
        p = base + off
        out.append(_decode_string(data, p, limit, utf8))
    return out


def _decode_string(data, p, limit, utf8):
    """UTF-16: độ dài là u16 (không phải uleb128). UTF-8: uleb độ dài ký tự + uleb độ dài byte."""
    if utf8:
        _, p2 = uleb(data, p)
        n, p2 = uleb(data, p2)
        return data[p2:p2 + n].decode("utf-8", "replace")
    n = struct.unpack("<H", data[p:p + 2])[0]
    q = p + 2
    end = q + 2 * n
    text = data[q:min(end, limit)].decode("utf-16le", "replace")
    text = text.split("\x00")[0]
    return text if text else "?"


def parse_axml(data):
    """Trả (danh sách chuỗi, danh sách tag dạng text)."""
    total = struct.unpack("<I", data[4:8])[0]
    pos = 8
    strings = []
    tags = []
    depth = 0
    while pos < total:
        ctype, header_size, csize = struct.unpack("<HHI", data[pos:pos + 8])
        if csize < 8:
            break
        if ctype == 0x0001:
            strings = parse_string_pool(data, pos, header_size)
        elif ctype == 0x0102:
            ext = pos + 16
            ns, name = struct.unpack("<II", data[ext:ext + 8])
            attr_start, attr_size, attr_count = struct.unpack("<HHH", data[ext + 8:ext + 14])
            tname = strings[name] if name < len(strings) else "?"
            attrs = []
            ap = ext + attr_start
            for _ in range(attr_count):
                a_ns, a_name, a_raw = struct.unpack("<III", data[ap:ap + 12])
                v_size, v_res0, v_type, v_data = struct.unpack("<HBBI", data[ap + 12:ap + 20])
                key = strings[a_name] if a_name < len(strings) else "?"
                if v_type == TYPE_STRING:
                    val = strings[v_data] if v_data < len(strings) else "?"
                elif v_type == TYPE_INT_BOOLEAN:
                    val = "true" if v_data else "false"
                elif v_type == TYPE_INT_HEX:
                    val = "0x%x" % v_data
                elif v_type == TYPE_REFERENCE:
                    val = "@ref(0x%08x)" % v_data
                else:
                    val = str(v_data)
                attrs.append("%s=%s" % (key, val))
                ap += attr_size
            indent = "  " * depth
            if attrs:
                tags.append("%s<%s %s>" % (indent, tname, " ".join(attrs)))
            else:
                tags.append("%s<%s>" % (indent, tname))
            depth += 1
        elif ctype == 0x0103:
            depth = max(0, depth - 1)
        pos += csize
    return strings, tags


def dump(apk):
    with zipfile.ZipFile(apk) as z:
        data = z.read("AndroidManifest.xml")
    strings, tags = parse_axml(data)
    return strings, tags


if __name__ == "__main__":
    if len(sys.argv) < 2:
        print("usage: axml-dump.py <apk> [--tags]")
        sys.exit(2)
    strings, tags = dump(sys.argv[1])
    out = sys.stdout.buffer
    if "--tags" in sys.argv:
        for t in tags:
            out.write((str(t) + "\n").encode("utf-8"))
    else:
        out.write(("strings: %d tags: %d\n" % (len(strings), len(tags))).encode("utf-8"))
    out.flush()
