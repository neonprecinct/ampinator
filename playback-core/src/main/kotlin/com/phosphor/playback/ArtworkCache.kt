// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import java.security.MessageDigest

/** Bump when the lock-screen picture layout changes, so old files are not reused. */
const val ARTWORK_RENDERER_VERSION = 1

data class ArtworkCacheKey(
    val trackId: Long,
    val skinId: String,
    val rendererVersion: Int,
) {
    fun fileName(): String {
        val raw = "$rendererVersion\u0000$trackId\u0000$skinId"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        val hex = CharArray(digest.size * 2)
        for (i in digest.indices) {
            val value = digest[i].toInt() and 0xff
            hex[i * 2] = HEX[value ushr 4]
            hex[i * 2 + 1] = HEX[value and 0xf]
        }
        return String(hex) + ".png"
    }

    private companion object {
        val HEX = "0123456789abcdef".toCharArray()
    }
}

data class ArtworkRecord(
    val key: ArtworkCacheKey,
    val bytes: Long,
    val stamp: Long,
)

/**
 * LRU index for generated lock-screen pictures. The files themselves live
 * next to this index; this class only decides which keys stay.
 * A single picture larger than [maxBytes] is kept when it is the only entry.
 */
class ArtworkCache(
    val maxEntries: Int,
    val maxBytes: Long,
) {
    private data class Slot(val key: ArtworkCacheKey, val bytes: Long, var stamp: Long)

    private val slots = LinkedHashMap<ArtworkCacheKey, Slot>()
    private var clock = 0L
    private var total = 0L

    fun contains(key: ArtworkCacheKey): Boolean = slots.containsKey(key)

    fun touch(key: ArtworkCacheKey): Boolean {
        val slot = slots[key] ?: return false
        slot.stamp = ++clock
        return true
    }

    /** Insert or replace. Evicted keys come back oldest first. */
    fun remember(key: ArtworkCacheKey, bytes: Long): List<ArtworkCacheKey> {
        require(bytes >= 0L)
        val existing = slots.remove(key)
        if (existing != null) total -= existing.bytes
        slots[key] = Slot(key, bytes, ++clock)
        total += bytes
        return trim()
    }

    fun restore(records: List<ArtworkRecord>): List<ArtworkCacheKey> {
        slots.clear()
        total = 0L
        clock = 0L
        for (record in records.sortedBy { it.stamp }) {
            slots[record.key] = Slot(record.key, record.bytes, record.stamp)
            total += record.bytes
            if (record.stamp > clock) clock = record.stamp
        }
        return trim()
    }

    fun export(): List<ArtworkRecord> =
        slots.values.sortedBy { it.stamp }.map { ArtworkRecord(it.key, it.bytes, it.stamp) }

    fun oldestFirst(): List<ArtworkCacheKey> = export().map { it.key }

    private fun trim(): List<ArtworkCacheKey> {
        val evicted = ArrayList<ArtworkCacheKey>()
        while (overCap() && slots.size > 1) {
            val oldest = slots.values.minBy { it.stamp }
            slots.remove(oldest.key)
            total -= oldest.bytes
            evicted += oldest.key
        }
        return evicted
    }

    private fun overCap(): Boolean = slots.size > maxEntries || total > maxBytes
}
