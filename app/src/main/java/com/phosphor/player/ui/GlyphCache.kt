// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.ui

import android.graphics.Bitmap
import android.util.LruCache
import com.phosphor.skin.CrispFont

/**
 * One bitmap per drawn string. A library frame used to issue a rect for every
 * lit pixel of every row, and a fling does that again on the next frame.
 * Built on the main thread. The cache is the only caller.
 */
internal object GlyphCache {
    private data class Key(val text: String, val scale: Int, val color: Int)

    private val cache = object : LruCache<Key, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: Key, value: Bitmap): Int = value.byteCount.coerceAtLeast(1)
    }
    private var pixels = IntArray(0)

    var misses: Int = 0
        private set

    fun resetStats() {
        misses = 0
    }

    fun evictAll() {
        cache.evictAll()
        misses = 0
    }

    fun strip(text: String, scale: Int, color: Int): Bitmap {
        val key = Key(text, scale.coerceAtLeast(1), color)
        cache.get(key)?.let { return it }
        misses++
        val bmp = raster(text, key.scale, color)
        cache.put(key, bmp)
        return bmp
    }

    private fun raster(text: String, scale: Int, color: Int): Bitmap {
        val step = scale.coerceAtLeast(1)
        val advance = LibraryLayout.COLS * step
        val height = LibraryLayout.ROWS * step
        val width = (text.length * advance).coerceAtLeast(1)
        val count = width * height
        if (pixels.size < count) pixels = IntArray(count) else java.util.Arrays.fill(pixels, 0, count, 0)
        var cursor = 0
        for (ch in text) {
            val glyph = CrispFont.rows(ch)
            if (glyph != null) {
                for (yy in glyph.indices) {
                    val row = glyph[yy]
                    val n = minOf(row.length, LibraryLayout.COLS)
                    var xx = 0
                    while (xx < n) {
                        if (row[xx] == '#') {
                            val x0 = cursor + xx * step
                            val y0 = yy * step
                            var dy = 0
                            while (dy < step) {
                                val line = (y0 + dy) * width + x0
                                var dx = 0
                                while (dx < step) {
                                    pixels[line + dx] = color
                                    dx++
                                }
                                dy++
                            }
                        }
                        xx++
                    }
                }
            }
            cursor += advance
        }
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.density = Bitmap.DENSITY_NONE
        bmp.setPixels(pixels, 0, width, 0, 0, width, height)
        bmp.setPremultiplied(true)
        return bmp
    }
}
