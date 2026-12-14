#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later

"""Original Winamp 2.x skin, PDP-11/70 style.

The front-panel photo is a palette and shape reference only. Nothing is
traced from it. No DEC or Digital logos, and no "Digital" wordmark.
"""

from __future__ import annotations

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import generate_skins as g

ROOT = Path(__file__).resolve().parents[1]

# Smoked charcoal panel, beige chassis, magenta / red / dark-red paddles.
PANEL = (22, 18, 20)
PANEL_2 = (34, 28, 30)
SLOT = (8, 6, 8)
BEIGE = (214, 206, 188)
BEIGE_HI = (238, 232, 216)
BEIGE_LO = (148, 138, 120)
INK = (42, 36, 34)
MAGENTA = (214, 42, 148)
RED = (214, 36, 40)
DARK_RED = (132, 18, 32)
LED = (255, 52, 48)
LED_HOT = (255, 168, 196)
LED_OFF = (48, 10, 14)
LABEL = (236, 232, 226)
AMBER = (255, 176, 72)
WHITE = (255, 244, 236)


def mix(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def clamp(c):
    return tuple(max(0, min(255, int(v))) for v in c)


def shade(c, f):
    return clamp(tuple(v * f for v in c))


def paddle(im, x, y, w, h, color, down=False, lit=False):
    """A front-panel paddle. Resting caps have a light top lip; pressed caps flip that lip to the bottom."""
    g.rect(im, x, y, w, h, SLOT)
    if w < 3 or h < 3:
        return
    body = shade(color, 0.5) if down else color
    hi = shade(color, 1.45)
    lo = shade(color, 0.32)
    g.rect(im, x + 1, y + 1, w - 2, h - 2, body)
    top = y + 1
    bot = y + h - 2
    for xx in range(x + 1, x + w - 1):
        g.px(im, xx, top, lo if down else hi)
        g.px(im, xx, bot, hi if down else lo)
    for yy in range(y + 1, y + h - 1):
        g.px(im, x + 1, yy, lo if down else hi)
        g.px(im, x + w - 2, yy, hi if down else lo)
    if lit and w >= 8 and h >= 6:
        g.rect(im, x + w - 4, y + 2, 2, 2, LED_HOT)


def transport_icon(im, x, y, kind, color):
    """5px-tall marks that stay inside a paddle cap."""
    if kind == "prev":
        for i in range(5):
            g.px(im, x + abs(i - 2), y + i, color)
            g.px(im, x + 3 + abs(i - 2), y + i, color)
    elif kind == "next":
        for i in range(5):
            g.px(im, x + 2 - abs(i - 2), y + i, color)
            g.px(im, x + 5 - abs(i - 2), y + i, color)
    elif kind == "play":
        for i in range(5):
            span = i + 1 if i < 3 else 5 - i
            for xx in range(span):
                g.px(im, x + xx, y + i, color)
    elif kind == "pause":
        g.rect(im, x, y, 2, 5, color)
        g.rect(im, x + 4, y, 2, 5, color)
    elif kind == "stop":
        g.rect(im, x, y, 5, 5, color)
    elif kind == "eject":
        for i in range(3):
            for xx in range(2 - i, 3 + i):
                g.px(im, x + xx, y + i, color)
        g.rect(im, x, y + 4, 5, 1, color)


def led_digit(im, x, y, ch):
    bg = (6, 2, 4)
    ghost = g.new(9, 13, bg)
    g.draw_led(ghost, 0, 0, "8", LED_OFF, bg)
    g.draw_led(im, x, y, ch if ch else " ", LED, bg)
    for yy in range(13):
        for xx in range(9):
            if im.getpixel((x + xx, y + yy)) == bg and ghost.getpixel((xx, yy)) == LED_OFF:
                im.putpixel((x + xx, y + yy), LED_OFF)
    if ch not in (" ", "", "-"):
        g.px(im, x + 2, y + 1, LED_HOT)


def lamp_row(im, x, y, w, h, count, lit_count, on, off):
    if count <= 0 or w < 4 or h < 3:
        return
    gap = 1
    cell = max(2, (w - 2) // count)
    for i in range(count):
        color = on if i < lit_count else off
        cx = x + 1 + i * cell
        g.rect(im, cx, y + 1, max(1, cell - gap), h - 2, color)
        if i < lit_count:
            g.px(im, cx, y + 1, LED_HOT)


def build_numbers(extended: bool):
    w = 108 if extended else 99
    im = g.new(w, 13, (6, 2, 4))
    for i, ch in enumerate("0123456789"):
        led_digit(im, i * 9, 0, ch)
    if extended:
        led_digit(im, 90, 0, " ")
        led_digit(im, 99, 0, "-")
    return im


def build_playpaus():
    im = g.new(48, 9, PANEL)
    g.icon_play(im, 1, 0, LED)
    g.icon_pause(im, 10, 0, MAGENTA)
    g.icon_stop(im, 19, 0, DARK_RED)
    g.rect(im, 39, 1, 2, 7, LED)
    return im


def build_monoster():
    im = g.new(56, 24, PANEL)
    # Lit row is y=0, dim row is y=12. Each cell is 12px tall.
    def row(y, on):
        ink = LED if on else LED_OFF
        g.rect(im, 1, y + 3, 4, 5, ink)
        g.rect(im, 30, y + 3, 4, 5, MAGENTA if on else LED_OFF)
        if on:
            g.px(im, 2, y + 4, LED_HOT)
            g.px(im, 31, y + 4, LED_HOT)
        g.text5(im, "STER", 6, y + 3, LABEL if on else (90, 70, 74))
        g.text5(im, "MON", 35, y + 3, LABEL if on else (90, 70, 74))

    row(0, True)
    row(12, False)
    return im


def build_cbuttons():
    im = g.new(136, 36, PANEL)
    specs = [
        (0, 23, MAGENTA, "prev"),
        (23, 23, MAGENTA, "play"),
        (46, 23, RED, "pause"),
        (69, 23, RED, "stop"),
        (92, 23, DARK_RED, "next"),
    ]
    for x, w, color, kind in specs:
        paddle(im, x, 0, w, 18, color, down=False)
        transport_icon(im, x + (w - 7) // 2, 6, kind, INK)
        pressed_w = 22 if x == 92 else w
        paddle(im, x, 18, pressed_w, 18, color, down=True)
        transport_icon(im, x + (pressed_w - 7) // 2, 25, kind, LABEL)
    paddle(im, 114, 0, 22, 16, DARK_RED, down=False)
    transport_icon(im, 114 + 8, 5, "eject", INK)
    paddle(im, 114, 16, 22, 16, DARK_RED, down=True)
    transport_icon(im, 114 + 8, 22, "eject", LABEL)
    return im


def build_posbar():
    """One static track. The moving thumb is the bright lamp cluster; the row behind it stays dim."""
    im = g.new(307, 10, (4, 1, 3))
    g.rect(im, 0, 0, 248, 10, (4, 1, 3))
    for i in range(31):
        x = 2 + i * 8
        if x + 5 > 246:
            break
        g.rect(im, x, 2, 5, 6, LED_OFF)
        g.px(im, x + 1, 3, (72, 14, 18))
    for base, hot in ((248, LED), (278, LED_HOT)):
        g.rect(im, base, 0, 29, 10, (4, 1, 3))
        for i in range(3):
            x = base + 2 + i * 9
            g.rect(im, x, 2, 6, 6, hot)
            g.px(im, x + 1, 3, WHITE)
            g.px(im, x + 2, 3, WHITE)
    return im


def build_volume():
    im = g.new(68, 433, PANEL)
    for i in range(28):
        g.rect(im, 0, i * 15, 68, 15, PANEL_2)
        lamp_row(im, 2, i * 15 + 2, 64, 11, 12, int(round(12 * i / 27)), LED, LED_OFF)
    paddle(im, 15, 422, 14, 11, MAGENTA, down=False)
    paddle(im, 0, 422, 14, 11, MAGENTA, down=True)
    return im


def build_balance():
    im = g.new(48, 433, PANEL)
    for i in range(28):
        y = i * 15
        g.rect(im, 9, y, 38, 15, PANEL_2)
        spread = int(round(8 * (i / 27)))
        # 9 lamps across the 38px well, center lamp always, then pairs outward
        count = 9
        lit = 1 + spread * 2
        lit = min(count, lit)
        # light the center outward: mark lamps whose distance from center <= spread
        cell = 4
        origin = 11
        for n in range(count):
            dist = abs(n - 4)
            color = MAGENTA if dist <= spread else LED_OFF
            g.rect(im, origin + n * cell, y + 4, 3, 7, color)
    paddle(im, 15, 422, 14, 11, RED, down=False)
    paddle(im, 0, 422, 14, 11, RED, down=True)
    return im


def build_shufrep():
    im = g.new(92, 85, PANEL)

    def row(y, down, lit):
        paddle(im, 0, y, 28, 15, MAGENTA, down=down, lit=lit)
        paddle(im, 28, y, 47, 15, DARK_RED, down=down, lit=lit)
        g.text5(im, "REP", 6, y + 4, INK if not down else LABEL)
        g.text5(im, "SHUF", 40, y + 4, INK if not down else LABEL)

    for i, (down, lit) in enumerate([(False, False), (True, False), (False, True), (True, True)]):
        row(i * 15, down, lit)

    def small(x, y, label, color, down, lit):
        paddle(im, x, y, 23, 12, color, down=down, lit=lit)
        g.text5(im, label, x + 6, y + 3, INK if not down else LABEL)

    # EQ red, PL magenta. Rows y=61 rest, y=73 selected. x=46/69 are pressed.
    small(0, 61, "EQ", RED, False, False)
    small(23, 61, "PL", MAGENTA, False, False)
    small(46, 61, "EQ", RED, True, False)
    small(69, 61, "PL", MAGENTA, True, False)
    small(0, 73, "EQ", RED, False, True)
    small(23, 73, "PL", MAGENTA, False, True)
    small(46, 73, "EQ", RED, True, True)
    small(69, 73, "PL", MAGENTA, True, True)
    return im


def build_titlebar():
    im = g.new(344, 86, PANEL)

    def chassis(y, active):
        g.rect(im, 27, y, 275, 14, BEIGE if active else shade(BEIGE, 0.86))
        for xx in range(27, 302):
            g.px(im, xx, y, BEIGE_HI if active else BEIGE)
            g.px(im, xx, y + 13, BEIGE_LO)
        g.text5(im, "11/70", 27 + 18, y + 4, INK)

    chassis(0, True)
    chassis(15, False)
    g.rect(im, 27, 29, 275, 14, BEIGE)
    g.rect(im, 27, 42, 275, 14, shade(BEIGE, 0.8))
    g.text5(im, "11/70", 40, 33, INK)
    g.text5(im, "11/70", 40, 46, shade(INK, 1.4))
    # No brand mark. These strips are just a darker chassis.
    g.rect(im, 27, 57, 275, 14, shade(BEIGE, 0.7))
    g.rect(im, 27, 72, 275, 14, shade(BEIGE, 0.55))

    def key(x, y, kind, down):
        face = shade(BEIGE, 0.75) if down else BEIGE
        g.bevel(im, x, y, 9, 9, face, BEIGE_LO if down else BEIGE_HI, BEIGE_HI if down else BEIGE_LO)
        ink = INK
        if kind == "menu":
            for i in range(3):
                g.rect(im, x + 2, y + 2 + i * 2, 5, 1, ink)
        elif kind == "min":
            g.rect(im, x + 2, y + 6, 5, 1, ink)
        elif kind == "close":
            for i in range(5):
                g.px(im, x + 2 + i, y + 2 + i, RED)
                g.px(im, x + 6 - i, y + 2 + i, RED)
        elif kind == "shade":
            g.rect(im, x + 2, y + 2, 5, 4, ink)
        elif kind == "unshade":
            g.rect(im, x + 2, y + 3, 5, 4, LED)

    key(0, 0, "menu", False)
    key(0, 9, "menu", True)
    key(9, 0, "min", False)
    key(9, 9, "min", True)
    key(18, 0, "close", False)
    key(18, 9, "close", True)
    key(0, 18, "shade", False)
    key(9, 18, "shade", True)
    key(0, 27, "unshade", False)
    key(9, 27, "unshade", True)
    g.well(im, 0, 36, 17, 7, SLOT, BEIGE_LO, BEIGE_HI)
    g.rect(im, 17, 36, 3, 7, LED)
    g.rect(im, 20, 36, 3, 7, MAGENTA)
    g.rect(im, 23, 36, 3, 7, DARK_RED)

    # Plain lamp strip. The old vertical OAIDV letters fought the 8px column.
    g.rect(im, 304, 0, 8, 43, SLOT)
    g.rect(im, 312, 0, 8, 43, (14, 10, 12))
    for yy in range(4, 40, 6):
        g.rect(im, 306, yy, 4, 3, LED_OFF)
    marks = [(304, 47, 8), (312, 55, 7), (320, 62, 7), (328, 69, 8), (336, 77, 7)]
    for x, y, h in marks:
        g.rect(im, x, y, 8, h, MAGENTA)
        g.rect(im, x + 2, y + 2, 4, max(2, h - 4), LED_HOT)
    return im


def build_main():
    im = g.new(275, 116, PANEL)
    # Beige chassis lip. The title sprite covers the top 14px.
    for i in range(2):
        for xx in range(i, 275 - i):
            g.px(im, xx, 116 - 1 - i, BEIGE_LO if i == 0 else BEIGE)
        for yy in range(14, 116 - i):
            g.px(im, i, yy, BEIGE)
            g.px(im, 274 - i, yy, BEIGE_LO)
    g.rect(im, 6, 20, 100, 36, PANEL_2)
    g.well(im, 22, 22, 80, 18, (6, 2, 4), LED_OFF, SLOT)
    for dx in (0, 1):
        g.px(im, 74 + dx, 30, LED)
        g.px(im, 74 + dx, 34, LED)
    # Address-lamp well. Off leaves this grid visible.
    g.well(im, 23, 42, 78, 18, (4, 1, 3), LED_OFF, SLOT)
    for x in range(26, 98, 4):
        for y in range(45, 58, 4):
            g.rect(im, x, y, 2, 2, LED_OFF)
    g.well(im, 108, 22, 160, 16, (6, 4, 6), SLOT, PANEL)
    # Legends sit above the digits. The player paints 320 and 44 on y=43.
    g.text5(im, "KBPS", 111, 36, LABEL)
    g.text5(im, "KHZ", 156, 36, LABEL)
    g.well(im, 107, 57, 68, 13, SLOT, LED_OFF, PANEL)
    g.well(im, 177, 57, 38, 13, SLOT, LED_OFF, PANEL)
    g.text5(im, "DATA", 16, 64, LABEL)
    g.text5(im, "ADDR", 46, 64, LABEL)
    g.well(im, 16, 72, 248, 10, SLOT, LED_OFF, PANEL)
    g.rect(im, 8, 86, 260, 26, PANEL_2)
    for xx in range(8, 268):
        g.px(im, xx, 86, (60, 44, 48))
    # Six-pixel row between the seek lamps (end at y=81) and the switches (y=88).
    for lab, x in (("PREV", 17), ("PLAY", 40), ("PAUS", 63), ("STOP", 86), ("NEXT", 109), ("EJCT", 137)):
        g.text5(im, lab, x, 82, LABEL)
    return im


def switch_cap(im, x, y, w, h, color, pressed=False):
    """Tall paddle: beveled face, light lip, and a dark hinge slot through the middle."""
    if w < 3 or h < 5:
        return
    body = shade(color, 0.58) if pressed else color
    hi = shade(color, 1.55)
    lo = shade(color, 0.28)
    g.rect(im, x, y, w, h, body)
    hinge = y + h // 2 - 1
    g.rect(im, x + 1, hinge, w - 2, 2, SLOT)
    for xx in range(x, x + w):
        g.px(im, xx, y, lo if pressed else hi)
        g.px(im, xx, y + h - 1, hi if pressed else lo)
    for yy in range(y, y + h):
        g.px(im, x, yy, lo if pressed else hi)
        g.px(im, x + w - 1, yy, hi if pressed else lo)
    if not pressed:
        g.px(im, x + 2, y + 2, shade(color, 1.7))
        if w > 5:
            g.px(im, x + 3, y + 2, shade(color, 1.7))


def led_column(im, x, y, amount):
    """Switch slot with one paddle whose height matches the separate thumb."""
    g.rect(im, x, y, 14, 63, (16, 12, 14))
    g.rect(im, x + 1, y + 1, 12, 61, SLOT)
    for yy in range(y + 2, y + 61, 4):
        g.px(im, x + 1, yy, (48, 32, 36))
        g.px(im, x + 12, yy, (8, 4, 6))
    thumb_top = int(round((1 - amount) * 51))
    if amount > 0.66:
        color = MAGENTA
    elif amount > 0.33:
        color = RED
    else:
        color = DARK_RED
    ph = 26
    py = max(1, min(63 - ph - 1, thumb_top - 4))
    switch_cap(im, x + 2, y + py, 10, ph, color, pressed=False)


def build_eqmain():
    im = g.new(275, 315, PANEL)
    for i in range(2):
        for xx in range(i, 275 - i):
            g.px(im, xx, 115 - i, BEIGE_LO)
        for yy in range(14, 116):
            g.px(im, i, yy, BEIGE)
            g.px(im, 274 - i, yy, BEIGE_LO)
    g.well(im, 86, 17, 113, 19, (4, 1, 3), LED_OFF, SLOT)
    g.rect(im, 12, 34, 252, 74, PANEL_2)
    g.text5(im, "+12", 44, 40, LABEL)
    g.text5(im, "0", 52, 66, LABEL)
    g.text5(im, "-12", 44, 96, LABEL)
    g.text5(im, "PRE", 14, 106, LABEL)
    for lab, x in zip(["60", "170", "310", "600", "1K", "3K", "6K", "12K", "14K", "16K"], [78, 96, 114, 132, 150, 168, 186, 204, 222, 240]):
        g.text5(im, lab[:3], x, 106, LABEL)

    def tbar(y, active):
        g.rect(im, 0, y, 275, 14, BEIGE if active else shade(BEIGE, 0.86))
        for xx in range(275):
            g.px(im, xx, y, BEIGE_HI if active else BEIGE)
            g.px(im, xx, y + 13, BEIGE_LO)
        g.text5(im, "LEVELS", 16, y + 4, INK)

    tbar(134, True)
    tbar(149, False)
    g.bevel(im, 0, 116, 9, 9, BEIGE, BEIGE_HI, BEIGE_LO)
    g.bevel(im, 0, 125, 9, 9, shade(BEIGE, 0.8), BEIGE_LO, BEIGE_HI)
    for i in range(5):
        g.px(im, 2 + i, 118 + i, RED)
        g.px(im, 6 - i, 118 + i, RED)
        g.px(im, 2 + i, 127 + i, INK)
        g.px(im, 6 - i, 127 + i, INK)

    def on_auto(x, y, w, label, color, down, lit):
        paddle(im, x, y, w, 12, color, down=down, lit=lit)
        g.text5(im, label, x + (w - len(label) * 5) // 2, y + 3, INK if not down else LABEL)

    on_auto(10, 119, 26, "ON", RED, False, False)
    on_auto(36, 119, 32, "AUTO", MAGENTA, False, False)
    on_auto(69, 119, 26, "ON", RED, False, True)
    on_auto(95, 119, 32, "AUTO", MAGENTA, False, True)
    on_auto(128, 119, 26, "ON", RED, True, False)
    on_auto(154, 119, 32, "AUTO", MAGENTA, True, False)
    on_auto(187, 119, 26, "ON", RED, True, True)
    on_auto(213, 119, 32, "AUTO", MAGENTA, True, True)

    for n in range(28):
        col, row = n % 14, n // 14
        led_column(im, 13 + col * 15, 164 + row * 65, n / 27)
    switch_cap(im, 0, 164, 11, 11, RED, pressed=False)
    switch_cap(im, 0, 176, 11, 11, RED, pressed=True)
    # Color groups under each column, clear of the graph: magenta, red, then dark red.
    groups = [MAGENTA, MAGENTA, MAGENTA, MAGENTA, RED, RED, RED, RED, DARK_RED, DARK_RED, DARK_RED]
    for color, sx in zip(groups, [21, 78, 96, 114, 132, 150, 168, 186, 204, 222, 240]):
        g.rect(im, sx, 102, 14, 2, color)
    paddle(im, 224, 164, 44, 12, DARK_RED, down=False)
    paddle(im, 224, 176, 44, 12, DARK_RED, down=True)
    g.text5(im, "PRESET", 230, 167, LABEL)
    g.text5(im, "PRESET", 230, 179, INK)
    g.rect(im, 0, 294, 113, 19, (4, 1, 3))
    for yy in range(19):
        t = yy / 18
        g.px(im, 115, 294 + yy, mix(LED_HOT, DARK_RED, t))
    for xx in range(113):
        g.px(im, xx, 314, MAGENTA)
    return im


def build_eq_ex():
    im = g.new(275, 56, PANEL)
    g.rect(im, 0, 0, 275, 14, BEIGE)
    g.rect(im, 0, 15, 275, 14, shade(BEIGE, 0.86))
    g.text5(im, "LEVELS", 8, 4, INK)
    g.text5(im, "LEVELS", 8, 19, shade(INK, 1.3))
    for i, color in enumerate((LED, MAGENTA, RED, DARK_RED, LED, MAGENTA)):
        g.rect(im, 1 + i * 3, 30, 2, 7, color)
    g.bevel(im, 1, 38, 9, 9, BEIGE, BEIGE_HI, BEIGE_LO)
    g.bevel(im, 1, 47, 9, 9, shade(BEIGE, 0.8), BEIGE_LO, BEIGE_HI)
    g.rect(im, 3, 40, 5, 4, LED)
    g.rect(im, 3, 49, 5, 4, INK)
    g.bevel(im, 11, 38, 9, 9, BEIGE, BEIGE_HI, BEIGE_LO)
    g.bevel(im, 11, 47, 9, 9, shade(BEIGE, 0.8), BEIGE_LO, BEIGE_HI)
    for i in range(5):
        g.px(im, 13 + i, 40 + i, RED)
        g.px(im, 17 - i, 40 + i, RED)
        g.px(im, 13 + i, 49 + i, INK)
        g.px(im, 17 - i, 49 + i, INK)
    return im


def build_pledit():
    im = g.new(280, 186, (0, 0, 0))

    def top(x, y, w, active):
        g.rect(im, x, y, w, 20, BEIGE if active else shade(BEIGE, 0.86))
        for xx in range(x, x + w):
            g.px(im, xx, y, BEIGE_HI if active else BEIGE)
            g.px(im, xx, y + 19, BEIGE_LO)
        g.px(im, x, y, BEIGE_HI)

    for active, y in ((True, 0), (False, 21)):
        top(0, y, 25, active)
        top(26, y, 100, active)
        g.text5(im, "LIST", 26 + 34, y + 7, INK)
        top(127, y, 25, active)
        top(153, y, 25, active)
        g.bevel(im, 157, y + 3, 9, 9, shade(BEIGE, 0.8), BEIGE_HI, BEIGE_LO)
        g.bevel(im, 167, y + 3, 9, 9, shade(BEIGE, 0.8), BEIGE_HI, BEIGE_LO)
        g.rect(im, 159, y + 5, 5, 4, INK)
        for i in range(5):
            g.px(im, 169 + i, y + 5 + i, RED)
            g.px(im, 173 - i, y + 5 + i, RED)

    g.rect(im, 0, 42, 12, 29, (0, 0, 0))
    for yy in range(42, 71):
        g.px(im, 0, yy, BEIGE)
        g.px(im, 1, yy, BEIGE_LO)
    g.rect(im, 31, 42, 20, 29, (0, 0, 0))
    g.rect(im, 36, 44, 8, 25, SLOT)
    for yy in range(46, 67, 4):
        g.rect(im, 38, yy, 4, 2, LED_OFF)
    paddle(im, 52, 53, 8, 18, RED, down=False)
    paddle(im, 61, 53, 8, 18, RED, down=True)
    g.bevel(im, 52, 42, 9, 9, BEIGE, BEIGE_HI, BEIGE_LO)
    g.bevel(im, 62, 42, 9, 9, BEIGE, BEIGE_HI, BEIGE_LO)
    for i in range(5):
        g.px(im, 54 + i, 44 + i, RED)
        g.px(im, 58 - i, 44 + i, RED)
    g.rect(im, 64, 44, 5, 4, INK)

    def bottom(x, y, w):
        g.rect(im, x, y, w, 38, PANEL_2)
        for xx in range(x, x + w):
            g.px(im, xx, y, BEIGE)
            g.px(im, xx, y + 37, BEIGE_LO)

    bottom(0, 72, 125)
    colors = [MAGENTA, RED, DARK_RED, MAGENTA]
    for (lab, lx), color in zip((("ADD", 12), ("REM", 41), ("SEL", 70), ("MISC", 98)), colors):
        paddle(im, lx, 76, 22, 12, color, down=False)
        g.text5(im, lab, lx + (22 - len(lab) * 5) // 2, 96, LABEL)
    bottom(179, 0, 25)
    bottom(126, 72, 150)
    paddle(im, 230, 76, 22, 12, RED, down=False)
    g.text5(im, "LIST", 231, 96, LABEL)
    for i in range(3):
        g.px(im, 262 + i, 76 + (2 - i), LABEL)
        g.px(im, 266 - i, 76 + (2 - i), LABEL)
        g.px(im, 262 + i, 84 + i, LABEL)
        g.px(im, 266 - i, 84 + i, LABEL)

    items = {
        0: [("URL", 111), ("DIR", 130), ("FILE", 149)],
        54: [("ALL", 111), ("CROP", 130), ("SEL", 149), ("MISC", 168)],
        104: [("INV", 111), ("NONE", 130), ("ALL", 149)],
        154: [("SORT", 111), ("INFO", 130), ("OPTS", 149)],
        204: [("NEW", 111), ("SAVE", 130), ("LOAD", 149)],
    }
    palette = [MAGENTA, RED, DARK_RED, MAGENTA]
    for x0, rows in items.items():
        for n, (label, y) in enumerate(rows):
            color = palette[n % 4]
            paddle(im, x0, y, 22, 18, color, down=False)
            paddle(im, x0 + 23, y, 22, 18, color, down=True)
            g.text5(im, label[:4], x0 + 1, y + 6, INK)
            g.text5(im, label[:4], x0 + 24, y + 6, LABEL)
    return im


def viscolor() -> str:
    colors = [(4, 1, 3), (36, 8, 14)]
    for i in range(16):
        t = i / 15
        # Index 2 is the top of a full bar: hot magenta. Index 17 is the bottom: dark red.
        colors.append(mix(LED_HOT, DARK_RED, t))
    colors.extend(
        [
            (255, 80, 190),
            (255, 120, 170),
            (214, 42, 148),
            (160, 24, 70),
            (90, 16, 36),
            (255, 236, 244),
        ]
    )
    assert len(colors) == 24
    lines = ["// LED lamp colors for the spectrum. Original palette."]
    lines += [f"{c[0]},{c[1]},{c[2]}" for c in colors]
    return "\n".join(lines) + "\n"


def pledit_txt() -> str:
    return (
        "[Text]\n"
        "Normal=#FF6A32\n"
        "Current=#FFD8A4\n"
        "NormalBG=#000000\n"
        "SelectedBG=#C41428\n"
        "Font=Panel\n"
        "mbFG=#F4EDE4\n"
        "mbBG=#1A1214\n"
    )


def skin_note() -> str:
    return (
        "PDP-11/70 style\n"
        "Original pixel art in the classic skin layout.\n"
        "Inspired by the look of a 1970s minicomputer front panel.\n"
        "Not affiliated with Digital Equipment Corporation.\n"
        "No Digital or DEC logos are included.\n"
    )


def build_files() -> dict[str, bytes]:
    images = {
        "main.bmp": build_main(),
        "titlebar.bmp": build_titlebar(),
        "cbuttons.bmp": build_cbuttons(),
        "posbar.bmp": build_posbar(),
        "numbers.bmp": build_numbers(False),
        "nums_ex.bmp": build_numbers(True),
        "playpaus.bmp": build_playpaus(),
        "monoster.bmp": build_monoster(),
        "text.bmp": g.build_text(
            g.Palette(
                text=AMBER,
            )
        ),
        "volume.bmp": build_volume(),
        "balance.bmp": build_balance(),
        "shufrep.bmp": build_shufrep(),
        "eqmain.bmp": build_eqmain(),
        "eq_ex.bmp": build_eq_ex(),
        "pledit.bmp": build_pledit(),
    }
    files = {name: g.bmp_bytes(im) for name, im in images.items()}
    files["pledit.txt"] = pledit_txt().encode("ascii")
    files["viscolor.txt"] = viscolor().encode("ascii")
    files["region.txt"] = g.region_txt().encode("ascii")
    files["readme.txt"] = skin_note().encode("ascii")
    return files


def main() -> None:
    files = build_files()
    targets = [
        ROOT / "skin-format/src/test/resources/skins/pdp11-70.wsz",
        ROOT / "artifacts/pdp11-70.wsz",
        Path("/opt/cursor/artifacts/pdp11-70.wsz"),
    ]
    for target in targets:
        g.write_zip(target, files)
        print(target, target.stat().st_size)


if __name__ == "__main__":
    main()
