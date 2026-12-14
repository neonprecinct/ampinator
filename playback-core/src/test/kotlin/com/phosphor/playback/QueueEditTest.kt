// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class QueueEditTest {
    @Test
    fun removingTheCurrentTrackKeepsTheNextOnePlaying() {
        val playlist = PlaylistController()
        playlist.add(listOf(song("A"), song("B"), song("C")))
        playlist.playAt(1)
        assertTrueRemove(playlist.removeAt(1))
        assertEquals(1, playlist.currentIndex)
        assertEquals("C", playlist.current()!!.title)
        assertEquals(PlayStatus.PLAYING, playlist.status)
        assertEquals(listOf("A", "C"), playlist.tracks().map { it.title })
    }

    @Test
    fun playNextInsertsAfterTheCurrentTrack() {
        val playlist = PlaylistController()
        playlist.add(listOf(song("A"), song("B")))
        playlist.playAt(0)
        playlist.insertNext(listOf(song("N")))
        assertEquals(listOf("A", "N", "B"), playlist.tracks().map { it.title })
        assertEquals(0, playlist.currentIndex)
    }

    private fun song(title: String) = Track(0, title, title, "", "", 1)

    private fun assertTrueRemove(value: Boolean) {
        org.junit.Assert.assertTrue(value)
    }
}
