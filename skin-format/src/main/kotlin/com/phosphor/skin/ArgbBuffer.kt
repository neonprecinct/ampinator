// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

class ArgbBuffer(val width: Int, val height: Int) {
    val pixels: IntArray = IntArray(width * height)

    fun fill(color: Int, x: Int, y: Int, w: Int, h: Int) {
        val x0 = x.coerceAtLeast(0)
        val y0 = y.coerceAtLeast(0)
        val x1 = (x + w).coerceAtMost(width)
        val y1 = (y + h).coerceAtMost(height)
        var yy = y0
        while (yy < y1) {
            val row = yy * width
            var xx = x0
            while (xx < x1) {
                pixels[row + xx] = color
                xx++
            }
            yy++
        }
    }

    fun blit(src: DecodedImage, sx: Int, sy: Int, sw: Int, sh: Int, dx: Int, dy: Int) {
        if (sw <= 0 || sh <= 0) return
        val srcX0 = sx.coerceAtLeast(0)
        val srcY0 = sy.coerceAtLeast(0)
        val srcX1 = (sx + sw).coerceAtMost(src.width)
        val srcY1 = (sy + sh).coerceAtMost(src.height)
        if (srcX0 >= srcX1 || srcY0 >= srcY1) return
        val destX = dx + (srcX0 - sx)
        val destY = dy + (srcY0 - sy)
        var syy = srcY0
        var dyy = destY
        while (syy < srcY1) {
            if (dyy in 0 until height) {
                val row = dyy * width
                var sxx = srcX0
                var dxx = destX
                while (sxx < srcX1) {
                    if (dxx in 0 until width) {
                        // Opaque, the same way Winamp blits a sprite. A key color is never skipped.
                        pixels[row + dxx] = src.argb[syy * src.width + sxx]
                    }
                    sxx++
                    dxx++
                }
            }
            syy++
            dyy++
        }
    }

    fun glyphs(sheet: DecodedImage, text: String, x: Int, y: Int, color: Int?, clip: RectI, scale: Int = 1) {
        paintGlyphs(sheet, text, x, y, color, clip, scale, shadowAsInk = false)
    }

    /**
     * [shadowAsInk] paints every non-key pixel in the flat color. That is the old
     * path, kept so a before/after render can show the drop-shadow smear.
     */
    internal fun paintGlyphs(
        sheet: DecodedImage,
        text: String,
        x: Int,
        y: Int,
        color: Int?,
        clip: RectI,
        scale: Int = 1,
        shadowAsInk: Boolean = false,
    ) {
        if (sheet.width <= 0 || sheet.height <= 0) return
        GlyphFace.of(sheet).paint(this, text, x, y, color, clip, scale, shadowAsInk)
    }

    fun pixels(argb: IntArray, x: Int, y: Int, w: Int, h: Int) {
        var yy = 0
        while (yy < h) {
            val destY = y + yy
            if (destY in 0 until height) {
                var xx = 0
                while (xx < w) {
                    val destX = x + xx
                    val i = yy * w + xx
                    if (destX in 0 until width && i < argb.size) {
                        val c = argb[i]
                        if ((c ushr 24) != 0) pixels[destY * width + destX] = c
                    }
                    xx++
                }
            }
            yy++
        }
    }

    fun draw(ops: List<DrawOp>, sheet: (String) -> DecodedImage?) {
        for (op in ops) {
            when (op) {
                is DrawOp.Fill -> fill(op.color, op.x, op.y, op.w, op.h)
                is DrawOp.Blit -> {
                    val image = sheet(op.sheet) ?: continue
                    blit(image, op.sx, op.sy, op.sw, op.sh, op.dx, op.dy)
                }
                is DrawOp.Glyphs -> {
                    val image = sheet("text") ?: continue
                    glyphs(image, op.text, op.x, op.y, op.color, op.clip)
                }
                is DrawOp.Pixels -> pixels(op.argb, op.x, op.y, op.w, op.h)
            }
        }
    }
}

sealed class DrawOp {
    class Fill(val color: Int, val x: Int, val y: Int, val w: Int, val h: Int) : DrawOp()
    class Blit(
        val sheet: String,
        val sx: Int, val sy: Int, val sw: Int, val sh: Int,
        val dx: Int, val dy: Int,
    ) : DrawOp()
    class Glyphs(val text: String, val x: Int, val y: Int, val color: Int?, val clip: RectI) : DrawOp()
    class Pixels(val x: Int, val y: Int, val w: Int, val h: Int, val argb: IntArray) : DrawOp()
}
