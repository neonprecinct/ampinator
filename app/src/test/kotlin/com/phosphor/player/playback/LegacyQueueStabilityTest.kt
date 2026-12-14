// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback

import android.media.session.MediaController
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.session.legacy.MediaControllerCompat
import androidx.media3.session.legacy.MediaMetadataCompat
import androidx.media3.session.legacy.MediaSessionCompat
import androidx.media3.session.legacy.PlaybackStateCompat
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.BaseRenderer
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaBrowser
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.test.core.app.ApplicationProvider
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.phosphor.playback.AutoCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/**
 * Connects the way Android Auto does: a legacy MediaControllerCompat for the player queue,
 * and a MediaBrowser for the Now Playing browse node.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LegacyQueueStabilityTest {
    @Test
    fun artworkAndSeeksDoNotRepublishTheQueue() {
        val harness = Harness()
        harness.setQueue(50)
        val afterSet = harness.timelineChanges
        val queueAfterSet = harness.queueChanges
        val ids = harness.publishedQueueIds()
        val queueIdentity = harness.queueListIdentity()
        assertEquals(List(50) { AutoCatalog.itemId(AutoCatalog.QUEUE, it) }, ids)
        harness.seek(4)
        repeat(8) { harness.tick() }
        shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS)
        harness.replaceCurrentArtwork(byteArrayOf(9, 9, 9))
        harness.idle()
        assertEquals(afterSet, harness.timelineChanges)
        assertEquals(queueAfterSet, harness.queueChanges)
        assertEquals(queueIdentity, harness.queueListIdentity())
        assertEquals(ids, harness.publishedQueueIds())
        assertEquals(4, harness.player.currentMediaItemIndex)
        harness.release()
    }

    @Test
    fun playbackPositionDoesNotChangeThePublishedQueue() {
        val harness = Harness(seekable = true)
        harness.setQueue(40)
        val ids = harness.publishedQueueIds()
        val queueChanges = harness.queueChanges
        val timeline = harness.timelineChanges
        val queueIdentity = harness.queueListIdentity()
        assertEquals(List(40) { AutoCatalog.itemId(AutoCatalog.QUEUE, it) }, ids)
        harness.seek(2)
        repeat(15) { harness.tick() }
        assertTrue("position=${harness.player.currentPosition}", harness.player.currentPosition > 5_000L)
        harness.player.play()
        shadowOf(harness.exo.playbackLooper).idleFor(2, TimeUnit.SECONDS)
        shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS)
        harness.replaceCurrentArtwork(byteArrayOf(1, 2, 3, 4))
        harness.idle()
        val position = harness.compat.playbackState?.position ?: -1L
        assertTrue("playback position=$position", position > 500L)
        assertEquals(timeline, harness.timelineChanges)
        assertEquals(queueChanges, harness.queueChanges)
        assertEquals(queueIdentity, harness.queueListIdentity())
        assertEquals(ids, harness.publishedQueueIds())
        assertEquals(List(40) { it.toLong() }, harness.publishedQueueItemIds())
        harness.release()
    }

    @Test
    fun nowPlayingFolderReturnsEverySongAcrossPages() {
        val harness = Harness()
        harness.subscribeNowPlaying()
        val ids = ArrayList<String>()
        var page = 0
        while (page < 10) {
            val items = harness.nowPlayingPage(page, 20)
            if (items.isEmpty()) break
            assertTrue(items.all { it.mediaMetadata.isPlayable == true && it.mediaMetadata.isBrowsable != true })
            ids += items.map { it.mediaId }
            page++
        }
        assertEquals(List(120) { AutoCatalog.itemId(AutoCatalog.QUEUE, it) }, ids)
        harness.release()
    }

    @Test
    fun thirtySecondsOfPlaybackDoesNotResetTheQueue() {
        val harness = Harness(seekable = true)
        harness.setQueue(60)
        harness.subscribeNowPlaying()
        val pagesBefore = (0 until 3).map { page ->
            harness.nowPlayingPage(page, 20).map { it.mediaId }
        }
        harness.player.play()
        harness.idle()
        shadowOf(harness.exo.playbackLooper).idleFor(1, TimeUnit.SECONDS)
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
        val queueChanges = harness.queueChanges
        val identity = harness.queueListIdentity()
        val ids = harness.publishedQueueIds()
        val children = harness.childrenChanges
        val playback = harness.playbackChanges
        val timeline = harness.timelineChanges
        val metadata = harness.metadataChanges
        val extras = harness.extrasChanges
        shadowOf(harness.exo.playbackLooper).idleFor(30, TimeUnit.SECONDS)
        shadowOf(Looper.getMainLooper()).idleFor(30, TimeUnit.SECONDS)
        harness.idle()
        Log.i(
            "PhosphorAuto",
            "30s playbackDelta=${harness.playbackChanges - playback} queueDelta=${harness.queueChanges - queueChanges} " +
                "childrenDelta=${harness.childrenChanges - children} timelineDelta=${harness.timelineChanges - timeline} " +
                "metadataDelta=${harness.metadataChanges - metadata}",
        )
        assertEquals(queueChanges, harness.queueChanges)
        assertEquals(identity, harness.queueListIdentity())
        assertEquals(ids, harness.publishedQueueIds())
        assertEquals(List(60) { AutoCatalog.itemId(AutoCatalog.QUEUE, it) }, ids)
        assertEquals(children, harness.childrenChanges)
        assertEquals(timeline, harness.timelineChanges)
        assertEquals(metadata, harness.metadataChanges)
        assertEquals(extras, harness.extrasChanges)
        assertEquals(playback, harness.playbackChanges)
        val pagesAfter = (0 until 3).map { page ->
            harness.nowPlayingPage(page, 20).map { it.mediaId }
        }
        assertEquals(pagesBefore, pagesAfter)
        assertEquals(List(20) { AutoCatalog.itemId(AutoCatalog.QUEUE, it) }, pagesAfter[0])
        assertEquals(List(20) { AutoCatalog.itemId(AutoCatalog.QUEUE, it + 40) }, pagesAfter[2])
        harness.release()
    }

    @Test
    fun playAfterCarRouteLossRestartsWithoutRecreatingThePlayer() {
        val harness = Harness(seekable = true)
        harness.setQueue(55)
        val output = PhoneOutput()
        harness.player.play()
        harness.idle()
        assertTrue(harness.player.playWhenReady)
        assertEquals(55, harness.player.mediaItemCount)
        val queueIdentity = harness.queueListIdentity()
        val queueIds = harness.publishedQueueIds()
        val queueChanges = harness.queueChanges
        // The car route disappearing releases the AudioTrack. ExoPlayer is left idle and
        // play() does not prepare again, which is why playback stayed dead until a force stop.
        output.onRouteLost("android auto disconnect")
        harness.exo.stop()
        harness.idle()
        assertEquals(Player.STATE_IDLE, harness.player.playbackState)
        assertTrue(output.needsRebuild(harness.player))
        harness.player.play()
        harness.idle()
        assertEquals(Player.STATE_IDLE, harness.player.playbackState)
        output.rebuild(harness.exo, resume = true)
        harness.idle()
        assertTrue(
            "state=${harness.player.playbackState} error=${harness.player.playerError} ready=${harness.player.playWhenReady}",
            harness.player.playWhenReady && harness.player.playerError == null &&
                (harness.player.playbackState == Player.STATE_READY || harness.player.playbackState == Player.STATE_BUFFERING),
        )
        assertTrue(harness.player.isPlaying || harness.player.playbackState == Player.STATE_BUFFERING)
        assertEquals(55, harness.player.mediaItemCount)
        assertEquals(queueIds, harness.publishedQueueIds())
        assertEquals(queueChanges, harness.queueChanges)
        assertEquals(queueIdentity, harness.queueListIdentity())
        assertTrue(!output.needsRebuild(harness.player))
        harness.release()
    }

    @Test
    fun playAfterBecomingNoisyRebuildsThePhoneTrack() {
        val harness = Harness(seekable = true)
        harness.setQueue(8)
        val output = PhoneOutput()
        harness.player.play()
        harness.idle()
        harness.player.pause()
        harness.idle()
        assertEquals(Player.STATE_READY, harness.player.playbackState)
        assertTrue(!output.needsRebuild(harness.player))
        output.onRouteLost("becoming noisy")
        assertTrue(output.needsRebuild(harness.player))
        val queueChanges = harness.queueChanges
        val identity = harness.queueListIdentity()
        output.rebuild(harness.exo, resume = true)
        harness.idle()
        assertTrue(
            "state=${harness.player.playbackState} error=${harness.player.playerError}",
            harness.player.playWhenReady && harness.player.playerError == null &&
                (harness.player.playbackState == Player.STATE_READY || harness.player.playbackState == Player.STATE_BUFFERING),
        )
        assertEquals(8, harness.player.mediaItemCount)
        assertEquals(queueChanges, harness.queueChanges)
        assertEquals(identity, harness.queueListIdentity())
        assertTrue(!output.needsRebuild(harness.player))
        harness.release()
    }

    @Test
    fun fixedPlaybackDoesNotRepublishQueueOrNowPlaying() {
        val harness = Harness(seekable = true)
        harness.setQueue(50)
        harness.subscribeNowPlaying()
        val baselineTimeline = harness.timelineChanges
        val baselineChildren = harness.childrenChanges
        val baselineQueue = harness.queueChanges
        val baselineIds = harness.publishedQueueIds()
        val baselineIdentity = harness.queueListIdentity()
        assertEquals(50, baselineIds.size)

        harness.seek(1)
        harness.seek(7)
        repeat(12) { harness.tick() }
        shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS)
        harness.noteArtworkWithoutReplacing()

        Log.i(
            "PhosphorAuto",
            "timelineDelta=${harness.timelineChanges - baselineTimeline} queueDelta=${harness.queueChanges - baselineQueue} " +
                "childrenDelta=${harness.childrenChanges - baselineChildren} " +
                "metadata=${harness.metadataChanges} playback=${harness.playbackChanges} extras=${harness.extrasChanges} index=${harness.player.currentMediaItemIndex}",
        )
        assertEquals(0, harness.timelineChanges - baselineTimeline)
        assertEquals(0, harness.queueChanges - baselineQueue)
        assertEquals(baselineIdentity, harness.queueListIdentity())
        assertEquals(baselineIds, harness.publishedQueueIds())
        assertEquals(0, harness.childrenChanges - baselineChildren)
        assertEquals(7, harness.player.currentMediaItemIndex)
        assertEquals(0, harness.extrasChanges)
        harness.assertTransportAndDuration()
        harness.release()
    }

    private class Harness(seekable: Boolean = false) {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val exo: ExoPlayer = if (seekable) {
            ExoPlayer.Builder(context)
                .setMediaSourceFactory(KnownDurationSources())
                .setRenderersFactory { _, _, _, _, _ -> arrayOf(ClockedAudioRenderer()) }
                .build()
        } else {
            ExoPlayer.Builder(context).build()
        }
        val player: androidx.media3.common.Player = AutoPlayer(exo) { null }
        val session: MediaLibrarySession
        val compat: MediaControllerCompat
        var queueChanges = 0
        var metadataChanges = 0
        var extrasChanges = 0
        var playbackChanges = 0
        var childrenChanges = 0
        var timelineChanges = 0
        val timelineReasons = ArrayList<Int>()
        private var browser: MediaBrowser? = null

        init {
            player.addListener(object : androidx.media3.common.Player.Listener {
                override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                    timelineChanges++
                    timelineReasons += reason
                }
            })
            session = MediaLibrarySession.Builder(context, player, Callback())
                .setId("probe-${System.nanoTime()}")
                .stableAutoQueue()
                .build()
            var type: Class<*>? = session.javaClass
            var method: java.lang.reflect.Method? = null
            while (type != null && method == null) {
                method = type.declaredMethods.firstOrNull { it.name == "getSessionCompat" }
                type = type.superclass
            }
            val found = method ?: error("getSessionCompat missing")
            found.isAccessible = true
            val legacy = found.invoke(session) as MediaSessionCompat
            compat = legacy.controller
            compat.registerCallback(object : MediaControllerCompat.Callback() {
                override fun onQueueChanged(queue: MutableList<MediaSessionCompat.QueueItem>?) {
                    queueChanges++
                    Log.i("PhosphorAuto", "onQueueChanged size=${queue?.size} ids=${queue?.take(3)?.joinToString { it.queueId.toString() }}")
                }

                override fun onMetadataChanged(metadata: MediaMetadataCompat?) {
                    metadataChanges++
                    Log.i("PhosphorAuto", "onMetadataChanged title=${metadata?.getString(MediaMetadataCompat.METADATA_KEY_TITLE)}")
                }

                override fun onExtrasChanged(extras: android.os.Bundle?) {
                    extrasChanges++
                    Log.i("PhosphorAuto", "onExtrasChanged")
                }

                override fun onPlaybackStateChanged(state: PlaybackStateCompat?) {
                    playbackChanges++
                    Log.i(
                        "PhosphorAuto",
                        "onPlaybackStateChanged n=$playbackChanges state=${state?.state} pos=${state?.position}",
                    )
                }
            }, Handler(Looper.getMainLooper()))
            idle()
        }

        fun setQueue(count: Int) {
            val items = List(count) { index ->
                MediaItem.Builder()
                    .setMediaId(AutoCatalog.itemId(AutoCatalog.QUEUE, index))
                    .setUri(Uri.parse("https://example.com/track-$index.mp3"))
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle("Song $index")
                            .setArtist("Artist $index")
                            .setAlbumTitle("Album")
                            .setDurationMs(180_000L)
                            .setIsPlayable(true)
                            .build(),
                    )
                    .build()
            }
            player.setMediaItems(items, 0, 0)
            player.prepare()
            idle()
        }

        fun seek(index: Int) {
            player.seekTo(index, 0)
            idle()
        }

        fun tick() {
            player.seekTo(player.currentPosition + 1_000L)
            idle()
        }

        fun replaceCurrentArtwork(bytes: ByteArray) {
            val index = player.currentMediaItemIndex
            val item = player.getMediaItemAt(index)
            val metadata = item.mediaMetadata.buildUpon()
                .setArtworkData(bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                .build()
            player.replaceMediaItem(index, item.buildUpon().setMediaMetadata(metadata).build())
            idle()
        }

        fun noteArtworkWithoutReplacing() {
            Log.i("PhosphorAuto", "artwork cached replaceMediaItem=false")
            idle()
        }

        private fun rawQueue(): Any? {
            val impl = sessionImpl()
            val field = declaredField(impl.javaClass, "mQueue")
            field.isAccessible = true
            return field.get(impl)
        }

        fun publishedQueue(): List<MediaSessionCompat.QueueItem> {
            val queue = rawQueue() as? List<*> ?: return emptyList()
            return queue.map { it as MediaSessionCompat.QueueItem }
        }

        fun publishedQueueIds(): List<String> =
            publishedQueue().map { item -> item.description.mediaId ?: "" }

        fun publishedQueueItemIds(): List<Long> = publishedQueue().map { it.queueId }

        /** Identity of the list object last passed to setQueue. A new publish replaces it. */
        fun queueListIdentity(): Int = System.identityHashCode(rawQueue())

        fun nowPlayingPage(page: Int, pageSize: Int): List<MediaItem> {
            val connected = browser ?: error("browser")
            val future = connected.getChildren(AutoCatalog.NOW_PLAYING, page, pageSize, null)
            idle()
            return future.get(5, TimeUnit.SECONDS).value?.toList().orEmpty()
        }

        fun assertTransportAndDuration() {
            idle()
            val framework = sessionTokenMediaSession()
            val platform = MediaController(context, framework.sessionToken)
            // Robolectric does not connect ISessionController to the local session, so SystemUI's
            // transport controls would no-op. Point both controllers at a binder that posts into the
            // session callback handler, which is where those controls land on a device.
            val bridge = SessionBinder(framework, ::sessionImpl)
            bridge.install(platform)
            bridge.install(frameworkController(compat))
            idle()
            val published = publishedMetadata()
            val duration = published?.getLong(MediaMetadataCompat.METADATA_KEY_DURATION) ?: -1L
            val actions = compat.playbackState?.actions ?: platform.playbackState?.actions ?: 0L
            assertTrue(
                "duration=$duration published=$published platform=${platform.metadata} legacy=${compat.metadata}",
                duration > 0,
            )
            assertTrue(
                "actions=$actions state=${platform.playbackState}",
                actions and PlaybackState.ACTION_SEEK_TO != 0L &&
                    actions and PlaybackState.ACTION_PLAY_PAUSE != 0L &&
                    actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L &&
                    actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L,
            )
            val timelinesBefore = timelineChanges
            val before = player.currentMediaItemIndex
            platform.transportControls.skipToNext()
            idle()
            assertEquals(before + 1, player.currentMediaItemIndex)
            platform.transportControls.skipToPrevious()
            idle()
            assertEquals(before, player.currentMediaItemIndex)
            compat.transportControls.skipToNext()
            idle()
            assertEquals(before + 1, player.currentMediaItemIndex)
            compat.transportControls.skipToPrevious()
            idle()
            assertEquals(before, player.currentMediaItemIndex)
            platform.transportControls.play()
            idle()
            assertTrue(
                "playWhenReady state=${player.playbackState} error=${player.playerError}",
                player.playWhenReady && player.isPlaying,
            )
            val running = compat.playbackState
            assertTrue(
                "speed=${running?.playbackSpeed} state=${running?.state} exo=${player.playbackState} playing=${player.isPlaying}",
                running != null && running.playbackSpeed > 0f,
            )
            val start = running!!.position
            shadowOf(exo.playbackLooper).idleFor(2, TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS)
            val advanced = compat.playbackState?.position ?: -1L
            assertTrue("position $start -> $advanced", advanced > start + 500)
            platform.transportControls.pause()
            idle()
            assertTrue(!player.playWhenReady)
            platform.transportControls.seekTo(60_000L)
            idle()
            assertTrue(
                "position=${player.currentPosition} state=${player.playbackState} error=${player.playerError}",
                kotlin.math.abs(player.currentPosition - 60_000L) < 2_000L,
            )
            val playing = compat.playbackState
            assertTrue(playing != null && playing.lastPositionUpdateTime > 0L)
            assertEquals("timeline republished by transport", timelinesBefore, timelineChanges)
            val notification = transportNotification(
                context = context,
                channelId = "playback",
                smallIcon = android.R.drawable.ic_media_play,
                session = session,
                title = "Song",
                text = "Artist",
                playing = player.playWhenReady,
                largeIcon = null,
            )
            val titles = notification.actions?.map { it.title?.toString() }.orEmpty()
            assertEquals(listOf("Previous", "Play", "Next"), titles)
            assertNotNull(notification.extras.getParcelable("android.mediaSession", android.os.Parcelable::class.java))
        }

        private fun publishedMetadata(): MediaMetadataCompat? {
            val impl = sessionImpl()
            val field = declaredField(impl.javaClass, "mMetadata")
            field.isAccessible = true
            return field.get(impl) as MediaMetadataCompat?
        }

        private fun frameworkController(controller: MediaControllerCompat): MediaController {
            val implField = declaredField(controller.javaClass, "mImpl")
            implField.isAccessible = true
            val impl = implField.get(controller)
            val fwk = declaredField(impl.javaClass, "mControllerFwk")
            fwk.isAccessible = true
            return fwk.get(impl) as MediaController
        }

        private fun declaredField(type: Class<*>, name: String): java.lang.reflect.Field {
            var current: Class<*>? = type
            while (current != null) {
                val found = current.declaredFields.firstOrNull { it.name == name }
                if (found != null) return found
                current = current.superclass
            }
            error("$name missing on $type")
        }

        private fun sessionImpl(): Any {
            val legacy = sessionCompat()
            var type: Class<*>? = legacy.javaClass
            var field: java.lang.reflect.Field? = null
            while (type != null && field == null) {
                field = type.declaredFields.firstOrNull { it.name == "mImpl" }
                type = type.superclass
            }
            val found = field ?: error("mImpl missing")
            found.isAccessible = true
            return found.get(legacy)
        }

        private fun sessionCompat(): MediaSessionCompat {
            var type: Class<*>? = session.javaClass
            var method: java.lang.reflect.Method? = null
            while (type != null && method == null) {
                method = type.declaredMethods.firstOrNull { it.name == "getSessionCompat" }
                type = type.superclass
            }
            val found = method ?: error("getSessionCompat missing")
            found.isAccessible = true
            return found.invoke(session) as MediaSessionCompat
        }

        private fun sessionTokenMediaSession(): android.media.session.MediaSession {
            var type: Class<*>? = session.javaClass
            var method: java.lang.reflect.Method? = null
            while (type != null && method == null) {
                method = type.declaredMethods.firstOrNull { it.name == "getSessionCompat" }
                type = type.superclass
            }
            val legacy = (method ?: error("getSessionCompat missing")).apply { isAccessible = true }.invoke(session) as MediaSessionCompat
            return legacy.mediaSession as android.media.session.MediaSession
        }

        fun subscribeNowPlaying() {
            val future = MediaBrowser.Builder(context, session.token)
                .setListener(object : MediaBrowser.Listener {
                    override fun onChildrenChanged(
                        browser: MediaBrowser,
                        parentId: String,
                        itemCount: Int,
                        params: MediaLibraryService.LibraryParams?,
                    ) {
                        if (parentId == AutoCatalog.NOW_PLAYING) {
                            childrenChanges++
                            Log.i("PhosphorAuto", "onChildrenChanged parent=$parentId")
                        }
                    }
                })
                .buildAsync()
            idle()
            browser = future.get(5, TimeUnit.SECONDS)
            browser?.subscribe(AutoCatalog.NOW_PLAYING, null)
            idle()
        }

        fun idle() {
            shadowOf(exo.playbackLooper).idle()
            shadowOf(Looper.getMainLooper()).idle()
        }

        fun release() {
            browser?.release()
            session.release()
            exo.release()
        }
    }

    private class Callback : MediaLibrarySession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult = MediaSession.ConnectionResult.accept(
            MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS,
            MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS,
        )

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = MediaItem.Builder()
                .setMediaId(AutoCatalog.ROOT)
                .setMediaMetadata(MediaMetadata.Builder().setTitle("Phosphor").setIsBrowsable(true).build())
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val entries = if (parentId == AutoCatalog.NOW_PLAYING) {
                AutoCatalog.nowPlayingEntries(List(120) { index ->
                    com.phosphor.playback.Track(index.toLong(), "u$index", "Song $index", "Artist", "Album", 1)
                })
            } else {
                emptyList()
            }
            val items = AutoCatalog.page(entries, page, pageSize).map { entry ->
                MediaItem.Builder().setMediaId(entry.id).setMediaMetadata(
                    MediaMetadata.Builder().setTitle(entry.title).setIsPlayable(entry.playable).setIsBrowsable(entry.browsable).build(),
                ).build()
            }
            return Futures.immediateFuture(LibraryResult.ofItemList(items, params))
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: android.os.Bundle,
        ): ListenableFuture<SessionResult> = Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
    }
}

