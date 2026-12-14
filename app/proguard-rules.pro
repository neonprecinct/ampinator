# SPDX-License-Identifier: GPL-3.0-or-later

# R8 is on for the Play release. JNI looks up these class and method names.
-keep class com.phosphor.player.vis.ProjectM {
    native <methods>;
}
-keepclasseswithmembernames class * {
    native <methods>;
}

# Manifest components and the car browse tree.
-keep class com.phosphor.player.playback.PlaybackService { *; }
-keep class com.phosphor.player.playback.PlaybackService$* { *; }
-keep class com.phosphor.player.playback.SkinArtProvider { *; }
-keep class com.phosphor.player.playback.AutoBrowse { *; }
-keep class com.phosphor.player.playback.BrowseItems { *; }
-keep class com.phosphor.player.LicensesActivity { *; }
-keep class com.phosphor.player.PrivacyActivity { *; }
-keep class com.phosphor.player.WmaDiagnosticsActivity { *; }

-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

# Media3 ships its own consumer rules. These hold the session types Auto binds to.
-keep class androidx.media3.session.** { *; }
-keep class androidx.media3.exoplayer.** { *; }
-dontwarn androidx.media3.**

# The service constructs FfmpegAudioRenderer directly. Keep the reflected
# constructor and growOutputBuffer too, in case a future path loads them by name.
-keep class androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer {
    public <init>(android.os.Handler, androidx.media3.exoplayer.audio.AudioRendererEventListener, androidx.media3.exoplayer.audio.AudioSink);
}
-keep class androidx.media3.decoder.ffmpeg.** { *; }
-keep class com.phosphor.player.playback.WmaNative { *; }
-keep class com.phosphor.player.playback.WmaLog { *; }
-keep class com.phosphor.player.playback.ContentWma { *; }
-keep class com.phosphor.player.playback.AsfExtractor { *; }
-keep class com.phosphor.player.playback.PhosphorExtractorsFactory { *; }
-keep class com.phosphor.player.playback.PhosphorMediaSourceFactory { *; }
-keep class com.phosphor.player.playback.PhosphorRenderersFactory { *; }
