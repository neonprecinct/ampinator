# Architecture

Phosphor is an Android music player that **renders Winamp Classic 2.x skins** (`.wsz` zip archives and the loose files inside them). Skin artwork is decoded and blitted. The app does not redraw, recolor, or replace those bitmaps with Material controls.

Modules are plain Gradle projects so the skin, layout, and playback rules can be tested on a JVM without an emulator.

```
skin-format/      Zip reading, BMP decode, pledit/viscolor/region parsing,
                  sprite catalog, skin-pixel geometry, frame composer
layout-engine/    Uniform scale, portrait/landscape placement, hit testing
                  (depends on skin-format for geometry)
playback-core/    Playlist, shuffle/repeat, seek rules, graphic EQ, artwork cache
app/              Android UI, bitmap cache, Media3 playback, persistence
```

## Pipeline

1. **SkinArchiveReader** opens a zip (or a directory of loose files) in memory. It rejects zip-slip names (`..`, absolute paths, drive prefixes), caps entry count and uncompressed size, and indexes paths case-insensitively. Root files win over nested folders; if two entries share a path, the later one wins (Windows-style overwrite).
2. **SkinConfigurationParser** reads `pledit.txt`, `viscolor.txt`, and `region.txt`. Missing or broken files fall back to the classic defaults. Colors longer than `#RRGGBB` are truncated. Bad lines are skipped.
3. **BmpDecoder** (plus an Android PNG fallback) turns `main.bmp`, `eqmain.bmp`, `pledit.bmp`, and the other sheets into ARGB buffers. A sheet that fails to decode is treated as missing.
4. **SkinLoader** builds a `LoadedSkin`: decoded sheets, playlist colors, 24 visualizer colors, region polygons, and warnings.
5. **FrameComposer** is a pure function from `(skin, render state, window size)` to draw ops (`Blit`, `Fill`, `Glyphs`, `Pixels`). It only *places* sprites. It does not scale them and it does not invent artwork. Missing sprites are omitted here; the blitter substitutes the default skin's sheet.
6. **ArgbBuffer** executes draw ops 1:1 in skin pixels (chroma-keyed bitmap font, clipped blits).
7. The Android view uploads that buffer to a `Bitmap` and draws it with **nearest-neighbor** filtering into the screen rectangle from the layout engine. Fractional scales still sample whole skin pixels. Integer mode snaps to a whole-pixel multiple when one fits.

The default skin is only a fallback atlas. Importing another `.wsz` swaps every sheet the new skin actually contains; anything it omits keeps the default sprite.

## Layout

Skin coordinates are the Winamp window coordinates (`275×116` main and equalizer; playlist chrome from `pledit.bmp`). One **uniform scale** is used for every window. Nothing is stretched independently, and windows are not cropped to fit — if the stack is taller than the viewport, the stack scrolls.

**Portrait.** Scale fits the 275-wide column to the width inside system insets. Main, then equalizer, then playlist. The playlist's skin height grows to fill the remaining viewport (minimum one row). The whole column scrolls if the minimum stack is taller than the screen.

**Landscape.** The left column is main + equalizer + a short playlist (about five rows), scaled to the **height** and capped so the column stays at most half the width. The right side is a second window framed with the skin's own `pledit.bmp` tiles.

`RightPanelContent` chooses that right window:

| Value | What it draws |
| --- | --- |
| `FULL_PLAYLIST` (default) | The full playlist, same data and selection as the left list, its own scroll |
| `EMPTY_FRAME` | The same pledit frame and `NormalBG` interior, no rows |

Change the default in `LayoutConfig.rightPanel` or the in-app option. Both lists call the same playlist controller.

**Scale mode.** `FIT` uses the exact fit scale. `INTEGER` uses the largest integer multiple that still fits; if even 1× does not fit, it falls back to `FIT`.

## Hit testing

Hotspots are skin rectangles from `SkinGeometry` (the same numbers the composer uses). The layout engine multiplies them by the uniform scale and adds the window origin minus stack scroll. Drawing still uses those sprite rectangles. Touch uses a second rectangle, grown so each control is at least 48dp on screen when the sprite is smaller. Sliders grow a taller or wider band around the track, including a little past each end.

