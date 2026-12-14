// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

/**
 * One text.bmp, split into background, letter core, and drop shadow.
 *
 * Classic skins pack a 31×3 grid of 5×6 cells. The top-left pixel is the key color.
 * Many sheets then paint a darker shadow one pixel down and right of a 1px letter.
 * Recoloring every non-key pixel to one flat menu color turns that shadow into a
 * second stroke, so M, W, S, N, and Y fill in. Winamp leaves those pixels their
 * own color on the main window, and draws the playlist with the named system font.
 *
 * Flat text (menus, the skins list, playlist rows) keeps only the core. Text that
 * keeps the bitmap colors (marquee, lock screen) still draws the shadow. A sheet
 * whose core is still a solid block, or only a speck, falls back to [CrispFont].
 */
internal class GlyphFace private constructor(
    private val sheet: DecodedImage,
    private val ink: BooleanArray,
    private val core: BooleanArray,
    private val primary: Int,
    private val cellW: Int,
    private val cellH: Int,
    val fallback: Boolean,
) {
    /** 0 background, 1 letter core, 2 drop shadow or other non-key pixel. */
    fun role(x: Int, y: Int): Int {
        if (x !in 0 until sheet.width || y !in 0 until sheet.height) return 0
        val index = y * sheet.width + x
        if (!ink[index]) return 0
        return if (core[index]) 1 else 2
    }

    fun paint(
        buffer: ArgbBuffer,
        text: String,
        x: Int,
        y: Int,
        color: Int?,
        clip: RectI,
        scale: Int,
        shadowAsInk: Boolean,
    ) {
        val step = scale.coerceAtLeast(1)
        val crisp = fallback && !shadowAsInk
        val flat = color ?: primary
        var cursor = x
        for (ch in text) {
            if (crisp) {
                stampMask(buffer, CrispFont.rows(ch), cursor, y, flat, clip, step)
            } else {
                val cell = Glyphs.cell(ch)
                if (cell != null) stampCell(buffer, cell, cursor, y, color, clip, step, shadowAsInk)
            }
            cursor += Glyphs.WIDTH * step
        }
    }

    private fun stampMask(
        buffer: ArgbBuffer,
        rows: Array<String>?,
        cursor: Int,
        y: Int,
        inkColor: Int,
        clip: RectI,
        step: Int,
    ) {
        if (rows == null) return
        for (yy in 0 until Glyphs.HEIGHT) {
            val row = rows[yy]
            for (xx in 0 until Glyphs.WIDTH) {
                if (row[xx] != '#') continue
                stamp(buffer, cursor, y, xx, yy, inkColor, clip, step)
            }
        }
    }

    private fun stampCell(
        buffer: ArgbBuffer,
        cell: Pair<Int, Int>,
        cursor: Int,
        y: Int,
        color: Int?,
        clip: RectI,
        step: Int,
        shadowAsInk: Boolean,
    ) {
        val keepShadow = shadowAsInk || color == null
        for (yy in 0 until Glyphs.HEIGHT) {
            for (xx in 0 until Glyphs.WIDTH) {
                val index = sourceIndex(cell.second, cell.first, xx, yy)
                if (index < 0 || !ink[index]) continue
                if (!keepShadow && !core[index]) continue
                val sample = sheet.argb[index]
                val paint = if (color != null) color else sample
                stamp(buffer, cursor, y, xx, yy, paint, clip, step)
            }
        }
    }

    private fun stamp(
        buffer: ArgbBuffer,
        cursor: Int,
        y: Int,
        xx: Int,
        yy: Int,
        paint: Int,
        clip: RectI,
        step: Int,
    ) {
        for (py in 0 until step) {
            val destY = y + yy * step + py
            if (destY < clip.y || destY >= clip.bottom || destY !in 0 until buffer.height) continue
            val row = destY * buffer.width
            for (px in 0 until step) {
                val destX = cursor + xx * step + px
                if (destX < clip.x || destX >= clip.right || destX !in 0 until buffer.width) continue
                buffer.pixels[row + destX] = paint
            }
        }
    }

    private fun sourceIndex(col: Int, row: Int, xx: Int, yy: Int): Int {
        val sx = col * cellW + xx * cellW / Glyphs.WIDTH
        val sy = row * cellH + yy * cellH / Glyphs.HEIGHT
        if (sx !in 0 until sheet.width || sy !in 0 until sheet.height) return -1
        return sy * sheet.width + sx
    }

    companion object {
        // Identity of the sheet is the key. DecodedImage uses referential equality,
        // so this is the same cache the old IdentityHashMap held, without a JVM type.
        private val cache = HashMap<DecodedImage, GlyphFace>()

        fun of(sheet: DecodedImage): GlyphFace = cache.getOrPut(sheet) { analyze(sheet) }

        private fun analyze(sheet: DecodedImage): GlyphFace {
            val count = sheet.width * sheet.height
            val ink = BooleanArray(count)
            val core = BooleanArray(count)
            val bg = if (count == 0) 0 else sheet.argb[0] and 0x00FFFFFF
            var maxDist = 0
            var primary = 0xFFFFFFFF.toInt()
            for (i in 0 until count) {
                val sample = sheet.argb[i]
                if ((sample ushr 24) == 0) continue
                val dist = dist2(sample, bg)
                if (dist == 0) continue
                ink[i] = true
                if (dist >= maxDist) {
                    maxDist = dist
                    primary = sample
                }
            }
            val separable = maxDist >= 48 * 48
            for (i in ink.indices) {
                if (!ink[i]) continue
                val dist = dist2(sheet.argb[i], bg)
                core[i] = !separable || dist * 100 >= maxDist * 40
            }
            val grid = sheet.width % 31 == 0 && sheet.height % 3 == 0 && sheet.width >= 31 && sheet.height >= 3
            val cellW = if (grid) sheet.width / 31 else Glyphs.WIDTH
            val cellH = if (grid) sheet.height / 3 else Glyphs.HEIGHT
            val face = GlyphFace(sheet, ink, core, primary, cellW, cellH, fallback = false)
            return GlyphFace(sheet, ink, core, primary, cellW, cellH, face.illegible())
        }

        private fun GlyphFace.illegible(): Boolean {
            var filled = 0
            var counted = 0
            for (ch in "MWSNY") {
                val cell = Glyphs.cell(ch) ?: continue
                var on = 0
                for (yy in 0 until Glyphs.HEIGHT) {
                    for (xx in 0 until Glyphs.WIDTH) {
                        val index = sourceIndex(cell.second, cell.first, xx, yy)
                        if (index >= 0 && core[index]) on++
                    }
                }
                filled += on
                counted++
            }
            if (counted == 0) return true
            val avg = filled.toDouble() / (counted * Glyphs.WIDTH * Glyphs.HEIGHT)
            return avg > 0.62 || avg < 0.18
        }

        private fun dist2(color: Int, bg: Int): Int {
            val dr = ((color shr 16) and 255) - ((bg shr 16) and 255)
            val dg = ((color shr 8) and 255) - ((bg shr 8) and 255)
            val db = (color and 255) - (bg and 255)
            return dr * dr + dg * dg + db * db
        }
    }
}
