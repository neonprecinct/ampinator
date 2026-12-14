// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class M3uPlaylistTest {
    @Test
    fun roundTripMatchesThePhonePlaylistFormat() {
        val tracks = listOf(
            Track(4, "content://media/1", "Yellow", "Harbor Band", "Night Reel", 125_000L),
            Track(5, "file:///music/b.mp3", "Only Title", "", "", 3_000L),
        )
        val text = M3uPlaylist.write(tracks)
        assertTrue(text.startsWith("#EXTM3U\n"))
        assertTrue(text.contains("#EXTINF:125,Harbor Band - Yellow\ncontent://media/1\n"))
        assertTrue(text.contains("#EXTINF:3,Only Title\nfile:///music/b.mp3\n"))
        val read = M3uPlaylist.read(text)
        assertEquals(listOf("Yellow", "Only Title"), read.map { it.title })
        assertEquals(listOf("Harbor Band", ""), read.map { it.artist })
        assertEquals(listOf("content://media/1", "file:///music/b.mp3"), read.map { it.uri })
        assertEquals(125_000L, read[0].durationMs)
    }

    @Test
    fun carNameNeedsNoTyping() {
        assertEquals("Car 2026-11-02 14:05", M3uPlaylist.carName(2026, 11, 2, 14, 5))
        assertEquals("Car 2026-11-02 14:05.m3u", M3uPlaylist.fileName(M3uPlaylist.carName(2026, 11, 2, 14, 5)))
    }
}
