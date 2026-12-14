# Ampinator

Ampinator is an Android music player that loads **classic skin files** (`.wsz`) and draws those skins' own bitmaps. Main window, equalizer, and playlist stack in portrait. Swipe left to right to slide the visualizer over the playlist; swipe the other way, or Back, to put the playlist back. In landscape the three windows stay in a left column and the visualizer, framed with the skin's `pledit.bmp`, fills the right side.

It does not redraw skin art and it does not replace skin buttons with Material controls. Layout and scaling are the only adaptations. Parsing, layout, and playback rules are plain Kotlin modules with unit tests. The Android app blits the result and plays audio with Media3.

The bundled art is described under [Default skin](#default-skin) and in the asset notes of `NOTICE.txt`. Ampinator is free, and its own source is GPL-3.0-or-later. See [License](#license).

## Screenshots

These are rendered by the layout engine's tests (`LayoutTest`) with the bundled skins, the same layout and skin code the app draws with. They are not captures from a phone.

<p>
  <img src="docs/previews/phosphor-portrait.png" alt="Ampinator default skin, portrait" width="260">
  <img src="docs/previews/ember-portrait.png" alt="Ember skin, portrait" width="260">
  <img src="docs/previews/xt-portrait.png" alt="XT-5160 skin, portrait" width="260">
</p>

<p>
  <img src="docs/previews/phosphor-landscape.png" alt="Ampinator default skin, landscape" width="49%">
  <img src="docs/previews/ember-landscape-menu.png" alt="Ember skin, landscape with menu" width="49%">
</p>

<p>
  <img src="docs/previews/neon-bubblegum-main.png" alt="Neon Bubblegum skin, main window" width="49%">
  <img src="docs/previews/phosphor-eq.png" alt="Ampinator default skin, ten-band equalizer" width="49%">
</p>

## Features

- Classic `.wsz` skins, drawn from each skin's own bitmaps, with original skins bundled and any skin you already own imported from storage.
- Ten-band equalizer, playlists, a lock-screen picture, a playback notification, and Android Auto browse of the library and the queue.
- Visualizer on the phone: projectM presets, scopes, Plasma Drift, and Morning Route. Nothing is uploaded.
- Library of the music already on the phone, including WMA through the bundled LGPL FFmpeg decoder.
- No ads, no account, and nothing to buy.

## Web

The browser app is in `web/app`. It loads the same skins and plays `.milk` presets with projectM compiled to WebAssembly. Build it with `npm --prefix web/app run build`, then serve that build with `npm --prefix web/app run preview`. GitHub Actions publishes that build at https://neonprecinct.github.io/ampinator/, including `docs/privacy.html` at https://neonprecinct.github.io/ampinator/privacy.html.

## License

Ampinator is free software under the GNU General Public License, version 3 or later (`GPL-3.0-or-later`). The full text is [`LICENSE`](LICENSE). Source for this app is https://github.com/neonprecinct/ampinator.

The native libraries keep their own licenses. FFmpeg inside `libffmpegJNI.so` is LGPL-2.1 only (no `--enable-gpl` and no `--enable-nonfree`). projectM is LGPL-2.1-or-later and is linked as shared libraries. Those terms, the exact upstream commits, and the written offer are in `app/src/main/assets/licenses/NOTICE.txt`, which is the text on the in-app notices screen.

## Third-party

| Piece | License | Where it comes from |
| --- | --- | --- |
| FFmpeg release/6.0, commit `573f2b81ebd97da81def2ba762e81b0328547004`, plus `tools/ffmpeg-tx-cap.patch` | LGPL-2.1 | https://github.com/FFmpeg/FFmpeg/commit/573f2b81ebd97da81def2ba762e81b0328547004 |
| projectM 4.1.4, commit `d0caed9554ef8870cd76be3f6014b4b058bd14d2`, plus `tools/projectm-phosphor-shader-failure.patch` | LGPL-2.1-or-later | https://github.com/projectM-visualizer/projectm/commit/d0caed9554ef8870cd76be3f6014b4b058bd14d2 |
| projectm-eval, commit `ee180a2473c12856fd25dc754bafdab7e843cc7a` (the commit that tag vendors) | MIT | https://github.com/projectM-visualizer/projectm-eval/commit/ee180a2473c12856fd25dc754bafdab7e843cc7a |
| Preset 00, Geiss & Sperl "Feedback" (projectM idle), and the projectM logo images inside the library | LGPL-2.1-or-later, with projectM | `app/src/main/assets/presets/milk/00-projectM idle.milk` |
| AndroidX (core 1.15.0, activity 1.9.3, datastore 1.1.1, documentfile 1.0.1), Media3 ExoPlayer and session 1.5.1, kotlinx-coroutines 1.9.0 | Apache-2.0 | Gradle dependencies. Media3's FFmpeg decoder classes are vendored under `app/src/main/java/androidx/media3/decoder/ffmpeg/` and stay Apache-2.0 |
| `libc++_shared` from Android NDK 28.2.13676358 | Apache-2.0 with LLVM Exceptions | The NDK. Notice text is `app/src/main/assets/licenses/ndk-llvm-NOTICE.txt` |

`tools/fetch_native_sources.sh` clones the two commits above and applies the patches. That, together with the scripts and the JNI sources in this repository, is the corresponding source for the native binaries.

## Layout

Portrait scales the 275-pixel-wide column to the width inside the system bars. Main, equalizer, then playlist. The playlist grows to the remaining height. If the minimum stack is taller than the screen, the stack scrolls.

Landscape scales that same column to the screen height, and never lets it take more than half the width. The right pane is the plugin visualizer: presets (projectM), scopes, Plasma Drift, or Morning Route. Swipe up or down for the next preset, tap for the preset menu (name, lock, mode, import or delete a `.milk` preset, full screen, keep screen on), and double-tap for full screen. Full screen keeps the display awake. Keep screen on, in that menu and in the top-left menu, does the same whenever the player is in front. Opening any other menu slides the visualizer aside so the playlist stays visible, then brings it back. The small analyzer in the main window is still the classic bars and scope. There is no second playlist.

Scale is one number for every window. **Fit width** uses the exact fit. **Pixel multiple** uses the largest whole multiple that still fits.

## Build

Install a JDK 17 or newer and the Android SDK (platform 36, build-tools 35). Point `ANDROID_HOME` at the SDK, or put `sdk.dir` in `local.properties`.

```bash
./gradlew assembleDebug
./gradlew :skin-format:test :layout-engine:test :playback-core:test
```

The debug APK is `app/build/outputs/apk/debug/app-debug.apk`. It is signed with the Android debug key.

### Play release

`applicationId` is `com.phosphor.player`, `versionCode` is 37, `versionName` is `1.1.12`, and `targetSdk` is 36. Release builds run R8. Native libraries are built for 16 KB pages with NDK `28.2.13676358` (`arm64-v8a`, `armeabi-v7a`, and `x86_64`).

`./gradlew bundleRelease` writes an **unsigned** Android App Bundle:

```bash
./gradlew bundleRelease
```

The file is `app/build/outputs/bundle/release/app-release.aab`. Sign it with the Play upload key before you upload it. The debug APK uses the debug certificate, so a debug install and a Play install do not replace each other.

`tools/fetch_native_sources.sh` clones the FFmpeg and projectM commits and applies the patches in `tools/`. `tools/build_projectm.sh` rebuilds the projectM shared libraries. `tools/build_ffmpeg.sh` and `tools/link_ffmpeg_jni.sh` rebuild the LGPL FFmpeg WMA decoder (`libffmpegJNI.so`). The site at https://neonprecinct.github.io/ampinator/ is the web app, and https://neonprecinct.github.io/ampinator/privacy.html is the privacy page. Put that privacy URL in the Play listing. The contact on that page is ampinator@agentmail.to, or an issue at https://github.com/neonprecinct/ampinator/issues. `data-safety.md` and `store-listing.md` are the console answers. Source for Ampinator is https://github.com/neonprecinct/ampinator.

### Install on a device

Enable USB debugging, then:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.phosphor.player/.MainActivity
```

To replace an existing install, `adb install -r` is enough. Uninstall with `adb uninstall com.phosphor.player`.

## Play and skins

The options menu is the top-left button on the main window (also the **O** clutter button). From there:

- **Open files** and **Add folder** use the system picker. Permissions are persisted, so the queue survives a restart.
- **Music library** lists MediaStore audio after you allow audio access.
- **Skins** previews a skin before **Apply**. Playback keeps going. **Use Ampinator** restores the bundled default. **Import WSZ** takes a classic skin file (`.wsz`) from storage, including one you already own.
- **Delete preview** removes an imported skin. Bundled skins stay.

The playlist **ADD / REM / SEL / MISC / LIST** buttons open the skin's own menu sprites. Double-tap a row to play it. A short drag scrolls the list; hold, then drag, to reorder the selection. The time digits toggle elapsed and remaining. The visualizer starts on the spectrum and cycles spectrum, oscilloscope, and off. The first time it would appear, the player explains why Android asks for microphone access. That permission only reads this player's own playback, and a denial leaves the skin's painted well in place. The preset menu can import a `.milk` file and can delete ones you imported.

## Default skin

This project does not bundle another player's default skin.

The bundled default is **Ampinator**, a brushed-aluminum rack face (`phosphor.wsz`). New installs get that skin, and so does an upgrade that was already on the default skin id. **Ampinator Mine** is the previous green Ampinator (`tools/generate_skins.py`, id `phosphor-mine`); an upgrade from 1.1.0 or earlier that had the green skin selected keeps it. **Neon Bubblegum** is a third bundled skin. **Ember** is another original palette. **XT 5160** is a beige case with pearl and gray keycaps, a small blue three-bar badge, floppy-bay frames, and green-phosphor displays (`tools/generate_xt_skin.py`). Also bundled: Shortwave, Cyberpunk Terminal, Pocket Cassette Deck, Pixel Pet Dreams, Modular Synth Rack, Vaporwave Mall Kiosk, Brass Bedside Receiver, Smoked Glass, Kitchen Table Radio, Candy Colored Pocket, and Ampinator Night Bus. The skins ship as `.wsz` files under `app/src/main/assets/skins/`. The Skins list scrolls when it is taller than the screen. You can copy them. They do not use another company's names or logos.

A real base skin, or any other classic skin, loads through **Import WSZ**. Missing sheets fall back to Ampinator's sprite for that sheet only.

## Modules

| Module | What it owns |
| --- | --- |
| `skin-format` | Zip reading, BMP decode, `pledit.txt` / `viscolor.txt` / `region.txt`, sprite catalog, frame composer |
| `layout-engine` | Uniform scale, portrait and landscape, hit testing |
| `playback-core` | Queue, shuffle, repeat, graphic EQ, artwork cache |
| `app` | View, Media3 service, DataStore, skin library |

`ARCHITECTURE.md` is the design note. `docs/SKIN_FORMAT.md` is the format. `docs/TESTING.md` is how to try a real skin. `docs/LIMITATIONS.md` is what is not implemented.

## Pictures

`docs/previews/` holds off-device renders of Ampinator and Ember in both orientations. They use the same layout math and the same sprite blitter as the app, drawn with Java2D nearest-neighbor.

An Android 34 emulator was booted here and `app-debug.apk` installed and launched (`com.phosphor.player.MainActivity` resumed, and a thread bug in startup was fixed after the first crash). The emulator was running nested, without a usable GPU framebuffer: `adb screencap` was solid black and the emulator window stayed blank, so there are no device screenshots. The previews are the visual check.

## Audio

Media3 ExoPlayer in a started `MediaSessionService`: notification, lock screen, audio focus, and headset unplug. Playback stays in the foreground with a wake lock while a track is playing, so the screen turning off does not stop it. The session receives media-button events, which covers wired headsets and Bluetooth controls that Android routes as media buttons. The lock screen picture is one still image per track, drawn with that skin's bitmap font and cached on disk (48 images or 8 MB, one set per skin). The equalizer is ten peaking bands plus a preamp inside the player, not the device effect.

Formats the stock extractors play: MP3, FLAC, Ogg Vorbis, Opus, WAV, AAC, M4A/MP4 audio. WMA (ASF, wmav1, wmav2, wmapro, and wmalossless) is decoded by the bundled LGPL FFmpeg library. WMA Voice is not built. A file that still fails is marked unplayable, the queue moves on, and a toast names the stage (lib load, sniff, read, extractor, renderer, decoder open, decode). The playlist row still says SKIP. Tap that row to try it again. A WMA row shows its length before it plays: MediaStore often reports none, so the ASF play duration minus preroll is stored on the row. An MP3 keeps the duration MediaStore already had. Settings, About, WMA diagnostics shows whether `libffmpegJNI` loaded, the FFmpeg version, the decoders, the device ABI and page size, and the last 50 in-process WMA lines. Copy puts that on the clipboard. It does not read logcat. A DRM-protected WMA is labeled and skipped. APE and MIDI are not supported. See the limitations doc for the equalizer and the visualizer permission.
