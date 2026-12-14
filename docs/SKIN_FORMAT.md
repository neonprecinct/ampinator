# Winamp Classic 2.x skin format

This is the format Ampinator loads. Numbers were checked against skins of this era and against the sprite map and window CSS in Webamp (`packages/webamp/js/skinSprites.ts`, `packages/webamp/css/main-window.css`, `equalizer-window.css`, `playlist-window.css`, MIT). Ampinator reimplements parsing and drawing; it does not vendor that source.

A `.wsz` file is a zip archive. Some skins also ship as a loose folder. Paths may be any case. Authors often wrap everything in one top-level folder. Ampinator looks up files by base name, prefers a root entry over a nested one, and lets the last duplicate win.

Bitmap sheets are Windows BMP (1/4/8/24/32-bit, uncompressed, and 16/32-bit bitfields). Bottom-up and top-down rows are both accepted, as are `BITMAPINFOHEADER` and the older 12-byte core header. PNG sheets (a WACUP-era extension, same base name) are accepted on Android. RLE-compressed BMPs are rejected and the sprite falls back.

Not every file is required. A missing sheet uses the default skin's sprite for that sheet only.

## Files

| File | Role |
| --- | --- |
| `main.bmp` | Main window background, 275×116 |
| `titlebar.bmp` | Title bar, window buttons, shade bar, clutter-bar glyphs |
| `cbuttons.bmp` | Previous, play, pause, stop, next, eject |
| `posbar.bmp` | Seek bar and thumb |
| `numbers.bmp` / `nums_ex.bmp` | Large time digits. `nums_ex` adds a real minus cell |
| `playpaus.bmp` | Play / pause / stop indicator |
| `monoster.bmp` | Mono and stereo indicators, dim and lit |
| `text.bmp` | Bitmap font, 5×6 cells |
| `volume.bmp` | Volume fill frames and thumb |
| `balance.bmp` | Balance fill frames and thumb |
| `shufrep.bmp` | Shuffle, repeat, EQ toggle, playlist toggle |
| `eqmain.bmp` | Equalizer window, slider frames, graph colors |
| `eq_ex.bmp` | Equalizer windowshade bar (optional) |
| `pledit.bmp` | Playlist frame tiles and menu buttons |
| `pledit.txt` | Playlist and menu colors |
| `viscolor.txt` | 24 visualizer colors |
| `region.txt` | Optional window outline polygons |
| `gen.bmp`, `genex.bmp` | Generic / library windows. Parsed only as images; not laid out |
| `*.cur` | Cursors. Ignored |

## Main window (275×116)

Background is `main.bmp` at (0,0). Widgets are placed at fixed skin coordinates (the same places in every classic skin; the art changes, the slots do not):

| Control | x | y | w | h |
| --- | --- | --- | --- | --- |
| Title bar | 0 | 0 | 275 | 14 |
| Menu | 6 | 3 | 9 | 9 |
| Minimize | 244 | 3 | 9 | 9 |
| Shade | 254 | 3 | 9 | 9 |
| Close | 264 | 3 | 9 | 9 |
| Clutter bar | 10 | 22 | 8 | 43 |
| Play/pause icon | 26 | 28 | 9 | 9 |
| Time | 39 | 26 | 60 | 13 |
| Visualizer | 24 | 43 | 76 | 16 |
| Marquee | 111 | 27 | 154 | 6 |
| Bitrate text | 111 | 43 | 15 | 6 |
| Sample-rate text | 156 | 43 | 10 | 6 |
| Mono | 212 | 41 | 27 | 12 |
| Stereo | 239 | 41 | 29 | 12 |
| Volume | 107 | 57 | 68 | 13 |
| Balance | 177 | 57 | 38 | 13 |
| EQ toggle | 219 | 58 | 23 | 12 |
| PL toggle | 242 | 58 | 23 | 12 |
| Seek | 16 | 72 | 248 | 10 |
| Previous | 16 | 88 | 23 | 18 |
| Play | 39 | 88 | 23 | 18 |
| Pause | 62 | 88 | 23 | 18 |
| Stop | 85 | 88 | 23 | 18 |
| Next | 108 | 88 | 22 | 18 |
| Eject | 136 | 89 | 22 | 16 |
| Shuffle | 164 | 89 | 47 | 15 |
| Repeat | 210 | 89 | 28 | 15 |

Time digits are blitted at (48, 26), (60, 26), (78, 26), and (90, 26), each 9×13. That is x offsets 9, 21, 39, and 51 inside the time widget. The colon between minutes and seconds is painted into `main.bmp`, not drawn from the digit sheet. Clicking the time toggles elapsed and remaining. Remaining draws the minus cell from `nums_ex.bmp` at (36, 26) when that sheet exists. A skin without `nums_ex.bmp` still draws the four digits from its own `numbers.bmp`. Stereo is blitted at (212, 41) as a 29×12 row and mono at (239, 41) as a 27×12 row. The lit row of `monoster.bmp` is the top half; the idle row is the bottom half. Mono is drawn after stereo, and the two sprites overlap by two pixels.

