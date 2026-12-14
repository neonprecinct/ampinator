// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCatalogTest {
    @Test
    fun rootListsPlayerLibraryFoldersAndPlaylists() {
        val entries = AutoCatalog.rootEntries()
        assertEquals(
            listOf(AutoCatalog.NOW_PLAYING, AutoCatalog.ALBUMS, AutoCatalog.ARTISTS, AutoCatalog.FOLDERS),
            entries.map { it.id },
        )
        assertEquals(4, entries.size)
        assertEquals("Now Playing Queue", entries.first().title)
        assertTrue(entries.all { it.browsable && !it.playable })
        assertTrue(entries.none { it.title.contains("equalizer", ignoreCase = true) })
        assertTrue(AutoCatalog.isKnown(AutoCatalog.ROOT))
        assertFalse(AutoCatalog.isKnown("eq"))
    }

    @Test
    fun nowPlayingStaysInQueueOrder() {
        val queue = tracks("Queue", 4)
        val children = AutoCatalog.nowPlayingEntries(queue)
        assertEquals(queue.size, children.size)
        assertTrue(children.none { it.title.startsWith("Remove") })
        assertEquals(listOf("queue:0", "queue:1", "queue:2", "queue:3"), children.map { it.id })
        assertEquals(children.map { it.id }, AutoCatalog.nowPlayingEntries(queue).map { it.id })
        assertTrue(children.all { it.playable && !it.browsable })
    }

    @Test
    fun longQueueIsEverySongAndPagesCoverTheSameIds() {
        val queue = tracks("Queue", 120)
        val entries = AutoCatalog.nowPlayingEntries(queue)
        assertEquals(120, entries.size)
        assertEquals(List(120) { "queue:$it" }, entries.map { it.id })
        assertEquals(entries.map { it.id }, AutoCatalog.nowPlayingEntries(queue).map { it.id })
        assertTrue(entries.all { it.playable && !it.browsable })
        val paged = (0 until 6).flatMap { page -> AutoCatalog.page(entries, page, 20) }
        assertEquals(entries.map { it.id }, paged.map { it.id })
        assertEquals(20, AutoCatalog.page(entries, 0, 20).size)
        assertTrue(AutoCatalog.page(entries, 6, 20).isEmpty())
        assertEquals(entries.map { it.id }, AutoCatalog.page(entries, 0, 0).map { it.id })
        val legacy = AutoCatalog.queuePage(queue, 25)
        assertEquals("queue:25", legacy.first().id)
        assertEquals("queue:49", legacy.last().id)
    }

    @Test
    fun allSongsChildrenMatchTheLibrary() {
        val library = tracks("Library", 6)
        val children = AutoCatalog.children(AutoCatalog.ALL_SONGS, emptyList(), library)
        assertEquals(library.size, children.size)
        assertEquals(library.map { it.title }, children.map { it.title })
        assertTrue(children.all { it.playable })
    }

    @Test
    fun tappingTrackNStartsAtThatIndexWithTheFullList() {
        val queue = tracks("Queue", 5)
        val library = tracks("Library", 7)
        val fromQueue = AutoCatalog.resolve(AutoCatalog.itemId(AutoCatalog.QUEUE, 3), queue, library, 0)
        assertEquals(3, fromQueue!!.startIndex)
        assertEquals(queue, fromQueue.tracks)
        assertEquals(AutoCatalog.Edit.REPLACE, fromQueue.edit)
        val fromLibrary = AutoCatalog.resolve(AutoCatalog.itemId(AutoCatalog.LIBRARY, 4), queue, library, 1)
        assertEquals(4, fromLibrary!!.startIndex)
        assertEquals(library, fromLibrary.tracks)
        val folder = AutoCatalog.resolve(AutoCatalog.NOW_PLAYING, queue, library, 2)
        assertEquals(2, folder!!.startIndex)
        assertEquals(queue, folder.tracks)
        val all = AutoCatalog.resolve(AutoCatalog.ALL_SONGS, queue, library, 2)
        assertEquals(0, all!!.startIndex)
        assertEquals(library, all.tracks)
        assertNull(AutoCatalog.resolve(AutoCatalog.itemId(AutoCatalog.LIBRARY, 9), queue, library, 0))
        assertNull(AutoCatalog.resolve("eq", queue, library, 0))
    }

    @Test
    fun folderRowsPlayOrAddWithoutReplacing() {
        val group = AutoCatalog.TrackGroup("Music/Live", "Live", tracks("Live", 3))
        val children = AutoCatalog.folderChildren(group)
        assertEquals(listOf("Play all", "Add all"), children.take(2).map { it.title })
        val songs = children.filter { it.id.startsWith("foldsong:") }
        assertEquals(3, songs.size)
        assertTrue(songs.all { it.browsable && !it.playable })
        val options = AutoCatalog.songOptions("foldplay:x:1", "foldnext:x:1", "foldput:x:1")
        assertEquals(listOf("Play now", "Play next", "Add to queue"), options.map { it.title })
        val play = AutoCatalog.resolve("foldplay:${AutoCatalog.encode(group.key)}:2", emptyList(), emptyList(), 0, folders = listOf(group))
        assertEquals(AutoCatalog.Edit.REPLACE, play!!.edit)
        assertEquals(2, play.startIndex)
        assertEquals(group.tracks, play.tracks)
        val addAll = AutoCatalog.resolve(children[1].id, emptyList(), emptyList(), 0, folders = listOf(group))
        assertEquals(AutoCatalog.Edit.APPEND, addAll!!.edit)
        assertEquals(group.tracks, addAll.tracks)
        val single = AutoCatalog.foldersTab(listOf(group))
        assertTrue(single.any { it.id.startsWith("foldsong:") })
        assertTrue(single.none { it.id.startsWith("fold:") })
    }

    @Test
    fun albumAndArtistListsOpenSongOptions() {
        val songs = listOf(
            Track(1, "a", "One", "Ada", "First", 1),
            Track(2, "b", "Two", "Ada", "Second", 1),
        )
        val album = AutoCatalog.TrackGroup("9", "First", songs, subtitle = "Ada", artUri = "content://album/9")
        val children = AutoCatalog.albumChildren(album)
        assertEquals(listOf("Play all", "Add all"), children.take(2).map { it.title })
        assertTrue(children.drop(2).all { it.browsable && !it.playable })
        assertEquals("First", children[2].group)
        val play = AutoCatalog.resolve("albumtrack:${AutoCatalog.encode("9")}:1", emptyList(), emptyList(), 0, albums = listOf(album))
        assertEquals(1, play!!.startIndex)
        assertEquals(songs, play.tracks)
        val artist = AutoCatalog.TrackGroup("Ada", "Ada", songs)
        val grouped = AutoCatalog.artistChildren(artist)
        assertEquals(listOf("Play all", "Add all"), grouped.take(2).map { it.title })
        assertEquals(listOf("First", "Second"), grouped.drop(2).map { it.group })
    }

    @Test
    fun openingAPlaylistStartsAtTheTappedTrack() {
        val saved = AutoCatalog.TrackGroup("Car 2026-11-02 14:05.m3u", "Car 2026-11-02 14:05", tracks("Car", 4))
        val children = AutoCatalog.playlistChildren(saved)
        assertEquals(4, children.size)
        val play = AutoCatalog.resolve(children[2].id, emptyList(), emptyList(), 0, playlists = listOf(saved))
        assertEquals(2, play!!.startIndex)
        assertEquals(saved.tracks, play.tracks)
        val whole = AutoCatalog.resolve("pl:${AutoCatalog.encode(saved.key)}", emptyList(), emptyList(), 0, playlists = listOf(saved))
        assertEquals(0, whole!!.startIndex)
        assertEquals(saved.tracks, whole.tracks)
    }

    @Test
    fun removeRowPointsAtThatQueueIndex() {
        val queue = tracks("Queue", 3)
        val resolved = AutoCatalog.resolve("drop:1", queue, emptyList(), 0)
        assertEquals(AutoCatalog.Edit.REMOVE, resolved!!.edit)
        assertEquals(1, resolved.removeIndex)
    }

    @Test
    fun searchMatchesTitleArtistOrAlbum() {
        val library = listOf(
            Track(1, "a", "Yellow Lantern", "Harbor Band", "Night Reel", 1),
            Track(2, "b", "Other", "Someone", "Yellow", 1),
            Track(3, "c", "Nope", "Nope", "Nope", 1),
        )
        val hits = AutoCatalog.search(library, "yellow")
        assertEquals(listOf("Yellow Lantern", "Other"), hits.map { it.title })
        val play = AutoCatalog.resolve("found:1", emptyList(), library, 0, searchHits = hits)
        assertEquals(1, play!!.startIndex)
        assertEquals(hits, play.tracks)
    }

    @Test
    fun unknownSubtitleIsOmittedFromAlbumsAndSongs() {
        val songs = listOf(Track(1, "u", "01 Beacon Lane", "<unknown>", "Blue Harbor Disc 1", 1))
        val album = AutoCatalog.TrackGroup(
            "9",
            "Blue Harbor Disc 1",
            songs,
            subtitle = "<unknown>",
            artUri = "content://media/external/audio/albumart/9",
        )
        val entry = AutoCatalog.albumEntry(album)
        assertEquals("", entry.artist)
        assertEquals("", entry.artUri)
        val child = AutoCatalog.albumChildren(album).first { it.title.startsWith("01") }
        assertEquals("", child.artist)
        assertEquals("Ada", AutoCatalog.shownSubtitle("Ada"))
        assertEquals("", AutoCatalog.shownSubtitle("  <UNKNOWN> "))
    }

    @Test
    fun browseStampChangesOnlyWhenTheLibraryChanges() {
        val tracks = listOf(Track(1, "u", "Beacon", "<unknown>", "Blue", 10))
        val albums = listOf(AutoCatalog.TrackGroup("9", "Blue", tracks, subtitle = ""))
        val stamp = AutoCatalog.libraryStamp(tracks, albums, emptyList(), emptyList())
        assertEquals(stamp, AutoCatalog.libraryStamp(tracks.toList(), albums, emptyList(), emptyList()))
        val retitled = tracks.map { it.copy(title = "Other") }
        assertFalse(stamp == AutoCatalog.libraryStamp(retitled, albums, emptyList(), emptyList()))
        assertEquals(AutoCatalog.queueStamp(tracks), AutoCatalog.queueStamp(tracks.toList()))
        assertEquals("library", AutoCatalog.browseFamily("aletter:B"))
        assertEquals("library", AutoCatalog.browseFamily("album:9"))
        assertEquals("queue", AutoCatalog.browseFamily(AutoCatalog.NOW_PLAYING))
        assertEquals("playlists", AutoCatalog.browseFamily(AutoCatalog.PLAYLISTS))
    }

    @Test
    fun crowdedAlbumLetterIsTheParentOfThatAlbum() {
        val albums = (0 until 31).map { index ->
            val title = when (index) {
                0 -> "Blue Harbor 1"
                1 -> "Blue Harbor 2"
                2 -> "Blue Harbor Disc 1"
                else -> "Other $index"
            }
            AutoCatalog.TrackGroup(index.toString(), title, emptyList())
        }
        val cantatas = "album:${AutoCatalog.encode("2")}"
        assertEquals("aletter:B", AutoCatalog.browseParent(cantatas, albums))
        assertEquals(AutoCatalog.ALBUMS, AutoCatalog.browseParent("aletter:B", albums))
        assertEquals(AutoCatalog.ALBUMS, AutoCatalog.browseParent("album:${AutoCatalog.encode("0")}", albums.take(2)))
    }

    @Test
    fun gearheadCountsAsAndroidAuto() {
        assertTrue(AutoCatalog.isAutomotiveController("com.google.android.projection.gearhead"))
        assertTrue(AutoCatalog.isAutomotiveController("com.google.android.autosimulator"))
        assertFalse(AutoCatalog.isAutomotiveController("com.phosphor.player"))
    }

    @Test
    fun carArtPrefersTheEmbeddedPictureAndIgnoresLockArt() {
        val embedded = byteArrayOf(1, 2, 3)
        val lock = byteArrayOf(9)
        val face = byteArrayOf(4, 5)
        assertTrue(AutoArtwork.choose(embedded, lock).contentEquals(embedded))
        assertTrue(AutoArtwork.choose(byteArrayOf(), lock).contentEquals(lock))
        assertTrue(AutoArtwork.choose(null, lock).contentEquals(lock))
        assertNull(AutoArtwork.choose(null, byteArrayOf()))
        assertTrue(AutoArtwork.forCar(embedded, face).contentEquals(embedded))
        assertTrue(AutoArtwork.forCar(byteArrayOf(), face).contentEquals(face))
        assertTrue(AutoArtwork.forSession(null, lock, face).contentEquals(lock))
        assertTrue(AutoArtwork.forSession(embedded, lock, face).contentEquals(embedded))
        assertNull(AutoArtwork.forCar(null, byteArrayOf()))
    }

    private fun tracks(prefix: String, count: Int): List<Track> {
        return List(count) { index ->
            Track(
                id = index + 1L,
                uri = "$prefix:$index",
                title = "$prefix $index",
                artist = "Artist $index",
                album = "Album",
                durationMs = 1_000L,
            )
        }
    }
}
