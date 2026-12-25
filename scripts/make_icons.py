#!/usr/bin/env python3
"""Draws the IDAC Companion app icon once and writes every copy of it.

    scripts/make_icons.py [--resvg PATH]

Writes branding/idac-icon.svg, the Android adaptive-icon layers under androidApp/src/main/res, the desktop window
icon (desktopApp/src/main/resources/idac-icon.png) and the freedesktop icon sizes (desktopApp/packaging/icons).
Needs resvg for the PNGs (https://github.com/linebender/resvg).
"""
from __future__ import annotations

import argparse
import math
import shutil
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SIZE = 512
CX, CY = 256, 236
RADIUS = 168
SWEEP_START, SWEEP = 135, 270
ORANGE, RED, INK, PAPER, ROAD = "#FF6A4D", "#FF2D3D", "#12161B", "#F2F4F7", "#E4E8EC"
REDLINE_AT = 0.8
BAR_WIDTH = 34
ICON_SIZES = (16, 22, 24, 32, 48, 64, 128, 256, 512)


def polar(deg: float, r: float) -> tuple[float, float]:
    a = math.radians(deg)
    return CX + r * math.cos(a), CY + r * math.sin(a)


def arc(from_deg: float, to_deg: float, r: float) -> str:
    x0, y0 = polar(from_deg, r)
    x1, y1 = polar(to_deg, r)
    large = 1 if to_deg - from_deg > 180 else 0
    return f"M{x0:.1f} {y0:.1f}A{r} {r} 0 {large} 1 {x1:.1f} {y1:.1f}"


def art() -> list[tuple[str, dict[str, str]]]:
    """The artwork as (path data, attributes), in 512-unit coordinates, without the background."""
    redline = SWEEP_START + SWEEP * REDLINE_AT
    shapes: list[tuple[str, dict[str, str]]] = []
    shapes.append((arc(SWEEP_START, redline, RADIUS), {"stroke": ORANGE, "stroke-width": str(BAR_WIDTH), "stroke-linecap": "round", "fill": "none", "role": "main"}))
    shapes.append((arc(redline + 7, SWEEP_START + SWEEP, RADIUS), {"stroke": RED, "stroke-width": str(BAR_WIDTH), "stroke-linecap": "round", "fill": "none", "role": "red"}))
    ticks = []
    for i in range(0, 11):
        deg = SWEEP_START + SWEEP * i / 10
        x0, y0 = polar(deg, RADIUS - 34)
        x1, y1 = polar(deg, RADIUS - (58 if i % 5 == 0 else 48))
        ticks.append(f"M{x0:.1f} {y0:.1f}L{x1:.1f} {y1:.1f}")
    shapes.append(("".join(ticks), {"stroke": PAPER, "stroke-width": "9", "stroke-linecap": "round", "fill": "none", "role": "ink"}))
    # Needle: a tapered blade from the hub toward the upper right, at 72 percent of the sweep.
    deg = SWEEP_START + SWEEP * 0.72
    tip = polar(deg, RADIUS - 66)
    left = polar(deg + 90, 13)
    right = polar(deg - 90, 13)
    tail = polar(deg + 180, 34)
    shapes.append((f"M{tip[0]:.1f} {tip[1]:.1f}L{left[0]:.1f} {left[1]:.1f}L{tail[0]:.1f} {tail[1]:.1f}L{right[0]:.1f} {right[1]:.1f}Z", {"fill": PAPER, "role": "ink"}))
    shapes.append((f"M{CX - 24} {CY}a24 24 0 1 0 48 0a24 24 0 1 0 -48 0Z", {"fill": PAPER, "role": "ink"}))
    shapes.append((f"M{CX - 10} {CY}a10 10 0 1 0 20 0a10 10 0 1 0 -20 0Z", {"fill": ORANGE, "role": "main"}))
    # A mountain road in the gauge's open gap: S bends narrowing toward the hub.
    shapes.append(("M156 482C156 414 300 432 256 346L298 346C350 438 210 438 280 482Z", {"fill": ROAD, "role": "ink"}))
    shapes.append(("M230 474C230 438 292 430 270 386", {"stroke": INK, "stroke-width": "7", "stroke-dasharray": "16 14", "stroke-linecap": "butt", "fill": "none", "role": "bg"}))
    return shapes


def svg(with_background: bool) -> str:
    parts = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {SIZE} {SIZE}" width="{SIZE}" height="{SIZE}">']
    if with_background:
        parts.append(f'<rect width="{SIZE}" height="{SIZE}" rx="112" fill="{INK}"/>')
        parts.append(f'<path d="M0 340L512 150V400A112 112 0 0 1 400 512H112A112 112 0 0 1 0 400Z" fill="#1B2128"/>')
    for d, attrs in art():
        a = " ".join(f'{k}="{v}"' for k, v in attrs.items() if k != "role")
        parts.append(f'<path d="{d}" {a}/>')
    parts.append("</svg>")
    return "\n".join(parts) + "\n"


def android_foreground(monochrome: bool) -> str:
    """Adaptive icon layer: 108 dp viewport, artwork scaled into the 66 dp safe zone."""
    scale = 60 / 440
    shift_x = 54 - CX * scale
    shift_y = 54 - 262 * scale
    out = [
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
        '    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">',
        f'    <group android:scaleX="{scale:.5f}" android:scaleY="{scale:.5f}" android:translateX="{shift_x:.3f}" android:translateY="{shift_y:.3f}">',
    ]
    for d, attrs in art():
        if monochrome and attrs["role"] == "bg":
            continue
        color = "#FFFFFFFF" if monochrome else None
        line = f'        <path android:pathData="{d}"'
        if attrs["fill"] != "none":
            line += f' android:fillColor="{color or attrs["fill"].replace("#", "#FF")}"'
        if "stroke" in attrs:
            line += f' android:strokeColor="{color or attrs["stroke"].replace("#", "#FF")}" android:strokeWidth="{attrs["stroke-width"]}"'
            if attrs.get("stroke-linecap") == "round":
                line += ' android:strokeLineCap="round"'
        out.append(line + "/>")
    out.append("    </group>")
    out.append("</vector>")
    return "\n".join(out) + "\n"


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--resvg", default=shutil.which("resvg") or "resvg")
    args = parser.parse_args()

    (ROOT / "branding").mkdir(exist_ok=True)
    full = ROOT / "branding/idac-icon.svg"
    full.write_text(svg(True), encoding="utf-8")
    res = ROOT / "androidApp/src/main/res"
    (res / "drawable").mkdir(parents=True, exist_ok=True)
    (res / "drawable/ic_launcher_foreground.xml").write_text(android_foreground(False), encoding="utf-8")
    (res / "drawable/ic_launcher_monochrome.xml").write_text(android_foreground(True), encoding="utf-8")

    window = ROOT / "desktopApp/src/main/resources/idac-icon.png"
    window.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run([args.resvg, "-w", "512", "-h", "512", str(full), str(window)], check=True)
    for size in ICON_SIZES:
        target = ROOT / f"desktopApp/packaging/icons/hicolor/{size}x{size}/apps/idac-companion.png"
        target.parent.mkdir(parents=True, exist_ok=True)
        subprocess.run([args.resvg, "-w", str(size), "-h", str(size), str(full), str(target)], check=True)
    print("icons written")


if __name__ == "__main__":
    main()
