# Ampinator privacy policy

**Last updated:** 7 November 2026
**App:** Ampinator, Android package `com.phosphor.player`
**Contact:** ampinator@agentmail.to, or open an issue at https://github.com/neonprecinct/ampinator/issues
**Published at:** https://neonprecinct.github.io/ampinator/privacy.html

Ampinator is a music player. It plays audio files that are already on your device, draws skins, and draws a visualizer from the music it is playing.

## What the app does not do

- The app does not request the internet permission. It does not connect to a server, and it does not download skins, presets, or updates by itself.
- The playback library (Media3) declares a normal permission that only reports whether a network is connected. Ampinator does not use that check to send music, titles, or settings anywhere.
- The app does not have an account, analytics, advertising, or a crash-reporting SDK.
- The app does not sell personal information. It does not share personal information with anyone.
- The app does not read your contacts, location, photos, or SMS.

## Music on your device

Ampinator asks for permission to read audio files so it can list and play them. That library stays on the device. The app does not upload songs, titles, or artwork.

On Android 12 and older it uses the storage permission limited to those versions. On Android 13 and newer it uses the permission to read audio. It does not ask for all-files access.

## Visualizer

The skin's small analyzer can read the audio Ampinator itself is playing, so the bars and scope move with the song. Android labels that permission as microphone access. Ampinator uses it only for this app's own playback, only while a song is playing and the screen is on, and only after you tap Allow. It does not record a file, and it does not listen to the microphone for calls or other apps. If you tap Not now, the analyzer stays off and the rest of the player works.

The larger visualizer (presets, scopes, Plasma Drift, Morning Route) uses the player's own audio buffer. It does not use the microphone permission.

## What is stored on the device

Ampinator saves your queue, equalizer, skin choice, and settings in the app's private storage. Imported skin files and imported `.milk` presets are copied there too. Android backup may include that app data if you have backup turned on for the phone. The backup is the phone's backup, not an Ampinator account.

## Notifications

While music is playing, Android shows a playback notification. That is the foreground service for media playback. It is there so the song keeps playing when the screen is off.

## Children

Ampinator is a general music player. It does not knowingly collect personal information from children.

## Changes

If this policy changes, the updated date above will change, the in-app Privacy screen will show the new text, and the page at https://neonprecinct.github.io/ampinator/privacy.html should be updated at the same time.

## Contact

Questions about this policy go to ampinator@agentmail.to, or open an issue at https://github.com/neonprecinct/ampinator/issues.
