#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Извлекает 8 встроенных WebP-картинок (--u0 ... --u7) из QazaqBoard_Dragon_RGB.html
и сохраняет их в app/src/main/res/drawable-nodpi/ как kb_u0.webp ... kb_u7.webp

Запуск из корня проекта:
    python tools/extract_images.py QazaqBoard_Dragon_RGB.html
"""
import base64
import re
import sys
from pathlib import Path

PATTERN = re.compile(r"--u(\d)\s*:\s*url\(\s*data:image/webp;base64,([A-Za-z0-9+/=]+)\s*\)")
OUT_DIR = Path("app/src/main/res/drawable-nodpi")


def main() -> int:
    if len(sys.argv) < 2:
        print("Использование: python tools/extract_images.py <путь_к_html>")
        return 1

    src = Path(sys.argv[1])
    if not src.is_file():
        print(f"Файл не найден: {src}")
        return 1

    html = src.read_text(encoding="utf-8")
    found = {}
    for idx, b64 in PATTERN.findall(html):
        found[int(idx)] = b64

    missing = [i for i in range(8) if i not in found]
    if missing:
        print(f"Не найдены картинки: {missing}")
        return 2

    OUT_DIR.mkdir(parents=True, exist_ok=True)

    for i in range(8):
        data = base64.b64decode(found[i])
        # Проверка сигнатуры: RIFF....WEBP
        if data[:4] != b"RIFF" or data[8:12] != b"WEBP":
            print(f"u{i}: это не WebP, пропуск")
            return 3
        out = OUT_DIR / f"kb_u{i}.webp"
        out.write_bytes(data)
        print(f"OK  {out}  ({len(data)} байт)")

    print("Готово. Все 8 картинок сохранены.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
