// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

/**
 * One floating menu, painted with the skin's playlist colors and bitmap font.
 * A long list uses the pledit scroll thumb.
 */
object PopupPixels {
    const val BUTTON_AMBER = 0xFFFFB030.toInt()
    const val BUTTON_PRESSED = 0xFF3A2408.toInt()
    const val STATUS = 0xFF8E939C.toInt()

    fun paint(
        width: Int,
        height: Int,
        header: Int,
        row: Int,
        scroll: Int,
        title: String,
        lines: List<String>,
        style: PlaylistStyle,
        text: DecodedImage?,
        pledit: DecodedImage?,
        pressed: Int,
        glyphScale: Int,
        shadowAsInk: Boolean = false,
        /** 0 text, 1 status label, 2 amber outlined button. Empty means every line is text. */
        roles: List<Int> = emptyList(),
    ): IntArray {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val buffer = ArgbBuffer(w, h)
        val titleColor = if (shadowAsInk) style.menuFg else GlyphContrast.readable(style.menuFg, style.menuBg)
        val lineColor = if (shadowAsInk) style.normal else GlyphContrast.readable(style.normal, style.menuBg, style.selectedBg)
        buffer.fill(style.menuBg, 0, 0, w, h)
        buffer.fill(style.normal, 0, 0, w, 2)
        buffer.fill(style.normal, 0, h - 2, w, 2)
        buffer.fill(style.normal, 0, 0, 2, h)
        buffer.fill(style.normal, w - 2, 0, 2, h)
        val head = header.coerceIn(0, h)
        if (text != null && title.isNotEmpty() && head > 0) {
            val scale = glyphScale.coerceAtLeast(1)
            val textH = Glyphs.HEIGHT * scale
            val y = ((head - textH) / 2).coerceAtLeast(2)
            buffer.paintGlyphs(text, title, 8, y, titleColor, RectI(4, 0, w - 8, head), scale, shadowAsInk)
        }
        val gutter = if (lines.size * row > (h - head)) (12 * glyphScale.coerceAtLeast(1)).coerceAtMost(w / 3) else 0
        var index = 0
        for (line in lines) {
            val y = head + index * row - scroll
            if (y + row > head && y < h) {
                val role = roles.getOrNull(index) ?: 0
                val scale = glyphScale.coerceAtLeast(1)
                val textH = Glyphs.HEIGHT * scale
                if (role == 2) {
                    val stroke = (scale / 2).coerceIn(2, 4)
                    val insetX = (8 * scale).coerceAtLeast(8)
                    val insetY = 4.coerceAtMost(row / 6)
                    val boxL = insetX
                    val boxT = (y + insetY).coerceAtLeast(head + 1)
                    val boxR = (w - insetX - gutter).coerceAtLeast(boxL + 1)
                    val boxB = (y + row - insetY).coerceAtMost(h - 1)
                    if (index == pressed) buffer.fill(BUTTON_PRESSED, boxL, boxT, boxR - boxL, boxB - boxT)
                    stroke(buffer, BUTTON_AMBER, boxL, boxT, boxR, boxB, stroke)
                    if (text != null && line.isNotEmpty()) {
                        val textW = line.length * Glyphs.WIDTH * scale
                        val textX = boxL + ((boxR - boxL) - textW) / 2
                        val textY = boxT + ((boxB - boxT) - textH) / 2
                        buffer.paintGlyphs(
                            text,
                            line,
                            textX.coerceAtLeast(boxL + stroke),
                            textY.coerceAtLeast(boxT),
                            BUTTON_AMBER,
                            RectI(boxL + stroke, boxT + stroke, (boxR - boxL - stroke * 2).coerceAtLeast(1), (boxB - boxT - stroke * 2).coerceAtLeast(1)),
                            scale,
                            shadowAsInk,
                        )
                    }
                } else {
                    if (index == pressed) buffer.fill(style.selectedBg, 2, y.coerceAtLeast(head), w - 4 - gutter, row)
                    if (text != null && line.isNotEmpty()) {
                        val color = if (role == 1) STATUS else lineColor
                        val textY = y + ((row - textH) / 2).coerceAtLeast(0)
                        buffer.paintGlyphs(
                            text,
                            line,
                            8,
                            textY,
                            color,
                            RectI(4, y.coerceAtLeast(0), (w - 12 - gutter).coerceAtLeast(1), row),
                            scale,
                            shadowAsInk,
                        )
                    }
                }
            }
            index++
        }
        if (gutter > 0 && pledit != null) {
            val handle = SpriteCatalog.sprite("PLEDIT", "PLAYLIST_SCROLL_HANDLE")
            val body = (h - head).coerceAtLeast(1)
            val content = (lines.size * row).coerceAtLeast(1)
            val thumb = (body.toFloat() * body / content).toInt().coerceIn(handle?.h ?: 8, body)
            val travel = (body - thumb).coerceAtLeast(0)
            val maxScroll = (content - body).coerceAtLeast(1)
            val thumbY = head + (scroll.coerceAtLeast(0) * travel / maxScroll)
            if (handle != null) {
                blit(buffer, pledit, handle.x, handle.y, handle.w, handle.h, w - gutter, thumbY, gutter.coerceAtMost(handle.w * 3), thumb)
            } else {
                buffer.fill(style.normal, w - gutter, thumbY, gutter, thumb)
            }
        }
        buffer.fill(style.normal, 0, 0, w, 2)
        buffer.fill(style.normal, 0, h - 2, w, 2)
        buffer.fill(style.normal, 0, 0, 2, h)
        buffer.fill(style.normal, w - 2, 0, 2, h)
        return buffer.pixels
    }

    private fun stroke(buffer: ArgbBuffer, color: Int, left: Int, top: Int, right: Int, bottom: Int, stroke: Int) {
        val w = (right - left).coerceAtLeast(1)
        val h = (bottom - top).coerceAtLeast(1)
        val t = stroke.coerceAtLeast(1).coerceAtMost(minOf(w, h))
        buffer.fill(color, left, top, w, t)
        buffer.fill(color, left, bottom - t, w, t)
        buffer.fill(color, left, top, t, h)
        buffer.fill(color, right - t, top, t, h)
    }

    private fun blit(
        buffer: ArgbBuffer,
        sheet: DecodedImage,
        sx: Int,
        sy: Int,
        sw: Int,
        sh: Int,
        dx: Int,
        dy: Int,
        dw: Int,
        dh: Int,
    ) {
        if (sw <= 0 || sh <= 0 || dw <= 0 || dh <= 0) return
        for (y in 0 until dh) {
            val syy = sy + y * sh / dh
            val dyy = dy + y
            if (dyy !in 0 until buffer.height || syy !in 0 until sheet.height) continue
            for (x in 0 until dw) {
                val sxx = sx + x * sw / dw
                val dxx = dx + x
                if (dxx !in 0 until buffer.width || sxx !in 0 until sheet.width) continue
                val pixel = sheet.pixel(sxx, syy)
                if ((pixel ushr 24) == 0) continue
                buffer.pixels[dyy * buffer.width + dxx] = pixel
            }
        }
    }
}
