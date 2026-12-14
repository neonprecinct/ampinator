// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

/**
 * One still picture of the current song, drawn with the skin's own bitmap font.
 * The skin sheets are only read. Nothing here writes back into them.
 * Digits prefer the 9×13 number sheet (`nums_ex` or `numbers`); other characters
 * stay on `text.bmp`. The duration line is omitted when it does not fit.
 */
object LockScreenCard {
    const val SIZE = 512

    fun backgroundOf(main: DecodedImage?, fallback: Int): Int {
        if (main == null || main.width < 1 || main.height < 1) return fallback or 0xFF000000.toInt()
        return main.pixel(main.width / 2, main.height / 2) or 0xFF000000.toInt()
    }

    fun render(
        text: DecodedImage,
        digits: DecodedImage?,
        background: Int,
        border: Int,
        title: String,
        artist: String,
        album: String,
        duration: String,
        portrait: DecodedImage? = null,
    ): IntArray {
        val buffer = ArgbBuffer(SIZE, SIZE)
        buffer.fill(opaque(background), 0, 0, SIZE, SIZE)
        val edge = 10
        val frame = opaque(border)
        buffer.fill(frame, 0, 0, SIZE, edge)
        buffer.fill(frame, 0, SIZE - edge, SIZE, edge)
        buffer.fill(frame, 0, 0, edge, SIZE)
        buffer.fill(frame, SIZE - edge, 0, edge, SIZE)
        val textLeft = if (portrait != null) {
            val margin = edge + 18
            val maxH = SIZE - margin * 2
            val maxW = (SIZE * 0.50f).toInt()
            val scale = minOf(maxW.toFloat() / portrait.width, maxH.toFloat() / portrait.height)
            val dw = (portrait.width * scale).toInt().coerceAtLeast(1)
            val dh = (portrait.height * scale).toInt().coerceAtLeast(1)
            val dx = margin
            val dy = (SIZE - dh) / 2
            blitArea(buffer, portrait, dx, dy, dw, dh)
            dx + dw + 28
        } else {
            edge + 16
        }
        val clip = RectI(textLeft, edge + 16, SIZE - edge - 16 - textLeft, SIZE - 2 * (edge + 16))
        val lines = ArrayList<String>(3)
        if (title.isNotBlank()) lines += title
        if (artist.isNotBlank()) lines += artist
        if (album.isNotBlank()) lines += album
        var y = clip.y
        for (line in lines) {
            val scale = textScale(line.length, clip.w)
            val shown = fitText(line, scale, clip.w)
            val lineHeight = Glyphs.HEIGHT * scale
            if (y + lineHeight > clip.bottom) break
            buffer.glyphs(text, shown, clip.x, y, null, clip, scale)
            y += lineHeight + scale * 4
        }
        if (duration.isNotBlank()) {
            drawDuration(buffer, text, digits, duration, clip, y)
        }
        return buffer.pixels
    }

    private fun drawDuration(
        buffer: ArgbBuffer,
        text: DecodedImage,
        digits: DecodedImage?,
        duration: String,
        clip: RectI,
        contentBottom: Int,
    ) {
        val scales = if (digits != null) intArrayOf(4, 3, 2, 1) else intArrayOf(4, 3, 2, 1)
        for (scale in scales) {
            val width = durationWidth(duration, scale, digits != null)
            val height = if (digits != null) 13 * scale else Glyphs.HEIGHT * scale
            if (width > clip.w || contentBottom + height > clip.bottom) continue
            val y = clip.bottom - height
            if (digits != null) {
                drawMixed(buffer, text, digits, duration, clip.x, y, scale, clip)
            } else {
                buffer.glyphs(text, fitText(duration, scale, clip.w), clip.x, y, null, clip, scale)
            }
            return
        }
    }

    private fun drawMixed(
        buffer: ArgbBuffer,
        text: DecodedImage,
        digits: DecodedImage,
        duration: String,
        x: Int,
        y: Int,
        scale: Int,
        clip: RectI,
    ) {
        var cursor = x
        for (ch in duration) {
            if (ch.isDigit()) {
                blitDigit(buffer, digits, ch - '0', cursor, y, scale, clip)
                cursor += 9 * scale
            } else {
                buffer.glyphs(text, ch.toString(), cursor, y + (13 - Glyphs.HEIGHT) * scale / 2, null, clip, scale)
                cursor += Glyphs.WIDTH * scale
            }
        }
    }

    private fun blitDigit(
        buffer: ArgbBuffer,
        sheet: DecodedImage,
        digit: Int,
        dx: Int,
        dy: Int,
        scale: Int,
        clip: RectI,
    ) {
        if (digit !in 0..9) return
        val chroma = sheet.pixel(0, 0) and 0x00FFFFFF
        val sx0 = digit * 9
        for (yy in 0 until 13) {
            for (xx in 0 until 9) {
                val sample = sheet.pixel(sx0 + xx, yy)
                if ((sample ushr 24) == 0) continue
                if ((sample and 0x00FFFFFF) == chroma) continue
                for (py in 0 until scale) {
                    val destY = dy + yy * scale + py
                    if (destY < clip.y || destY >= clip.bottom || destY !in 0 until buffer.height) continue
                    for (px in 0 until scale) {
                        val destX = dx + xx * scale + px
                        if (destX < clip.x || destX >= clip.right || destX !in 0 until buffer.width) continue
                        buffer.pixels[destY * buffer.width + destX] = sample
                    }
                }
            }
        }
    }

    private fun durationWidth(text: String, scale: Int, digits: Boolean): Int {
        var width = 0
        for (ch in text) {
            width += if (digits && ch.isDigit()) 9 * scale else Glyphs.WIDTH * scale
        }
        return width
    }

    private fun textScale(chars: Int, maxWidth: Int): Int {
        if (chars <= 0) return 1
        var scale = 5
        while (scale > 1 && chars * Glyphs.WIDTH * scale > maxWidth) scale--
        return scale
    }

    private fun fitText(text: String, scale: Int, maxWidth: Int): String {
        val maxChars = (maxWidth / (Glyphs.WIDTH * scale)).coerceAtLeast(1)
        if (text.length <= maxChars) return text
        if (maxChars == 1) return "…"
        return text.take(maxChars - 1) + "…"
    }

    private fun opaque(color: Int): Int = color or 0xFF000000.toInt()

    /** Area-average scale. The visor and its bars stay in the same relative place. */
    private fun blitArea(buffer: ArgbBuffer, src: DecodedImage, dx: Int, dy: Int, dw: Int, dh: Int) {
        for (y in 0 until dh) {
            val destY = dy + y
            if (destY !in 0 until buffer.height) continue
            val y0 = y * src.height / dh
            val y1 = ((y + 1) * src.height / dh).coerceAtLeast(y0 + 1).coerceAtMost(src.height)
            for (x in 0 until dw) {
                val destX = dx + x
                if (destX !in 0 until buffer.width) continue
                val x0 = x * src.width / dw
                val x1 = ((x + 1) * src.width / dw).coerceAtLeast(x0 + 1).coerceAtMost(src.width)
                var r = 0
                var g = 0
                var b = 0
                var n = 0
                for (sy in y0 until y1) {
                    val row = sy * src.width
                    for (sx in x0 until x1) {
                        val p = src.argb[row + sx]
                        r += (p shr 16) and 255
                        g += (p shr 8) and 255
                        b += p and 255
                        n++
                    }
                }
                if (n == 0) continue
                buffer.pixels[destY * buffer.width + destX] =
                    (0xFF shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
            }
        }
    }
}
