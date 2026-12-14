// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.layout

/**
 * Places a floating menu over the player. The player layout itself does not move.
 * Coordinates are screen pixels. A parent frame means this menu is a submenu.
 */
data class PopupFrame(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val headerPx: Float,
    val rowPx: Float,
    val itemCount: Int,
) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
    val bodyPx: Float get() = (height - headerPx).coerceAtLeast(0f)
    val contentPx: Float get() = itemCount * rowPx
    val maxScroll: Float get() = (contentPx - bodyPx).coerceAtLeast(0f)

    fun contains(x: Float, y: Float): Boolean = x >= left && y >= top && x < right && y < bottom

    /** Null when the point is outside. -1 when it lands on the title or past the last row. */
    fun rowAt(x: Float, y: Float, scroll: Float): Int? {
        if (!contains(x, y)) return null
        val local = y - top
        if (local < headerPx) return -1
        val index = ((local - headerPx + scroll) / rowPx).toInt()
        if (rowPx <= 0f || index !in 0 until itemCount) return -1
        return index
    }

    /** Skin-styled thumb for the menu's own scrollbar. Null when every row fits. */
    fun scrollHandle(scroll: Float, gutterPx: Float, minHandlePx: Float): FloatArray? {
        if (maxScroll <= 0f || gutterPx <= 0f) return null
        val handle = (bodyPx * bodyPx / contentPx).coerceAtLeast(minHandlePx).coerceAtMost(bodyPx)
        val travel = (bodyPx - handle).coerceAtLeast(0f)
        val y = top + headerPx + (scroll.coerceIn(0f, maxScroll) / maxScroll) * travel
        return floatArrayOf(right - gutterPx, y, gutterPx, handle)
    }
}

object PopupLayout {
    fun place(
        itemCount: Int,
        rowPx: Float,
        headerPx: Float,
        widthPx: Float,
        anchorLeft: Float,
        anchorTop: Float,
        anchorRight: Float,
        anchorBottom: Float,
        preferAbove: Boolean,
        parent: PopupFrame?,
        screenW: Float,
        screenH: Float,
        margin: Float,
    ): PopupFrame {
        val width = widthPx.coerceAtMost((screenW - margin * 2).coerceAtLeast(1f)).coerceAtLeast(1f)
        val rows = itemCount.coerceAtLeast(0)
        val full = headerPx + rows * rowPx
        val limit = (screenH - margin * 2).coerceAtLeast(1f)
        val height = full.coerceAtMost(limit).coerceAtLeast(1f)
        val gap = 4f
        val maxLeft = (screenW - margin - width).coerceAtLeast(margin)
        val maxTop = (screenH - margin - height).coerceAtLeast(margin)
        val centered = parent == null && anchorRight <= anchorLeft && !preferAbove
        val left: Float
        val top: Float
        if (parent != null) {
            val besideRight = parent.right + gap
            val besideLeft = parent.left - gap - width
            left = when {
                besideRight + width <= screenW - margin -> besideRight
                besideLeft >= margin -> besideLeft
                else -> (parent.left + headerPx).coerceIn(margin, maxLeft)
            }
            top = parent.top.coerceIn(margin, maxTop)
        } else if (centered) {
            left = ((screenW - width) / 2f).coerceIn(margin, maxLeft)
            top = ((screenH - height) / 2f).coerceIn(margin, maxTop)
        } else {
            val below = anchorBottom + gap
            val above = anchorTop - gap - height
            val fitsBelow = below + height <= screenH - margin
            val fitsAbove = above >= margin
            top = when {
                preferAbove && fitsAbove -> above
                !preferAbove && fitsBelow -> below
                fitsBelow -> below
                fitsAbove -> above
                else -> margin
            }.coerceIn(margin, maxTop)
            left = anchorLeft.coerceIn(margin, maxLeft)
        }
        return PopupFrame(left, top, width, height, headerPx, rowPx, rows)
    }
}
