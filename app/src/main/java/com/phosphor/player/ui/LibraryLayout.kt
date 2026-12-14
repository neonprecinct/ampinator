// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.ui

import android.graphics.Canvas
import android.graphics.Paint
import com.phosphor.playback.PhoneLibrary
import kotlin.math.roundToInt

/**
 * Geometry for the phone library. Measurement and drawing both use the 5×6
 * skin masks: one cell is 5 by 6 pixels times the scale. Nothing is measured
 * with [android.graphics.Paint] text widths.
 */
object LibraryLayout {
    const val COLS = 5
    const val ROWS = 6
    const val AMBER = 0xFFFFB030.toInt()
    const val FG = 0xFFE4E6EA.toInt()
    const val DIM = 0xFF8E939C.toInt()
    const val BG = 0xFF0A0A0C.toInt()
    const val FIELD = 0xFF060608.toInt()
    const val SELECTED = 0xFF2E3A52.toInt()
    val INDEX = ('A'..'Z').map { it.toString() } + "#"

    fun advance(scale: Int): Int = COLS * scale.coerceAtLeast(1)

    fun glyphHeight(scale: Int): Int = ROWS * scale.coerceAtLeast(1)

    fun width(text: String, scale: Int): Int = text.length * advance(scale)

    /** Shorten [text] with "..." so the drawn cells fit in [maxPx]. */
    fun ellipsize(text: String, scale: Int, maxPx: Int): String {
        if (text.isEmpty() || maxPx <= 0) return ""
        if (width(text, scale) <= maxPx) return text
        val dots = "..."
        val dotsW = width(dots, scale)
        if (dotsW > maxPx) return ""
        var keep = text.length
        while (keep > 0 && width(text.substring(0, keep), scale) + dotsW > maxPx) keep--
        return text.substring(0, keep) + dots
    }

    /**
     * Shorten the artist, and keep the song count and the duration. Cutting the
     * end of the whole line would hide the clock first.
     */
    fun ellipsizeDetail(text: String, scale: Int, maxPx: Int): String {
        if (text.isEmpty() || maxPx <= 0) return ""
        if (width(text, scale) <= maxPx) return text
        val cut = text.indexOf(" · ")
        if (cut <= 0) return ellipsize(text, scale, maxPx)
        val tail = text.substring(cut)
        val tailW = width(tail, scale)
        if (tailW >= maxPx) return ellipsize(text, scale, maxPx)
        return ellipsize(text.substring(0, cut), scale, maxPx - tailW) + tail
    }

    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        fun intersects(other: Box): Boolean =
            left < other.right && other.left < right && top < other.bottom && other.top < bottom

