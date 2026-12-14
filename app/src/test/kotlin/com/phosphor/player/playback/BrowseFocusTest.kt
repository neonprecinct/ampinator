// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback

import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaBrowser
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import com.phosphor.playback.AutoCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The letter page Nathan sees after backing out of an album. A second load, a subscribe,
 * artwork, or playback must not publish a new list and must not notify Auto.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BrowseFocusTest {
    @Test
    fun letterPageStaysCachedAcrossNavigationMetadataArtworkAndPlayback() {
        var key = "lib-1"
        var playbackPosition = 0L
        var artworkBytes = 0
        val builds = AtomicInteger()
        val browse = newBrowse(
            key = { key },
            entries = { parent ->
                builds.incrementAndGet()
                when (parent) {
                    "aletter:B" -> blueAlbums()
                    AutoCatalog.ALBUMS -> listOf(
                        AutoCatalog.Entry("aletter:B", "B", playable = false, browsable = true),
                    )
                    else -> emptyList()
                }
            },
        )
        val first = children(browse, "aletter:B")
        assertEquals(3, first.size)
        assertEquals(1, builds.get())
        val letter = children(browse, AutoCatalog.ALBUMS).single()
        assertEquals(LIST, letter.mediaMetadata.extras?.getInt(BROWSABLE_STYLE))
        assertTrue(letter.mediaMetadata.isBrowsable == true)
        val built = builds.get()
        for (item in first) {
            assertEquals(LIST, item.mediaMetadata.extras?.getInt(BROWSABLE_STYLE))
            assertFalse(item.mediaMetadata.extras?.getInt(BROWSABLE_STYLE) == GRID)
            assertNull(item.mediaMetadata.artist?.toString())
            assertNull(item.mediaMetadata.artworkData)
            val uri = item.mediaMetadata.artworkUri.toString()
            assertTrue(uri.startsWith("content://com.phosphor.player.skinart/"))
            assertFalse(uri.contains("albumart"))
        }
        playbackPosition += 15_000
        artworkBytes = 9_999
        SkinArtStore.bump()
        val second = children(browse, "aletter:B")
        assertEquals(built, builds.get())
        assertEquals(snapshot(first), snapshot(second))
        assertSame(first[0], second[0])
        assertSame(first[0], item(browse, first[0].mediaId))
        browse.invalidateFamily("queue")
        browse.invalidateFamily("playlists")
        val afterQueue = children(browse, "aletter:B")
        assertSame(first[0], afterQueue[0])
        assertEquals(built, builds.get())
        assertTrue(playbackPosition > 0 && artworkBytes > 0)
        key = "lib-2"
        val stillPublished = children(browse, "aletter:B")
        assertSame(first[0], stillPublished[0])
        val refreshed = children(browse, "aletter:B")
        assertNotSame(first[0], refreshed[0])
        assertEquals(snapshot(first).map { it.first }, refreshed.map { it.mediaId })
        assertEquals(built + 1, builds.get())
    }

    @Test
    fun navigationMetadataArtworkAndPlaybackDoNotNotifyChildren() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val exo = ExoPlayer.Builder(context).build()
        val builds = AtomicInteger()
        val browse = newBrowse(
            entries = { parent ->
                builds.incrementAndGet()
                when (parent) {
                    "aletter:B" -> blueAlbums()
                    AutoCatalog.ALBUMS -> listOf(
                        AutoCatalog.Entry("aletter:B", "B", playable = false, browsable = true),
                    )
                    AutoCatalog.ROOT -> AutoCatalog.rootEntries()
                    else -> emptyList()
                }
            },
        )
        var childrenChanges = 0
        val changedParents = ArrayList<String>()
        val session = MediaLibrarySession.Builder(context, exo, callback(browse))
            .setId("browse-${System.nanoTime()}")
            .stableAutoQueue()
            .build()
        var browser: MediaBrowser? = null
        try {
            val future = MediaBrowser.Builder(context, session.token)
                .setListener(object : MediaBrowser.Listener {
                    override fun onChildrenChanged(
                        browser: MediaBrowser,
                        parentId: String,
                        itemCount: Int,
                        params: MediaLibraryService.LibraryParams?,
                    ) {
                        childrenChanges++
                        changedParents += parentId
                    }
                })
                .buildAsync()
            idle()
            browser = future.get(5, TimeUnit.SECONDS)
            val subscribed = browser.subscribe("aletter:B", null)
            idle()
            subscribed.get(5, TimeUnit.SECONDS)
            val back = browser.subscribe(AutoCatalog.ALBUMS, null)
            idle()
            back.get(5, TimeUnit.SECONDS)
            val first = page(browser, "aletter:B")
            val lookedUp = browser.getItem(first[0].mediaId)
            idle()
            val itemResult = lookedUp.get(5, TimeUnit.SECONDS)
            assertEquals(LibraryResult.RESULT_SUCCESS, itemResult.resultCode)
            assertEquals(first[0].mediaId, itemResult.value?.mediaId)
            assertEquals(LIST, itemResult.value?.mediaMetadata?.extras?.getInt(BROWSABLE_STYLE))
            SkinArtStore.bump()
            exo.setMediaItem(MediaItem.Builder().setMediaId("track").setUri("file:///silence").build())
            exo.play()
            exo.seekTo(12_000)
            exo.setPlaylistMetadata(
                MediaMetadata.Builder()
                    .setTitle("Beacon")
                    .setArtist("<unknown>")
                    .setArtworkData(byteArrayOf(1, 2, 3, 4), MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                    .build(),
            )
            idleFor(600)
            val second = page(browser, "aletter:B")
            idleFor(600)
            assertEquals(snapshot(first), snapshot(second))
            assertEquals(emptyList<String>(), changedParents)
            assertEquals(0, childrenChanges)
            assertTrue(builds.get() >= 1)
        } finally {
            browser?.release()
            session.release()
            exo.release()
        }
    }

    private fun newBrowse(
        key: () -> String = { "lib" },
        entries: suspend (String) -> List<AutoCatalog.Entry>,
    ): AutoBrowse = AutoBrowse(
        scope = CoroutineScope(SupervisorJob()),
        dispatcher = Dispatchers.Unconfined,
        contentKey = { key() },
        entries = entries,
        toItem = { BrowseItems.mediaItem(it) },
        root = { BrowseItems.root() },
        parentOf = { id ->
            when {
                id.startsWith("album:") -> "aletter:B"
                id == "aletter:B" -> AutoCatalog.ALBUMS
                id == AutoCatalog.ALBUMS -> AutoCatalog.ROOT
                else -> null
            }
        },
    )

    private fun callback(browse: AutoBrowse): MediaLibrarySession.Callback = object : MediaLibrarySession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult = MediaSession.ConnectionResult.accept(
            MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS,
            MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS,
        )

        override fun onSubscribe(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            params: MediaLibraryService.LibraryParams?,
        ) = browse.onSubscribe(parentId, params)

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: MediaLibraryService.LibraryParams?,
        ) = browse.onGetLibraryRoot(params)

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: MediaLibraryService.LibraryParams?,
        ) = browse.onGetChildren(parentId, page, pageSize, params)

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ) = browse.onGetItem(mediaId)
    }

    private fun children(browse: AutoBrowse, parentId: String): List<MediaItem> {
        val result = browse.onGetChildren(parentId, 0, 50, null).get(5, TimeUnit.SECONDS)
        assertEquals(LibraryResult.RESULT_SUCCESS, result.resultCode)
        return result.value!!.toList()
    }

    private fun item(browse: AutoBrowse, mediaId: String): MediaItem {
        val result = browse.onGetItem(mediaId).get(5, TimeUnit.SECONDS)
        assertEquals(result.resultCode.toString(), LibraryResult.RESULT_SUCCESS, result.resultCode)
        return result.value!!
    }

    private fun page(browser: MediaBrowser, parentId: String): List<MediaItem> {
        val future = browser.getChildren(parentId, 0, 50, null)
        idle()
        val result = future.get(5, TimeUnit.SECONDS)
        assertEquals(LibraryResult.RESULT_SUCCESS, result.resultCode)
        return result.value!!.toList()
    }

    private fun snapshot(items: List<MediaItem>): List<Pair<String, String>> =
        items.map { item ->
            val meta = item.mediaMetadata
            val uri = meta.artworkUri?.toString().orEmpty()
            val style = meta.extras?.getInt(BROWSABLE_STYLE)?.toString().orEmpty()
            item.mediaId to listOf(meta.title, meta.artist, uri, style, meta.isBrowsable, meta.isPlayable).joinToString("|")
        }

    private fun blueAlbums(): List<AutoCatalog.Entry> = listOf(
        "Blue Harbor 1",
        "Blue Harbor 2",
        "Blue Harbor Disc 1",
    ).mapIndexed { index, title ->
        AutoCatalog.Entry(
            id = "album:${AutoCatalog.encode((index + 1).toString())}",
            title = title,
            playable = false,
            browsable = true,
            artist = "<unknown>",
            artUri = "content://media/external/audio/albumart/${index + 1}",
        )
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun idleFor(millis: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(millis, TimeUnit.MILLISECONDS)
    }

    private companion object {
        val BROWSABLE_STYLE = androidx.media3.session.MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE
        val LIST = androidx.media3.session.MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
        val GRID = androidx.media3.session.MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
    }
}
