// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

/**
 * Small browse icons and the palette behind them. Android Auto cannot draw a custom UI,
 * so these bitmaps carry the active skin's playlist colors, a vis color, or the main window.
 */
data class AutoSkinPalette(
    val background: Int,
    val normal: Int,
    val current: Int,
    val accent: Int,
) {
    companion object {
    fun from(style: PlaylistStyle, visColors: List<Rgb>, main: DecodedImage?): AutoSkinPalette {
        val background = style.normalBg
        val accent = visColors.map { it.argb }.firstOrNull { contrasts(it, background) }
            ?: dominant(main)
            ?: style.current
        val normal = if (contrasts(style.normal, background)) style.normal else style.current
        return AutoSkinPalette(background, normal, style.current, accent)
    }

    /** Most common non-black, non-magenta color in the main window, or null. */
    fun dominant(image: DecodedImage?): Int? {
        if (image == null || image.argb.isEmpty()) return null
        val buckets = HashMap<Int, Int>()
        val step = (image.argb.size / 4_000).coerceAtLeast(1)
        var index = 0
        while (index < image.argb.size) {
            val color = image.argb[index]
            if ((color ushr 24) > 200) {
                val r = (color shr 16) and 255
                val g = (color shr 8) and 255
                val b = color and 255
                val bright = maxOf(r, g, b)
                val magenta = r > 220 && b > 220 && g < 48
                if (bright > 28 && !magenta) {
                    val key = ((r / 16) shl 8) or ((g / 16) shl 4) or (b / 16)
                    buckets[key] = (buckets[key] ?: 0) + 1
                }
            }
            index += step
        }
        val best = buckets.maxByOrNull { it.value }?.key ?: return null
        val r = ((best shr 8) and 15) * 17
        val g = ((best shr 4) and 15) * 17
        val b = (best and 15) * 17
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun contrasts(color: Int, background: Int): Boolean {
        if ((color and 0x00FFFFFF) == (background and 0x00FFFFFF)) return false
        val dr = kotlin.math.abs(((color shr 16) and 255) - ((background shr 16) and 255))
        val dg = kotlin.math.abs(((color shr 8) and 255) - ((background shr 8) and 255))
        val db = kotlin.math.abs((color and 255) - (background and 255))
        return dr + dg + db >= 80
    }
    }
}

object AutoSkinIcons {
    const val SIZE = 96

    fun nowPlaying(palette: AutoSkinPalette): IntArray = draw(palette) { canvas ->
        triangle(canvas, 30, 28, 30, 68, 66, 48, palette.current)
        rect(canvas, 70, 34, 8, 28, palette.accent)
        rect(canvas, 80, 26, 8, 44, palette.accent)
    }

    fun allSongs(palette: AutoSkinPalette): IntArray = draw(palette) { canvas ->
        row(canvas, 22, palette)
        row(canvas, 44, palette)
        row(canvas, 66, palette)
    }

    fun track(palette: AutoSkinPalette): IntArray = draw(palette) { canvas ->
        rect(canvas, 58, 24, 8, 40, palette.normal)
        disc(canvas, 40, 58, 16, palette.current)
    }

    fun folders(palette: AutoSkinPalette): IntArray = draw(palette) { canvas ->
        rect(canvas, 22, 36, 52, 36, palette.current)
        rect(canvas, 22, 28, 22, 10, palette.accent)
    }

    fun playlists(palette: AutoSkinPalette): IntArray = draw(palette) { canvas ->
        rect(canvas, 24, 24, 48, 10, palette.normal)
        rect(canvas, 24, 42, 48, 10, palette.current)
        rect(canvas, 24, 60, 48, 10, palette.accent)
    }

    fun scale(pixels: IntArray, width: Int, height: Int, factor: Int): IntArray {
        val step = factor.coerceAtLeast(1)
        val scaledW = width * step
        val scaledH = height * step
        val out = IntArray(scaledW * scaledH)
        var y = 0
        while (y < scaledH) {
            val sy = y / step
            var x = 0
            while (x < scaledW) {
                out[y * scaledW + x] = pixels[sy * width + x / step]
                x++
            }
            y++
        }
        return out
    }

    private fun row(canvas: IntArray, y: Int, palette: AutoSkinPalette) {
        rect(canvas, 18, y, 14, 14, palette.current)
        rect(canvas, 40, y + 4, 40, 6, palette.normal)
    }

    private fun draw(palette: AutoSkinPalette, paint: (IntArray) -> Unit): IntArray {
        val canvas = IntArray(SIZE * SIZE) { palette.background }
        rect(canvas, 0, 0, SIZE, 4, palette.normal)
        rect(canvas, 0, SIZE - 4, SIZE, 4, palette.normal)
        rect(canvas, 0, 0, 4, SIZE, palette.normal)
        rect(canvas, SIZE - 4, 0, 4, SIZE, palette.normal)
        paint(canvas)
        return canvas
    }

    private fun rect(canvas: IntArray, x: Int, y: Int, w: Int, h: Int, color: Int) {
        val x0 = x.coerceIn(0, SIZE)
        val y0 = y.coerceIn(0, SIZE)
        val x1 = (x + w).coerceIn(0, SIZE)
        val y1 = (y + h).coerceIn(0, SIZE)
        var yy = y0
        while (yy < y1) {
            val row = yy * SIZE
            var xx = x0
            while (xx < x1) {
                canvas[row + xx] = color
                xx++
            }
            yy++
        }
    }

    private fun triangle(canvas: IntArray, x0: Int, y0: Int, x1: Int, y1: Int, x2: Int, y2: Int, color: Int) {
        val top = minOf(y0, y1, y2)
        val bottom = maxOf(y0, y1, y2)
        var y = top
        while (y <= bottom) {
            val xs = ArrayList<Int>(3)
            edge(x0, y0, x1, y1, y, xs)
            edge(x1, y1, x2, y2, y, xs)
            edge(x2, y2, x0, y0, y, xs)
            if (xs.size >= 2) {
                val left = xs.min()
                val right = xs.max()
                rect(canvas, left, y, right - left + 1, 1, color)
            }
            y++
        }
    }

    private fun edge(x0: Int, y0: Int, x1: Int, y1: Int, y: Int, into: MutableList<Int>) {
        if (y < minOf(y0, y1) || y > maxOf(y0, y1) || y0 == y1) return
        val t = (y - y0).toFloat() / (y1 - y0).toFloat()
        into += (x0 + (x1 - x0) * t).toInt()
    }

    private fun disc(canvas: IntArray, cx: Int, cy: Int, radius: Int, color: Int) {
        val r2 = radius * radius
        var y = cy - radius
        while (y <= cy + radius) {
            var x = cx - radius
            while (x <= cx + radius) {
                val dx = x - cx
                val dy = y - cy
                if (dx * dx + dy * dy <= r2) {
                    if (x in 0 until SIZE && y in 0 until SIZE) canvas[y * SIZE + x] = color
                }
                x++
            }
            y++
        }
    }
}
