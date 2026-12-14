// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayableAudioTest {
    @Test
    fun everyPlayableFormatIsKeptAndTextIsNot() {
        val names = listOf(
            "a.mp3", "b.flac", "c.m4a", "d.aac", "e.ogg", "f.opus", "g.wav", "h.wma", "i.mp4", "j.m4b",
        )
        for (name in names) {
            assertTrue(name, PlayableAudio.include(name, null, isMusic = false))
            assertTrue(name.uppercase(), PlayableAudio.include(name.uppercase(), null, isMusic = false))
        }
        val mimes = listOf(
            "audio/mpeg",
            "audio/flac",
            "audio/mp4",
            "audio/aac",
            "audio/ogg",
            "audio/opus",
            "audio/wav",
            "audio/x-ms-wma",
            "video/x-ms-asf",
        )
        for (mime in mimes) {
            assertTrue(mime, PlayableAudio.include("untitled", mime, isMusic = false))
        }
        assertFalse(PlayableAudio.include("notes.txt", "text/plain", isMusic = false))
        assertFalse(PlayableAudio.include("cover.jpg", "image/jpeg", isMusic = false))
        assertFalse(PlayableAudio.include("clip.mkv", "video/x-matroska", isMusic = false))
    }

    @Test
    fun musicFlagAloneDoesNotDecideAndSignalsStayOut() {
        assertTrue(PlayableAudio.include("song.mp3", "audio/mpeg", isMusic = false))
        assertTrue(PlayableAudio.include("song.flac", null, isMusic = false))
        assertTrue(PlayableAudio.include(null, null, isMusic = true))
        assertFalse(PlayableAudio.include("ui.mp3", "audio/mpeg", isMusic = false, isSignal = true))
        assertTrue(PlayableAudio.include("ui.mp3", "audio/mpeg", isMusic = true, isSignal = true))
        assertFalse(PlayableAudio.include("beep.mid", "audio/midi", isMusic = false))
    }

    @Test
    fun musicRowsKeepTheirOrderAndIdsWhenMissingFormatsAreInserted() {
        val glass = music(10, "Glass Harbor", "Glass Harbor.wma")
        val night = music(11, "Night Signal", "Night Signal.mp3")
        val midi = music(4, "beep", "beep.mid").copy(mime = "audio/midi")
        val flac = extra(20, "Copper Line", "Copper Line.flac", "audio/flac")
        val m4a = extra(21, "Amber Meter", "Amber Meter.m4a", "audio/mp4")
        val ogg = extra(22, "Paper Kite", "Paper Kite.ogg", "audio/ogg")
        val opus = extra(23, "Low Orbit", "Low Orbit.opus", "audio/opus")
        val wav = extra(24, "Yard Light", "Yard Light.wav", "audio/wav")
        val aac = extra(25, "Soft Alarm", "Soft Alarm.aac", "audio/aac")
        val duplicate = extra(99, "Night Signal", "Night Signal.mp3", "audio/mpeg").copy(
            uri = "content://media/external/file/99",
            id = PlayableAudio.fileTrackId(99),
        )
        val notes = extra(15, "Notes", "notes.txt", "text/plain")
        val ringtone = extra(16, "Beep", "Beep.mp3", "audio/mpeg").copy(isSignal = true, folder = "Ringtones")

        val merged = PlayableAudio.merge(
            listOf(glass, night, midi),
            listOf(flac, m4a, ogg, opus, wav, aac, duplicate, notes, ringtone),
        )
        assertEquals(listOf(10L, 11L, 4L), merged.filter { it.isMusic }.map { it.id })
        assertEquals(
            listOf(glass.uri, night.uri, midi.uri),
            merged.filter { it.isMusic }.map { it.uri },
        )
        assertEquals(
            listOf("Amber Meter", "Copper Line", "Glass Harbor", "Low Orbit", "Night Signal", "Paper Kite", "Soft Alarm", "Yard Light", "beep"),
            merged.map { it.title },
        )
        assertTrue(merged.none { it.name == "notes.txt" || it.isSignal })
        assertEquals(night.uri, merged.first { it.title == "Night Signal" }.uri)
    }

    @Test
    fun fileCopyOfARingtoneOrPodcastDoesNotJoinTheMusic() {
        val song = music(10, "Glass Harbor", "Glass Harbor.mp3")
        val flac = extra(20, "Copper Line", "Copper Line.flac", "audio/flac")
        val tone = extra(16, "Beep", "Beep.mp3", "audio/mpeg").copy(isSignal = true, folder = "Ringtones")
        val toneFile = tone.copy(
            uri = "content://media/external/file/16",
            id = PlayableAudio.fileTrackId(16),
            isSignal = false,
        )
        val podcast = extra(17, "Show", "Show.mp3", "audio/mpeg").copy(isSignal = true, folder = "Podcasts")
        val podcastFile = podcast.copy(
            uri = "content://media/external/file/17",
            id = PlayableAudio.fileTrackId(17),
            isSignal = false,
        )
        val merged = PlayableAudio.merge(listOf(song), listOf(toneFile, flac, podcastFile), listOf(tone, podcast))
        assertEquals(listOf("Copper Line", "Glass Harbor"), merged.map { it.title })
        assertEquals(listOf(10L), merged.filter { it.isMusic }.map { it.id })
    }

    @Test
    fun fileIdsStayNegativeAndAlbumIdsDoNotUseZero() {
        assertEquals(-8L, PlayableAudio.fileTrackId(7))
        assertTrue(PlayableAudio.fileTrackId(0) < 0)
        assertEquals(PlayableAudio.fileAlbumId("Night Signal"), PlayableAudio.fileAlbumId(" night signal "))
        assertTrue(PlayableAudio.fileAlbumId("Night Signal") < 0)
        assertTrue(PlayableAudio.fileAlbumId("") < 0)
        assertTrue(PlayableAudio.fileAlbumId("Night Signal") != PlayableAudio.fileAlbumId("Glass Harbor"))
    }

    @Test
    fun filesSelectionNamesEveryFormat() {
        val selection = PlayableAudio.filesSelection()
        for (ext in listOf("mp3", "flac", "m4a", "aac", "ogg", "opus", "wav", "wma")) {
            assertTrue(selection, selection.contains("%.$ext"))
        }
        assertTrue(selection.contains("audio/mpeg"))
        assertTrue(selection.contains("audio/x-ms-wma"))
        assertFalse(selection.contains("is_music"))
    }

    private fun music(id: Long, title: String, name: String) = PlayableAudio.Candidate(
        uri = "content://media/external/audio/media/$id",
        title = title,
        name = name,
        mime = "audio/mpeg",
        isMusic = true,
        artist = "Artist",
        album = "Album",
        folder = "Music",
        id = id,
        albumId = 3,
    )

    private fun extra(id: Long, title: String, name: String, mime: String) = PlayableAudio.Candidate(
        uri = "content://media/external/audio/media/$id",
        title = title,
        name = name,
        mime = mime,
        isMusic = false,
        artist = "Artist",
        album = "Album",
        folder = "Music",
        id = id,
        albumId = 8,
    )
}
