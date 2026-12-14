// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback

import com.phosphor.playback.ARTWORK_RENDERER_VERSION
import com.phosphor.playback.ArtworkCache
import com.phosphor.playback.ArtworkCacheKey
import com.phosphor.playback.ArtworkRecord
import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.io.File

/** PNG files plus a small index. Repeat plays of the same track and skin reuse the file. */
class ArtworkDiskCache(
    private val dir: File,
    private val policy: ArtworkCache = ArtworkCache(MAX_ENTRIES, MAX_BYTES),
) {
    private val index = File(dir, "index.txt")

    init {
        dir.mkdirs()
        load()
    }

    fun get(key: ArtworkCacheKey): ByteArray? {
        if (key.rendererVersion != ARTWORK_RENDERER_VERSION) return null
        val file = File(dir, key.fileName())
        if (!file.isFile || file.length() <= 0L) return null
        synchronized(this) {
            if (!policy.touch(key)) {
                val evicted = policy.remember(key, file.length())
                for (old in evicted) File(dir, old.fileName()).delete()
            }
            save()
        }
        return file.readBytes()
    }

    fun put(key: ArtworkCacheKey, bytes: ByteArray) {
        dir.mkdirs()
        val file = File(dir, key.fileName())
        val tmp = File(dir, key.fileName() + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(file)) {
            file.writeBytes(bytes)
            tmp.delete()
        }
        synchronized(this) {
            val evicted = policy.remember(key, bytes.size.toLong())
            for (old in evicted) File(dir, old.fileName()).delete()
            save()
        }
    }

    private fun load() {
        val records = ArrayList<ArtworkRecord>()
        if (index.isFile) {
            for (line in index.readLines()) {
                val parts = line.split('\t')
                if (parts.size < 6) continue
                val version = parts[3].toIntOrNull() ?: continue
                if (version != ARTWORK_RENDERER_VERSION) {
                    File(dir, parts[0]).delete()
                    continue
                }
                val key = ArtworkCacheKey(
                    trackId = parts[1].toLongOrNull() ?: continue,
                    skinId = parts[2],
                    rendererVersion = version,
                )
                if (key.fileName() != parts[0]) continue
                val bytes = parts[4].toLongOrNull() ?: continue
                val stamp = parts[5].toLongOrNull() ?: continue
                if (!File(dir, key.fileName()).isFile) continue
                records += ArtworkRecord(key, bytes, stamp)
            }
        }
        val evicted = policy.restore(records)
        for (old in evicted) File(dir, old.fileName()).delete()
        if (evicted.isNotEmpty()) save()
    }

    private fun save() {
        val text = policy.export().joinToString("\n") { record ->
            listOf(
                record.key.fileName(),
                record.key.trackId.toString(),
                record.key.skinId,
                record.key.rendererVersion.toString(),
                record.bytes.toString(),
                record.stamp.toString(),
            ).joinToString("\t")
        }
        val tmp = File(dir, "index.txt.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(index)) {
            index.writeText(text)
            tmp.delete()
        }
    }

    companion object {
        const val MAX_ENTRIES = 48
        const val MAX_BYTES = 8L * 1024L * 1024L
    }
}

fun encodeArgbPng(pixels: IntArray, size: Int): ByteArray = encodeArgbPng(pixels, size, size)

fun encodeArgbPng(pixels: IntArray, width: Int, height: Int): ByteArray {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    val stream = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
    bitmap.recycle()
    return stream.toByteArray()
}
