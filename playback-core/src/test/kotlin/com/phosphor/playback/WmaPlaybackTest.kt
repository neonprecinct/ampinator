// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WmaPlaybackTest {
    @Test
    fun shortReadKeepsTheBytesThatArrived() {
        var sent = false
        val bytes = BytePump.collect(100, 1024) { dest, off, len ->
            if (sent) return@collect -1
            sent = true
            val n = minOf(40, len)
            for (i in 0 until n) dest[off + i] = (i + 1).toByte()
            n
        }
        assertEquals(40, bytes.size)
        assertEquals(1, bytes[0].toInt())
    }

    @Test
    fun contentAsfIsCopiedAndTheExtensionIsNotTheDecision() {
        val header = javaClass.classLoader.getResourceAsStream("tone-wmav2.wma")!!.readBytes().copyOf(16)
        assertTrue(ContentRoute.copyContentAsf("content", header))
        assertTrue(ContentRoute.copyContentAsf("CONTENT", header))
        assertFalse(ContentRoute.copyContentAsf("file", header))
        assertFalse(ContentRoute.copyContentAsf("content", ByteArray(16) { 1 }))
        assertFalse(ContentRoute.copyContentAsf("content", null))
        assertTrue(ContentRoute.wmaExtension("Song.WMA"))
        assertTrue(ContentRoute.wmaExtension("file:///Music/Song.WMA"))
        assertFalse(ContentRoute.wmaExtension("content://media/external/audio/media/12"))
        assertTrue(ContentRoute.shouldSniffContent(null, "content://media/external/audio/media/12"))
        assertTrue(ContentRoute.shouldSniffContent("application/octet-stream", "content://picker/1"))
        assertTrue(ContentRoute.shouldSniffContent("audio/mpeg", "Song.WMA"))
        assertTrue(ContentRoute.shouldSniffContent("audio/x-ms-wma", "content://media/3"))
        assertFalse(ContentRoute.shouldSniffContent("audio/mpeg", "content://media/3"))
        assertFalse(ContentRoute.shouldSniffContent("audio/flac", "track.flac"))
    }

    @Test
    fun stageTagWinsOverTheErrorCode() {
        assertEquals("lib load", SkipStage.stage(3003, "stage=lib load: dlopen failed: library libc++_shared.so not found"))
        assertEquals("decoder open", SkipStage.stage(4001, "stage=decoder open codec=wmav2 align=743"))
        assertEquals("SKIP DECODER", SkipStage.banner(4001, "stage=decoder open codec=wmav2 align=743", "file:///a.wma"))
        assertEquals("decoder open", SkipStage.stage(4001, "Initialization failed"))
        assertEquals("renderer supportsFormat", SkipStage.stage(4005, "no renderer"))
        assertEquals("read", SkipStage.stage(2000, "Source error"))
        assertEquals("SKIP LIB LOAD", SkipStage.banner(3003, "stage=lib load: missing", "content://media/1"))
        val toast = SkipStage.message("ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED", 3003, "stage=extractor: WMA open failed")
        assertTrue(toast.contains("extractor"))
        assertTrue(toast.contains("WMA open failed"))
    }

    @Test
    fun upgradeClearsStoredSkipsOnce() {
        val skipped = Track(1, "content://media/1", "Song.WMA", "", "", 1, playable = false, failure = "old")
        val cleared = QueueMigration.clearSkips(28, listOf(skipped)).single()
        assertTrue(cleared.playable)
        assertNull(cleared.failure)
        val kept = QueueMigration.clearSkips(QueueMigration.CLEAR_SKIPS, listOf(skipped)).single()
        assertFalse(kept.playable)
        assertEquals("old", kept.failure)
    }

    @Test
    fun explicitRetryClearsTheSkip() {
        val playlist = PlaylistController()
        playlist.add(listOf(Track(0, "file:///a.wma", "a", "", "", 1000, playable = false, failure = "stage=lib load: missing")))
        playlist.markPlayable(0)
        playlist.playAt(0)
        val track = playlist.tracks().single()
        assertTrue(track.playable)
        assertNull(track.failure)
        assertEquals(PlayStatus.PLAYING, playlist.status)
    }

    @Test
    fun diagnosticsTextNamesTheLibraryAndTheMissingVoiceDecoder() {
        val text = WmaReport.text(
            WmaProbe(
                versionName = "1.1.4",
                model = "Pixel 9 Pro XL",
                sdk = 37,
                abis = "arm64-v8a",
                pageBytes = 16384,
                nativeDir = "/data/app/lib/arm64",
                ffmpegBytes = -1,
                cxxBytes = -1,
                loaded = false,
                loadError = "UnsatisfiedLinkError: library libc++_shared.so not found",
                ffmpegVersion = null,
                decoders = listOf("wmav2" to "no", "wmavoice" to "not built"),
                recent = listOf("stage=lib load: UnsatisfiedLinkError: library libc++_shared.so not found"),
            ),
        )
        assertTrue(text.contains("FfmpegLibrary.isAvailable false"))
        assertTrue(text.contains("libc++_shared.so absent"))
        assertTrue(text.contains("libffmpegJNI.so absent"))
        assertTrue(text.contains("decoder wmavoice not built"))
        assertTrue(text.contains("page 16384"))
        assertTrue(text.contains("abi arm64-v8a"))
        assertTrue(text.contains("libc++_shared.so not found"))
        assertTrue(text.contains("Tap a SKIP row to try it again."))
        assertFalse(text.contains("Long-press"))
    }
}
