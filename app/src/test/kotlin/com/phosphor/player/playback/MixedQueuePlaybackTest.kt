// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback

import android.net.Uri
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.TransferListener
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.BaseRenderer
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.BaseMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.test.core.app.ApplicationProvider
import com.phosphor.playback.PlayStatus
import com.phosphor.playback.PlaylistController
import com.phosphor.playback.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * A WMA that the demuxer rejects must not freeze the tracks around it.
 * The player here is the same shape as PlaybackService: one playlist, pause at
 * the end of each item, and a source error marks that row and moves on.
 */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MixedQueuePlaybackTest {
    @Test
    fun mp3sPlayWhenTheMiddleFileIsWma() {
        val playlist = PlaylistController()
        playlist.add(
            listOf(
                Track(0, "file:///music/a.mp3", "A", "", "", 1_000),
                Track(1, "file:///music/b.wma", "B", "", "", 1_000),
                Track(2, "file:///music/c.mp3", "C", "", "", 1_000),
            ),
        )
        playlist.playAt(0)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val player = ExoPlayer.Builder(context)
            .setMediaSourceFactory(QueueSources(playlist))
            .setRenderersFactory { _, _, _, _, _ -> arrayOf(QueueClockRenderer()) }
            .build()
        val heard = LinkedHashSet<Int>()
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) heard += player.currentMediaItemIndex
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                    player.playbackState != Player.STATE_ENDED
                ) {
                    playlist.onEnded()
                    playCurrent(player, playlist)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                assertTrue(QueueGuard.sourceFailure(error))
                val index = player.currentMediaItemIndex
                if (index in playlist.tracks().indices) playlist.markUnplayable(index)
                val currentFailed = index == playlist.currentIndex
                if (currentFailed && !playlist.moveToPlayable()) {
                    player.pause()
                    return
                }
                playCurrent(player, playlist, keepPosition = !currentFailed)
            }
        })
        player.pauseAtEndOfMediaItems = true
        playCurrent(player, playlist)
        repeat(8) {
            shadowOf(player.playbackLooper).idleFor(500, TimeUnit.MILLISECONDS)
            shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS)
        }
        assertNull(player.playerError?.errorCodeName, player.playerError)
        assertTrue("heard=$heard", heard.contains(0))
        assertTrue("heard=$heard", heard.contains(2))
        assertFalse(heard.contains(1))
        assertFalse(playlist.tracks()[1].playable)
        assertTrue(playlist.tracks()[0].playable)
        assertTrue(playlist.tracks()[2].playable)
        assertEquals(PlayStatus.PLAYING, playlist.status)
        assertEquals("CAN'T PLAY WMA", QueueGuard.notice(playlist.tracks()[1].uri))
        player.release()
    }

    private fun playCurrent(player: ExoPlayer, playlist: PlaylistController, keepPosition: Boolean = false) {
        if (playlist.current()?.playable == false && !playlist.moveToPlayable()) {
            player.pause()
            return
        }
        val items = playlist.tracks().mapIndexed { index, track ->
            MediaItem.Builder()
                .setUri(Uri.parse(track.uri))
                .setMediaId("queue:$index")
                .setTag(if (track.playable) "play" else "skip")
                .build()
        }
        val index = playlist.currentIndex.coerceIn(0, items.lastIndex)
        player.setMediaItems(items, index, if (keepPosition) playlist.positionMs else 0L)
        player.prepare()
        if (playlist.status == PlayStatus.PLAYING) player.play() else player.pause()
    }
}

@UnstableApi
private class QueueSources(private val playlist: PlaylistController) : MediaSource.Factory {
    override fun setDrmSessionManagerProvider(drmSessionManagerProvider: DrmSessionManagerProvider): MediaSource.Factory = this

    override fun setLoadErrorHandlingPolicy(loadErrorHandlingPolicy: LoadErrorHandlingPolicy): MediaSource.Factory = this

    override fun getSupportedTypes(): IntArray = intArrayOf(C.CONTENT_TYPE_OTHER)

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val index = mediaItem.mediaId.substringAfterLast(':').toIntOrNull()
        val track = index?.let { playlist.tracks().getOrNull(it) }
        if (track != null && track.playable && track.uri.endsWith(".wma")) return BrokenFile(mediaItem)
        val silence = SilenceMediaSource(250_000L)
        if (silence.canUpdateMediaItem(mediaItem)) silence.updateMediaItem(mediaItem)
        return silence
    }
}

/** A container the extractor cannot open. The rest of the queue has to survive it. */
@UnstableApi
private class BrokenFile(private val item: MediaItem) : BaseMediaSource() {
    override fun getMediaItem(): MediaItem = item

    override fun prepareSourceInternal(mediaTransferListener: TransferListener?) = Unit

    override fun maybeThrowSourceInfoRefreshError() {
        throw IOException("wma")
    }

    override fun createPeriod(id: MediaSource.MediaPeriodId, allocator: Allocator, startPositionUs: Long): androidx.media3.exoplayer.source.MediaPeriod {
        throw IllegalStateException("broken file has no period")
    }

    override fun releasePeriod(mediaPeriod: androidx.media3.exoplayer.source.MediaPeriod) = Unit

    override fun releaseSourceInternal() = Unit
}

/** Reads silence only up to the playback position, so a short item can end. */
private class QueueClockRenderer : BaseRenderer(C.TRACK_TYPE_AUDIO) {
    private val formatHolder = FormatHolder()
    private val buffer = DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL)
    private var formatRead = false
    private var ended = false
    private var holding = false

    override fun getName(): String = "ClockedAudio"

    override fun supportsFormat(format: Format): Int = RendererCapabilities.create(C.FORMAT_HANDLED)

    override fun isReady(): Boolean = formatRead

    override fun isEnded(): Boolean = ended

    override fun onPositionReset(positionUs: Long, joining: Boolean) {
        super.onPositionReset(positionUs, joining)
        ended = false
        holding = false
    }

    override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
        if (ended) return
        while (true) {
            if (!holding) {
                buffer.clear()
                when (readSource(formatHolder, buffer, 0)) {
                    C.RESULT_FORMAT_READ -> {
                        formatRead = true
                        continue
                    }
                    C.RESULT_BUFFER_READ -> {
                        if (buffer.isEndOfStream()) {
                            ended = true
                            return
                        }
                        holding = true
                    }
                    else -> return
                }
            }
            if (holding && buffer.timeUs > positionUs) return
            holding = false
        }
    }
}
