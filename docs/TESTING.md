# Testing real skins

## Automated

```bash
./gradlew :skin-format:test :layout-engine:test :playback-core:test
./gradlew assembleDebug
```

The skin tests load `.wsz` archives generated for this project:

| Archive | What it proves |
| --- | --- |
| `phosphor.wsz` | Rack default skin: every sheet decodes, playlist colors and regions parse |
| `phosphor-mine.wsz` | The previous green Ampinator, kept for upgrades that had it selected |
| `neon-bubblegum.wsz` | Bundled Neon Bubblegum skin |
| `ember.wsz` | A second complete skin with a different palette and the same sprite slots |
| `xt-5160.wsz` | Bundled beige keycap skin: green-phosphor displays, floppy bays, standard sheets |
| `nested-case.wsz` | Files live in `Cool Skin/` with mixed case (`MAIN.BMP`, `PLEDIT.TXT`). Equalizer sheets are absent on purpose |
| `malformed.wsz` | A fake `main.bmp`, a too-long color, junk viscolor lines, a short region polygon, a nested `Eq_Ex.BMP`, and a `../secret.txt` entry that must be dropped |

Those files are original fixtures. Winamp Skin Museum skins are other people's art, and redistribution terms are usually unclear, so they are not committed. The official base skin is Nullsoft's and is not committed either.

Layout tests check portrait stacking at 550×1000 (scale 2), integer scale, a short screen that must scroll, landscape at 1100×722 with the right-hand playlist, empty-frame mode, play-button hits at a fractional scale (963px wide), and playlist row hits after a scroll. They also write `layout-engine/build/previews/*.png`.

Playback tests cover next/previous, repeat-one on track end, crop, reorder, duplicate removal, seeded shuffle, the 10-band to 5-band mapping helper, the biquad response at each Winamp center for +12/−12/0 dB and the preamp, the classic preset sliders, and the lock-screen cache key and LRU eviction (a different skin or renderer version misses; the oldest entry drops at the count cap and at the byte cap).

## Try a skin you downloaded

1. Build and install the debug APK (`README.md`).
2. Download a `.wsz` you have the right to use. The Winamp Skin Museum (https://skins.webamp.org) is a public archive of classic skins; check the author's terms before you keep a copy. A `base-2.91.wsz` you already have from a Winamp install is the best compatibility check.
3. Open Ampinator, tap the main window's menu button, **Skins**, **Import WSZ**, and pick the file.
4. The skin should preview immediately and playback should keep going. Tap **Apply preview** to keep it. **Use Ampinator** puts the original default back.
5. Walk the main window: previous, play, pause, stop, next, eject, seek, volume, balance, shuffle, repeat, EQ and playlist toggles, the time digits, and the visualizer. The analyzer starts on spectrum. The first time it would show, the in-app explanation asks before the microphone permission. With a track playing and the permission granted, logcat tag `Phosphor` prints `vis fft max=` about once a second, plus `vis attached session=` when the effect binds. Pause, leave the app, or turn the screen off and capture stops.
6. Open the equalizer. On, Auto, Presets, preamp, and each band should move the skin's own slider art, and the sound should change with them on any device. On is a bypass once the gains have eased back to flat. Presets load Winamp's classic curves into the sliders. Logcat tag `Phosphor` prints `eq apply` when a slider moves and, about once a second while audio is running, `eq rms in= out= ratioDb=`.
7. Open ADD, REM, SEL, and MISC. The pop-ups should be the skin's `pledit.bmp` sprites, not platform buttons. Add a few files, select a row, drag-reorder, double-tap to play, crop, and clear.
8. Rotate the device. The left column stays main / EQ / short playlist at one scale. The right side is the full playlist in the same skin's frame. Toggle **Landscape right** in the menu to switch that pane to an empty frame.
9. Leave the app, lock the phone, and use the notification or a headset button. Audio should continue with the screen off, including after the device has been idle for several minutes. The notification and the lock screen show one still picture of the song in the skin's bitmap font. The main menu's **Lock screen** row switches that picture to the file's embedded art. Swipe the task away while a track is playing and it should keep going. Stop, or dismiss the paused notification, and the service ends. Kill the process and reopen: the queue, position (paused), volume, EQ, skin, and lock-screen choice should return.

## Android Auto

Ampinator exposes the same player through `MediaLibraryService`. Auto shows the standard now-playing screen only: play, pause, next, previous, seek, title, artist, and artwork. There is no equalizer, playlist editor, or skin UI. The browse list is **Now Playing** and **All songs**.

On a phone with a sideloaded debug APK:

1. Install Android Auto from Play if it is not already there.
2. Open Android Auto’s settings, tap the version label about ten times until developer mode turns on.
3. Open the developer settings and enable **Unknown sources**.
4. Plug the phone into a car or the Desktop Head Unit. Ampinator should appear as a media app.

Album art from the file is what Auto shows when the track has it. Otherwise Auto uses the same per-theme lock-screen picture. With Auto disconnected, the phone lock screen is unchanged.

## What a bad skin should do

- Odd folder layout or `Main.BMP` versus `main.bmp` still loads.
- A missing `eq_ex.bmp` or `region.txt` still draws, using Ampinator for that missing sheet. A missing `nums_ex.bmp` still draws the clock from that skin's `numbers.bmp`, and only then from Ampinator's numbers.
- A corrupt bitmap is skipped. Other sheets from that skin still apply.
- A zip entry with `..` is ignored.

## Visual check without a phone

`docs/previews/` is Ampinator and Ember, portrait and landscape, from the unit-test renderer. It is the same composer the app uses. It is not a capture of `app-debug.apk` on a device.
