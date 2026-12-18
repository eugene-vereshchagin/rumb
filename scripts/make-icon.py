#!/usr/bin/env python3
"""Значок приложения — роза ветров (SVG). Пишет app-desktop/src/main/resources/icon/app.svg
и, если есть rsvg-convert, app.png (512 px, для пакетов)."""
import math, os, shutil, subprocess

C = 128  # центр, viewBox 256

def point(angle, length, half, light, dark):
    """Луч розы: два треугольника (светлая и тёмная половины) — объём, как у компаса."""
    a = math.radians(angle)
    dx, dy = math.sin(a), -math.cos(a)          # направление луча (0° — север, вверх)
    px, py = math.cos(a), math.sin(a)           # поперёк
    tip = (C + dx * length, C + dy * length)
    l = (C - px * half, C - py * half)
    r = (C + px * half, C + py * half)
    f = lambda p: f"{p[0]:.2f},{p[1]:.2f}"
    return (f'<path d="M{C},{C} L{f(tip)} L{f(l)} Z" fill="{light}"/>'
            f'<path d="M{C},{C} L{f(tip)} L{f(r)} Z" fill="{dark}"/>')

parts = [
    '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256">',
    '<circle cx="128" cy="128" r="122" fill="#F6F3EC" stroke="#24313F" stroke-width="6"/>',
    '<circle cx="128" cy="128" r="104" fill="none" stroke="#24313F" stroke-opacity="0.25" stroke-width="2"/>',
]
# деления: 32, через одно длиннее
for i in range(32):
    a = math.radians(i * 360 / 32)
    r1, r2 = (106, 118) if i % 2 == 0 else (110, 116)
    parts.append(f'<line x1="{C + math.sin(a) * r1:.2f}" y1="{C - math.cos(a) * r1:.2f}" '
                 f'x2="{C + math.sin(a) * r2:.2f}" y2="{C - math.cos(a) * r2:.2f}" '
                 f'stroke="#24313F" stroke-width="{3 if i % 4 == 0 else 1.6}" stroke-linecap="round"/>')
# промежуточные стороны (СВ, ЮВ, ЮЗ, СЗ) — ниже главных
for ang in (45, 135, 225, 315):
    parts.append(point(ang, 72, 15, "#A9B7C6", "#7A8DA1"))
# главные: север — красный, остальные — синие (цвет своего места на карте)
for ang in (90, 180, 270):
    parts.append(point(ang, 100, 22, "#5B8DEF", "#2F6FE4"))
parts.append(point(0, 100, 22, "#F0683A", "#D84315"))
parts += [
    '<circle cx="128" cy="128" r="11" fill="#F6F3EC" stroke="#24313F" stroke-width="4"/>',
    '</svg>',
]
out = os.path.join(os.path.dirname(__file__), "..", "app-desktop", "src", "main", "resources", "icon")
svg = os.path.join(out, "app.svg")
open(svg, "w").write("\n".join(parts) + "\n")
print("svg:", os.path.normpath(svg))
if shutil.which("rsvg-convert"):
    png = os.path.join(out, "app.png")
    subprocess.run(["rsvg-convert", "-w", "512", "-h", "512", svg, "-o", png], check=True)
    print("png:", os.path.normpath(png))
elif shutil.which("convert"):
    png = os.path.join(out, "app.png")
    subprocess.run(["convert", "-background", "none", "-density", "384", svg, "-resize", "512x512", png], check=True)
    print("png:", os.path.normpath(png))
