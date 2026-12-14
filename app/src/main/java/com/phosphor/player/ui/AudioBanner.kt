// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.roundToInt

/**
 * Playlist strip shown until audio access is granted. "TAP TO FIX" is an amber
 * outlined button, drawn with the same 5×6 masks as the rest of the library.
 */
object AudioBanner {
    const val LABEL = "NO AUDIO ACCESS"
    const val ACTION = "TAP TO FIX"
    private const val FILL = 0xFF1C1206.toInt()
    private const val PRESSED = 0xFF3A2408.toInt()

    fun button(bounds: RectF, density: Float): RectF {
        val d = density.coerceAtLeast(1f)
        val scale = scale(bounds.height(), d)
        val textW = LibraryLayout.width(ACTION, scale)
        val padX = (10f * d).roundToInt()
        val inset = (4f * d).roundToInt().coerceAtLeast(2)
        val boxW = textW + padX * 2
        val right = bounds.right - inset
        val left = (right - boxW).coerceAtLeast(bounds.left + inset)
        return RectF(left, bounds.top + inset, right, bounds.bottom - inset)
    }

    fun draw(canvas: Canvas, bounds: RectF, pressed: Boolean, density: Float) {
        val fill = Paint().apply { isAntiAlias = false; color = FILL }
        canvas.drawRect(bounds, fill)
        val box = button(bounds, density)
        if (pressed) {
            fill.color = PRESSED
            canvas.drawRect(box, fill)
        }
        fill.color = LibraryLayout.AMBER
        val stroke = (2f * density).roundToInt().coerceIn(2, 4).toFloat()
        canvas.drawRect(box.left, box.top, box.right, box.top + stroke, fill)
        canvas.drawRect(box.left, box.bottom - stroke, box.right, box.bottom, fill)
        canvas.drawRect(box.left, box.top, box.left + stroke, box.bottom, fill)
        canvas.drawRect(box.right - stroke, box.top, box.right, box.bottom, fill)
        val scale = scale(bounds.height(), density)
        val textH = LibraryLayout.glyphHeight(scale)
        val textY = box.centerY() - textH / 2f
        val textW = LibraryLayout.width(ACTION, scale)
        val textX = box.left + (box.width() - textW) / 2f
        canvas.save()
        canvas.clipRect(box.left + stroke, box.top + stroke, box.right - stroke, box.bottom - stroke)
        LibraryLayout.draw(canvas, ACTION, textX, textY, LibraryLayout.AMBER, scale, box.right - stroke)
        canvas.restore()
        val labelMax = (box.left - bounds.left - 12f * density).toInt()
        val label = LibraryLayout.ellipsize(LABEL, scale, labelMax)
        val labelY = bounds.centerY() - textH / 2f
        canvas.save()
        canvas.clipRect(bounds.left, bounds.top, box.left - stroke, bounds.bottom)
        LibraryLayout.draw(canvas, label, bounds.left + 8f * density, labelY, LibraryLayout.AMBER, scale, box.left - stroke)
        canvas.restore()
    }

    private fun scale(height: Float, density: Float): Int {
        val room = (height - 8f * density).toInt().coerceAtLeast(LibraryLayout.ROWS)
        val fit = room / LibraryLayout.ROWS
        return fit.coerceIn(2, 5)
    }
}