/**
 * Robolectric's media session service is not running, so [MediaController.TransportControls]
 * calls a binder that never reaches the local session. This binder posts into that session's
 * callback handler, which is the platform path those controls use on a device.
 */
private class SessionBinder(
    private val session: android.media.session.MediaSession,
    private val sessionImpl: () -> Any,
) : java.lang.reflect.InvocationHandler {
    private val iface = Class.forName("android.media.session.ISessionController")
    private val proxy = java.lang.reflect.Proxy.newProxyInstance(iface.classLoader, arrayOf(iface), this)

    fun install(controller: MediaController) {
        var type: Class<*>? = controller.javaClass
        var field: java.lang.reflect.Field? = null
        while (type != null && field == null) {
            field = type.declaredFields.firstOrNull { it.name == "mSessionBinder" }
            type = type.superclass
        }
        val found = field ?: error("mSessionBinder missing")
        found.isAccessible = true
        found.set(controller, proxy)
    }

    override fun invoke(proxy: Any, method: java.lang.reflect.Method, args: Array<out Any>?): Any? {
        if (method.declaringClass == Any::class.java) {
            return when (method.name) {
                "toString" -> "SessionBinder"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.getOrNull(0)
                else -> null
            }
        }
        when (method.name) {
            "play" -> post(MSG_PLAY, null)
            "pause" -> post(MSG_PAUSE, null)
            "next" -> post(MSG_NEXT, null)
            "previous" -> post(MSG_PREVIOUS, null)
            "seekTo" -> post(MSG_SEEK, (args?.getOrNull(1) as? Long) ?: 0L)
            "getMetadata" -> return publishedMetadata()?.let { it.mediaMetadata }
            "getPlaybackState" -> return compatPlaybackState()?.let { state ->
                state.javaClass.getMethod("getPlaybackState").invoke(state)
            }
            else -> return defaultValue(method.returnType)
        }
        return defaultValue(method.returnType)
    }

    private fun post(what: Int, obj: Any?) {
        val handlerField = session.javaClass.getDeclaredField("mCallback")
        handlerField.isAccessible = true
        val handler = handlerField.get(session)
        val callerClass = Class.forName("android.media.session.MediaSessionManager\$RemoteUserInfo")
        val caller = callerClass.getConstructor(String::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            .newInstance("com.phosphor.player", android.os.Process.myPid(), android.os.Process.myUid())
        val post = handler.javaClass.getDeclaredMethod(
            "post",
            callerClass,
            Int::class.javaPrimitiveType,
            Any::class.java,
            android.os.Bundle::class.java,
            Long::class.javaPrimitiveType,
        )
        post.isAccessible = true
        post.invoke(handler, caller, what, obj, null, 0L)
    }

    private fun publishedMetadata(): MediaMetadataCompat? {
        val impl = sessionImpl()
        val field = field(impl.javaClass, "mMetadata")
        field.isAccessible = true
        return field.get(impl) as MediaMetadataCompat?
    }

    private fun compatPlaybackState(): PlaybackStateCompat? {
        val impl = sessionImpl()
        val field = field(impl.javaClass, "mPlaybackState")
        field.isAccessible = true
        return field.get(impl) as PlaybackStateCompat?
    }

    private fun field(type: Class<*>, name: String): java.lang.reflect.Field {
        var current: Class<*>? = type
        while (current != null) {
            val found = current.declaredFields.firstOrNull { it.name == name }
            if (found != null) return found
            current = current.superclass
        }
        error("$name missing on $type")
    }

    private fun defaultValue(type: Class<*>): Any? = when (type) {
        java.lang.Boolean.TYPE -> false
        java.lang.Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Float.TYPE -> 0f
        java.lang.Double.TYPE -> 0.0
        java.lang.Void.TYPE -> null
        else -> null
    }

    companion object {
        private const val MSG_PLAY = 7
        private const val MSG_PAUSE = 12
        private const val MSG_NEXT = 14
        private const val MSG_PREVIOUS = 15
        private const val MSG_SEEK = 18
    }
}

/** Timeline windows are seekable with a known duration before ExoPlayer's source update. */
private class KnownDurationSources : MediaSource.Factory {
    override fun setDrmSessionManagerProvider(drmSessionManagerProvider: DrmSessionManagerProvider): MediaSource.Factory = this

    override fun setLoadErrorHandlingPolicy(loadErrorHandlingPolicy: LoadErrorHandlingPolicy): MediaSource.Factory = this

    override fun getSupportedTypes(): IntArray = intArrayOf(C.CONTENT_TYPE_OTHER)

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val durationMs = mediaItem.mediaMetadata.durationMs ?: 180_000L
        val source = SilenceMediaSource(durationMs * 1_000L)
        if (source.canUpdateMediaItem(mediaItem)) source.updateMediaItem(mediaItem)
        return source
    }
}

/** Reads silence only up to the playback position, so the clock can advance instead of ending immediately. */
private class ClockedAudioRenderer : BaseRenderer(C.TRACK_TYPE_AUDIO) {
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