        fun isEmpty(): Boolean = right <= left || bottom <= top
    }

    data class Metrics(
        val density: Float,
        val titleScale: Int,
        val detailScale: Int,
        val indexScale: Int,
        val rowHeight: Int,
        val headerHeight: Int,
        val gutter: Int,
        val pad: Int,
        val minTap: Int,
        val lineGap: Int,
    )

    fun metrics(density: Float): Metrics {
        val d = density.coerceAtLeast(1f)
        // 1.1.10 was density × 1.4, capped at 5. That is 4 at xxhdpi. Titles are 1.5× that.
        val titleScale = (d * 2.1f).roundToInt().coerceIn(4, 8)
        // The artist and duration line was one step smaller (3 at xxhdpi) and hard to read.
        val detailScale = (d * 1.6f).roundToInt().coerceIn(3, 6)
        val indexScale = titleScale
        val minTap = (48f * d).roundToInt()
        val pad = (12f * d).roundToInt()
        val gutter = advance(indexScale) + (16f * d).roundToInt()
        val headerHeight = glyphHeight(titleScale) + (18f * d).roundToInt()
        val lineGap = (6f * d).roundToInt().coerceAtLeast(4)
        val block = glyphHeight(titleScale) + lineGap + glyphHeight(detailScale)
        val rowHeight = maxOf(minTap, block + (12f * d).roundToInt())
        return Metrics(d, titleScale, detailScale, indexScale, rowHeight, headerHeight, gutter, pad, minTap, lineGap)
    }

    data class Ink(val text: String, val bounds: Box, val scale: Int, val color: Int)

    data class Placed(
        val top: Int,
        val height: Int,
        val kind: PhoneLibrary.Kind,
        val title: Ink?,
        val detail: Ink?,
        val divider: Box?,
    )

    data class Mark(val letter: String, val bounds: Box, val present: Boolean)

    data class Frame(
        val width: Int,
        val contentRight: Int,
        val gutter: Box,
        val rows: List<Placed>,
        val index: List<Mark>,
        val contentHeight: Int,
        val metrics: Metrics,
    )

    /** Line 2. Count and duration live here, not in a column beside the title. */
    fun detail(row: PhoneLibrary.Row): String {
        if (row.kind == PhoneLibrary.Kind.SECTION || row.kind == PhoneLibrary.Kind.ACTION || row.kind == PhoneLibrary.Kind.EMPTY) {
            return ""
        }
        val parts = ArrayList<String>(2)
        if (row.subtitle.isNotBlank()) parts += row.subtitle
        val trail = row.trailing.trim()
        if (trail.isNotEmpty() && trail != "--:--") parts += trail.replace("  ", " · ")
        return parts.joinToString(" · ")
    }

    fun layout(width: Int, viewportHeight: Int, rows: List<PhoneLibrary.Row>, density: Float, showIndex: Boolean): Frame {
        val m = metrics(density)
        val gutterW = if (showIndex) m.gutter.coerceAtMost(width / 3) else 0
        val contentRight = (width - gutterW).coerceAtLeast(0)
        var y = 0
        val placed = ArrayList<Placed>(rows.size)
        for (row in rows) {
            val height = if (row.kind == PhoneLibrary.Kind.SECTION) m.headerHeight else m.rowHeight
            placed += place(row, y, height, contentRight, m)
            y += height
        }
        val present = rows.filter { it.kind == PhoneLibrary.Kind.SECTION }.map { it.title }.toSet()
        val viewH = viewportHeight.coerceAtLeast(1)
        val index = if (showIndex) marks(viewH, contentRight, gutterW, present, m.indexScale) else emptyList()
        return Frame(width, contentRight, Box(contentRight, 0, width, viewH), placed, index, y, m)
    }

    fun place(row: PhoneLibrary.Row, top: Int, height: Int, contentRight: Int, m: Metrics): Placed {
        val left = m.pad.coerceAtMost(contentRight / 4)
        val right = (contentRight - m.pad).coerceAtLeast(left)
        val max = (right - left).coerceAtLeast(0)
        val titleColor = when (row.kind) {
            PhoneLibrary.Kind.SECTION, PhoneLibrary.Kind.ACTION -> AMBER
            PhoneLibrary.Kind.EMPTY -> DIM
            else -> FG
        }
        if (row.kind == PhoneLibrary.Kind.SECTION) {
            val text = ellipsize(row.title, m.titleScale, max)
            val th = glyphHeight(m.titleScale)
            val ty = top + (height - th) / 2
            val tw = width(text, m.titleScale).coerceAtMost(max)
            val title = Ink(text, Box(left, ty, left + tw, ty + th), m.titleScale, titleColor)
            val thick = (2f * m.density).roundToInt().coerceAtLeast(2)
            val divLeft = (title.bounds.right + m.pad / 2).coerceAtMost(right)
            val slot = top + height - thick
            val divider = if (divLeft < right && title.bounds.bottom <= slot) {
                Box(divLeft, slot, right, slot + thick)
            } else {
                null
            }
            return Placed(top, height, row.kind, title, null, divider)
        }
        val detailText = ellipsizeDetail(detail(row), m.detailScale, max)
        val titleText = ellipsize(row.title, m.titleScale, max)
        val titleH = glyphHeight(m.titleScale)
        val detailH = if (detailText.isEmpty()) 0 else glyphHeight(m.detailScale)
        val gap = if (detailText.isEmpty()) 0 else m.lineGap
        val block = titleH + gap + detailH
        val y0 = top + ((height - block) / 2).coerceAtLeast(0)
        val titleW = width(titleText, m.titleScale).coerceAtMost(max)
        val title = Ink(titleText, Box(left, y0, left + titleW, y0 + titleH), m.titleScale, titleColor)
        val detail = if (detailText.isEmpty()) {
            null
        } else {
            val dw = width(detailText, m.detailScale).coerceAtMost(max)
            val dy = y0 + titleH + gap
            Ink(detailText, Box(left, dy, left + dw, dy + detailH), m.detailScale, DIM)
        }
        return Placed(top, height, row.kind, title, detail, null)
    }

    /** Rows whose boxes intersect [top, bottom). Binary search, so a fling does not walk the list. */
    fun visibleRange(rows: List<Placed>, top: Int, bottom: Int): IntRange {
        if (rows.isEmpty() || bottom <= top) return IntRange.EMPTY
        var lo = 0
        var hi = rows.lastIndex
        var first = rows.size
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val row = rows[mid]
            if (row.top + row.height > top) {
                first = mid
                hi = mid - 1
            } else {
                lo = mid + 1
            }
        }
        if (first > rows.lastIndex) return IntRange.EMPTY
        var last = first
        while (last < rows.lastIndex && rows[last + 1].top < bottom) last++
        return first..last
    }

    /** Index of the row that contains [y], or -1. Rows are packed from the top of the list. */
    fun rowAt(rows: List<Placed>, y: Int): Int {
        if (rows.isEmpty()) return -1
        var lo = 0
        var hi = rows.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val row = rows[mid]
            if (y < row.top) hi = mid - 1
            else if (y >= row.top + row.height) lo = mid + 1
            else return mid
        }
        return -1
    }

    fun marks(height: Int, gutterLeft: Int, gutterWidth: Int, present: Set<String>, scale: Int): List<Mark> {
        val letters = INDEX
        var used = scale.coerceAtLeast(1)
        val room = height.coerceAtLeast(1)
        // One font-pixel of inset so the cap of A is not flush with the clip.
        while (used > 1 && glyphHeight(used) * letters.size + used * 2 > room) used--
        val gh = glyphHeight(used)
        val gw = advance(used)
        val inset = used.coerceAtMost(((room - gh) / 2).coerceAtLeast(0))
        val span = (room - gh - inset * 2).coerceAtLeast(0)
        return letters.mapIndexed { index, letter ->
            val y = inset + if (letters.size <= 1) 0 else (index * span.toFloat() / (letters.size - 1)).roundToInt()
            val x = gutterLeft + ((gutterWidth - gw) / 2).coerceAtLeast(0)
            Mark(letter, Box(x, y, x + gw, y + gh), letter in present)
        }
    }

    private val blitPaint: Paint by lazy {
        Paint().apply {
            isAntiAlias = false
            isFilterBitmap = false
            isDither = false
        }
    }

    fun draw(canvas: Canvas, text: String, x: Float, y: Float, color: Int, scale: Int, maxRight: Float) {
        if (text.isEmpty() || x >= maxRight) return
        val strip = GlyphCache.strip(text, scale, color)
        if (strip.width <= maxRight - x + 0.5f) {
            canvas.drawBitmap(strip, x, y, blitPaint)
            return
        }
        canvas.save()
        canvas.clipRect(x, y, maxRight, y + strip.height)
        canvas.drawBitmap(strip, x, y, blitPaint)
        canvas.restore()
    }
}
