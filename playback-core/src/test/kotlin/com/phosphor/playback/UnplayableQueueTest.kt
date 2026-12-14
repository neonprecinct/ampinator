// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnplayableQueueTest {
    @Test
    fun aBadMiddleTrackDoesNotStopTheOnesAfterIt() {
        val playlist = PlaylistController()
        playlist.add(listOf(song("a.mp3"), song("b.wma"), song("c.mp3")))
        playlist.playAt(0)
        playlist.onEnded()
        assertEquals(1, playlist.currentIndex)
        playlist.markUnplayable(1)
        assertTrue(playlist.moveToPlayable())
        assertEquals(2, playlist.currentIndex)
        assertEquals(PlayStatus.PLAYING, playlist.status)
        assertTrue(playlist.tracks()[2].playable)
        assertFalse(playlist.tracks()[1].playable)
    }

    @Test
    fun repeatOneDoesNotLoopABadTrack() {
        val playlist = PlaylistController()
        playlist.add(listOf(song("only.wma"), song("ok.mp3")))
        playlist.playAt(0)
        playlist.setRepeat(RepeatMode.ONE)
        playlist.markUnplayable(0)
        assertTrue(playlist.moveToPlayable())
        assertEquals(1, playlist.currentIndex)
    }

    @Test
    fun everyBadTrackStops() {
        val playlist = PlaylistController()
        playlist.add(listOf(song("a.wma"), song("b.wma")))
        playlist.playAt(0)
        playlist.markUnplayable(0)
        playlist.markUnplayable(1)
        assertFalse(playlist.moveToPlayable())
        assertEquals(PlayStatus.STOPPED, playlist.status)
    }

    @Test
    fun wildDurationsAndNullsDoNotBecomeAClock() {
        assertEquals(0L, TrackText.duration(-1))
        assertEquals(0L, TrackText.duration(0))
        assertEquals(0L, TrackText.duration(13L * 60 * 60 * 1000))
        assertEquals(1_000L, TrackText.duration(1_000))
        assertEquals("--:--", TrackText.clock(Long.MAX_VALUE))
        assertEquals("3:05", TrackText.clock(185_000))
        assertEquals("1:00:00", TrackText.clock(3_600_000))
        assertEquals("Untitled", TrackText.clean("\u0000  ", "Untitled"))
        assertEquals("HelloThere", TrackText.clean("Hello\u0000There", "Untitled"))
    }

    @Test
    fun asfHeaderIsTheWmaGuid() {
        val bytes = javaClass.classLoader.getResourceAsStream("tone-wmav2.wma")!!.readBytes()
        assertTrue(AsfSniff.isAsf(bytes.copyOf(16)))
        assertFalse(AsfSniff.isAsf(ByteArray(16) { 1 }))
        assertFalse(AsfSniff.isDrm(bytes))
    }

    @Test
    fun markUnplayableKeepsTheReason() {
        val playlist = PlaylistController()
        playlist.add(listOf(song("a.wma")))
        playlist.markUnplayable(0, "DRM-protected WMA")
        playlist.markUnplayable(0, "later")
        val track = playlist.tracks().single()
        assertFalse(track.playable)
        assertEquals("DRM-protected WMA", track.failure)
    }

    @Test
    fun drmGuidInTheHeaderIsLabeledAndASignatureIsNot() {
        val encryption = byteArrayOf(
            0xfb.toByte(), 0xb3.toByte(), 0x11, 0x22, 0x23, 0xbd.toByte(), 0xd2.toByte(), 0x11,
            0xb4.toByte(), 0xb7.toByte(), 0x00, 0xa0.toByte(), 0xc9.toByte(), 0x55, 0xfc.toByte(), 0x6e,
        )
        val signature = encryption.copyOf().also { it[0] = 0xfc.toByte() }
        assertTrue(AsfSniff.isDrm(asfHeader(encryption, coverPayload = true)))
        assertFalse(AsfSniff.isDrm(asfHeader(signature, coverPayload = true)))
        assertFalse(AsfSniff.isDrm(asfHeader(encryption, coverPayload = false)))
    }

    private fun asfHeader(payload: ByteArray, coverPayload: Boolean): ByteArray {
        val bytes = ByteArray(30 + payload.size)
        byteArrayOf(
            0x30, 0x26, 0xB2.toByte(), 0x75, 0x8E.toByte(), 0x66, 0xCF.toByte(), 0x11,
            0xA6.toByte(), 0xD9.toByte(), 0x00, 0xAA.toByte(), 0x00, 0x62, 0xCE.toByte(), 0x6C,
        ).copyInto(bytes)
        val size = if (coverPayload) bytes.size.toLong() else 30L
        for (i in 0 until 8) bytes[16 + i] = ((size shr (8 * i)) and 0xff).toByte()
        payload.copyInto(bytes, destinationOffset = 30)
        return bytes
    }

    private fun song(name: String) = Track(0, name, name, "", "", 1_000)
}
