// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback

import android.os.Bundle
import androidx.media3.session.CommandButton
import androidx.media3.session.SessionCommand
import com.phosphor.playback.AutoCatalog

/** Now Playing buttons and per-row browse actions. Auto shows at most about four playback actions and two browse actions. */
object AutoButtons {
    private val empty = Bundle.EMPTY

    fun playback(): List<CommandButton> = listOf(
        button(CommandButton.ICON_QUEUE_REMOVE, "Remove from queue", AutoCatalog.REMOVE),
        button(CommandButton.ICON_PLAYLIST_ADD, "Save queue as playlist", AutoCatalog.SAVE),
    )

    fun rows(): List<CommandButton> = listOf(
        button(CommandButton.ICON_QUEUE_ADD, "Add to queue", AutoCatalog.ADD),
        button(CommandButton.ICON_QUEUE_NEXT, "Play next", AutoCatalog.PLAY_NEXT),
    )

    fun commands(): List<SessionCommand> = listOf(
        SessionCommand(AutoCatalog.REMOVE, empty),
        SessionCommand(AutoCatalog.SAVE, empty),
        SessionCommand(AutoCatalog.ADD, empty),
        SessionCommand(AutoCatalog.PLAY_NEXT, empty),
    )

    private fun button(icon: Int, label: String, action: String): CommandButton {
        return CommandButton.Builder(icon)
            .setDisplayName(label)
            .setSessionCommand(SessionCommand(action, empty))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()
    }
}
