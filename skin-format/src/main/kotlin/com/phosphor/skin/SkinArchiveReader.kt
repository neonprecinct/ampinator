// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/**
 * In-memory zip reader for .wsz archives.
 * Rejects absolute paths and ".." segments, caps uncompressed size, and indexes names
 * without caring about case. Root files beat a nested copy; the later entry wins ties.
 */
class SkinArchive internal constructor(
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

    fun read(bytes: ByteArray, limits: Limits = Limits()): Result {
        val warnings = mutableListOf<String>()
        val files = linkedMapOf<String, ByteArray>()
        var total = 0
        var entries = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries++
                if (entries > limits.maxEntries) {
                    warnings += "Stopped reading after ${limits.maxEntries} zip entries."
                    break
                }
                val safe = safeName(entry.name)
                if (safe == null) {
                    warnings += "Skipped unsafe zip entry \"${entry.name}\"."
                    zip.closeEntry()
                    continue
                }
                if (entry.isDirectory || safe.endsWith("/")) {
                    zip.closeEntry()
                    continue
                }
                val data = zip.readNBytes(limits.maxEntryBytes + 1)
                if (data.size > limits.maxEntryBytes) {
                    warnings += "Skipped oversized entry \"$safe\"."
                    zip.closeEntry()
                    continue
                }
                if (total + data.size > limits.maxTotalBytes) {
                    warnings += "Stopped reading: uncompressed skin exceeds ${limits.maxTotalBytes} bytes."
                    break
                }
                total += data.size
                files[safe] = data
                zip.closeEntry()
            }
        }
        return Result(SkinArchive(files), warnings)
    }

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
