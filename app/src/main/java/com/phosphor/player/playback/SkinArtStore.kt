// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.FileOutputStream

/**
 * Skin-tinted browse icons and the rendered main window, served to Android Auto.
 * The generation is part of the URI so a skin change is a new address.
 */
object SkinArtStore {
    const val NOW_PLAYING = "now_playing"
    const val ALL_SONGS = "all_songs"
    const val TRACK = "track"
    const val FACE = "face"
    const val FOLDERS = "folders"
    const val PLAYLISTS = "playlists"
    const val AUTHORITY = "com.phosphor.player.skinart"

    private val kinds = setOf(NOW_PLAYING, ALL_SONGS, TRACK, FACE, FOLDERS, PLAYLISTS)
    private val lock = Any()
    private val images = HashMap<String, ByteArray>()

    @Volatile
    var generation: Int = 1
        private set

    fun put(kind: String, png: ByteArray) {
        synchronized(lock) { images[kind] = png }
    }

    fun bump() {
        generation += 1
    }

    fun bytes(kind: String): ByteArray? {
        return synchronized(lock) { images[kind]?.takeIf { it.isNotEmpty() } }
    }

    fun uri(kind: String): Uri = Uri.parse("content://$AUTHORITY/$generation/$kind")

    fun grant(context: Context) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
        for (pkg in listOf(
            "com.google.android.projection.gearhead",
            "com.google.android.autosimulator",
            "com.android.systemui",
        )) {
            for (kind in kinds) {
                runCatching { context.grantUriPermission(pkg, uri(kind), flags) }
            }
        }
    }
}

/** Read-only pictures for Gearhead. Paths are a generation and one of the known names. */
class SkinArtProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String = "image/png"

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        if (mode.contains("w")) return null
        val kind = uri.lastPathSegment ?: return null
        val bytes = SkinArtStore.bytes(kind) ?: return null
        val pipe = ParcelFileDescriptor.createPipe()
        Thread {
            runCatching {
                FileOutputStream(pipe[1].fileDescriptor).use { it.write(bytes) }
            }
            runCatching { pipe[1].close() }
        }.start()
        return pipe[0]
    }
}
