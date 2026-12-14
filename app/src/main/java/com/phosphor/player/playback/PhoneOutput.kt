// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback

import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/**
 * Leaving Android Auto drops the car audio route. ExoPlayer then sits idle after an
 * audio-sink error, or stays paused on an AudioTrack still aimed at the car. [Player.play]
 * does not call [Player.prepare] again, so the phone stays silent until the process dies.
 */
internal class PhoneOutput {
    var routeLost: Boolean = false
        private set

    fun onRouteLost(reason: String) {
        routeLost = true
        Log.i(TAG, "phone audio route lost ($reason); next play rebuilds the track")
    }

    fun clearRouteLost() {
        routeLost = false
    }

    fun needsRebuild(player: Player): Boolean {
        if (routeLost) return true
        if (player.playerError != null) return true
        if (player.playbackState == Player.STATE_IDLE) return true
        return player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_UNSUITABLE_AUDIO_OUTPUT
    }

    fun rebuild(player: ExoPlayer, resume: Boolean) {
        Log.i(
            TAG,
            "rebuild phone audio state=${player.playbackState} error=${player.playerError?.errorCodeName} " +
                "suppression=${player.playbackSuppressionReason} resume=$resume routeLost=$routeLost items=${player.mediaItemCount}",
        )
        routeLost = false
        runCatching { player.setPreferredAudioDevice(null) }
        val music = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        // stop() keeps the playlist and the position, and releases the car AudioTrack.
        if (player.mediaItemCount > 0 && player.playbackState != Player.STATE_IDLE) {
            player.stop()
        }
        // Drop a focus grant that still belongs to the car, then request media focus again.
        player.setAudioAttributes(music, false)
        player.setAudioAttributes(music, true)
        if (player.mediaItemCount > 0) player.prepare()
        if (resume) player.play() else player.pause()
    }

    private companion object {
        const val TAG = "PhosphorAuto"
    }
}
