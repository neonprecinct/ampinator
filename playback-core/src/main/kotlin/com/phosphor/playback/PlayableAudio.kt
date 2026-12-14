// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

/**
 * Formats this player can open. MediaStore's `is_music` flag is a classification,
 * not this list: a real mp3, flac, m4a, ogg, opus, or wav is often stored with
 * the flag at 0, and the old library query dropped every one of those rows.
 */
object PlayableAudio {
    val EXTENSIONS: Set<String> = setOf(
        "mp3", "flac", "ogg", "opus", "wav", "aac", "m4a", "mp4", "m4b", "wma",
    )

    val MIME_TYPES: Set<String> = setOf(
        "audio/mpeg",
        "audio/mp3",
        "audio/flac",
        "audio/x-flac",
        "audio/ogg",
        "audio/opus",
        "audio/vorbis",
        "application/ogg",
        "audio/wav",
        "audio/x-wav",
        "audio/wave",
        "audio/vnd.wave",
        "audio/aac",
        "audio/aacp",
        "audio/mp4",
        "audio/m4a",
        "audio/x-m4a",
        "audio/mp4a-latm",
        "audio/x-ms-wma",
        "audio/wma",
        "audio/x-ms-asf",
        "application/x-ms-wma",
        "video/x-ms-asf",
    )

    data class Candidate(
        val uri: String,
        val title: String,
        val name: String = "",
        val mime: String = "",
        val isMusic: Boolean = false,
        /** Ringtone, alarm, or notification. Those stay out unless they are also marked music. */
        val isSignal: Boolean = false,
        val artist: String = "",
        val album: String = "",
        val durationMs: Long = 0L,
        val albumId: Long = 0L,
        val trackNo: Int = 0,
        val folder: String = "",
        val albumArtist: String = "",
        val id: Long = 0L,
    )

    fun extension(name: String?): String {
        val base = name?.substringAfterLast('/')?.substringBefore('?')?.trim().orEmpty()
        val dot = base.lastIndexOf('.')
        if (dot <= 0 || dot == base.lastIndex) return ""
        return base.substring(dot + 1).lowercase()
    }

    fun acceptsName(name: String?): Boolean = extension(name) in EXTENSIONS

    fun acceptsMime(mime: String?): Boolean = normalizedMime(mime) in MIME_TYPES

    /**
     * A row MediaStore already marked as music is always kept. That is the list
     * Android Auto was showing. Anything else has to be a format this player
     * opens, and ringtones, alarms, and notifications stay out.
     */
    fun include(name: String?, mime: String?, isMusic: Boolean, isSignal: Boolean = false): Boolean {
        if (isMusic) return true
        if (isSignal) return false
        return acceptsName(name) || acceptsMime(mime)
    }

    fun keep(row: Candidate): Boolean = include(row.name.ifBlank { row.uri }, row.mime, row.isMusic, row.isSignal)

    /**
     * [music] is the `is_music` cursor, already in MediaStore title order.
     * Those rows stay in that order, with their ids. Playable rows that the
     * flag left out are inserted by title and never replace a music row.
     */
    fun merge(
        music: List<Candidate>,
        extras: List<Candidate>,
        blocked: List<Candidate> = emptyList(),
    ): List<Candidate> {
        val seenUri = HashSet<String>()
        val seenFile = HashSet<String>()
        for (row in music) {
            seenUri.add(row.uri)
            seenFile.add(dedupeKey(row))
        }
        // Ringtones, alarms, notifications, podcasts, and audiobooks are not
        // music. Their files-table twin uses a different URI, so the name has
        // to be reserved or that twin shows up in Android Auto.
        for (row in blocked) {
            seenUri.add(row.uri)
            seenFile.add(dedupeKey(row))
        }
        val added = ArrayList<Candidate>()
        for (row in extras) {
            if (!keep(row) || row.isMusic) continue
            if (!seenUri.add(row.uri)) continue
            if (!seenFile.add(dedupeKey(row))) continue
            added += row
        }
        return insertByTitle(music, added.sortedWith(compareBy({ it.title }, { it.id })))
    }

    /** Files-table ids are not audio-table ids. A negative id cannot collide with either. */
    fun fileTrackId(fileId: Long): Long = if (fileId >= 0) -fileId - 1 else fileId

    /** Negative, so a file that has no album id does not join album 0. Stable for the same title. */
    fun fileAlbumId(album: String): Long {
        val key = album.trim().lowercase().ifBlank { "\u0000" }
        val hash = key.hashCode().toLong() and 0x7fff_ffffL
        return -(hash + 1L)
    }

    private fun insertByTitle(music: List<Candidate>, extras: List<Candidate>): List<Candidate> {
        val out = ArrayList(music)
        for (extra in extras) {
            val at = out.indexOfFirst { it.title.compareTo(extra.title) > 0 }
            if (at < 0) out.add(extra) else out.add(at, extra)
        }
        return out
    }

    fun dedupeKey(row: Candidate): String {
        val name = row.name.trim().lowercase()
        if (name.isEmpty()) return row.uri
        val folder = row.folder.trim().trim('/').lowercase()
        return "$folder/$name"
    }

    /** Files-table selection. The audio table is filtered in [include] after the query. */
    fun filesSelection(): String {
        val mimes = MIME_TYPES.joinToString(",") { "'$it'" }
        val names = EXTENSIONS.joinToString(" OR ") { "_display_name LIKE '%.$it'" }
        return "mime_type IN ($mimes) OR $names"
    }

    private fun normalizedMime(mime: String?): String =
        mime?.lowercase()?.substringBefore(';')?.trim().orEmpty()
}
