#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later

"""Original Winamp 2.x skin, XT 5160.

Beige case, pearl and gray keycaps, and a small blue striped badge follow
the Buckle keyboard's materials. Displays are a green-phosphor 5151 well
set into floppy-bay frames. No IBM logo, wordmark, or striped emblem.
Glyphs are original block letters in the 5x6 and 9x13 skin slots, not a ROM dump.
"""

from __future__ import annotations

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import generate_skins as g

ROOT = Path(__file__).resolve().parents[1]

CASE = (216, 208, 188)
CASE_HI = (236, 230, 214)
CASE_LO = (156, 146, 128)
CASE_LINE = (176, 168, 150)
WELL = (42, 42, 40)
WELL_DEEP = (22, 22, 20)
PEARL = (233, 228, 214)
PEARL_HI = (250, 246, 236)
PEARL_LO = (168, 160, 142)
MOD = (169, 163, 150)
MOD_HI = (198, 192, 178)
MOD_LO = (112, 106, 94)
LEGEND = (43, 43, 43)
BADGE = (31, 79, 160)
BADGE_BAR = (214, 226, 242)
LED = (91, 224, 74)
LED_HOT = (198, 255, 170)
LED_OFF = (16, 36, 18)
PHOS = (61, 255, 98)
PHOS_MID = (32, 168, 64)
PHOS_DIM = (18, 72, 32)
SCREEN = (0, 8, 2)
SCAN = (0, 22, 8)
RED = (168, 28, 32)
RED_HI = (214, 64, 58)
PLATE = (198, 190, 170)


