// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

/**
 * Browser stand-in for the JVM zip reader. The page unzips the .wsz and
 * hands the entries here. [find] still prefers a root file over a nested one.
 */
class SkinArchive(
    private val files: Map<String, ByteArray>,
) {
    val paths: Set<String> get() = files.keys

    fun find(baseName: String): ByteArray? {
        val want = baseName.lowercase()
        val matches = files.entries.filter { entry ->
            entry.key.substringAfterLast('/') == want
        }
        if (matches.isEmpty()) return null
        val bestDepth = matches.minOf { it.key.count { ch -> ch == '/' } }
        return matches.filter { it.key.count { ch -> ch == '/' } == bestDepth }.last().value
    }

    fun findFirst(vararg baseNames: String): Pair<String, ByteArray>? {
        for (name in baseNames) {
            val bytes = find(name) ?: continue
            return name to bytes
        }
        return null
    }
}

object SkinArchiveReader {
    data class Limits(
        val maxEntries: Int = 400,
        val maxEntryBytes: Int = 16 * 1024 * 1024,
        val maxTotalBytes: Int = 48 * 1024 * 1024,
    )

    data class Result(val archive: SkinArchive, val warnings: List<String>)

    fun fromFiles(files: Map<String, ByteArray>, limits: Limits = Limits()): Result {
        val warnings = mutableListOf<String>()
        val kept = linkedMapOf<String, ByteArray>()
        var total = 0
        var entries = 0
        for ((raw, data) in files) {
            entries++
            if (entries > limits.maxEntries) {
                warnings += "Stopped reading after ${limits.maxEntries} zip entries."
                break
            }
            val safe = safeName(raw)
            if (safe == null) {
                warnings += "Skipped unsafe zip entry \"$raw\"."
                continue
            }
            if (data.size > limits.maxEntryBytes) {
                warnings += "Skipped oversized entry \"$safe\"."
                continue
            }
            if (total + data.size > limits.maxTotalBytes) {
                warnings += "Stopped reading: uncompressed skin exceeds ${limits.maxTotalBytes} bytes."
                break
            }
            total += data.size
            kept[safe] = data
        }
        return Result(SkinArchive(kept), warnings)
    }

    fun read(bytes: ByteArray, limits: Limits = Limits()): Result =
        Result(SkinArchive(emptyMap()), listOf("Unzip the skin in the browser, then call fromFiles."))

    fun safeName(raw: String): String? {
        val name = raw.replace('\\', '/').trim()
        if (name.isEmpty()) return null
        if (name.startsWith("/") || name.startsWith("//")) return null
        if (name.length >= 2 && name[1] == ':') return null
        val parts = name.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty()) return null
        if (parts.any { it == ".." }) return null
        return parts.joinToString("/") { it.lowercase() }
    }
}
