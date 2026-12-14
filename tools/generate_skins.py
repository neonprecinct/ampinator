#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later

"""Author original classic skins. No Nullsoft artwork.

Ampinator Mine (green phosphor on charcoal) is the previous default, kept for
people who already had it selected. The current Ampinator default is the rack
skin in phosphor.wsz. This script must not overwrite that file.
Ember (amber on brown-black) is a second complete skin for tests and the library.
Two quirk fixtures exercise the parser: nested/odd case, and malformed files.
"""

from __future__ import annotations

import io
import struct
import zipfile
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]

# 5x6 font. Rows match the classic text.bmp cell map.
FONT: dict[str, list[str]] = {}


def _g(chars: str, rows: list[str]) -> None:
    for ch, pattern in zip(chars, rows):
        FONT[ch] = pattern.split("/")


_g(
    "ABCDEFGHIJKLMNOPQRSTUVWXYZ",
    [
        "01110/10001/10001/11111/10001/10001",
        "11110/10001/11110/10001/10001/11110",
        "01110/10001/10000/10000/10001/01110",
        "11110/10001/10001/10001/10001/11110",
        "11111/10000/11110/10000/10000/11111",
        "11111/10000/11110/10000/10000/10000",
        "01111/10000/10011/10001/10001/01110",
        "10001/10001/11111/10001/10001/10001",
        "11111/00100/00100/00100/00100/11111",
        "00111/00010/00010/00010/10010/01100",
        "10001/10010/11100/10010/10001/10001",
        "10000/10000/10000/10000/10000/11111",
        "10001/11011/10101/10001/10001/10001",
        "10001/11001/10101/10011/10001/10001",
        "01110/10001/10001/10001/10001/01110",
        "11110/10001/10001/11110/10000/10000",
        "01110/10001/10001/10101/10010/01101",
        "11110/10001/10001/11110/10010/10001",
        "01111/10000/01110/00001/00001/11110",
        "11111/00100/00100/00100/00100/00100",
        "10001/10001/10001/10001/10001/01110",
        "10001/10001/10001/10001/01010/00100",
        "10001/10001/10001/10101/10101/01010",
        "10001/01010/00100/00100/01010/10001",
        "10001/10001/01010/00100/00100/00100",
        "11111/00010/00100/01000/10000/11111",
    ],
)
_g('"', ["01010/01010/01010/00000/00000/00000"])
_g("@", ["01110/10001/10111/10101/10000/01110"])
_g("0123456789", [
    "01110/10001/10011/10101/11001/01110",
    "00100/01100/00100/00100/00100/01110",
    "01110/10001/00010/00100/01000/11111",
    "11110/00001/01110/00001/00001/11110",
    "10010/10010/10010/11111/00010/00010",
    "11111/10000/11110/00001/00001/11110",
    "01110/10000/11110/10001/10001/01110",
    "11111/00001/00010/00100/01000/01000",
    "01110/10001/01110/10001/10001/01110",
    "01110/10001/10001/01111/00001/01110",
])
_g(".", ["00000/00000/00000/00000/01100/01100"])
_g(":", ["00000/01100/01100/00000/01100/01100"])
_g("(", ["00010/00100/01000/01000/00100/00010"])
_g(")", ["01000/00100/00010/00010/00100/01000"])
_g("-", ["00000/00000/11111/00000/00000/00000"])
_g("'", ["00100/00100/01000/00000/00000/00000"])
_g("!", ["00100/00100/00100/00100/00000/00100"])
_g("_", ["00000/00000/00000/00000/00000/11111"])
_g("+", ["00000/00100/00100/11111/00100/00100"])
_g("\\", ["10000/01000/01000/00100/00010/00001"])
_g("/", ["00001/00010/00100/00100/01000/10000"])
_g("[", ["01110/01000/01000/01000/01000/01110"])
_g("]", ["01110/00010/00010/00010/00010/01110"])
_g("^", ["00100/01010/10001/00000/00000/00000"])
_g("&", ["01000/10100/01000/10100/10010/01101"])
_g("%", ["11001/11010/00100/01011/10011/00000"])
_g(",", ["00000/00000/00000/00100/00100/01000"])
_g("=", ["00000/11111/00000/11111/00000/00000"])
_g("$", ["01111/10100/01110/00101/11110/00100"])
_g("#", ["01010/11111/01010/11111/01010/01010"])
_g("?", ["01110/10001/00010/00100/00000/00100"])
_g("*", ["00000/10101/01110/11111/01110/10101"])
# Row-2 letters. Drawn as the base letter; a hat is added while painting.
FONT["Å"] = FONT["A"]
FONT["Ö"] = FONT["O"]
FONT["Ä"] = FONT["A"]

ROW0 = list("ABCDEFGHIJKLMNOPQRSTUVWXYZ\"@")
# columns 28 and 29 empty, 30 is space
ROW1 = list("0123456789") + ["…", ".", ":", "(", ")", "-", "'", "!", "_", "+", "\\", "/", "[", "]", "^", "&", "%", ",", "=", "$", "#"]
ROW2 = ["Å", "Ö", "Ä", "?", "*"]


def new(w: int, h: int, color: tuple[int, int, int]) -> Image.Image:
    return Image.new("RGB", (w, h), color)


