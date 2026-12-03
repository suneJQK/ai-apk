#!/usr/bin/env python3
"""Chặn lỗi "You must supply a layout_width attribute" ngay trên CI.

Layout Android có thể biên dịch và đóng gói bình thường mà vẫn hỏng lúc chạy:
mỗi View trực tiếp trong một ViewGroup phải có layout_width và layout_height
khai báo ngay trên nó (hoặc trong style nó dùng). Thiếu một cái là
InflateException, app tắt ngay khi mở màn hình đó.

Trước đây lỗi này đã lọt ra APK và làm app không mở được trên máy thật, vì
không có bước kiểm tra nào giữa build và cài đặt.
"""
import os
import re
import sys
import xml.etree.ElementTree as ET

A = "{http://schemas.android.com/apk/res/android}"
LAYOUT_DIR = "app/src/main/res/layout"
STYLE_FILE = "app/src/main/res/values/styles.xml"

# ViewGroup con của các thẻ này không cần layout_width (vd: <item> trong menu).
SKIP_PARENTS = {"menu", "item", "group"}


def load_styles():
    """style name -> {attr: value} (gộp cả style cha nếu trỏ trong file)."""
    styles = {}
    if not os.path.exists(STYLE_FILE):
        return styles
    root = ET.parse(STYLE_FILE).getroot()
    for st in root.findall("style"):
        name = st.get("name")
        attrs = {}
        parent = st.get("parent") or ""
        if parent.startswith("@style/"):
            attrs["__parent__"] = parent.split("/", 1)[1]
        for it in st.findall("item"):
            attrs[it.get("name")] = (it.text or "").strip()
        styles[name] = attrs
    return styles


def style_has_size(style_name, styles, want):
    """Style (hoặc style cha) có khai báo android:<want> không."""
    seen = set()
    while style_name and style_name not in seen:
        seen.add(style_name)
        attrs = styles.get(style_name, {})
        if "android:" + want in attrs:
            return True
        parent = attrs.get("__parent__")
        style_name = parent
    return False


def check_file(path, styles):
    problems = []
    tree = ET.parse(path)
    root = tree.getroot()

    def walk(el, parent_tag):
        if not isinstance(el.tag, str):
            return
        tag = el.tag.replace(A, "")
        if tag in SKIP_PARENTS:
            return
        # Widget gốc của layout cũng phải có kích thước.
        if "layout" not in tag:
            style = el.get("style") or ""
            style_name = style.split("/", 1)[1] if style.startswith("@style/") else None
            for want in ("layout_width", "layout_height"):
                if el.get(A + want) is None:
                    if not (style_name and style_has_size(style_name, styles, want)):
                        problems.append((tag, el.get(A + "id"), want))
        for child in el:
            walk(child, tag)

    walk(root, None)
    return problems


def main():
    styles = load_styles()
    total = 0
    for name in sorted(os.listdir(LAYOUT_DIR)):
        if not name.endswith(".xml"):
            continue
        path = os.path.join(LAYOUT_DIR, name)
        for tag, vid, want in check_file(path, styles):
            print(f"error: {path}: <{tag} id={vid}> thiếu android:{want}")
            total += 1
    if total:
        print(f"\n{total} View thiếu kích thước — sẽ gây InflateException lúc chạy.")
        return 1
    print(f"OK: mọi layout đều có layout_width/layout_height.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
