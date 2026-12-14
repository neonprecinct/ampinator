// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

/**
 * One-time queue rewrite for installs that stored a skip under an older build.
 * A cleared app-storage directory has nothing to rewrite. This is not what
 * makes a fresh file play.
 */
object QueueMigration {
    const val CLEAR_SKIPS = 29

    fun clearSkips(storedVersion: Int, tracks: List<Track>): List<Track> {
        if (storedVersion >= CLEAR_SKIPS) return tracks
        return tracks.map { track ->
            if (track.playable && track.failure == null) track
            else track.copy(playable = true, failure = null)
        }
    }
}
