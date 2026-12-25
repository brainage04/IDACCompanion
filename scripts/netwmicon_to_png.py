#!/usr/bin/env python3
"""Turns the `xprop -notype 32c _NET_WM_ICON` text a screenshot run saved into a PNG of the largest icon.

    scripts/netwmicon_to_png.py NAME.icon.txt NAME.icon.png [SCALE]

Prints `no icon` and exits 1 when the window set none. SCALE repeats each pixel, to make a small icon legible.
"""
import re
import struct
import sys
import zlib


def main() -> int:
    src, dst = sys.argv[1], sys.argv[2]
    scale = int(sys.argv[3]) if len(sys.argv) > 3 else 1
    text = open(src, encoding="utf-8").read()
    if "=" not in text:
        print("no icon")
        return 1
    values = [int(v) for v in re.findall(r"\d+", text.split("=", 1)[1])]
    best = None
    i = 0
    while i + 2 <= len(values):
        w, h = values[i], values[i + 1]
        pixels = values[i + 2 : i + 2 + w * h]
        if len(pixels) < w * h:
            break
        if best is None or w * h > best[0] * best[1]:
            best = (w, h, pixels)
        i += 2 + w * h
    if best is None:
        print("no icon")
        return 1
    w, h, pixels = best
    rows = bytearray()
    for y in range(h):
        for _ in range(scale):
            rows.append(0)
            for x in range(w):
                argb = pixels[y * w + x]
                rgba = bytes(((argb >> 16) & 255, (argb >> 8) & 255, argb & 255, (argb >> 24) & 255))
                rows += rgba * scale

    def chunk(tag: bytes, data: bytes) -> bytes:
        body = tag + data
        return struct.pack(">I", len(data)) + body + struct.pack(">I", zlib.crc32(body))

    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w * scale, h * scale, 8, 6, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(bytes(rows))) + chunk(b"IEND", b"")
    open(dst, "wb").write(png)
    print(f"{w}x{h} icon written to {dst}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
