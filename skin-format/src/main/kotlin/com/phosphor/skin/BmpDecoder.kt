// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

/**
 * Windows BMP reader for the variants classic skins actually use:
 * BITMAPCOREHEADER and BITMAPINFOHEADER, 1/4/8/24/32-bit BI_RGB, and 16/32-bit bitfields.
 * RLE compression is rejected so the caller can fall back to another sheet.
 */
object BmpDecoder {
    fun decode(bytes: ByteArray): DecodedImage? {
        return try {
            decodeUnchecked(bytes)
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeUnchecked(bytes: ByteArray): DecodedImage? {
        if (bytes.size < 26 || bytes[0] != 'B'.code.toByte() || bytes[1] != 'M'.code.toByte()) return null
        val pixelOffset = u32(bytes, 10)
        val headerSize = u32(bytes, 14)
        if (pixelOffset <= 0 || headerSize !in setOf(12, 40, 52, 56, 108, 124)) return null

        val width: Int
        val heightSigned: Int
        val bpp: Int
        var compression = 0
        var paletteOffset: Int
        if (headerSize == 12) {
            width = u16(bytes, 18)
            heightSigned = u16(bytes, 20).toInt()
            bpp = u16(bytes, 24)
            paletteOffset = 14 + 12
        } else {
            width = i32(bytes, 18)
            heightSigned = i32(bytes, 22)
            bpp = u16(bytes, 28)
            compression = u32(bytes, 30)
            paletteOffset = 14 + headerSize
        }
        if (width <= 0 || width > 8192) return null
        val topDown = heightSigned < 0
        val height = kotlin.math.abs(heightSigned)
        if (height <= 0 || height > 8192) return null
        if (compression != 0 && compression != 3) return null
        if (bpp !in setOf(1, 4, 8, 16, 24, 32)) return null

        val masks = if (compression == 3 && bytes.size >= paletteOffset + 12) {
            intArrayOf(u32(bytes, paletteOffset), u32(bytes, paletteOffset + 4), u32(bytes, paletteOffset + 8))
        } else if (bpp == 16) {
            intArrayOf(0x7C00, 0x03E0, 0x001F)
        } else {
            intArrayOf(0x00FF0000, 0x0000FF00, 0x000000FF)
        }
        if (compression == 3) paletteOffset += 12

        val palette = if (bpp <= 8) readPalette(bytes, paletteOffset, pixelOffset, bpp, headerSize == 12) else IntArray(0)
        val stride = ((width * bpp + 31) / 32) * 4
        val out = IntArray(width * height)
        var yRead = 0
        while (yRead < height) {
            val rowStart = pixelOffset + yRead * stride
            if (rowStart < 0 || rowStart + stride > bytes.size + 4) return null
            val destY = if (topDown) yRead else height - 1 - yRead
            if (destY !in 0 until height) return null
            when (bpp) {
                1, 4, 8 -> unpackIndexed(bytes, rowStart, out, destY * width, width, bpp, palette)
                16 -> unpack16(bytes, rowStart, out, destY * width, width, masks)
                24 -> unpack24(bytes, rowStart, out, destY * width, width)
                32 -> unpack32(bytes, rowStart, out, destY * width, width, compression == 3, masks)
            }
            yRead++
        }
        return DecodedImage(width, height, out)
    }

    private fun readPalette(bytes: ByteArray, offset: Int, pixelOffset: Int, bpp: Int, core: Boolean): IntArray {
        val max = 1 shl bpp
        val entry = if (core) 3 else 4
        val available = ((pixelOffset - offset) / entry).coerceAtLeast(0)
        val count = available.coerceAtMost(max).coerceAtLeast(0)
        val colors = IntArray(max) { argb(0, 0, 0) }
        for (i in 0 until count) {
            val o = offset + i * entry
            if (o + 2 >= bytes.size) break
            val b = bytes[o].toInt() and 255
            val g = bytes[o + 1].toInt() and 255
            val r = bytes[o + 2].toInt() and 255
            colors[i] = argb(r, g, b)
        }
        return colors
    }

    private fun unpackIndexed(bytes: ByteArray, row: Int, out: IntArray, dest: Int, width: Int, bpp: Int, palette: IntArray) {
        var x = 0
        var o = row
        if (bpp == 8) {
            while (x < width && o < bytes.size) {
                out[dest + x] = palette[bytes[o].toInt() and 255]
                x++; o++
            }
            return
        }
        val pixelsPerByte = 8 / bpp
        val mask = (1 shl bpp) - 1
        while (x < width && o < bytes.size) {
            val value = bytes[o].toInt() and 255
            var shift = 8 - bpp
            var n = 0
            while (n < pixelsPerByte && x < width) {
                val idx = (value shr shift) and mask
                out[dest + x] = palette[idx]
                x++
                shift -= bpp
                n++
            }
            o++
        }
    }

    private fun unpack24(bytes: ByteArray, row: Int, out: IntArray, dest: Int, width: Int) {
        var x = 0
        var o = row
        while (x < width) {
            if (o + 2 >= bytes.size) {
                out[dest + x] = argb(0, 0, 0)
            } else {
                out[dest + x] = argb(bytes[o + 2].toInt() and 255, bytes[o + 1].toInt() and 255, bytes[o].toInt() and 255)
            }
            x++
            o += 3
        }
    }

    private fun unpack32(bytes: ByteArray, row: Int, out: IntArray, dest: Int, width: Int, bitfields: Boolean, masks: IntArray) {
        var x = 0
        var o = row
        while (x < width) {
            if (o + 3 >= bytes.size) {
                out[dest + x] = argb(0, 0, 0)
            } else if (!bitfields) {
                val b = bytes[o].toInt() and 255
                val g = bytes[o + 1].toInt() and 255
                val r = bytes[o + 2].toInt() and 255
                val a = bytes[o + 3].toInt() and 255
                out[dest + x] = argb(r, g, b, if (a == 0) 255 else a)
            } else {
                val v = u32(bytes, o)
                out[dest + x] = argb(channel(v, masks[0]), channel(v, masks[1]), channel(v, masks[2]))
            }
            x++
            o += 4
        }
    }

    private fun unpack16(bytes: ByteArray, row: Int, out: IntArray, dest: Int, width: Int, masks: IntArray) {
        var x = 0
        var o = row
        while (x < width) {
            if (o + 1 >= bytes.size) {
                out[dest + x] = argb(0, 0, 0)
            } else {
                val v = u16(bytes, o)
                out[dest + x] = argb(channel(v, masks[0]), channel(v, masks[1]), channel(v, masks[2]))
            }
            x++
            o += 2
        }
    }

    private fun channel(value: Int, mask: Int): Int {
        if (mask == 0) return 0
        var m = mask
        var shift = 0
        while (m and 1 == 0) {
            m = m ushr 1
            shift++
        }
        var bits = 0
        var mm = m
        while (mm and 1 == 1) {
            bits++
            mm = mm ushr 1
        }
        val raw = (value ushr shift) and m
        if (bits >= 8) return raw ushr (bits - 8)
        if (bits <= 0) return 0
        return (raw * 255) / ((1 shl bits) - 1)
    }

    private fun u16(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8)

    private fun u32(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 255) or
            ((b[o + 1].toInt() and 255) shl 8) or
            ((b[o + 2].toInt() and 255) shl 16) or
            ((b[o + 3].toInt() and 255) shl 24)

    private fun i32(b: ByteArray, o: Int): Int = u32(b, o)
}
