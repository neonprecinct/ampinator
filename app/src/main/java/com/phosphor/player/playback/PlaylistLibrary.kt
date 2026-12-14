// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback

import com.phosphor.playback.M3uPlaylist
import com.phosphor.playback.Track
import java.io.File

/** Saved `.m3u` playlists shared by the phone playlist menu and Android Auto. */
class PlaylistLibrary(private val dir: File) {
    fun list(): List<File> {
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".m3u", ignoreCase = true) }
            ?.sortedBy { it.name.lowercase() }
            .orEmpty()
    }

    fun save(displayName: String, tracks: List<Track>): File {
        dir.mkdirs()
        val file = File(dir, M3uPlaylist.fileName(displayName))
        file.writeText(M3uPlaylist.write(tracks))
        return file
    }

    fun saveText(displayName: String, text: String): File {
        dir.mkdirs()
        val file = File(dir, M3uPlaylist.fileName(displayName))
        file.writeText(text)
        return file
    }

    fun read(file: File): List<Track> {
        if (!file.isFile) return emptyList()
        return M3uPlaylist.read(file.readText())
    }
}
