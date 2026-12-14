// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

/**
 * What the phone should show for one runtime permission.
 *
 * Granted is read from the system every time the activity resumes, so a change
 * made in system settings shows up without a cached "allowed". "Don't ask again"
 * is the case Android reports as not granted and with no rationale, after this
 * app has already requested the permission. Before that first request, the same
 * two signals mean it has not been asked.
 */
object PermissionGate {
    enum class Phase { NOT_ASKED, GRANTED, DENIED, PERMANENTLY_DENIED }

    const val GRANT = "GRANT"
    const val OPEN_SETTINGS = "OPEN SETTINGS"
    const val AUDIO_BANNER = "NO AUDIO ACCESS - TAP TO FIX"
    const val ROLE_TEXT = 0
    const val ROLE_STATUS = 1
    const val ROLE_BUTTON = 2

    /** Menu row role. Buttons are GRANT, OPEN SETTINGS, and CONTINUE. Status is not a button. */
    fun menuRole(id: String): Int = when {
        id == "perm-continue" || id == "perm-grant" || id == "perm-settings" -> ROLE_BUTTON
        id.startsWith("grant:") || id.startsWith("settings:") -> ROLE_BUTTON
        id.startsWith("s-") -> ROLE_STATUS
        else -> ROLE_TEXT
    }

    fun phase(granted: Boolean, requested: Boolean, rationale: Boolean): Phase = when {
        granted -> Phase.GRANTED
        rationale -> Phase.DENIED
        requested -> Phase.PERMANENTLY_DENIED
        else -> Phase.NOT_ASKED
    }

    /** Null when the permission is already granted and there is nothing to tap. */
    fun action(phase: Phase): String? = when (phase) {
        Phase.GRANTED -> null
        Phase.PERMANENTLY_DENIED -> OPEN_SETTINGS
        Phase.NOT_ASKED, Phase.DENIED -> GRANT
    }

    fun label(phase: Phase): String = when (phase) {
        Phase.NOT_ASKED -> "NOT ASKED"
        Phase.GRANTED -> "ALLOWED"
        Phase.DENIED, Phase.PERMANENTLY_DENIED -> "DENIED"
    }

    fun audioBanner(granted: Boolean): String? = if (granted) null else AUDIO_BANNER

    fun introLines(): List<Pair<String, String>> = listOf(
        "info" to "MUSIC ON THIS PHONE",
        "info" to "SO THE LIBRARY CAN",
        "info" to "LIST YOUR SONGS.",
        "info" to "MP3 FLAC M4A OGG",
        "info" to "OPUS WAV AAC WMA",
        "info" to "NOTIFICATIONS",
        "info" to "SO PLAYBACK STAYS",
        "info" to "IN THE SHADE.",
        "info" to "THE ANALYZER ASKS",
        "info" to "FOR THE MIC LATER,",
        "info" to "ONLY IF YOU TURN",
        "info" to "IT ON.",
        "perm-continue" to "CONTINUE",
    )

    fun deniedTitle(phase: Phase): String =
        if (phase == Phase.PERMANENTLY_DENIED) "DON'T ASK AGAIN" else "JUST DENIED"

    fun deniedLines(phase: Phase, subject: String = "AUDIO ACCESS"): List<Pair<String, String>> {
        val last = subject.substringAfterLast(' ')
        val off = if (last.endsWith("S") && last != "ACCESS") "$subject ARE OFF." else "$subject IS OFF."
        val allow = if (subject == "AUDIO ACCESS") "ALLOW MUSIC FILES" else "ALLOW IT"
        return if (phase == Phase.PERMANENTLY_DENIED) {
            listOf(
                "info" to "ANDROID WILL NOT",
                "info" to "SHOW THE DIALOG.",
                "info" to allow,
                "info" to "IN SYSTEM SETTINGS.",
                "perm-settings" to OPEN_SETTINGS,
            )
        } else {
            listOf(
                "info" to off,
                "info" to "GRANT ASKS ANDROID",
                "info" to "ONE MORE TIME.",
                "perm-grant" to GRANT,
            )
        }
    }

    /**
     * Settings, Permissions. [notifications] is null below API 33, where there is
     * no runtime notification permission to ask for.
     */
    fun statusLines(audio: Phase, notifications: Phase?, mic: Phase): List<Pair<String, String>> {
        val lines = ArrayList<Pair<String, String>>()
        lines += block("audio", "MUSIC FILES", audio, "READS SONGS ON", "THIS PHONE.")
        if (notifications != null) {
            lines += block("notify", "NOTIFICATIONS", notifications, "FOR THE PLAYBACK", "SHADE.")
        }
        lines += block("mic", "MICROPHONE", mic, "ANALYZER ONLY.", "NOTHING IS SAVED.")
        lines += "close" to "CLOSE"
        return lines
    }

    private fun block(key: String, title: String, phase: Phase, detailA: String, detailB: String): List<Pair<String, String>> {
        val lines = ArrayList<Pair<String, String>>()
        lines += "h-$key" to title
        lines += "s-$key" to label(phase)
        lines += "d-$key" to detailA
        lines += "d-$key-2" to detailB
        val action = action(phase)
        if (action == GRANT) lines += "grant:$key" to GRANT
        if (action == OPEN_SETTINGS) lines += "settings:$key" to OPEN_SETTINGS
        return lines
    }
}
