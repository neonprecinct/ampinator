// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.layout

import kotlin.math.abs

/**
 * Portrait visualizer pane. A left-to-right swipe opens it over the playlist.
 * A right-to-left swipe closes it. A vertical drag is a playlist scroll and is ignored here.
 */
object VisPaneMotion {
    fun settle(open: Boolean, dx: Float, dy: Float, width: Float, slop: Float): Boolean {
        if (width <= 1f) return open
        if (abs(dx) < slop || abs(dx) < abs(dy)) return open
        val base = if (open) 1f else 0f
        val progress = (base + dx / width).coerceIn(0f, 1f)
        return progress >= 0.5f
    }
}
