// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback

import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaConstants
import com.phosphor.playback.AutoCatalog
import com.phosphor.playback.TrackText

/**
 * One browse row. Album letters are lists, not grids: a rotary dial moves one row at a time,
 * and a grid of tiles with no picture is what the car was drawing for each letter.
 * The artwork URI is the skin icon already granted to Gearhead. It is chosen here, on the
 * first build, and never replaced with a MediaStore albumart address that loads later.
 */
internal object BrowseItems {
    fun root(): MediaItem {
        return MediaItem.Builder()
            .setMediaId(AutoCatalog.ROOT)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle("Ampinator")
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .setArtworkUri(SkinArtStore.uri(SkinArtStore.FOLDERS))
                    .setExtras(listExtras())
                    .build(),
            )
            .build()
    }

    fun mediaItem(entry: AutoCatalog.Entry): MediaItem {
        val kind = kindFor(entry)
        val metadata = MediaMetadata.Builder()
            .setTitle(entry.title)
            .setIsPlayable(entry.playable)
            .setIsBrowsable(entry.browsable)
            .setMediaType(
                if (entry.browsable) MediaMetadata.MEDIA_TYPE_FOLDER_MIXED else MediaMetadata.MEDIA_TYPE_MUSIC,
            )
            .setArtworkUri(artworkUri(entry, kind))
            .setExtras(rowExtras(entry))
        val artist = AutoCatalog.shownSubtitle(entry.artist)
        if (artist.isNotEmpty()) metadata.setArtist(artist)
        if (entry.album.isNotBlank()) metadata.setAlbumTitle(entry.album)
        TrackText.queueMs(entry.durationMs)?.let { metadata.setDurationMs(it) }
        return MediaItem.Builder().setMediaId(entry.id).setMediaMetadata(metadata.build()).build()
    }

    private fun kindFor(entry: AutoCatalog.Entry): String = when {
        entry.id == AutoCatalog.NOW_PLAYING -> SkinArtStore.NOW_PLAYING
        entry.id == AutoCatalog.ALL_SONGS -> SkinArtStore.ALL_SONGS
        entry.id == AutoCatalog.FOLDERS || entry.id.startsWith("fold:") || entry.id.startsWith("fletter:") ->
            SkinArtStore.FOLDERS
        entry.id == AutoCatalog.PLAYLISTS || entry.id.startsWith("pl:") -> SkinArtStore.PLAYLISTS
        entry.id == AutoCatalog.ALBUMS || entry.id.startsWith("aletter:") || entry.id.startsWith("album:") ||
            entry.id == AutoCatalog.ARTISTS || entry.id.startsWith("rletter:") || entry.id.startsWith("artist:") ->
            SkinArtStore.FOLDERS
        else -> SkinArtStore.TRACK
    }

    private fun artworkUri(entry: AutoCatalog.Entry, kind: String): android.net.Uri {
        val own = entry.artUri
        if (own.startsWith("content://${SkinArtStore.AUTHORITY}/")) return android.net.Uri.parse(own)
        return SkinArtStore.uri(kind)
    }

    private fun rowExtras(entry: AutoCatalog.Entry): Bundle {
        val extras = listExtras()
        if (entry.group.isNotBlank()) extras.putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, entry.group)
        return extras
    }

    private fun listExtras(): Bundle {
        val extras = Bundle()
        extras.putInt(
            MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
            MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
        )
        extras.putInt(
            MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
            MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
        )
        return extras
    }
}
