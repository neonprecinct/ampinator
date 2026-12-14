# Play listing — Ampinator 1.1.12

Fill these in on the store listing. Do not add another company's name, logo, or character. The icon already in the app is a letter P.

## Identity

| Field | Value |
|---|---|
| App name | Ampinator |
| Package | `com.phosphor.player` |
| Default language | English (United States), unless you want another |
| Category | Music & Audio |
| Tags | Music player. Equalizer. If a visualizer tag exists, use it. |
| Price | Free. No ads. No in-app products. No purchases and no unlocks. |
| Source code | https://github.com/neonprecinct/ampinator |

## Short description (80 characters max)

```
Music player with classic skins, an equalizer, and a visualizer.
```

That line is 70 characters.

## Full description

```
Ampinator plays the music already on your phone, including WMA.

Load a classic skin file (.wsz) you already have, or use one of the original skins that come with the app. The main window, equalizer, and playlist are drawn from the skin. Import a .milk preset from the visualizer menu, or stay with the ones included here.

Ten-band equalizer, playlists, a lock screen, and a notification with playback controls. Android Auto can browse your library and the queue.

The visualizer runs on the phone: presets, scopes, Plasma Drift, and Morning Route. It reads the song Ampinator is playing. Nothing is uploaded.

Ampinator is free and open source. The source code is at https://github.com/neonprecinct/ampinator. It does not include ads, an account, or anything to buy. Your music stays on the device.
```

## Graphics

- Icon: the app's letter P. Do not draw another player's llama, wordmark, or a character you do not own.
- Screenshots: Ampinator and Ember only, phone and a landscape shot if you have one. No imported artist skins, no film stills, no other app's name in the picture.
- Feature graphic: original. A green P on a dark field matches the icon.
- Promo video: optional. Same rule.

## Content rating (IARC questionnaire)

Answer from the 1.1.0 content. Bundled preset names no longer include profanity or song titles.

| Question | Answer |
|---|---|
| Category | Music player / utility. Downloaded app, not a browser or store. |
| Violence | None |
| Sexuality | None |
| Language / profanity | None in the bundled content |
| Controlled substances | None |
| Crude humor | None |
| Gambling | None |
| Horror | None |
| User-generated public content or chat | No. Imported skins and presets stay on the device. Users do not post them to other users through the app. |
| Shares the user's location with other users | No |
| Digital purchases | No. The app is free. There are no purchases and no unlocks. |
| Unrestricted internet | No. The app has no internet permission. |
| Users interact | No |

Expected rating is everyone / PEGI 3, but submit the questionnaire and use the official result. Do not type a rating into the listing by hand.

## Privacy policy

Required, because the app reads audio files and can request the microphone permission for the analyzer. Paste https://neonprecinct.github.io/ampinator/privacy.html here. That page is `docs/privacy.html`, published with GitHub Pages from the `/docs` folder on https://github.com/neonprecinct/ampinator. See `data-safety.md`.

## Android Auto

This build keeps the media declaration (`automotive_app_desc.xml` uses `media`). Nathan uses it daily and confirmed the queue no longer scrolls on its own.

What the build already does toward the media quality guidelines:

- It is a real media app: browse, play, pause, skip, queue, and a notification.
- Browse nodes use a list, including albums, so a rotary has one column to move through.
- Album and letter pages are cached. Opening the same page again does not rebuild it, which was moving the Mazda rotary off the back arrow.
- Rows with a missing artist do not show the word "unknown".
- Artwork URIs for the car are generated icons the car app is allowed to read.
- The phone visualizer is not drawn on the car UI. It pauses when its pane is hidden.
- Disconnecting the car does not leave the phone unable to play. The player rebuilds its output when the route drops.

Gaps to know before you opt the production track into Android Auto review:

- The browse-focus fix is covered by unit tests. It has not been rechecked on a head unit for 1.1.0. A short drive, or a Desktop Head Unit pass, is still the real check.
- Voice actions (play a song, play an album) use the standard media session. They have not been run through the Auto test suite here.
- The first production release can enable Auto, since you rely on it. If review rejects the Auto integration, you can ship the phone app and answer the Auto feedback without removing playback.

Do not promise "Android Auto" features in the description that the car UI does not show. Browsing and playback are the car features. The visualizer is the phone.

## Signing

Upload an Android App Bundle signed with the upload key already enrolled on the internal test track. This branch's `bundleRelease` output is unsigned on purpose. Play App Signing should hold the app signing key. Do not upload the debug APK. The debug certificate and the upload certificate are different, so a debug install and a Play install do not replace each other.

## Data safety and ads

- Data safety: see `data-safety.md`. The accurate answer is that the app does not collect or share user data off the device.
- Ads: No.
- News, COVID, health: not that kind of app.
- Target API: 36.
- Account deletion URL: not required. There is no account.