Windowshade collapses the main window to 14px and uses the shade strip in `titlebar.bmp`. Shade transport hits are smaller slots along that strip (previous at x=169, then play, pause, stop, next, eject, and a 17×7 position box at x=226).

### Sprite sheets (source rectangles)

`cbuttons.bmp` — second row is the pressed state, except eject which is 16px tall at y=0 and y=16:

| Sprite | x | y | w | h |
| --- | --- | --- | --- | --- |
| Previous | 0 | 0 / 18 | 23 | 18 |
| Play | 23 | 0 / 18 | 23 | 18 |
| Pause | 46 | 0 / 18 | 23 | 18 |
| Stop | 69 | 0 / 18 | 23 | 18 |
| Next | 92 | 0 (w=23) / 18 (w=22) | 23 or 22 | 18 |
| Eject | 114 | 0 / 16 | 22 | 16 |

`numbers.bmp` digits are 9×13 at x = n×9. `nums_ex.bmp` repeats that and puts an empty cell at x=90 and a minus cell at x=99.

`playpaus.bmp` is a 9×9 row: play, pause, stop, then a working indicator near x=36.

`monoster.bmp`: y=0 lit, y=12 dim; stereo 29px at x=0, mono 27px at x=29.

`volume.bmp`: a stack of 15px-tall frames (28 of them, 420px) plus thumbs at y=422 (14×11). Frame index is `round(volume/100 × 28)`; the visible frame is `(index-1)×15`. Index 0 draws no fill. The thumb travels the 68px track.

`balance.bmp`: the fill art starts at x=9 (38×15 frames). Frame index is `floor(abs(balance)/100 × 27)`. The thumb shows direction.

`posbar.bmp`: background 248×10 at (0,0), thumb 29×10 at x=248, pressed thumb at x=278. The thumb is hidden while stopped. Travel is `248-29` pixels.

`shufrep.bmp`:

| | x | frames (y) | size |
| --- | --- | --- | --- |
| Repeat | 0 | 0, 15, 30, 45 | 28×15 |
| Shuffle | 28 | 0, 15, 30, 45 | 47×15 |
| EQ button | 0 and 46 | 61, 73 | 23×12 |
| PL button | 23 and 69 | 61, 73 | 23×12 |

Row order for shuffle and repeat is normal, pressed, selected, selected+pressed.

`text.bmp` is 155×18: 31 columns × 5px, 3 rows × 6px. There is no gap between cells. The background color is the top-left pixel of the sheet; Ampinator treats that RGB as transparent and can recolor the ink for playlist rows.

Cell map (row, column), lowercase folded to upper case:

```
Row 0: A B C D E F G H I J K L M N O P Q R S T U V W X Y Z " @ . . [space at col 30]
Row 1: 0 1 2 3 4 5 6 7 8 9 … . : ( ) - ' ! _ + \ / [ ] ^ & % , = $ #
Row 2: Å Ö Ä ? * 
```

`<` `>` `{` `}` reuse the bracket cells. The marquee is clipped to 154×6 at (111, 27) and steps one character (5px) at a time when the string is longer than 31 characters.

`titlebar.bmp` holds the active title bar at (27, 0, 275×14) and the inactive bar at (27, 15, 275×14), shade bars, and the 9×9 window buttons at the left of the sheet. Clutter-bar glyphs live further right (around x=304).

## Equalizer (275×116)

`eqmain.bmp` background is the top 275×116. Title bars are separate strips: active (0, 134, 275×14), inactive (0, 149, 275×14).

| Control | x | y | size |
| --- | --- | --- | --- |
| Close | 264 | 3 | 9×9 |
| Shade | 254 | 3 | 9×9 |
| On | 14 | 18 | 26×12 |
| Auto | 40 | 18 | 32×12 |
| Graph | 86 | 17 | 113×19 |
| Presets | 217 | 18 | 44×12 |
| Preamp slider | 21 | 38 | 14×63 |
| Band sliders | 78, 96, 114, 132, 150, 168, 186, 204, 222, 240 | 38 | 14×63 |

Band centers in Hz: 60, 170, 310, 600, 1000, 3000, 6000, 12000, 14000, 16000. Slider value 0 is −12 dB (bottom), 50 is 0 dB, 100 is +12 dB (top).

Slider art is a grid inside `eqmain.bmp` at (13, 164), cells 15×65, 14 columns by 2 rows (28 frames). Frame `round(value/100 × 27)` is cell `(n % 14, n / 14)`. The thumb is 11×11 at (0, 164) and the pressed thumb at (0, 176). Travel inside the 62px groove is 51px (`62-11`).

On / Auto source cells (all 12px tall at y=119):

| | off | off pressed | on | on pressed |
| --- | --- | --- | --- | --- |
| On (26 wide) | x=10 | x=128 | x=69 | x=187 |
| Auto (32 wide) | x=36 | x=154 | x=95 | x=213 |

Graph background (0, 294, 113×19). Vertical color strip (115, 294, 1×19) colors the curve from top to bottom. Preamp line (0, 314, 113×1). Ampinator draws a piecewise-linear curve through the ten bands, which is simpler than Winamp's spline.

