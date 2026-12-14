// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

/**
 * Names the step that rejected a file so a toast and the playlist banner can
 * say it without reading logcat. A message that already contains `stage=`
 * wins over the Media3 error code.
 */
object SkipStage {
    private val taggedStages = listOf(
        "renderer supportsformat",
        "decoder open",
        "lib load",
        "extractor",
        "decode",
        "sniff",
        "read",
    )

    fun stage(errorCode: Int, detail: String): String {
        val lower = detail.lowercase()
        val tagged = taggedStages.firstOrNull { lower.contains("stage=$it") }
        if (tagged != null) {
            return if (tagged == "renderer supportsformat") "renderer supportsFormat" else tagged
        }
        return when (errorCode) {
            4001, 4002 -> "decoder open"
            4003, 4006 -> "decode"
            4004, 4005 -> "renderer supportsFormat"
            3001, 3002, 3003, 3004 -> "extractor"
            in 2000..2008 -> "read"
            in 6000..6999 -> "extractor"
            else -> "playback"
        }
    }

    fun message(codeName: String, errorCode: Int, detail: String): String {
        val body = detail.ifBlank { codeName }
        return "Skipped at ${stage(errorCode, detail)} ($codeName): $body".take(400)
    }

    fun banner(errorCode: Int, detail: String, uri: String): String {
        if (detail.contains("DRM-protected")) return "DRM-PROTECTED WMA"
        return when (stage(errorCode, detail)) {
            "lib load" -> "SKIP LIB LOAD"
            "sniff" -> "SKIP SNIFF"
            "extractor" -> "SKIP EXTRACT"
            "renderer supportsFormat" -> "SKIP NO DECODER"
            "decoder open" -> "SKIP DECODER"
            "decode" -> "SKIP DECODE"
            "read" -> "SKIP READ"
            else -> if (ContentRoute.wmaExtension(uri)) "CAN'T PLAY WMA" else "SKIPPED"
        }
    }
}
