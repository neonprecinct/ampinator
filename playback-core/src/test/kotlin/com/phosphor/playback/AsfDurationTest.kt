// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Header cut from a generated 192 kbps WMAv2 tone (title "Test Tone", artist
 * "Phosphor Test", album "Sample Album"). File Properties starts at offset 30
 * and is 104 bytes, so an 80-byte prefix does not contain a duration.
 */
class AsfDurationTest {
    private val header: ByteArray =
        AsfDurationTest::class.java.getResourceAsStream("/sample-192k.asf-header")!!.readBytes()

    @Test
    fun generatedToneShowsItsLengthBeforePlayback() {
        assertEquals(722, header.size)
        assertEquals(722, AsfDuration.headerBytes(header.copyOf(30)))
        assertEquals(0L, AsfDuration.fromHeader(header.copyOf(80)))
        val ms = TrackDuration.choose(reportedMs = 0L, header = header)
        val track = Track(
            id = 1L,
            uri = "content://media/external/audio/media/7",
            title = "Test Tone",
            artist = "Phosphor Test",
            album = "Sample Album",
            durationMs = ms,
        )
        assertEquals(2_500L, track.durationMs)
        assertEquals("0:02", TrackText.rowLabel(track.playable, track.durationMs))
        assertEquals(2_500L, TrackText.queueMs(track.durationMs))
        val queue = AutoCatalog.nowPlayingEntries(listOf(track))
        assertEquals(2_500L, queue.single().durationMs)
    }

    @Test
    fun aReportedMp3DurationIsNotReplacedByAWmaHeader() {
        val ms = TrackDuration.choose(reportedMs = 185_000L, header = header)
        assertEquals(185_000L, ms)
        assertEquals("3:05", TrackText.rowLabel(playable = true, durationMs = ms))
        assertEquals(185_000L, TrackText.queueMs(ms))
    }

    @Test
    fun anUnplayableRowStillSaysSkip() {
        val ms = TrackDuration.choose(0L, header)
        assertEquals("SKIP", TrackText.rowLabel(playable = false, durationMs = ms))
        assertEquals(2_500L, TrackText.queueMs(ms))
        assertEquals("SKIP", TrackText.rowLabel(playable = false, durationMs = 0L))
        assertEquals("--:--", TrackText.rowLabel(playable = true, durationMs = 0L))
        assertNull(TrackText.queueMs(0L))
    }

    @Test
    fun ffmpegDurationIsUsedWhenTheHeaderHasNoPlayTime() {
        val prefix = header.copyOf(80)
        assertEquals(0L, AsfDuration.fromHeader(prefix))
        assertEquals(4_000L, TrackDuration.choose(0L, prefix, ffmpegDurationUs = 4_000_000L))
        assertEquals(2_500L, TrackDuration.choose(0L, header, ffmpegDurationUs = 1_000L))
    }

    @Test
    fun playbackFillsAMissingRowAndDoesNotOverwriteACachedLength() {
        val playlist = PlaylistController()
        playlist.add(listOf(Track(0L, "file:///sample-192k.wma", "Test Tone", "Phosphor Test", "Sample Album", 0L)))
        assertEquals("--:--", TrackText.rowLabel(true, playlist.tracks().single().durationMs))
        assertTrue(playlist.learnDuration(0, 2_500L))
        assertEquals("0:02", TrackText.rowLabel(true, playlist.tracks().single().durationMs))
        assertFalse(playlist.learnDuration(0, 3_000L))
        assertEquals(2_500L, playlist.tracks().single().durationMs)
        val mp3 = Track(0L, "file:///song.mp3", "Song", "", "", 185_000L)
        playlist.add(listOf(mp3))
        assertEquals("3:05", TrackText.rowLabel(true, playlist.tracks()[1].durationMs))
    }
}
