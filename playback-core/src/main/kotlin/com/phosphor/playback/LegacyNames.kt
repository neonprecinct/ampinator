// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

/**
 * Saved visualizer mode tokens, and the preset name to use when a saved file is gone.
 * An unknown preset name falls back to [DEFAULT_MILK]. It is not remapped to another file.
 */
object LegacyNames {
    const val DEFAULT_MILK = "00-projectM idle.milk"

    /**
     * A saved preset file that is still on disk is kept. Anything else, including a blank
     * value, becomes [DEFAULT_MILK].
     */
    fun resolveMilk(saved: String?, exists: (String) -> Boolean): String {
        val raw = saved?.substringAfterLast('/')?.substringAfterLast('\\')?.trim().orEmpty()
        if (raw.isNotEmpty()) {
            val file = if (raw.endsWith(".milk", ignoreCase = true)) raw else "$raw.milk"
            if (exists(file)) return file
            if (file != raw && exists(raw)) return raw
        }
        return DEFAULT_MILK
    }

    /** Stored mode token: presets, scopes, plasma, or morning. */
    fun pluginMode(saved: String?): String = when (saved?.trim()) {
        "scopes", "AVS", "avs", "Scopes" -> "scopes"
        "plasma", "Plasma Drift" -> "plasma"
        "morning", "Morning Route", "Paper Route", "paper", "paper-route" -> "morning"
        else -> "presets"
    }

    fun safeMilkName(displayName: String): String {
        val base = displayName.substringAfterLast('/').substringAfterLast('\\')
        val cleaned = base.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim(' ', '.', '_')
            .ifBlank { "preset" }
        return if (cleaned.endsWith(".milk", ignoreCase = true)) cleaned else "$cleaned.milk"
    }
}
