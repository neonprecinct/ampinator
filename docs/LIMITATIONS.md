# Limitations

Anything in this list is unfinished or only partly faithful. The player does not pretend otherwise.

## Not implemented

- Milkdrop, AVS, and any other visualization plugin.
- `gen.bmp` / `genex.bmp` library and generic windows. The files are decoded if present and then ignored.
- Playlist windowshade. The shade button on the playlist reports that it is unavailable. Main and equalizer shade do collapse to the 14px strip.
- Cursor files (`.cur`).
- Region clipping. `region.txt` is parsed and kept on the skin. The phone stack stays rectangular so controls at the corners are not clipped off.
- Adding a track by URL. The ADD URL sprite is shown; the action is refused.
- Downloading skins. Import is a local `.wsz` only.
- Winamp's EQ spline. The graph is a straight line between the ten bands, colored from `EQ_GRAPH_LINE_COLORS` when that pixel column exists.
- Winamp's per-pixel spectrum painter. Bars are 19 columns of 3px in the 76×16 well, colored with viscolor indexes 2–17 top to bottom, peaks at index 23, scope at index 18. Close to the classic roles, not a port of the Winamp renderer.
- Playlist text is the skin's `text.bmp`, recolored with `pledit.txt`. Classic Winamp used the named GDI font for rows and the bitmap font for the main window and the running time. The running time here is the bitmap font too.
- Balance is drawn and saved. ExoPlayer has no stereo balance in this build, so the slider does not move the audio image.
- EQ Auto is not Winamp's unimplemented "auto EQ". Here it only eases the preamp down when the bands are boosted, to leave a little headroom.
- Sample-rate and bitrate numbers come from ExoPlayer's audio format once the file is open. They can be blank before that, and some files never report a bitrate.
- Album art is not painted on the classic main window, because that window has no art slot. When a track starts, one still picture of the title, artist, album, and duration (when it fits) is drawn with that skin's `text.bmp` and `nums_ex` or `numbers` digits and set as the session artwork. The skin's own bitmaps are not edited. Pictures are cached in `artwork-cache/` by track, skin, and renderer version, with a least-recently-used cap of 48 files or 8 MB, so each skin has its own set. The main menu can switch the lock screen to the file's embedded picture instead. That switch defaults to the generated picture.
- The debug APK launches on an Android 34 emulator (verified: process starts, activity resumes). Nested emulation here did not present a framebuffer, so there is no device screenshot. `docs/previews/` is the layout and sprite check.

## Equalizer

Winamp: preamp plus 10 bands at 60, 170, 310, 600, 1k, 3k, 6k, 12k, 14k, 16k Hz, each −12 dB to +12 dB. Ampinator runs that curve itself, as peaking biquads in the player, plus a preamp that can cut and boost. Samples that would pass full scale are soft-clipped. Slider moves ease in over about 20 ms so the filter does not click. EQ off returns to a bit-exact copy once the gains have eased back to flat. The skin graph is the ten slider positions, the same numbers the filters use, drawn as Winamp's straight segments rather than a measured magnitude plot.

The old Android `Equalizer` and `LoudnessEnhancer` effects are not used. `EqBandMapper.mapMillibels` is still in playback-core for the mapping tests; playback does not call it.

Presets are Winamp's v1.1 library (Flat, Rock, Pop, Classical, Dance, Full Bass, Full Treble, Laptop Speakers/Headphones, Large Hall, Live, Party, Reggae, Ska, Soft, Soft Rock, Techno, Club, Full Bass & Treble). Jazz is not in that file; Ampinator ships a mild smile curve under that name. Loading a preset turns the EQ on and moves the sliders. EQ Auto still only eases the preamp down when the bands are boosted. Balance is still drawn and saved, and still does not move the stereo image.

## Visualizer permission

`android.media.audiofx.Visualizer` reads the player's own audio session. Android still requires `RECORD_AUDIO` for that, even though Ampinator does not record the microphone. The first time the analyzer would appear, or the first time you tap it, an in-app explanation offers ALLOW or NOT NOW. ALLOW continues to the system permission. Deny, or NOT NOW, leaves the visualizer off and the skin's painted well in `main.bmp` untouched. Nothing is captured while playback is paused, the activity is in the background, or the screen is off. The platform only delivers FFTs at about 20 Hz; the bars and the falling peaks are drawn at the display rate on top of those captures. The effect is never opened on audio session 0.

## Playback formats

Played by ExoPlayer's default extractors: MP3, FLAC, Ogg Vorbis, Opus, WAV, AAC in ADTS, and AAC in M4A/MP4/M4B.

WMA in an ASF container (wmav1, wmav2, wmapro, wmalossless) is demuxed and decoded by the bundled FFmpeg library. WMA Voice is not in that library. Media3 1.5 has no ASF extractor, so Ampinator reads the file through libavformat and hands packets to `FfmpegAudioRenderer`. A `content://` URI is sniffed by the ASF header, not by the file extension or the MediaStore MIME. When the header matches, the bytes are copied into the app cache and played from that file, including a short read when the resolver's length is longer than the stream.

Not played: APE, Musepack, MIDI, tracker modules, WMA Voice, and files the extractor cannot sniff. A file that fails to open is marked unplayable and the next playable track starts. The row says SKIP. A toast shows the stage and the error. Tap the row to try it again. A playable WMA row shows the length from the ASF header when MediaStore has none. Settings, About, WMA diagnostics keeps the last 50 of those lines in the process.

Gapless playback and crossfade are out of scope. The 10-band EQ is a peaking-biquad graphic equalizer at Winamp's centers, not a sample-for-sample copy of Winamp's filter code.

## Skin quirks that are only best-effort

- RLE-compressed BMPs are rejected. The sheet falls back.
- PNG sheets (WACUP) decode on device via `BitmapFactory`. The JVM tests only decode BMP.
- Very large archives stop at 400 entries, 16 MB per entry, or 48 MB uncompressed.
- Duplicate names: the shallower path wins, and the later entry wins a tie.
- Windowshade transport on the main window uses the shade-bar hit targets. The shade artwork has to include those glyphs; Ampinator's shade strip is a plain bar plus the restore and close sprites.