Presets button: (224, 164, 44×12) and pressed (224, 176).

`eq_ex.bmp` is the 14px windowshade strip (active at y=0, inactive at y=15) plus shade volume/balance ticks and the restore button. If the file is missing, shade mode keeps the `eqmain.bmp` title sprites.

## Playlist (`pledit.bmp`)

The playlist is resizable, so the sheet is a kit of tiles rather than one window. Minimum classic width is 275 (bottom-left 125 + bottom-right 150). Height grows by rows.

| Tile | x | y | size | Notes |
| --- | --- | --- | --- | --- |
| Top-left, title, top tile, top-right | 0, 26, 127, 153 | 0 selected / 21 normal | 25, 100, 25, 25 × 20 | Title is the 100px piece |
| Left edge | 0 | 42 | 12×29 | Repeated vertically |
| Right edge | 31 | 42 | 20×29 | Scroll track |
| Scroll thumb | 52 / 61 | 53 | 8×18 | Normal / pressed |
| Bottom-left | 0 | 72 | 125×38 | ADD REM SEL MISC |
| Bottom tile | 179 | 0 | 25×38 | Fills widths above 275 |
| Bottom-right | 126 | 72 | 150×38 | Time, list menu, scroll buttons |
| Menu buttons | see below | 111+ | 22×18 | Pop-up rows |

Chrome: top 20, bottom 38, left inset 12, right inset 20. Rows are 13px, with 3px padding under the title. Visible rows = `(height - 20 - 38 - 6) / 13`.

Menu buttons, each 22×18, normal in the left column and pressed 23px to the right:

| Menu | Items top to bottom | Sheet y |
| --- | --- | --- |
| ADD | URL, DIR, FILE | 111, 130, 149 at x=0 |
| REM | ALL, CROP, selected, misc | 111, 130, 149, 168 at x=54 |
| SEL | invert, none, all | 111, 130, 149 at x=104 |
| MISC | sort, file info, options | 111, 130, 149 at x=154 |
| LIST | new, save, load | 111, 130, 149 at x=204 |

Closed-menu hit targets sit on the bottom bar: ADD (14, bottom-12), REM (43), SEL (72), MISC (101), LIST (22px from the right edge of the bottom-right piece). Scroll step buttons are 8×5 at the top of the bottom-right corner.

The list interior is not a bitmap. It is filled with `NormalBG` from `pledit.txt`. Text uses the bitmap font, recolored to `Normal` or `Current`, with `SelectedBG` behind selected rows. Winamp itself used a named GDI font here; Ampinator uses the skin's `text.bmp` so the letters still come from the skin and the colors still come from `pledit.txt`.

## pledit.txt

INI, usually:

```
[Text]
Normal=#00FF00
Current=#FFFFFF
NormalBG=#000000
SelectedBG=#0000C0
Font=Arial
mbFG=#000000
mbBG=#FFFFFF
```

Keys are case-insensitive. A missing `#` is added. Anything after six hex digits is cut off, because real skins sometimes write too many characters. Unparseable values keep the default. `mbFG` / `mbBG` color the text menus Ampinator draws for the main menu and skin library. `Font` is recorded and ignored for drawing (the bitmap font is used instead).

## viscolor.txt

Up to 24 lines of `R,G,B`. Blank lines and `//` or `;` comments are skipped. A trailing comment on a color line is allowed. Missing lines are padded with the classic default palette. Extra lines are ignored.

Ampinator uses the indices as:

| Index | Use |
| --- | --- |
| 0 | Visualizer background |
| 1 | Grid dots |
| 2–17 | Spectrum gradient, 2 at the top of a full bar, 17 at the bottom |
| 18–22 | Oscilloscope trace (18 is the main line) |
| 23 | Peak marker |

The on-screen visualizer is 76×16, at (24, 43) on the main window. Tapping it cycles bars → oscilloscope → off. Off leaves the skin's painted art in `main.bmp` visible. Bars use viscolor 2 at the top of the well and 17 at the bottom. Peaks use index 23 and fall slower than the bars. The scope trace uses index 18.

## region.txt

INI sections `Normal`, `WindowShade`, `Equalizer`, `EqualizerWindowShade`. Each section can contain:

```
NumPoints=4
PointList=0,0,275,0,275,116,0,116
```

`NumPoints` may list several polygons (`4,4`). `PointList` accepts commas or spaces. A polygon with fewer than 3 points is dropped. A few skins instead write a count and then `x,y` lines; that form is accepted when `NumPoints` is absent. A broken section is ignored. Ampinator parses regions and keeps them on the loaded skin. The phone layout stays rectangular so the stacked windows and their hit targets do not lose corners; see limitations.

## What a minimal skin can omit

A usable skin needs `main.bmp`. Everything else falls back per sheet: no `eq_ex.bmp` still yields an equalizer, no `nums_ex.bmp` still yields a time display (without a dedicated minus glyph), no `pledit.txt` uses the default green-on-black list. A skin with only `MAIN.BMP` inside a folder, odd casing, and a short `pledit.txt` is valid. That case is one of the parser fixtures.
