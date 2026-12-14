// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

/** Text for Settings, About, WMA diagnostics. Built without reading logcat. */
data class WmaProbe(
    val versionName: String,
    val model: String,
    val sdk: Int,
    val abis: String,
    val pageBytes: Long,
    val nativeDir: String,
    val ffmpegBytes: Long,
    val cxxBytes: Long,
    val loaded: Boolean,
    val loadError: String?,
    val ffmpegVersion: String?,
    val decoders: List<Pair<String, String>>,
    val recent: List<String>,
)

object WmaReport {
    fun text(probe: WmaProbe): String = buildString {
        appendLine("Ampinator ${probe.versionName} WMA diagnostics")
        appendLine("device ${probe.model}")
        appendLine("sdk ${probe.sdk}")
        appendLine("abi ${probe.abis}")
        appendLine("page ${probe.pageBytes}")
        appendLine("nativeLibraryDir ${probe.nativeDir}")
        appendLine("libffmpegJNI.so ${bytes(probe.ffmpegBytes)}")
        appendLine("libc++_shared.so ${bytes(probe.cxxBytes)}")
        appendLine("FfmpegLibrary.isAvailable ${probe.loaded}")
        appendLine("ffmpeg ${probe.ffmpegVersion ?: "unavailable"}")
        if (!probe.loadError.isNullOrBlank()) appendLine("load ${probe.loadError}")
        probe.decoders.forEach { (name, state) -> appendLine("decoder $name $state") }
        appendLine("A toast names the stage when a track is skipped. Tap a SKIP row to try it again.")
        appendLine("recent")
        if (probe.recent.isEmpty()) appendLine("(no PhosphorWma lines yet)")
        else probe.recent.forEach { appendLine(it) }
    }

    private fun bytes(value: Long): String = if (value >= 0) value.toString() else "absent"
}
