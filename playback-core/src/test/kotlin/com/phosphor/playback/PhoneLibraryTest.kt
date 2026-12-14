// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneLibraryTest {
    @Test
    fun tabsMatchTheAutoTree() {
        assertEquals(listOf("ALBUMS", "ARTISTS", "FOLDERS"), PhoneLibrary.TABS)
    }

    @Test
    fun foldersOpenOnAllSongsAndPlaylists() {
        val page = PhoneLibrary.show(PhoneLibrary.FOLDERS, "", "", snap())
        assertEquals(listOf("ALL SONGS", "PLAYLISTS", "NO FOLDERS"), page.rows.map { it.title })
        assertEquals(PhoneLibrary.Kind.LINK, page.rows[0].kind)
        assertEquals("songs", page.rows[0].id)
        assertEquals("playlists", page.rows[1].id)
    }

    @Test
    fun albumsAreLetterSectionsInGivenOrder() {
        val albums = listOf(
            album("1", "Copper Line", "Copper Choir"),
            album("2", "Glass Harbor", "Glass Harbor"),
            album("3", "3am", "Night Desk"),
        )
        val page = PhoneLibrary.show(PhoneLibrary.ALBUMS, "", "", snap(albums = albums))
        assertEquals(listOf("C", "COPPER LINE", "G", "GLASS HARBOR", "#", "3AM"), page.rows.map { it.title })
        assertEquals(listOf("C", "G", "#"), page.index)
        assertEquals("COPPER CHOIR", page.rows[1].subtitle)
        assertTrue(page.rows[1].trailing.startsWith("1 SONG"))
    }

    @Test
    fun albumOpensWithPlayAllAddAllThenTrackNumberOrder() {
        val tracks = listOf(
            song(1, "Night Signal", "Aurora Line", "Night Signal"),
            song(2, "Amber Meter", "Aurora Line", "Night Signal"),
            song(3, "Dock Light", "Aurora Line", "Night Signal"),
        )
        val group = AutoCatalog.TrackGroup("9", "Night Signal", tracks, "Aurora Line")
        val root = PhoneLibrary.show(PhoneLibrary.ALBUMS, "", "", snap(albums = listOf(group)))
        val page = PhoneLibrary.show(PhoneLibrary.ALBUMS, root.rows.first { it.kind == PhoneLibrary.Kind.ALBUM }.id, "", snap(albums = listOf(group)))
        assertEquals(
            listOf("PLAY ALL", "ADD ALL", "1  NIGHT SIGNAL", "2  AMBER METER", "3  DOCK LIGHT"),
            page.rows.map { it.title },
        )
        assertEquals("albumplay:9", page.rows[0].id)
        assertEquals("albumadd:9", page.rows[1].id)
        assertEquals("albumtrack:9:2", page.rows[4].id)
        assertEquals(PhoneLibrary.Kind.ACTION, page.rows[0].kind)
        assertEquals(PhoneLibrary.Kind.SONG, page.rows[4].kind)
        assertTrue(page.crumb.contains("NIGHT SIGNAL"))
        assertEquals("", PhoneLibrary.parent(root.rows.first { it.kind == PhoneLibrary.Kind.ALBUM }.id))
    }

    @Test
    fun artistOpensWithPlayAllAddAllThenSongsGroupedByAlbum() {
        val tracks = listOf(
            song(1, "Amber Meter", "Aurora Line", "Night Signal"),
            song(2, "Dock Light", "Aurora Line", "Night Signal"),
            song(3, "Paper Kite", "Aurora Line", "Soft Alarm"),
        )
        val group = AutoCatalog.TrackGroup("Aurora Line", "Aurora Line", tracks)
        val snap = snap(artists = listOf(group))
        val root = PhoneLibrary.show(PhoneLibrary.ARTISTS, "", "", snap)
        assertEquals(listOf("A", "AURORA LINE"), root.rows.map { it.title })
        val page = PhoneLibrary.show(PhoneLibrary.ARTISTS, root.rows[1].id, "", snap)
        assertEquals(
            listOf("PLAY ALL", "ADD ALL", "NIGHT SIGNAL", "AMBER METER", "DOCK LIGHT", "SOFT ALARM", "PAPER KITE"),
            page.rows.map { it.title },
        )
        assertEquals(PhoneLibrary.Kind.SECTION, page.rows[2].kind)
        assertEquals(PhoneLibrary.Kind.SECTION, page.rows[5].kind)
        assertTrue(page.rows[3].id.startsWith("artisttrack:"))
        assertEquals(emptyList<String>(), page.index)
        val resolved = AutoCatalog.resolve(page.rows[0].id, emptyList(), emptyList(), 0, artists = listOf(group))
        assertEquals(listOf("Amber Meter", "Dock Light", "Paper Kite"), resolved?.tracks?.map { it.title })
    }

    @Test
    fun aLetterPastThirtySongsBecomesPagesOfTwentyFive() {
        val tracks = (1..31).map { song(it.toLong(), "North $it", "North Stair", "North Stair") }
        val snap = snap(tracks = tracks)
        val page = PhoneLibrary.show(PhoneLibrary.FOLDERS, "songs", "", snap)
        val pages = page.rows.filter { it.kind == PhoneLibrary.Kind.PAGE }
        assertEquals(listOf("N 1-25", "N 26-31"), pages.map { it.title })
        assertEquals(listOf("N"), page.index)
        assertEquals(listOf("ALL SONGS", "PLAYLISTS"), page.rows.take(2).map { it.title })
        val first = PhoneLibrary.show(PhoneLibrary.FOLDERS, pages[0].id, "", snap)
        val second = PhoneLibrary.show(PhoneLibrary.FOLDERS, pages[1].id, "", snap)
        assertEquals(25, first.rows.count { it.kind == PhoneLibrary.Kind.SONG })
        assertEquals(6, second.rows.count { it.kind == PhoneLibrary.Kind.SONG })
        assertEquals("library:0", first.rows.first { it.kind == PhoneLibrary.Kind.SONG }.id)
        assertEquals("library:25", second.rows.first { it.kind == PhoneLibrary.Kind.SONG }.id)
        assertEquals("NORTH 26", second.rows.first { it.kind == PhoneLibrary.Kind.SONG }.title)
        assertEquals("songs", PhoneLibrary.parent(pages[0].id))
    }

    @Test
    fun thirtySongsStayUnderTheLetterAndHashFollowsZ() {
        val tracks = (1..30).map { song(it.toLong(), "Amber $it", "A", "A") } +
            song(40, "Zinc", "Zed", "Zed") +
            song(41, "3am", "Night", "Night")
        val page = PhoneLibrary.show(PhoneLibrary.FOLDERS, "songs", "", snap(tracks = tracks))
        assertTrue(page.rows.none { it.kind == PhoneLibrary.Kind.PAGE })
        assertEquals(listOf("A", "Z", "#"), page.index)
        val titles = page.rows.map { it.title }
        assertTrue(titles.indexOf("Z") < titles.indexOf("#"))
        assertTrue(titles.contains("ZINC"))
        assertTrue(titles.contains("3AM"))
        assertEquals(30, page.rows.count { it.kind == PhoneLibrary.Kind.SONG && it.title.startsWith("AMBER") })
    }

    @Test
    fun searchKeepsTheHitIndex() {
        val tracks = listOf(
            song(1, "Night Signal", "Aurora Line", "Night Signal"),
            song(2, "Glass Harbor", "Glass Harbor", "Glass Harbor"),
        )
        val page = PhoneLibrary.show(PhoneLibrary.ALBUMS, "album:9", "night", snap(tracks = tracks))
        val song = page.rows.first { it.kind == PhoneLibrary.Kind.SONG }
        assertEquals("found:0", song.id)
        assertEquals("NIGHT SIGNAL", song.title)
        assertEquals("SEARCH", page.crumb)
        assertFalse(page.rows.any { it.title == "GLASS HARBOR" })
    }

    private fun snap(
        tracks: List<Track> = emptyList(),
        albums: List<AutoCatalog.TrackGroup> = emptyList(),
        artists: List<AutoCatalog.TrackGroup> = emptyList(),
        folders: List<AutoCatalog.TrackGroup> = emptyList(),
    ) = PhoneLibrary.Snapshot(tracks, albums, artists, folders)

    private fun song(id: Long, title: String, artist: String, album: String) =
        Track(id, "content://media/external/audio/media/$id", title, artist, album, 180_000L)

    private fun album(key: String, title: String, artist: String) =
        AutoCatalog.TrackGroup(key, title, listOf(song(key.hashCode().toLong(), title, artist, title)), artist)
}
