# Play Console — Data safety answers for Ampinator 1.1.12

These are the answers for the Data safety form, based on the 1.1.12 code. 1.1.12 loads and groups the on-device library on a background thread and caches each library glyph string as a bitmap. It does not add a collection, a network call, or a new permission. 1.1.11 enlarged the library text and draws punctuation that used to be a blank cell. Songs are still read only from this phone. The library query now includes playable songs MediaStore had not marked as music (mp3, flac, m4a, aac, ogg, opus, wav, and the same set as before). Ringtones, alarms, notifications, podcasts, audiobooks, and recordings stay out. It does not add a collection, a network call, or a new permission. The first-run card and Settings > Permissions explain the music, notification, and microphone requests that were already in the app. They do not add a permission or a network call. 1.1.8 only changes how far a playlist drag moves. 1.1.7 only changes how a finger moves through the playlist. 1.1.5 still stores the skip reason in the playlist that already lives on the device. Settings, About, WMA diagnostics can copy that on-device text to the clipboard. Nothing is sent off the device. WMA still decodes on the device. I am not a lawyer and I am not Google's review. If the console wording has shifted, match the meaning below rather than a vanished label.

Package: `com.phosphor.player`. No ads SDK, no analytics SDK, no accounts, no billing library, no `INTERNET` permission.

## Data safety form

**Does your app collect or share any of the required user data types?**

**No.**

Collection, in Play's definition, means data transmitted off the device. Ampinator processes the music library and playback audio on the device and does not transmit them. There is no server. Nothing is shared with a third party.

**Do you want to provide optional information about security practices?**

- Data is encrypted in transit: **Not applicable.** The app does not send user data over a network.
- Users can request that data be deleted: there is no account. Uninstalling the app deletes its private storage. Say that if the form asks.

Confirm the "no data collected" summary when the console asks you to.

## If a reviewer says the microphone or audio permission must still be declared

Use these answers. Do not also tick "shared" or "sold."

| Data type | Collected? | Shared? | Processed ephemerally? | Required? | Purpose |
|---|---|---|---|---|---|
| Audio files | Only if they force a declaration | No | No (the queue is stored on device) | Yes, the app is a player | App functionality |
| Audio (microphone / voice) | Only if they force a declaration | No | Yes. Playback samples are read to draw the analyzer and are not stored | Yes for the small analyzer. The player works if it is denied | App functionality |

Do not declare location, contacts, photos, financial info, device IDs, crash logs, or diagnostics. None of those are collected.

## Permission declarations (the separate form)

| Permission | Why it is in the manifest |
|---|---|
| `READ_MEDIA_AUDIO` | Read the user's music on Android 13+. Core functionality. |
| `READ_EXTERNAL_STORAGE` (`maxSdkVersion` 32) | Same, on older Android. |
| `RECORD_AUDIO` | Android's visualizer API, used only on Ampinator's own playback, after an in-app explanation. Not a microphone recording. |
| `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Ongoing playback notification. Type is `mediaPlayback`. |
| `POST_NOTIFICATIONS` | Show that notification on Android 13+. |
| `WAKE_LOCK` | Keep playback alive while the screen is off. Media3 uses it. |
| `ACCESS_NETWORK_STATE` | Merged from Media3. It only lets the library see whether a network is connected. Ampinator does not declare `INTERNET` and does not send data. |

Not declared, and do not add them: `MANAGE_EXTERNAL_STORAGE`, `INTERNET`, advertising ID, or a background microphone use of `RECORD_AUDIO`.

## Foreground service declaration

- Type: **Media playback** (`mediaPlayback`).
- The service is `com.phosphor.player.playback.PlaybackService`.
- It shows a media notification while a track is playing.
- It is a user-facing music player, including Android Auto.

## Backup

`android:allowBackup` is true. Android backup may include the app's private settings, queue, and imported skins. That is the device backup. Mention it in the privacy policy (already written). It is not a Ampinator server.

## Privacy policy URL

Paste https://neonprecinct.github.io/ampinator/privacy.html into the store listing and the Data safety form. The page to publish is `docs/privacy.html` (GitHub Pages from the `/docs` folder on https://github.com/neonprecinct/ampinator). The same text is in `privacy-policy.md`, `privacy-policy.html`, and the in-app copy `app/src/main/assets/privacy-policy.md`. The contact on each copy is ampinator@agentmail.to, or an issue at https://github.com/neonprecinct/ampinator/issues.

## Price

Ampinator is free. This build has no billing library, no in-app products, and no purchase history to declare. Do not add ads without revisiting this form and the privacy policy.
