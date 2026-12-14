// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

/**
 * The same extended M3U the phone writes from the playlist menu:
 * `#EXTM3U`, then `#EXTINF:seconds,artist - title`, then the track URI.
 */
object M3uPlaylist {
    fun write(tracks: List<Track>): String {
        return buildString {
            append("#EXTM3U\n")
            for (track in tracks) {
                val seconds = (track.durationMs / 1000L).coerceAtLeast(0L)
                val artist = track.artist
                val title = track.title.ifBlank { "Untitled" }
                val label = if (artist.isBlank()) title else "$artist - $title"
                append("#EXTINF:").append(seconds).append(',').append(label).append('\n')
                append(track.uri).append('\n')
            }
        }
    }

    fun read(text: String): List<Track> {
        val tracks = ArrayList<Track>()
        var pendingSeconds = 0L
        var pendingArtist = ""
        var pendingTitle = ""
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                val body = line.substringAfter(':')
                val seconds = body.substringBefore(',').trim().toLongOrNull() ?: 0L
                val label = body.substringAfter(',', "")
                val split = label.indexOf(" - ")
                if (split >= 0) {
                    pendingArtist = label.substring(0, split).trim()
                    pendingTitle = label.substring(split + 3).trim()
                } else {
                    pendingArtist = ""
                    pendingTitle = label.trim()
                }
                pendingSeconds = seconds
                continue
            }
            if (line.startsWith("#")) continue
            val title = pendingTitle.ifBlank { line.substringAfterLast('/').substringAfterLast(':').ifBlank { "Untitled" } }
            tracks += Track(
                id = 0L,
                uri = line,
                title = title,
                artist = pendingArtist,
                album = "",
                durationMs = pendingSeconds * 1000L,
            )
            pendingSeconds = 0L
            pendingArtist = ""
            pendingTitle = ""
        }
        return tracks
    }

    /** Display name for a queue saved from the car. No typing while driving. */
    fun carName(year: Int, month: Int, day: Int, hour: Int, minute: Int): String {
        return "Car %04d-%02d-%02d %02d:%02d".format(year, month, day, hour, minute)
    }

    fun fileName(display: String): String {
        val clean = display.replace('\\', ' ').replace('/', ' ').trim().ifEmpty { "playlist" }
        return if (clean.endsWith(".m3u", ignoreCase = true)) clean else "$clean.m3u"
    }
}