A point that lands on a drawn sprite hits that sprite. If several sprites overlap, the nearer center wins, and buttons beat the title bar on a tie. A point in the gap uses the expanded rectangles and the same nearest-center rule, so adjacent targets split the space instead of one of them taking every tap. The finger's skin coordinate is still:

```
skinX = (screenX - window.screenX) / scale
skinY = (screenY - window.screenY) / scale
```

Sliders map that point along the track and ignore drift perpendicular to the track. Playlist row hits use the same row height (13) and scroll offset as the composer. Fit-width stays the default scale: on a tall phone it is the largest uniform scale that fits the width.

## Playback

`PlaylistController` (playback-core) owns queue order, selection, drag-reorder, shuffle, repeat, and next/previous/ended rules. `PlaybackService` (app) is a started `MediaSessionService` holding one ExoPlayer and a `MediaSession`. The activity binds locally for UI state and also starts the service, so unbinding when the screen turns off does not destroy it. While audio is playing the service is in the foreground with type `mediaPlayback`, holds a partial wake lock, and refuses to leave the foreground. Pausing drops back to a dismissible notification. Stop, or dismissing that notification, ends the service. Swiping the task away while a track is loaded does not. Audio focus, headset-unplug, and `WAKE_MODE_LOCAL` stay on the player. A system restart of the service resumes playback if it was playing when the process died; opening the app otherwise restores the queue paused.

The equalizer is `GraphicEqEngine` in playback-core: ten peaking biquads at 60, 170, 310, 600, 1k, 3k, 6k, 12k, 14k, and 16k Hz, plus a preamp, inserted with a custom `DefaultAudioSink`. The UI thread writes target gains. The audio thread eases toward them. Android's `Equalizer` and `LoudnessEnhancer` are not opened. The spectrum and oscilloscope are Android `Visualizer` on the player's own session (never session 0), colored from `viscolor.txt`. `SpectrumAnalyzer` maps FFT magnitudes to the 16px well and drops the peak caps slower than the bars, including on the frames between captures. Capture runs only while audio is playing, the activity is in front, and the screen is on. `RECORD_AUDIO` is required; a denial leaves the skin's painted well in place.

When a track starts, an IO coroutine draws one still picture of the title, artist, album, and duration with that skin's `text.bmp` and number glyphs, and sets it as the session artwork. The skin's own bitmaps are not edited. PNG files live in `artwork-cache/`, keyed by track id, skin id, and `ARTWORK_RENDERER_VERSION`, so each skin keeps its own pictures. The index evicts the least recently used files past 48 images or 8 MB. A repeat play of the same track on the same skin reuses the file. A skin change misses and draws again. The menu can send the file's embedded picture instead. That choice defaults to the generated image.

## Persistence

DataStore stores the queue and the player knobs in one preferences file: volume, balance, shuffle, repeat, EQ, the active skin id, scale mode, window flags, whether the lock screen uses embedded art, and the track list (uri, title, artist, album, duration). Opening the app restores playback paused. A system restart of the service, after the process was killed while playing, continues from the saved position. Imported `.wsz` files live in the app's files directory. The lock-screen cache is files plus a text index, not Room.

## UI boundary

The player surface is a custom `View`. Transport, EQ, and playlist buttons are skin sprites, including pressed/selected frames. Overlays that Winamp drew as operating-system menus (main menu, skin library, preset list, file info, MediaStore list) are drawn with the skin bitmap font and `pledit.txt` colors, not Material widgets. The system file picker is the only platform UI, because that is how Storage Access Framework works.

## What is intentionally outside the skin modules

Milkdrop, AVS, `gen.bmp` / `genex.bmp` windows, playlist windowshade, cursors, and region hit-masks are not part of the core path. Region polygons are parsed and available; clipping the phone layout to a non-rectangular main window is best-effort and off by default so touch targets stay on the rectangular stack. See `docs/LIMITATIONS.md`.