def px(im: Image.Image, x: int, y: int, c: tuple[int, int, int]) -> None:
    if 0 <= x < im.width and 0 <= y < im.height:
        im.putpixel((x, y), c)


def rect(im: Image.Image, x: int, y: int, w: int, h: int, c: tuple[int, int, int]) -> None:
    ImageDraw.Draw(im).rectangle([x, y, x + w - 1, y + h - 1], fill=c)


def bevel(im, x, y, w, h, face, hi, lo, rim=1):
    rect(im, x, y, w, h, face)
    for i in range(rim):
        for xx in range(x + i, x + w - i):
            px(im, xx, y + i, hi)
            px(im, xx, y + h - 1 - i, lo)
        for yy in range(y + i, y + h - i):
            px(im, x + i, yy, hi)
            px(im, x + w - 1 - i, yy, lo)


def well(im, x, y, w, h, face, hi, lo):
    rect(im, x, y, w, h, face)
    for xx in range(x, x + w):
        px(im, xx, y, lo)
        px(im, xx, y + h - 1, hi)
    for yy in range(y, y + h):
        px(im, x, yy, lo)
        px(im, x + w - 1, yy, hi)


def text(im, s, x, y, color, scale=1):
    for ch in s:
        glyph = FONT.get(ch.upper(), FONT.get(ch))
        if ch == " ":
            x += 6 * scale
            continue
        if glyph is None:
            x += 6 * scale
            continue
        for yy, row in enumerate(glyph):
            for xx, bit in enumerate(row):
                if bit == "1":
                    for sy in range(scale):
                        for sx in range(scale):
                            px(im, x + xx * scale + sx, y + yy * scale + sy, color)
        if ch in "ÅÄÖ":
            px(im, x + 2 * scale, y, color)
        x += 6 * scale
    return x


def text5(im, s, x, y, color):
    """Pack glyphs at the 5px text.bmp pitch (no extra gap)."""
    for ch in s:
        glyph = FONT.get(ch.upper(), FONT.get(ch))
        if ch == " ":
            x += 5
            continue
        if glyph is None:
            x += 5
            continue
        for yy, row in enumerate(glyph[:6]):
            for xx, bit in enumerate(row[:5]):
                if bit == "1":
                    px(im, x + xx, y + yy, color)
        x += 5
    return x


def icon_prev(im, x, y, c):
    rect(im, x, y, 2, 7, c)
    for i in range(6):
        px(im, x + 3 + i, y + i, c)
        px(im, x + 3 + i, y + 6 - i, c)
        px(im, x + 8 + i, y + i, c)
        px(im, x + 8 + i, y + 6 - i, c)


def icon_next(im, x, y, c):
    for i in range(6):
        px(im, x + i, y + 5 - i, c)
        px(im, x + i, y + 1 + i, c)
        px(im, x + 5 + i, y + 5 - i, c)
        px(im, x + 5 + i, y + 1 + i, c)
    rect(im, x + 11, y, 2, 7, c)


def icon_play(im, x, y, c):
    for i in range(9):
        for j in range(i + 1):
            # triangle pointing right, 9 tall
            pass
    for row in range(9):
        half = row if row < 5 else 8 - row
        for col in range(half + 2):
            px(im, x + col, y + row, c)


def icon_pause(im, x, y, c):
    rect(im, x, y, 3, 9, c)
    rect(im, x + 5, y, 3, 9, c)


def icon_stop(im, x, y, c):
    rect(im, x, y, 8, 8, c)


def icon_eject(im, x, y, c):
    for row in range(5):
        for col in range(row, 9 - row):
            px(im, x + col, y + row, c)
    rect(im, x, y + 6, 9, 2, c)


SEGMENTS = {
    "0": "abcdef",
    "1": "bc",
    "2": "abged",
    "3": "abgcd",
    "4": "fgbc",
    "5": "afgcd",
    "6": "afgcde",
    "7": "abc",
    "8": "abcdefg",
    "9": "abcdfg",
    "-": "g",
    " ": "",
}


def draw_led(im, x, y, ch, color, bg):
    rect(im, x, y, 9, 13, bg)
    segs = SEGMENTS.get(ch, "")
    # box interior 7x11 at +1,+1
    def hbar(yy):
        for xx in range(2, 7):
            px(im, x + xx, y + yy, color)
            px(im, x + xx, y + yy + 1, color)

    def vbar(xx, y0, y1):
        for yy in range(y0, y1):
            px(im, x + xx, y + yy, color)
            px(im, x + xx + 1, y + yy, color)

    if "a" in segs:
        hbar(1)
    if "g" in segs:
        hbar(6)
    if "d" in segs:
        hbar(10)
    if "f" in segs:
        vbar(1, 2, 6)
    if "b" in segs:
        vbar(6, 2, 6)
    if "e" in segs:
        vbar(1, 8, 12)
    if "c" in segs:
        vbar(6, 8, 12)


def button(im, x, y, w, h, face, hi, lo, pressed=False):
    if pressed:
        bevel(im, x, y, w, h, tuple(max(0, c - 18) for c in face), lo, hi)
    else:
        bevel(im, x, y, w, h, face, hi, lo)


