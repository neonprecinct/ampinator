// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import com.phosphor.playback.Track

@UnstableApi
internal class PhosphorExtractorsFactory : ExtractorsFactory {
    private val defaults = DefaultExtractorsFactory()
    private var logged = false

    override fun createExtractors(): Array<Extractor> {
        return arrayOf(AsfExtractor(), *defaults.createExtractors())
    }

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> {
        if (!logged) {
            logged = true
            WmaLog.i("stage=extractor factory scheme=${uri.scheme} uri=${uri.toString().take(180)}")
        }
        return createExtractors()
    }
}

/**
 * A track already marked unplayable becomes a millisecond of silence so ExoPlayer
 * can keep the rest of the queue. The playlist skips that row before it is heard.
 */
@UnstableApi
internal class PhosphorMediaSourceFactory(
    context: Context,
    private val tracks: () -> List<Track>,
) : MediaSource.Factory {
    private val base = DefaultMediaSourceFactory(context, PhosphorExtractorsFactory())

    override fun setDrmSessionManagerProvider(drmSessionManagerProvider: DrmSessionManagerProvider): MediaSource.Factory {
        base.setDrmSessionManagerProvider(drmSessionManagerProvider)
        return this
    }

    override fun setLoadErrorHandlingPolicy(loadErrorHandlingPolicy: LoadErrorHandlingPolicy): MediaSource.Factory {
        base.setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
        return this
    }

    override fun getSupportedTypes(): IntArray = base.supportedTypes

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val index = mediaItem.mediaId.substringAfterLast(':').toIntOrNull()
        val track = index?.let { tracks().getOrNull(it) }
        if (track != null && !track.playable) {
            val silence = SilenceMediaSource(1_000L)
            if (silence.canUpdateMediaItem(mediaItem)) silence.updateMediaItem(mediaItem)
            return silence
        }
        return base.createMediaSource(mediaItem)
    }
}

internal object QueueGuard {
    /** A bad file, not a lost speaker. AudioTrack failures stay on the route-rebuild path. */
    fun sourceFailure(error: PlaybackException): Boolean {
        val code = error.errorCode
        if (code in 2000..2008 || code in 3001..3004 || code in 4001..4006 || code in 6000..6999) return true
        return (error as? ExoPlaybackException)?.type == ExoPlaybackException.TYPE_SOURCE
    }

    fun notice(uri: String): String {
        val ext = uri.substringAfterLast('.').substringBefore('?').lowercase()
        return if (ext == "wma") "CAN'T PLAY WMA" else "SKIPPED UNPLAYABLE"
    }

    /** Walks the cause chain so the skip toast can show the parser or decoder text. */
    fun describe(error: Throwable): String {
        val parts = ArrayList<String>()
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < 6) {
            val message = current.message?.trim().orEmpty()
            if (message.isNotEmpty() && message !in parts) parts += message
            current = current.cause
            depth++
        }
        return parts.joinToString(" / ").ifBlank { error.javaClass.simpleName }.take(400)
    }
}