def mix(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def grain(x, y):
    n = (x * 13 + y * 29 + (x * y) % 5) % 9
    return n - 4


def fill_case(im, x, y, w, h):
    for yy in range(y, y + h):
        for xx in range(x, x + w):
            if 0 <= xx < im.width and 0 <= yy < im.height:
                d = grain(xx, yy)
                im.putpixel((xx, yy), tuple(max(0, min(255, c + d)) for c in CASE))
        if (yy - y) % 4 == 3:
            for xx in range(x, x + w):
                g.px(im, xx, yy, CASE_LINE)


def keycap(im, x, y, w, h, face, hi, lo, down=False):
    """Sculpted cap with a 1px gap so neighboring caps read as a key well."""
    g.rect(im, x, y, w, h, WELL_DEEP)
    if w < 4 or h < 4:
        return
    body = lo if down else face
    top = lo if down else hi
    bot = hi if down else lo
    g.rect(im, x + 1, y + 1, w - 2, h - 2, body)
    for xx in range(x + 1, x + w - 1):
        g.px(im, xx, y + 1, top)
        g.px(im, xx, y + h - 2, bot)
    for yy in range(y + 1, y + h - 1):
        g.px(im, x + 1, yy, top)
        g.px(im, x + w - 2, yy, bot)
    if h >= 8 and not down:
        g.rect(im, x + 2, y + 2, w - 4, 2, hi)


def badge(im, x, y):
    """Three horizontal bars. Not the eight-stripe IBM mark."""
    g.rect(im, x, y, 13, 8, BADGE)
    g.rect(im, x + 1, y + 1, 11, 1, BADGE_BAR)
    g.rect(im, x + 1, y + 3, 11, 2, BADGE_BAR)
    g.rect(im, x + 1, y + 6, 11, 1, BADGE_BAR)


def lamp(im, x, y, on):
    g.rect(im, x, y, 5, 4, WELL_DEEP)
    g.rect(im, x + 1, y + 1, 3, 2, LED if on else LED_OFF)
    if on:
        g.px(im, x + 2, y + 1, LED_HOT)


def rocker(im, x, y):
    g.rect(im, x, y, 6, 22, (90, 18, 20))
    g.rect(im, x + 1, y + 1, 4, 9, RED_HI)
    g.rect(im, x + 1, y + 11, 4, 9, RED)
    g.rect(im, x + 1, y + 10, 4, 1, (240, 232, 214))


def punch(im, x, y, w, h, scan=True):
    """Black opening. The caller must pass a Winamp text rectangle, not a smaller inset."""
    g.rect(im, x, y, w, h, SCREEN)
    if not scan:
        return
    for yy in range(y, y + h):
        if yy % 2 == 0:
            for xx in range(x, x + w):
                g.px(im, xx, yy, SCAN)


def bezel(im, x, y, w, h, pad, scan=True):
    """Beige frame strictly outside the opening. Latch sits to the right of the hole."""
    ox, oy = x - pad, y - pad
    ow, oh = w + pad * 2, h + pad * 2
    g.rect(im, ox, oy, ow, oh, CASE)
    g.rect(im, ox, oy, ow, 1, CASE_LO)
    g.rect(im, ox, oy + oh - 1, ow, 1, CASE_HI)
    g.rect(im, ox, oy, 1, oh, CASE_LO)
    g.rect(im, ox + ow - 1, oy, 1, oh, CASE_HI)
    punch(im, x, y, w, h, scan)
    latch_x = x + w + 1
    latch_h = min(7, h)
    latch_y = y + max(0, (h - latch_h) // 2)
    if latch_x + 4 < im.width and latch_y + latch_h <= im.height:
        g.rect(im, latch_x, latch_y, 4, latch_h, PEARL)
        g.px(im, latch_x + 1, latch_y + latch_h // 2, LEGEND)


def screen_text(im, s, x, y):
    g.text5(im, s, x, y, PHOS)


def legend(im, s, x, y):
    g.text5(im, s, x, y, LEGEND)


# Original 5x6 block letters. Counters are square, strokes are one pixel.
CGA = {
    "A": ["01110", "10001", "10001", "11111", "10001", "10001"],
    "B": ["11110", "10001", "11110", "10001", "10001", "11110"],
    "C": ["01111", "10000", "10000", "10000", "10000", "01111"],
    "D": ["11110", "10001", "10001", "10001", "10001", "11110"],
    "E": ["11111", "10000", "11110", "10000", "10000", "11111"],
    "F": ["11111", "10000", "11110", "10000", "10000", "10000"],
    "G": ["01111", "10000", "10011", "10001", "10001", "01111"],
    "H": ["10001", "10001", "11111", "10001", "10001", "10001"],
    "I": ["11111", "00100", "00100", "00100", "00100", "11111"],
    "J": ["00111", "00010", "00010", "00010", "10010", "01100"],
    "K": ["10001", "10010", "11100", "10010", "10001", "10001"],
    "L": ["10000", "10000", "10000", "10000", "10000", "11111"],
    "M": ["10001", "11011", "10101", "10001", "10001", "10001"],
    "N": ["10001", "11001", "10101", "10011", "10001", "10001"],
    "O": ["01110", "10001", "10001", "10001", "10001", "01110"],
    "P": ["11110", "10001", "10001", "11110", "10000", "10000"],
    "Q": ["01110", "10001", "10001", "10101", "10010", "01101"],
    "R": ["11110", "10001", "11110", "10010", "10001", "10001"],
    "S": ["01111", "10000", "01110", "00001", "00001", "11110"],
    "T": ["11111", "00100", "00100", "00100", "00100", "00100"],
    "U": ["10001", "10001", "10001", "10001", "10001", "01110"],
    "V": ["10001", "10001", "10001", "10001", "01010", "00100"],
    "W": ["10001", "10001", "10001", "10101", "10101", "01010"],
    "X": ["10001", "01010", "00100", "00100", "01010", "10001"],
    "Y": ["10001", "10001", "01010", "00100", "00100", "00100"],
    "Z": ["11111", "00001", "00010", "00100", "01000", "11111"],
    "0": ["01110", "10011", "10101", "10101", "11001", "01110"],
    "1": ["00100", "01100", "00100", "00100", "00100", "01110"],
    "2": ["01110", "10001", "00010", "00100", "01000", "11111"],
    "3": ["11110", "00001", "01110", "00001", "00001", "11110"],
    "4": ["10010", "10010", "10010", "11111", "00010", "00010"],
    "5": ["11111", "10000", "11110", "00001", "00001", "11110"],
    "6": ["01110", "10000", "11110", "10001", "10001", "01110"],
    "7": ["11111", "00001", "00010", "00100", "01000", "01000"],
    "8": ["01110", "10001", "01110", "10001", "10001", "01110"],
    "9": ["01110", "10001", "10001", "01111", "00001", "01110"],
}


def paint_cga(im, ch, x, y, color):
    rows = CGA.get(ch)
    if rows is None:
        return
    for yy, row in enumerate(rows):
        for xx, bit in enumerate(row):
            if bit == "1":
                g.px(im, x + xx, y + yy, color)


def build_text():
    bg = (0, 0, 1)
    im = g.new(155, 18, bg)
    ink = PHOS

    def row(index, chars):
        for col, ch in enumerate(chars):
            if ch == " ":
                continue
            paint_cga(im, ch, col * 5, index * 6, ink)

    row(0, g.ROW0)
    mapped = []
    for ch in g.ROW1:
        mapped.append("." if ch == "…" else ch)
    row(1, mapped)
    ox = 10 * 5
    for dx in (0, 2, 4):
        g.px(im, ox + dx, 6 + 4, ink)
        g.px(im, ox + dx, 6 + 5, ink)
    # punctuation that is not in CGA uses the shared 5x6 set, still original
    extras = {
        '"': g.FONT['"'],
        "@": g.FONT["@"],
        ".": g.FONT["."],
        ":": g.FONT[":"],
        "(": g.FONT["("],
        ")": g.FONT[")"],
        "-": g.FONT["-"],
        "'": g.FONT["'"],
        "!": g.FONT["!"],
        "_": g.FONT["_"],
        "+": g.FONT["+"],
        "\\": g.FONT["\\"],
        "/": g.FONT["/"],
        "[": g.FONT["["],
        "]": g.FONT["]"],
        "^": g.FONT["^"],
        "&": g.FONT["&"],
        "%": g.FONT["%"],
        ",": g.FONT[","],
        "=": g.FONT["="],
        "$": g.FONT["$"],
        "#": g.FONT["#"],
        "?": g.FONT["?"],
        "*": g.FONT["*"],
    }
    cells = {ch: (0, i) for i, ch in enumerate(g.ROW0)}
    for i, ch in enumerate(g.ROW1):
        cells[ch] = (1, i)
    for i, ch in enumerate(g.ROW2):
        cells[ch] = (2, i)
    for ch, glyph in extras.items():
        if ch not in cells:
            continue
        ry, cx = cells[ch]
        for yy, bits in enumerate(glyph[:6]):
            for xx, bit in enumerate(bits[:5]):
                if bit == "1":
                    g.px(im, cx * 5 + xx, ry * 6 + yy, ink)
    # hats on row 2
    for ch, col in (("Å", 0), ("Ö", 1), ("Ä", 2)):
        paint_cga(im, ch[0] if ch != "Ö" else "O", col * 5, 12, ink)
        g.px(im, col * 5 + 1, 12, ink)
        g.px(im, col * 5 + 2, 12, ink)
        g.px(im, col * 5 + 3, 12, ink)
    return im


BIG = {
    "0": ["0111110", "1100011", "1100011", "1101011", "1110011", "1100011", "1100011", "1100011", "1100011", "1100011", "0111110"],
    "1": ["0001100", "0011100", "0001100", "0001100", "0001100", "0001100", "0001100", "0001100", "0001100", "0001100", "0111110"],
    "2": ["0111110", "1100011", "0000011", "0000110", "0001100", "0011000", "0110000", "1100000", "1100000", "1100000", "1111111"],
    "3": ["0111110", "1100011", "0000011", "0000011", "0011110", "0000011", "0000011", "0000011", "0000011", "1100011", "0111110"],
    "4": ["0000110", "0001110", "0010110", "0100110", "1000110", "1000110", "1111111", "0000110", "0000110", "0000110", "0000110"],
    "5": ["1111111", "1100000", "1100000", "1100000", "1111110", "0000011", "0000011", "0000011", "0000011", "1100011", "0111110"],
    "6": ["0011110", "0110000", "1100000", "1100000", "1111110", "1100011", "1100011", "1100011", "1100011", "1100011", "0111110"],
    "7": ["1111111", "0000011", "0000011", "0000110", "0001100", "0001100", "0011000", "0011000", "0110000", "0110000", "0110000"],
    "8": ["0111110", "1100011", "1100011", "1100011", "0111110", "1100011", "1100011", "1100011", "1100011", "1100011", "0111110"],
    "9": ["0111110", "1100011", "1100011", "1100011", "1100011", "0111111", "0000011", "0000011", "0000110", "0001100", "0111000"],
    "-": ["0000000", "0000000", "0000000", "0000000", "1111111", "1111111", "0000000", "0000000", "0000000", "0000000", "0000000"],
}


def draw_big(im, ch, x, y, color, bg):
    """One 9×13 cell. Ink stays inside the cell and is solid, so a scaled blit stays readable."""
    g.rect(im, x, y, 9, 13, bg)
    rows = BIG.get(ch)
    if rows is None:
        return
    for yy, row in enumerate(rows):
        for xx, bit in enumerate(row[:7]):
            if bit == "1" and yy < 11:
                g.px(im, x + 1 + xx, y + 1 + yy, color)


def build_numbers(extended: bool):
    count = 12 if extended else 10
    im = g.new(9 * count, 13, SCREEN)
    chars = list("0123456789")
    if extended:
        chars += [" ", "-"]
    for i, ch in enumerate(chars):
        if ch == " ":
            g.rect(im, i * 9, 0, 9, 13, SCREEN)
        else:
            draw_big(im, ch, i * 9, 0, PHOS, SCREEN)
    return im


def transport_mark(im, x, y, kind):
    c = LEGEND
    if kind == "prev":
        for i in range(5):
            g.px(im, x + abs(i - 2), y + i, c)
            g.px(im, x + 4 + abs(i - 2), y + i, c)
    elif kind == "next":
        for i in range(5):
            g.px(im, x + 2 - abs(i - 2), y + i, c)
            g.px(im, x + 6 - abs(i - 2), y + i, c)
    elif kind == "play":
        for i in range(5):
            for j in range(i + 1):
                g.px(im, x + j, y + i, c)
                g.px(im, x + j, y + 8 - i, c)
    elif kind == "pause":
        g.rect(im, x, y, 2, 7, c)
        g.rect(im, x + 4, y, 2, 7, c)
    elif kind == "stop":
        g.rect(im, x, y, 6, 6, c)
    elif kind == "eject":
        for i in range(5):
            g.px(im, x + i, y + 4 - i, c)
            g.px(im, x + 8 - i, y + 4 - i, c)
        g.rect(im, x, y + 6, 9, 2, c)


def build_cbuttons():
    im = g.new(136, 36, WELL)
    specs = [
        (0, 23, "prev", 6),
        (23, 23, "play", 8),
        (46, 23, "pause", 8),
        (69, 23, "stop", 8),
        (92, 22, "next", 6),
    ]
    for x, w, kind, ix in specs:
        keycap(im, x, 0, w, 18, PEARL, PEARL_HI, PEARL_LO, False)
        transport_mark(im, x + ix, 6, kind)
        keycap(im, x, 18, w, 18, PEARL, PEARL_HI, PEARL_LO, True)
        transport_mark(im, x + ix, 7, kind)
    keycap(im, 114, 0, 22, 16, MOD, MOD_HI, MOD_LO, False)
    transport_mark(im, 120, 4, "eject")
    keycap(im, 114, 16, 22, 16, MOD, MOD_HI, MOD_LO, True)
    transport_mark(im, 120, 5, "eject")
    return im


def build_titlebar():
    im = g.new(344, 86, CASE)

    def bar(y, active):
        fill_case(im, 27, y, 275, 14)
        for xx in range(27, 302):
            g.px(im, xx, y, CASE_HI if active else CASE_LINE)
            g.px(im, xx, y + 13, CASE_LO)
        badge(im, 36, y + 3)
        g.text5(im, "XT 5160", 54, y + 4, LEGEND if active else CASE_LO)
        for i, on in enumerate((active, active, False)):
            lamp(im, 110 + i * 8, y + 5, on)
        for bx in (244, 254, 264):
            keycap(im, 27 + bx, y + 2, 9, 10, PEARL, PEARL_HI, PEARL_LO, False)

    bar(0, True)
    bar(15, False)
    fill_case(im, 27, 29, 275, 14)
    fill_case(im, 27, 42, 275, 14)
    g.text5(im, "XT 5160", 54, 33, LEGEND)
    g.text5(im, "XT 5160", 54, 46, CASE_LO)
    fill_case(im, 27, 57, 275, 14)
    fill_case(im, 27, 72, 275, 14)
    g.text5(im, "XT 5160", 54, 61, LEGEND)
    g.text5(im, "XT 5160", 54, 76, CASE_LO)

    def win_btn(x, y, kind, down):
        keycap(im, x, y, 9, 9, PEARL, PEARL_HI, PEARL_LO, down)
        if kind == "menu":
            for i in range(3):
                g.rect(im, x + 2, y + 2 + i * 2, 5, 1, LEGEND)
        elif kind == "min":
            g.rect(im, x + 2, y + 6, 5, 1, LEGEND)
        elif kind == "close":
            for i in range(5):
                g.px(im, x + 2 + i, y + 2 + i, LEGEND)
                g.px(im, x + 6 - i, y + 2 + i, LEGEND)
        elif kind == "shade":
            g.rect(im, x + 2, y + 2, 5, 4, LEGEND)
        elif kind == "unshade":
            g.rect(im, x + 2, y + 3, 5, 4, LED)

    win_btn(0, 0, "menu", False)
    win_btn(0, 9, "menu", True)
    win_btn(9, 0, "min", False)
    win_btn(9, 9, "min", True)
    win_btn(18, 0, "close", False)
    win_btn(18, 9, "close", True)
    win_btn(0, 18, "shade", False)
    win_btn(9, 18, "shade", True)
    win_btn(0, 27, "unshade", False)
    win_btn(9, 27, "unshade", True)
    g.rect(im, 0, 36, 17, 7, WELL)
    g.rect(im, 17, 36, 3, 7, LED_OFF)
    g.rect(im, 20, 36, 3, 7, LED)
    g.rect(im, 23, 36, 3, 7, LED_OFF)
    g.rect(im, 304, 0, 8, 43, CASE)
    for ch, yy in (("O", 3), ("A", 11), ("I", 18), ("D", 25), ("V", 33)):
        g.text5(im, ch, 305, yy, LEGEND)
    g.rect(im, 312, 0, 8, 43, WELL)
    for x, y, h in ((304, 47, 8), (312, 55, 7), (320, 62, 7), (328, 69, 8), (336, 77, 7)):
        g.rect(im, x, y, 8, h, LED)
        g.px(im, x + 3, y + 2, LED_HOT)
    return im


def build_main():
    im = g.new(275, 116, CASE)
    fill_case(im, 0, 0, 275, 116)
    g.rect(im, 0, 0, 275, 1, CASE_HI)
    g.rect(im, 0, 115, 275, 1, CASE_LO)
    # Minus at 36,26 (9×13). Digits at 48,60 then 78,90, all y=26. Analyzer 24,43 76×16.
    # Flat black so the digit cells, which use the same black, do not show a seam.
    bezel(im, 24, 26, 77, 34, 2, scan=False)
    # Colon lives in main.bmp, in the gap between the minute pair (ends x=68) and
    # the second pair (starts x=78). Digit blits never cover x=69..77.
    g.rect(im, 72, 30, 2, 2, PHOS)
    g.rect(im, 72, 35, 2, 2, PHOS)
    # Title 111,27 154×6. The lower opening holds kbps 111,43, khz 156,43,
    # stereo 212,41 29×12, and mono 239,41 27×12 (mono's last pixel is x=265).
    bezel(im, 111, 27, 154, 6, 2, scan=True)
    bezel(im, 111, 41, 155, 12, 1, scan=False)
    rocker(im, 2, 20)
    g.rect(im, 8, 64, 260, 44, WELL)
    g.rect(im, 8, 64, 260, 1, WELL_DEEP)
    g.rect(im, 16, 72, 248, 10, WELL_DEEP)
    fill_case(im, 0, 108, 275, 8)
    g.text5(im, "XT 5160", 8, 109, LEGEND)
    g.text5(im, "PERSONAL COMPUTER", 70, 109, CASE_LO)
    return im


def build_playpaus():
    im = g.new(27, 9, SCREEN)
    g.rect(im, 1, 1, 7, 7, LED)
    g.px(im, 3, 2, LED_HOT)
    g.rect(im, 10, 1, 7, 7, PHOS_DIM)
    g.rect(im, 19, 1, 7, 7, LED_OFF)
    return im


# 3×5 letters. Pitch 4 keeps a 1px gap. STEREO at this size is 23px.
TINY = {
    "S": ["111", "100", "111", "001", "111"],
    "T": ["111", "010", "010", "010", "010"],
    "E": ["111", "100", "110", "100", "111"],
    "R": ["110", "101", "110", "101", "101"],
    "O": ["111", "101", "101", "101", "111"],
    "M": ["101", "111", "101", "101", "101"],
    "N": ["110", "101", "101", "101", "101"],
}


def fit_label(im, text, x, y, width, color):
    """Block letters clipped to one mono/stereo cell."""
    pitch = 4
    used = len(text) * pitch - 1
    cursor = x + max(0, (width - used) // 2)
    for ch in text:
        glyph = TINY.get(ch, ["111", "101", "101", "101", "111"])
        for yy, row in enumerate(glyph):
            for xx, bit in enumerate(row):
                dest = cursor + xx
                if bit == "1" and x <= dest < x + width and 0 <= dest < im.width:
                    g.px(im, dest, y + yy, color)
        cursor += pitch


def build_monoster():
    """Active row on top, idle row below.

    Winamp blits stereo at x=212 (29 wide) and mono at x=239 (27 wide), so the
    sprites overlap by two pixels and mono is drawn second. Ink stays out of
    those two columns: stereo uses the first 27px, mono starts two pixels in.
    """
    im = g.new(56, 24, SCREEN)
    fit_label(im, "STEREO", 0, 3, 27, LED)
    fit_label(im, "MONO", 31, 3, 25, LED)
    fit_label(im, "STEREO", 0, 15, 27, PHOS_MID)
    fit_label(im, "MONO", 31, 15, 25, PHOS_MID)
    return im


def build_posbar():
    im = g.new(307, 10, WELL)
    g.rect(im, 0, 0, 248, 10, WELL_DEEP)
    g.rect(im, 2, 4, 244, 2, SCREEN)
    for x in range(4, 244, 8):
        g.rect(im, x, 3, 3, 4, PHOS_DIM)
    keycap(im, 248, 0, 29, 10, PEARL, PEARL_HI, PEARL_LO, False)
    g.rect(im, 260, 3, 5, 4, LED)
    keycap(im, 278, 0, 29, 10, PEARL, PEARL_HI, PEARL_LO, True)
    g.rect(im, 290, 4, 5, 3, LED_HOT)
    return im


def build_volume():
    im = g.new(68, 433, WELL)
    for i in range(28):
        y = i * 15
        g.rect(im, 0, y, 68, 15, WELL)
        g.rect(im, 4, y + 6, 60, 3, WELL_DEEP)
        fw = int(round(56 * (i / 27)))
        if fw:
            g.rect(im, 6, y + 6, fw, 3, LED)
    keycap(im, 15, 422, 14, 11, PEARL, PEARL_HI, PEARL_LO, False)
    keycap(im, 0, 422, 14, 11, PEARL, PEARL_HI, PEARL_LO, True)
    return im


def build_balance():
    im = g.new(48, 433, WELL)
    for i in range(28):
        y = i * 15
        g.rect(im, 9, y, 38, 15, WELL)
        g.rect(im, 11, y + 6, 34, 3, WELL_DEEP)
        spread = int(round(14 * (i / 27)))
        cx = 28
        if spread == 0:
            g.rect(im, cx - 1, y + 5, 2, 5, LED)
        else:
            g.rect(im, cx - spread, y + 6, spread * 2, 3, LED)
    keycap(im, 15, 422, 14, 11, PEARL, PEARL_HI, PEARL_LO, False)
    keycap(im, 0, 422, 14, 11, PEARL, PEARL_HI, PEARL_LO, True)
    return im


def build_shufrep():
    im = g.new(92, 85, WELL)

    def pair(y, down, selected):
        face = MOD
        hi, lo = MOD_HI, MOD_LO
        keycap(im, 0, y, 28, 15, face, hi, lo, down)
        keycap(im, 28, y, 47, 15, face, hi, lo, down)
        ink = LED if selected else LEGEND
        g.text5(im, "REP", 4, y + 4, ink)
        g.text5(im, "SHUF", 36, y + 4, ink)

    for i, (down, selected) in enumerate([(False, False), (True, False), (False, True), (True, True)]):
        pair(i * 15, down, selected)

    def small(x, y, label, selected, down):
        keycap(im, x, y, 23, 12, MOD, MOD_HI, MOD_LO, down)
        g.text5(im, label, x + 6, y + 3, LED if selected else LEGEND)

    small(0, 61, "EQ", False, False)
    small(23, 61, "PL", False, False)
    small(46, 61, "EQ", False, True)
    small(69, 61, "PL", False, True)
    small(0, 73, "EQ", True, False)
    small(23, 73, "PL", True, False)
    small(46, 73, "EQ", True, True)
    small(69, 73, "PL", True, True)
    return im


def build_eqmain():
    im = g.new(275, 315, CASE)
    fill_case(im, 0, 0, 275, 116)
    bezel(im, 86, 17, 113, 19, 2)
    g.rect(im, 14, 40, 246, 64, WELL)
    g.text5(im, "+12", 21, 42, PHOS)
    g.text5(im, "0", 28, 68, PHOS_DIM)
    g.text5(im, "-12", 21, 96, PHOS_DIM)
    labels = ["60", "170", "310", "600", "1K", "3K", "6K", "12K", "14K", "16K"]
    xs = [78, 96, 114, 132, 150, 168, 186, 204, 222, 240]
    for lab, x in zip(labels, xs):
        g.text5(im, lab[:3], x - 2, 106, LEGEND)
    g.text5(im, "PRE", 16, 106, LEGEND)

    def tbar(y, active):
        fill_case(im, 0, y, 275, 14)
        badge(im, 8, y + 3)
        g.text5(im, "EQUALIZER", 26, y + 4, LEGEND if active else CASE_LO)
        for i in range(3):
            lamp(im, 100 + i * 8, y + 5, active and i < 2)

    tbar(134, True)
    tbar(149, False)
    keycap(im, 0, 116, 9, 9, PEARL, PEARL_HI, PEARL_LO, False)
    keycap(im, 0, 125, 9, 9, PEARL, PEARL_HI, PEARL_LO, True)
    for i in range(5):
        g.px(im, 2 + i, 118 + i, LEGEND)
        g.px(im, 6 - i, 118 + i, LEGEND)
        g.px(im, 2 + i, 127 + i, LEGEND)
        g.px(im, 6 - i, 127 + i, LEGEND)

    def on_auto(x, y, w, label, on, down):
        keycap(im, x, y, w, 12, MOD, MOD_HI, MOD_LO, down)
        g.text5(im, label, x + 3, y + 3, LED if on else LEGEND)

    on_auto(10, 119, 26, "ON", False, False)
    on_auto(36, 119, 32, "AUTO", False, False)
    on_auto(69, 119, 26, "ON", True, False)
    on_auto(95, 119, 32, "AUTO", True, False)
    on_auto(128, 119, 26, "ON", False, True)
    on_auto(154, 119, 32, "AUTO", False, True)
    on_auto(187, 119, 26, "ON", True, True)
    on_auto(213, 119, 32, "AUTO", True, True)

    for n in range(28):
        col, row = n % 14, n // 14
        x, y = 13 + col * 15, 164 + row * 65
        g.rect(im, x, y, 14, 63, WELL)
        g.rect(im, x + 5, y + 2, 4, 59, WELL_DEEP)
        fill_h = int(round(55 * (n / 27)))
        if fill_h:
            g.rect(im, x + 6, y + 4 + (55 - fill_h), 2, fill_h, LED)
    keycap(im, 0, 164, 11, 11, PEARL, PEARL_HI, PEARL_LO, False)
    keycap(im, 0, 176, 11, 11, PEARL, PEARL_HI, PEARL_LO, True)
    keycap(im, 224, 164, 44, 12, MOD, MOD_HI, MOD_LO, False)
    keycap(im, 224, 176, 44, 12, MOD, MOD_HI, MOD_LO, True)
    g.text5(im, "PRESET", 230, 167, LEGEND)
    g.text5(im, "PRESET", 230, 179, LEGEND)
    g.rect(im, 0, 294, 113, 19, SCREEN)
    for yy in range(19):
        t = yy / 18
        col = mix(PHOS_DIM, PHOS, t)
        g.px(im, 115, 294 + yy, col)
    for xx in range(113):
        g.px(im, xx, 314, LED)
    return im


def build_eq_ex():
    im = g.new(275, 56, CASE)
    fill_case(im, 0, 0, 275, 14)
    fill_case(im, 0, 15, 275, 14)
    badge(im, 6, 3)
    g.text5(im, "EQUALIZER", 22, 4, LEGEND)
    g.text5(im, "EQUALIZER", 22, 19, CASE_LO)
    for i, on in enumerate((True, True, False)):
        lamp(im, 90 + i * 8, 31, on)
    keycap(im, 1, 38, 9, 9, PEARL, PEARL_HI, PEARL_LO, False)
    keycap(im, 1, 47, 9, 9, PEARL, PEARL_HI, PEARL_LO, True)
    keycap(im, 11, 38, 9, 9, PEARL, PEARL_HI, PEARL_LO, False)
    keycap(im, 11, 47, 9, 9, PEARL, PEARL_HI, PEARL_LO, True)
    g.rect(im, 3, 40, 5, 4, LED)
    g.rect(im, 3, 49, 5, 4, LEGEND)
    for i in range(5):
        g.px(im, 13 + i, 40 + i, LEGEND)
        g.px(im, 17 - i, 40 + i, LEGEND)
        g.px(im, 13 + i, 49 + i, LEGEND)
        g.px(im, 17 - i, 49 + i, LEGEND)
    return im


def menu_btn(im, x, y, label, down):
    keycap(im, x, y, 22, 18, PEARL, PEARL_HI, PEARL_LO, down)
    g.text5(im, label[:4], x + 1, y + 6, LEGEND)


def build_pledit():
    im = g.new(280, 186, CASE)

    def top(x, y, w, active):
        fill_case(im, x, y, w, 20)
        for xx in range(x, x + w):
            g.px(im, xx, y, CASE_HI if active else CASE_LINE)
            g.px(im, xx, y + 19, CASE_LO)

    for active, y in ((True, 0), (False, 21)):
        top(0, y, 25, active)
        badge(im, 4, y + 6)
        top(26, y, 100, active)
        g.text5(im, "XT 5160", 36, y + 7, LEGEND if active else CASE_LO)
        top(127, y, 25, active)
        top(153, y, 25, active)
        keycap(im, 157, y + 4, 9, 9, PEARL, PEARL_HI, PEARL_LO, False)
        keycap(im, 167, y + 4, 9, 9, PEARL, PEARL_HI, PEARL_LO, False)

    g.rect(im, 0, 42, 12, 29, CASE)
    for yy in range(42, 71):
        g.px(im, 0, yy, CASE_HI)
        g.px(im, 2, yy, CASE_LINE)
    g.rect(im, 31, 42, 20, 29, CASE)
    g.rect(im, 36, 44, 8, 25, WELL)
    keycap(im, 52, 53, 8, 18, PEARL, PEARL_HI, PEARL_LO, False)
    keycap(im, 61, 53, 8, 18, MOD, MOD_HI, MOD_LO, False)
    keycap(im, 52, 42, 9, 9, PEARL, PEARL_HI, PEARL_LO, True)
    keycap(im, 62, 42, 9, 9, PEARL, PEARL_HI, PEARL_LO, True)

    fill_case(im, 0, 72, 125, 38)
    for lab, x in (("ADD", 14), ("REM", 43), ("SEL", 72), ("MISC", 100)):
        g.text5(im, lab, x, 96, LEGEND)
    fill_case(im, 179, 0, 25, 38)
    fill_case(im, 126, 72, 150, 38)
    # Total time is drawn at x=w-144, y=h-26, five characters wide. On a 275-wide
    # list that is local (5, 12) inside this corner. The pocket matches that slot.
    punch(im, 126 + 5, 72 + 12, 27, 6)
    g.text5(im, "LIST", 230, 96, LEGEND)

    items = {
        0: [("URL", 111), ("DIR", 130), ("FILE", 149)],
        54: [("ALL", 111), ("CROP", 130), ("SEL", 149), ("MISC", 168)],
        104: [("INV", 111), ("NONE", 130), ("ALL", 149)],
        154: [("SORT", 111), ("INFO", 130), ("OPTS", 149)],
        204: [("NEW", 111), ("SAVE", 130), ("LOAD", 149)],
    }
    for x0, rows in items.items():
        for label, y in rows:
            menu_btn(im, x0, y, label, False)
            menu_btn(im, x0 + 23, y, label, True)
    return im


def viscolor():
    colors = [SCREEN, WELL]
    for i in range(16):
        colors.append(mix(PHOS_DIM, PHOS, i / 15))
    colors.append(PHOS)
    colors.append(PHOS_MID)
    colors.append(PEARL)
    colors.append(CASE_LO)
    colors.append(CASE_HI)
    colors.append(LED_HOT)
    assert len(colors) == 24
    lines = ["// XT 5160 green phosphor. Original palette.\n"]
    lines += [f"{c[0]},{c[1]},{c[2]}\n" for c in colors]
    return "".join(lines)


def pledit_txt():
    return (
        "[Text]\n"
        "Normal=#3DFF62\n"
        "Current=#E8FFE8\n"
        "NormalBG=#000800\n"
        "SelectedBG=#0C3A16\n"
        "Font=XT\n"
        "mbFG=#2B2B2B\n"
        "mbBG=#E9E4D6\n"
    )


def readme():
    return (
        "XT 5160\n"
        "Original pixel art in the classic skin layout.\n"
        "Beige case, pearl keycaps, and a three-bar blue badge.\n"
        "Green phosphor displays sit in floppy-bay frames.\n"
        "Not affiliated with any computer manufacturer.\n"
        "No manufacturer logo or wordmark is used.\n"
        "You can copy this file freely with Ampinator.\n"
    )


def build_files():
    images = {
        "main.bmp": build_main(),
        "titlebar.bmp": build_titlebar(),
        "cbuttons.bmp": build_cbuttons(),
        "posbar.bmp": build_posbar(),
        "numbers.bmp": build_numbers(False),
        "nums_ex.bmp": build_numbers(True),
        "playpaus.bmp": build_playpaus(),
        "monoster.bmp": build_monoster(),
        "text.bmp": build_text(),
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
    files["readme.txt"] = readme().encode("ascii")
    return files


def main():
    files = build_files()
    note = files["readme.txt"].decode("ascii").upper()
    if "IBM" in note:
        raise SystemExit("readme must not name the manufacturer")
    targets = [
        ROOT / "app/src/main/assets/skins/xt-5160.wsz",
        ROOT / "skin-format/src/test/resources/skins/xt-5160.wsz",
        ROOT / "artifacts/xt-5160.wsz",
        Path("/opt/cursor/artifacts/xt-5160.wsz"),
    ]
    for path in targets:
        g.write_zip(path, files)
        print(path, path.stat().st_size)


if __name__ == "__main__":
    main()