def hframe(im, x, y, w, h, amount, fg, bg, groove):
    """Horizontal fill frame. amount is 0..1."""
    rect(im, x, y, w, h, bg)
    rect(im, x, y + h // 2 - 1, w, 3, groove)
    fw = int(round((w - 4) * amount))
    if fw > 0:
        rect(im, x + 2, y + 3, fw, h - 6, fg)


def vslider_frame(im, x, y, amount, fg, bg, groove, hi):
    """14x63 vertical slider. amount 0 empty (bottom) .. 1 full."""
    rect(im, x, y, 14, 63, bg)
    rect(im, x + 5, y + 2, 4, 59, groove)
    fill_h = int(round(55 * amount))
    if fill_h > 0:
        rect(im, x + 6, y + 4 + (55 - fill_h), 2, fill_h, fg)
    # tick
    px(im, x + 4, y + 31, hi)
    px(im, x + 9, y + 31, hi)


def thumb(im, x, y, w, h, face, hi, lo, mark):
    bevel(im, x, y, w, h, face, hi, lo)
    rect(im, x + w // 2 - 1, y + 2, 2, h - 4, mark)


class Palette:
    def __init__(self, **k):
        self.__dict__.update(k)


PHOSPHOR = Palette(
    bg=(16, 18, 24),
    bg2=(28, 32, 42),
    face=(36, 42, 54),
    hi=(120, 150, 170),
    lo=(6, 7, 10),
    groove=(8, 10, 14),
    accent=(80, 255, 160),
    accent_dim=(18, 90, 58),
    led=(255, 186, 64),
    led_bg=(10, 12, 16),
    text=(186, 255, 214),
    text_dim=(70, 120, 96),
    danger=(255, 96, 78),
    white=(236, 244, 240),
    vis_bg=(4, 6, 8),
    title="AMPINATOR MINE",
    pl_bg=(7, 8, 10),
    normal=(93, 255, 154),
    current=(255, 255, 255),
    selected=(22, 51, 34),
    menu_fg=(215, 255, 230),
    menu_bg=(18, 22, 28),
)

EMBER = Palette(
    bg=(26, 14, 12),
    bg2=(48, 26, 18),
    face=(62, 34, 24),
    hi=(190, 120, 70),
    lo=(10, 5, 4),
    groove=(14, 8, 6),
    accent=(255, 150, 64),
    accent_dim=(120, 48, 16),
    led=(255, 220, 160),
    led_bg=(16, 8, 6),
    text=(255, 214, 170),
    text_dim=(140, 90, 60),
    danger=(255, 80, 64),
    white=(255, 236, 220),
    vis_bg=(12, 6, 4),
    title="EMBER",
    pl_bg=(12, 6, 5),
    normal=(255, 170, 80),
    current=(255, 244, 220),
    selected=(72, 32, 16),
    menu_fg=(255, 226, 200),
    menu_bg=(32, 16, 12),
)


def build_text(p: Palette) -> Image.Image:
    bg = (1, 2, 3)
    im = new(155, 18, bg)
    ink = p.text

    def paint_row(row, chars, hats=()):
        for col, ch in enumerate(chars):
            glyph = FONT.get(ch)
            if glyph is None:
                continue
            ox, oy = col * 5, row * 6
            for yy, bits in enumerate(glyph):
                for xx, bit in enumerate(bits[:5]):
                    if bit == "1" and yy < 6:
                        px(im, ox + xx, oy + yy, ink)
            if ch in hats:
                px(im, ox + 1, oy, ink)
                px(im, ox + 2, oy, ink)
                px(im, ox + 3, oy, ink)

    paint_row(0, ROW0)
    # space at column 30 is empty background, which is correct
    paint_row(1, ["." if ch == "…" else ch for ch in ROW1])
    # ellipsis: three dots in cell (1,10)
    ox = 10 * 5
    for dx in (0, 2, 4):
        px(im, ox + dx, 1 * 6 + 5, ink)
        px(im, ox + dx, 1 * 6 + 4, ink)
    paint_row(2, ROW2, hats={"Å", "Ä", "Ö"})
    return im


def build_numbers(p: Palette, extended: bool) -> Image.Image:
    w = 108 if extended else 99
    im = new(w, 13, p.led_bg)
    glyphs = "0123456789"
    for i, ch in enumerate(glyphs):
        draw_led(im, i * 9, 0, ch, p.led, p.led_bg)
    if extended:
        draw_led(im, 90, 0, " ", p.led, p.led_bg)
        draw_led(im, 99, 0, "-", p.led, p.led_bg)
    return im


def build_playpaus(p: Palette) -> Image.Image:
    im = new(48, 9, p.bg)
    icon_play(im, 0, 0, p.accent)
    icon_pause(im, 10, 0, p.led)
    icon_stop(im, 19, 0, p.danger)
    rect(im, 39, 1, 2, 7, p.accent)
    return im


def build_monoster(p: Palette) -> Image.Image:
    im = new(56, 24, p.bg)
    # lit row
    text5(im, "STEREO", 1, 3, p.accent)
    text5(im, "MONO", 30, 3, p.accent)
    # dim row
    text5(im, "STEREO", 1, 15, p.text_dim)
    text5(im, "MONO", 30, 15, p.text_dim)
    return im


def build_cbuttons(p: Palette) -> Image.Image:
    im = new(136, 36, p.bg)
    specs = [
        (0, 23, icon_prev, 4),
        (23, 23, icon_play, 7),
        (46, 23, icon_pause, 8),
        (69, 23, icon_stop, 7),
        (92, 23, icon_next, 4),
    ]
    for x, w, icon, ix in specs:
        button(im, x, 0, w, 18, p.face, p.hi, p.lo, False)
        icon(im, x + ix, 5, p.accent)
        button(im, x, 18, w if x != 92 else 22, 18, p.face, p.hi, p.lo, True)
        icon(im, x + ix, 6, p.white)
    button(im, 114, 0, 22, 16, p.face, p.hi, p.lo, False)
    icon_eject(im, 120, 4, p.led)
    button(im, 114, 16, 22, 16, p.face, p.hi, p.lo, True)
    icon_eject(im, 120, 5, p.white)
    return im


def build_posbar(p: Palette) -> Image.Image:
    im = new(307, 10, p.bg)
    well(im, 0, 0, 248, 10, p.groove, p.lo, p.hi)
    rect(im, 2, 4, 244, 2, p.bg2)
    thumb(im, 248, 0, 29, 10, p.face, p.hi, p.lo, p.accent)
    thumb(im, 278, 0, 29, 10, p.accent_dim, p.accent, p.lo, p.white)
    return im


def build_volume(p: Palette) -> Image.Image:
    im = new(68, 433, p.bg)
    for i in range(28):
        hframe(im, 0, i * 15, 68, 15, i / 27, p.accent, p.bg2, p.groove)
    thumb(im, 15, 422, 14, 11, p.face, p.hi, p.lo, p.accent)
    thumb(im, 0, 422, 14, 11, p.accent_dim, p.accent, p.lo, p.white)
    return im


def build_balance(p: Palette) -> Image.Image:
    im = new(48, 433, p.bg)
    for i in range(28):
        y = i * 15
        rect(im, 9, y, 38, 15, p.bg2)
        rect(im, 11, y + 6, 34, 3, p.groove)
        spread = int(round(16 * (i / 27)))
        cx = 9 + 19
        if spread == 0:
            rect(im, cx - 1, y + 4, 2, 7, p.accent)
        else:
            rect(im, cx - spread, y + 5, spread * 2, 5, p.accent)
    thumb(im, 15, 422, 14, 11, p.face, p.hi, p.lo, p.accent)
    thumb(im, 0, 422, 14, 11, p.accent_dim, p.accent, p.lo, p.white)
    return im


def build_shufrep(p: Palette) -> Image.Image:
    im = new(92, 85, p.bg)
    labels_rep = "REP"
    labels_shuf = "SHUF"

    def pair_row(y, pressed, selected):
        face = p.accent_dim if selected else p.face
        ink = p.white if selected else p.accent
        button(im, 0, y, 28, 15, face, p.hi, p.lo, pressed)
        button(im, 28, y, 47, 15, face, p.hi, p.lo, pressed)
        text5(im, labels_rep, 4, y + 4, ink)
        text5(im, labels_shuf, 36, y + 4, ink)

    for i, (pressed, selected) in enumerate([(False, False), (True, False), (False, True), (True, True)]):
        pair_row(i * 15, pressed, selected)

    def small(x, y, label, selected, pressed):
        face = p.accent_dim if selected else p.face
        ink = p.white if selected else p.text
        button(im, x, y, 23, 12, face, p.hi, p.lo, pressed)
        text5(im, label, x + 6, y + 3, ink)

    # EQ at x=0 and x=46, PL at x=23 and x=69, rows y=61 and y=73
    small(0, 61, "EQ", False, False)
    small(23, 61, "PL", False, False)
    small(46, 61, "EQ", False, True)
    small(69, 61, "PL", False, True)
    small(0, 73, "EQ", True, False)
    small(23, 73, "PL", True, False)
    small(46, 73, "EQ", True, True)
    small(69, 73, "PL", True, True)
    return im


def build_titlebar(p: Palette) -> Image.Image:
    im = new(344, 86, p.bg)

    def bar(y, active, word):
        rect(im, 27, y, 275, 14, p.bg2 if not active else p.face)
        for xx in range(27, 302):
            px(im, xx, y, p.accent if active else p.hi)
            px(im, xx, y + 13, p.lo)
        text5(im, word, 27 + 16, y + 4, p.accent if active else p.text_dim)
        # window buttons drawn into the bar art as well
        for bx, glyph in ((244, "—"), (254, "S"), (264, "X")):
            bevel(im, 27 + bx, y + 3, 9, 9, p.face, p.hi, p.lo)
        # minus
        rect(im, 27 + 246, y + 7, 5, 1, p.text)
        # shade square
        rect(im, 27 + 256, y + 5, 5, 4, p.text)
        # close
        for i in range(5):
            px(im, 27 + 266 + i, y + 5 + i, p.danger)
            px(im, 27 + 270 - i, y + 5 + i, p.danger)

    bar(0, True, p.title)
    bar(15, False, p.title)
    # shade backgrounds
    rect(im, 27, 29, 275, 14, p.face)
    rect(im, 27, 42, 275, 14, p.bg2)
    text5(im, p.title, 40, 33, p.white)
    text5(im, p.title, 40, 46, p.text_dim)
    # easter-egg bars are just a second label, original, not a llama
    rect(im, 27, 57, 275, 14, p.accent_dim)
    rect(im, 27, 72, 275, 14, tuple(c // 2 for c in p.accent_dim))
    text5(im, "SIGNAL", 40, 61, p.white)
    text5(im, "SIGNAL", 40, 76, p.text)

    def win_btn(x, y, kind, down):
        bevel(im, x, y, 9, 9, p.face, p.hi if not down else p.lo, p.lo if not down else p.hi)
        if kind == "menu":
            for i in range(3):
                rect(im, x + 2, y + 2 + i * 2, 5, 1, p.text)
        elif kind == "min":
            rect(im, x + 2, y + 6, 5, 1, p.text)
        elif kind == "close":
            for i in range(5):
                px(im, x + 2 + i, y + 2 + i, p.danger)
                px(im, x + 6 - i, y + 2 + i, p.danger)
        elif kind == "shade":
            rect(im, x + 2, y + 2, 5, 4, p.text)
        elif kind == "unshade":
            rect(im, x + 2, y + 3, 5, 4, p.accent)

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
    # shade position background + thumbs
    well(im, 0, 36, 17, 7, p.groove, p.lo, p.hi)
    rect(im, 17, 36, 3, 7, p.accent)
    rect(im, 20, 36, 3, 7, p.accent)
    rect(im, 23, 36, 3, 7, p.accent)
    # clutter bar background
    rect(im, 304, 0, 8, 43, p.bg2)
    rect(im, 312, 0, 8, 43, p.groove)
    letters = [(304, 47, 8, "O"), (312, 55, 7, "A"), (320, 62, 7, "I"), (328, 69, 8, "D"), (336, 77, 7, "V")]
    for x, y, h, ch in letters:
        rect(im, x, y, 8, h, p.accent_dim)
        px(im, x + 3, y + 2, p.white)
    return im


def build_main(p: Palette) -> Image.Image:
    im = new(275, 116, p.bg)
    bevel(im, 0, 0, 275, 116, p.bg, p.hi, p.lo)
    # title strip placeholder
    rect(im, 1, 1, 273, 14, p.bg2)
    # status cluster
    well(im, 22, 22, 80, 18, p.led_bg, p.lo, p.hi)
    # colon between time digits (digits land at 48, 60, 78, 90)
    px(im, 74, 30, p.led)
    px(im, 74, 34, p.led)
    px(im, 75, 30, p.led)
    px(im, 75, 34, p.led)
    # visualizer well
    well(im, 23, 42, 78, 18, p.vis_bg, p.lo, p.hi)
    for x in range(24, 100, 2):
        for y in range(44, 58, 2):
            px(im, x, y, p.bg2)
    # marquee well
    well(im, 108, 22, 160, 16, (6, 8, 10), p.lo, p.hi)
    # labels that classic skins paint into the background
    text5(im, "KBPS", 128, 43, p.text_dim)
    text5(im, "KHZ", 168, 43, p.text_dim)
    # slider wells
    well(im, 107, 57, 68, 13, p.bg2, p.lo, p.hi)
    well(im, 177, 57, 38, 13, p.bg2, p.lo, p.hi)
    # position well
    well(im, 16, 72, 248, 10, p.groove, p.lo, p.hi)
    # clutter bar letters (O options, A shade, I info, D scale, V vis)
    well(im, 9, 21, 10, 46, p.bg2, p.lo, p.hi)
    for ch, yy in (("O", 25), ("A", 33), ("I", 40), ("D", 47), ("V", 55)):
        text5(im, ch, 11, yy, p.text_dim)
    # transport shelf
    rect(im, 8, 86, 258, 24, p.bg2)
    for xx in range(8, 266):
        px(im, xx, 86, p.lo)
    return im


def build_eqmain(p: Palette) -> Image.Image:
    im = new(275, 315, p.bg)
    bevel(im, 0, 0, 275, 116, p.bg, p.hi, p.lo)
    rect(im, 1, 1, 273, 14, p.bg2)
    text5(im, "EQUALIZER", 24, 4, p.text_dim)
    # graph well
    well(im, 86, 17, 113, 19, p.vis_bg, p.lo, p.hi)
    # slider shelf
    rect(im, 14, 36, 250, 68, p.bg2)
    # db markers
    text5(im, "+12", 45, 34, p.text_dim)
    text5(im, "0", 52, 62, p.text_dim)
    text5(im, "-12", 45, 96, p.text_dim)
    labels = ["60", "170", "310", "600", "1K", "3K", "6K", "12K", "14K", "16K"]
    xs = [78, 96, 114, 132, 150, 168, 186, 204, 222, 240]
    for lab, x in zip(labels, xs):
        text5(im, lab[:3], x - 2, 106, p.text_dim)
    text5(im, "PRE", 16, 106, p.text_dim)

    # title bars
    def tbar(y, active):
        rect(im, 0, y, 275, 14, p.face if active else p.bg2)
        for xx in range(275):
            px(im, xx, y, p.accent if active else p.hi)
            px(im, xx, y + 13, p.lo)
        text5(im, "EQUALIZER", 20, y + 4, p.white if active else p.text_dim)

    tbar(134, True)
    tbar(149, False)
    # close buttons
    bevel(im, 0, 116, 9, 9, p.face, p.hi, p.lo)
    bevel(im, 0, 125, 9, 9, p.face, p.lo, p.hi)
    for i in range(5):
        px(im, 2 + i, 118 + i, p.danger)
        px(im, 6 - i, 118 + i, p.danger)
        px(im, 2 + i, 127 + i, p.white)
        px(im, 6 - i, 127 + i, p.white)

    def on_auto(x, y, w, label, on, down):
        face = p.accent_dim if on else p.face
        button(im, x, y, w, 12, face, p.hi, p.lo, down)
        text5(im, label, x + 4, y + 3, p.white if on else p.text)

    # y=119 row
    on_auto(10, 119, 26, "ON", False, False)
    on_auto(36, 119, 32, "AUTO", False, False)
    on_auto(69, 119, 26, "ON", True, False)
    on_auto(95, 119, 32, "AUTO", True, False)
    on_auto(128, 119, 26, "ON", False, True)
    on_auto(154, 119, 32, "AUTO", False, True)
    on_auto(187, 119, 26, "ON", True, True)
    on_auto(213, 119, 32, "AUTO", True, True)

    # 28 slider frames at x=13,y=164 cells of 15x65
    for n in range(28):
        col, row = n % 14, n // 14
        vslider_frame(im, 13 + col * 15, 164 + row * 65, n / 27, p.accent, p.bg, p.groove, p.hi)
    # thumbs
    thumb(im, 0, 164, 11, 11, p.face, p.hi, p.lo, p.accent)
    thumb(im, 0, 176, 11, 11, p.accent_dim, p.accent, p.lo, p.white)
    # presets
    button(im, 224, 164, 44, 12, p.face, p.hi, p.lo, False)
    button(im, 224, 176, 44, 12, p.face, p.hi, p.lo, True)
    text5(im, "PRESET", 228, 167, p.text)
    text5(im, "PRESET", 228, 179, p.white)
    # graph bg + color column + preamp line
    rect(im, 0, 294, 113, 19, p.vis_bg)
    for yy in range(19):
        t = yy / 18
        col = (
            int(p.accent_dim[0] * (1 - t) + p.accent[0] * t),
            int(p.accent_dim[1] * (1 - t) + p.accent[1] * t),
            int(p.accent_dim[2] * (1 - t) + p.accent[2] * t),
        )
        px(im, 115, 294 + yy, col)
    for xx in range(113):
        px(im, xx, 314, p.accent)
    return im


def build_eq_ex(p: Palette) -> Image.Image:
    im = new(275, 56, p.bg)
    rect(im, 0, 0, 275, 14, p.face)
    rect(im, 0, 15, 275, 14, p.bg2)
    text5(im, "EQUALIZER", 8, 4, p.white)
    text5(im, "EQUALIZER", 8, 19, p.text_dim)
    for y in (30,):
        rect(im, 1, y, 3, 7, p.accent)
        rect(im, 4, y, 3, 7, p.accent_dim)
        rect(im, 7, y, 3, 7, p.groove)
        rect(im, 11, y, 3, 7, p.led)
        rect(im, 14, y, 3, 7, p.accent)
        rect(im, 17, y, 3, 7, p.groove)
    bevel(im, 1, 38, 9, 9, p.face, p.hi, p.lo)
    bevel(im, 1, 47, 9, 9, p.face, p.lo, p.hi)
    rect(im, 3, 40, 5, 4, p.accent)
    rect(im, 3, 49, 5, 4, p.white)
    bevel(im, 11, 38, 9, 9, p.face, p.hi, p.lo)
    bevel(im, 11, 47, 9, 9, p.face, p.lo, p.hi)
    for i in range(5):
        px(im, 13 + i, 40 + i, p.danger)
        px(im, 17 - i, 40 + i, p.danger)
        px(im, 13 + i, 49 + i, p.white)
        px(im, 17 - i, 49 + i, p.white)
    return im


def menu_btn(im, x, y, label, down, p: Palette):
    button(im, x, y, 22, 18, p.face, p.hi, p.lo, down)
    # up to 4 chars
    text5(im, label[:4], x + 1, y + 6, p.white if down else p.text)


def build_pledit(p: Palette) -> Image.Image:
    im = new(280, 186, (0, 0, 0))

    def top_piece(x, y, w, active):
        rect(im, x, y, w, 20, p.face if active else p.bg2)
        for xx in range(x, x + w):
            px(im, xx, y, p.accent if active else p.hi)
            px(im, xx, y + 19, p.lo)
        for yy in range(y, y + 20):
            px(im, x, yy, p.hi if active else p.lo)

    for active, y in ((True, 0), (False, 21)):
        top_piece(0, y, 25, active)
        top_piece(26, y, 100, active)
        text5(im, "PLAYLIST", 26 + 20, y + 7, p.white if active else p.text)
        top_piece(127, y, 25, active)
        top_piece(153, y, 25, active)
        # shade + close inside the right corner
        bevel(im, 153 + 4, y + 3, 9, 9, p.bg, p.hi, p.lo)
        bevel(im, 153 + 14, y + 3, 9, 9, p.bg, p.hi, p.lo)
        rect(im, 153 + 6, y + 5, 5, 4, p.text)
        for i in range(5):
            px(im, 153 + 16 + i, y + 5 + i, p.danger)
            px(im, 153 + 20 - i, y + 5 + i, p.danger)

    # left edge tile
    rect(im, 0, 42, 12, 29, p.pl_bg)
    for yy in range(42, 71):
        px(im, 0, yy, p.hi)
        px(im, 1, yy, p.lo)
        px(im, 2, yy, p.bg2)
    # right edge / scroll track
    rect(im, 31, 42, 20, 29, p.pl_bg)
    for yy in range(42, 71):
        px(im, 50, yy, p.lo)
    rect(im, 36, 44, 8, 25, p.groove)
    # scroll thumbs
    bevel(im, 52, 53, 8, 18, p.face, p.hi, p.lo)
    bevel(im, 61, 53, 8, 18, p.accent_dim, p.accent, p.lo)
    # close/shade pressed sprites
    bevel(im, 52, 42, 9, 9, p.accent_dim, p.accent, p.lo)
    for i in range(5):
        px(im, 54 + i, 44 + i, p.white)
        px(im, 58 - i, 44 + i, p.white)
    bevel(im, 62, 42, 9, 9, p.accent_dim, p.accent, p.lo)
    rect(im, 64, 44, 5, 4, p.white)

    # bottom left
    rect(im, 0, 72, 125, 38, p.bg2)
    for xx in range(125):
        px(im, xx, 72, p.hi)
        px(im, xx, 109, p.lo)
    for yy in range(72, 110):
        px(im, 0, yy, p.hi)
    for lab, x in (("ADD", 14), ("REM", 43), ("SEL", 72), ("MISC", 100)):
        text5(im, lab, x, 88, p.text)

    # bottom tile
    rect(im, 179, 0, 25, 38, p.bg2)
    for xx in range(179, 204):
        px(im, xx, 0, p.hi)
        px(im, xx, 37, p.lo)

    # bottom right
    rect(im, 126, 72, 150, 38, p.bg2)
    for xx in range(126, 276):
        px(im, xx, 72, p.hi)
        px(im, xx, 109, p.lo)
    for yy in range(72, 110):
        px(im, 275, yy, p.lo)
    text5(im, "LIST", 126 + 108, 88, p.text)
    # scroll arrows
    for i in range(4):
        px(im, 126 + 136 + i, 76 + (3 - i), p.text)
        px(im, 126 + 142 - i, 76 + (3 - i), p.text)
        px(im, 126 + 136 + i, 82 + i, p.text)
        px(im, 126 + 142 - i, 82 + i, p.text)

    # menus
    items = {
        0: [("URL", 111), ("DIR", 130), ("FILE", 149)],
        54: [("ALL", 111), ("CROP", 130), ("SEL", 149), ("MISC", 168)],
        104: [("INV", 111), ("NONE", 130), ("ALL", 149)],
        154: [("SORT", 111), ("INFO", 130), ("OPTS", 149)],
        204: [("NEW", 111), ("SAVE", 130), ("LOAD", 149)],
    }
    for x0, rows in items.items():
        for label, y in rows:
            menu_btn(im, x0, y, label, False, p)
            menu_btn(im, x0 + 23, y, label, True, p)
    # menu bars
    rect(im, 48, 111, 3, 54, p.accent)
    rect(im, 100, 111, 3, 72, p.accent)
    rect(im, 150, 111, 3, 54, p.accent)
    rect(im, 200, 111, 3, 54, p.accent)
    rect(im, 250, 111, 3, 54, p.hi)
    return im


def viscolor(p: Palette) -> str:
    def line(c):
        return f"{c[0]},{c[1]},{c[2]}"

    colors = [p.vis_bg, p.bg2]
    for i in range(16):
        t = i / 15
        colors.append(
            (
                int(p.accent[0] * (1 - t) + p.led[0] * t),
                int(p.accent[1] * (1 - t) + p.led[1] * t),
                int(p.accent[2] * (1 - t) + p.led[2] * t),
            )
        )
    colors.append(p.white)  # 18 scope
    colors.append(p.accent)  # 19
    colors.append(p.text)  # 20
    colors.append(p.text_dim)  # 21
    colors.append(p.hi)  # 22
    colors.append(p.white)  # 23 peaks
    assert len(colors) == 24
    header = "// Original visualizer colors for this skin.\n"
    return header + "\n".join(line(c) for c in colors) + "\n"


def pledit_txt(p: Palette) -> str:
    def hx(c):
        return "#{:02X}{:02X}{:02X}".format(*c)

    return (
        "[Text]\n"
        f"Normal={hx(p.normal)}\n"
        f"Current={hx(p.current)}\n"
        f"NormalBG={hx(p.pl_bg)}\n"
        f"SelectedBG={hx(p.selected)}\n"
        "Font=Phosphor\n"
        f"mbFG={hx(p.menu_fg)}\n"
        f"mbBG={hx(p.menu_bg)}\n"
    )


def region_txt() -> str:
    return (
        "; Rectangular regions. Chamfer-free so the phone stack keeps every control.\n"
        "[Normal]\nNumPoints=4\nPointList=0,0,275,0,275,116,0,116\n\n"
        "[WindowShade]\nNumPoints=4\nPointList=0,0,275,0,275,14,0,14\n\n"
        "[Equalizer]\nNumPoints=4\nPointList=0,0,275,0,275,116,0,116\n\n"
        "[EqualizerWindowShade]\nNumPoints=4\nPointList=0,0,275,0,275,14,0,14\n"
    )


def skin_note(name: str) -> str:
    return (
        f"{name}\n"
        "Original pixel art in the classic skin layout.\n"
        "Original art. Not a copy of another player's default skin.\n"
        "The sprite slots match the classic format so a player can blit them.\n"
        "You can copy this file freely with Ampinator.\n"
    )


def bmp_bytes(im: Image.Image) -> bytes:
    buf = io.BytesIO()
    im.save(buf, format="BMP")
    return buf.getvalue()


def build_files(p: Palette, name: str) -> dict[str, bytes]:
    images = {
        "main.bmp": build_main(p),
        "titlebar.bmp": build_titlebar(p),
        "cbuttons.bmp": build_cbuttons(p),
        "posbar.bmp": build_posbar(p),
        "numbers.bmp": build_numbers(p, False),
        "nums_ex.bmp": build_numbers(p, True),
        "playpaus.bmp": build_playpaus(p),
        "monoster.bmp": build_monoster(p),
        "text.bmp": build_text(p),
        "volume.bmp": build_volume(p),
        "balance.bmp": build_balance(p),
        "shufrep.bmp": build_shufrep(p),
        "eqmain.bmp": build_eqmain(p),
        "eq_ex.bmp": build_eq_ex(p),
        "pledit.bmp": build_pledit(p),
    }
    files = {k: bmp_bytes(v) for k, v in images.items()}
    files["pledit.txt"] = pledit_txt(p).encode("ascii")
    files["viscolor.txt"] = viscolor(p).encode("ascii")
    files["region.txt"] = region_txt().encode("ascii")
    files["readme.txt"] = skin_note(name).encode("ascii")
    return files


def write_zip(path: Path, files: dict[str, bytes], prefix: str = "") -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        for name, data in files.items():
            zf.writestr(prefix + name, data)


def write_nested_fixture(path: Path) -> None:
    """Odd casing, one folder deep, missing most sheets, distinct playlist colors."""
    p = PHOSPHOR
    files = {
        "Cool Skin/MAIN.BMP": bmp_bytes(build_main(p)),
        "Cool Skin/CButtons.BMP": bmp_bytes(build_cbuttons(p)),
        "Cool Skin/Text.bmp": bmp_bytes(build_text(p)),
        "Cool Skin/PLEDIT.TXT": (
            "[Text]\n"
            "Normal=#FF00AA\n"
            "Current=#00FFFF\n"
            "NormalBG=#101010\n"
            "SelectedBG=#202060\n"
            "Font=OddFont\n"
        ).encode("ascii"),
        "Cool Skin/VisColor.TXT": ("9,8,7\n" * 24).encode("ascii"),
    }
    write_zip(path, files)


def write_malformed_fixture(path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("main.bmp", b"NOTABITMAP")
        zf.writestr("eqmain.bmp", bmp_bytes(build_eqmain(PHOSPHOR)))
        zf.writestr(
            "pledit.txt",
            "[Text]\nNormal=#00FF00ABCDEF\nCurrent=FF00FF\nNormalBG=#ZZZZZZ\nSelectedBG=#0000FF\n".encode(
                "ascii"
            ),
        )
        zf.writestr(
            "viscolor.txt",
            b"// comment\n1,2,3\nnope\n4,5,6,7\n255,0,0 // trailing\n\n10,20,30\n",
        )
        zf.writestr(
            "region.txt",
            "[Normal]\nNumPoints=4,2\nPointList=0,0,10,0,10,10,0,10,1,1\n"
            "[WindowShade]\nNumPoints=notanumber\n"
            "[Equalizer]\nNumPoints=3\nPointList=0,0 50,0 25,25\n".encode("ascii"),
        )
        zf.writestr("../secret.txt", b"nope")
        zf.writestr("Sub/Eq_Ex.BMP", bmp_bytes(build_eq_ex(PHOSPHOR)))


def main() -> None:
    phosphor = build_files(PHOSPHOR, "Ampinator Mine")
    ember = build_files(EMBER, "Ember")
    targets = [
        ROOT / "app/src/main/assets/skins/phosphor-mine.wsz",
        ROOT / "skin-format/src/test/resources/skins/phosphor-mine.wsz",
    ]
    for t in targets:
        write_zip(t, phosphor)
    write_zip(ROOT / "app/src/main/assets/skins/ember.wsz", ember)
    write_zip(ROOT / "skin-format/src/test/resources/skins/ember.wsz", ember)
    write_nested_fixture(ROOT / "skin-format/src/test/resources/skins/nested-case.wsz")
    write_malformed_fixture(ROOT / "skin-format/src/test/resources/skins/malformed.wsz")
    # loose preview of the main face for a quick look
    preview = ROOT / "tools" / "preview"
    preview.mkdir(exist_ok=True)
    build_main(PHOSPHOR).save(preview / "main.png")
    build_eqmain(PHOSPHOR).crop((0, 0, 275, 116)).save(preview / "eq.png")
    build_pledit(PHOSPHOR).save(preview / "pledit.png")
    build_cbuttons(PHOSPHOR).save(preview / "cbuttons.png")
    build_text(PHOSPHOR).resize((155 * 3, 18 * 3), Image.Resampling.NEAREST).save(preview / "text.png")
    print("wrote skins")


if __name__ == "__main__":
    main()
