// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback

import android.content.ContentResolver
import android.content.ContentUris
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import com.phosphor.playback.PlayableAudio

/**
 * On-device songs for the in-app Library menu and the Android Auto catalog.
 *
 * Rows MediaStore already marked `is_music` are returned first, in the same
 * title order as before, with the same audio content id. Playable files that
 * flag left out (mp3, flac, m4a, ogg, opus, wav, aac, wma, and the rest) are
 * inserted beside them. A Files-table copy of a song already in the audio
 * table is dropped, and a file that was never in the audio table gets a
 * negative id so it cannot take an audio id.
 */
internal object DeviceLibrary {
    private const val TAG = "Phosphor"

    fun load(resolver: ContentResolver): List<PlayableAudio.Candidate> {
        val music = query(
            resolver,
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            audioProjection(signals = false),
            MediaStore.Audio.Media.IS_MUSIC + "!= 0",
            MediaStore.Audio.Media.TITLE,
            Kind.MUSIC,
        )
        val blocked = query(
            resolver,
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            audioProjection(signals = false),
            signalSelection(),
            MediaStore.Audio.Media.TITLE,
            Kind.BLOCKED,
        )
        val extras = query(
            resolver,
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            audioProjection(signals = true),
            extraSelection(),
            MediaStore.Audio.Media.TITLE,
            Kind.EXTRA,
        )
        val files = query(
            resolver,
            MediaStore.Files.getContentUri("external"),
            filesProjection(),
            PlayableAudio.filesSelection(),
            MediaStore.MediaColumns.DISPLAY_NAME,
            Kind.FILE,
        )
        val merged = PlayableAudio.merge(music, extras + files, blocked)
        Log.i(TAG, "library music=${music.size} extra=${extras.size} files=${files.size} blocked=${blocked.size} kept=${merged.size}")
        return merged
    }

    private enum class Kind { MUSIC, EXTRA, FILE, BLOCKED }

    /** Columns that mean "not a song" on this API. Newer flags are left out where the column does not exist. */
    private fun signalColumns(): List<String> {
        val flags = arrayListOf(
            MediaStore.Audio.Media.IS_RINGTONE,
            MediaStore.Audio.Media.IS_ALARM,
            MediaStore.Audio.Media.IS_NOTIFICATION,
            MediaStore.Audio.Media.IS_PODCAST,
        )
        if (Build.VERSION.SDK_INT >= 29) flags += MediaStore.Audio.Media.IS_AUDIOBOOK
        if (Build.VERSION.SDK_INT >= 31) flags += MediaStore.Audio.Media.IS_RECORDING
        return flags
    }

    private fun signalSelection(): String {
        val any = signalColumns().joinToString(" OR ") { "$it!=0" }
        return "(" + MediaStore.Audio.Media.IS_MUSIC + "=0 OR " + MediaStore.Audio.Media.IS_MUSIC + " IS NULL) AND ($any)"
    }

    private fun extraSelection(): String {
        val none = signalColumns().joinToString(" AND ") { "($it=0 OR $it IS NULL)" }
        return "(" + MediaStore.Audio.Media.IS_MUSIC + "=0 OR " + MediaStore.Audio.Media.IS_MUSIC + " IS NULL) AND " +
            none + " AND (" + PlayableAudio.filesSelection() + ")"
    }

    private fun query(
        resolver: ContentResolver,
        collection: Uri,
        projection: Array<String>,
        selection: String?,
        sort: String,
        kind: Kind,
    ): List<PlayableAudio.Candidate> {
        return runCatching {
            resolver.query(collection, projection, selection, null, sort)?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val titleCol = cursor.getColumnIndex(MediaStore.MediaColumns.TITLE)
                val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val durationCol = cursor.getColumnIndex(MediaStore.MediaColumns.DURATION)
                val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                val trackCol = cursor.getColumnIndex(MediaStore.Audio.Media.TRACK)
                val relativeCol = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                val albumArtistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ARTIST)
                val ringCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_RINGTONE)
                val alarmCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_ALARM)
                val noteCol = cursor.getColumnIndex(MediaStore.Audio.Media.IS_NOTIFICATION)
                if (idCol < 0) return emptyList()
                val rows = ArrayList<PlayableAudio.Candidate>()
                while (cursor.moveToNext()) {
                    val rawId = cursor.getLong(idCol)
                    val name = if (nameCol >= 0) cursor.getString(nameCol).orEmpty() else ""
                    val mime = if (mimeCol >= 0) cursor.getString(mimeCol).orEmpty() else ""
                    val storedTitle = if (titleCol >= 0) cursor.getString(titleCol).orEmpty() else ""
                    val title = if (kind == Kind.FILE) {
                        storedTitle.ifBlank { name.substringBeforeLast('.').ifBlank { "Untitled" } }
                    } else {
                        storedTitle
                    }
                    val album = if (albumCol >= 0) cursor.getString(albumCol).orEmpty() else ""
                    val isSignal = kind == Kind.EXTRA && (
                        (ringCol >= 0 && cursor.getInt(ringCol) != 0) ||
                            (alarmCol >= 0 && cursor.getInt(alarmCol) != 0) ||
                            (noteCol >= 0 && cursor.getInt(noteCol) != 0)
                        )
                    rows += PlayableAudio.Candidate(
                        uri = ContentUris.withAppendedId(collection, rawId).toString(),
                        title = title,
                        name = name,
                        mime = mime,
                        isMusic = kind == Kind.MUSIC,
                        isSignal = isSignal,
                        artist = if (artistCol >= 0) cursor.getString(artistCol).orEmpty() else "",
                        album = album,
                        durationMs = if (durationCol >= 0) cursor.getLong(durationCol) else 0L,
                        albumId = if (kind == Kind.FILE) {
                            PlayableAudio.fileAlbumId(album)
                        } else if (albumIdCol >= 0) {
                            cursor.getLong(albumIdCol)
                        } else {
                            0L
                        },
                        trackNo = if (trackCol >= 0) cursor.getInt(trackCol) else 0,
                        folder = if (relativeCol >= 0) cursor.getString(relativeCol).orEmpty().trimEnd('/') else "",
                        albumArtist = if (albumArtistCol >= 0) cursor.getString(albumArtistCol).orEmpty() else "",
                        id = if (kind == Kind.FILE) PlayableAudio.fileTrackId(rawId) else rawId,
                    )
                }
                rows
            }.orEmpty()
        }.getOrElse { error ->
            Log.w(TAG, "library query failed ${collection.lastPathSegment} $kind: ${error.message}")
            emptyList()
        }
    }

    private fun audioProjection(signals: Boolean): Array<String> {
        val columns = arrayListOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.TITLE,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.DURATION,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.RELATIVE_PATH,
        )
        if (signals) {
            columns += MediaStore.Audio.Media.IS_RINGTONE
            columns += MediaStore.Audio.Media.IS_ALARM
            columns += MediaStore.Audio.Media.IS_NOTIFICATION
        }
        if (Build.VERSION.SDK_INT >= 30) columns += MediaStore.Audio.Media.ALBUM_ARTIST
        return columns.toTypedArray()
    }

    private fun filesProjection(): Array<String> {
        val columns = arrayListOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.DURATION,
        )
        if (Build.VERSION.SDK_INT >= 29) columns += MediaStore.MediaColumns.RELATIVE_PATH
        return columns.toTypedArray()
    }
}
