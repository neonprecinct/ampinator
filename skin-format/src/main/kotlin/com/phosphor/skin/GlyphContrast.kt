// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

import kotlin.math.pow

/**
 * Small menu and playlist type needs a contrast floor. Colors that already clear it
 * are returned unchanged, so a skin like Ember keeps its exact ink.
 */
object GlyphContrast {
    const val MIN_RATIO = 4.5

    fun readable(ink: Int, vararg backgrounds: Int): Int {
        if (backgrounds.isEmpty() || worst(ink, backgrounds) >= MIN_RATIO) return ink
        var chosen = ink
        var chosenStep = Int.MAX_VALUE
        var chosenDist = Int.MAX_VALUE
        for (target in intArrayOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt())) {
            for (step in 1..16) {
                val mixed = mix(ink, target, step)
                if (worst(mixed, backgrounds) < MIN_RATIO) continue
                val dist = channelDist(ink, mixed)
                if (step < chosenStep || (step == chosenStep && dist < chosenDist)) {
                    chosen = mixed
                    chosenStep = step
                    chosenDist = dist
                }
                break
            }
        }
        return chosen
    }

    fun ratio(ink: Int, background: Int): Double {
        val lighter = maxOf(luminance(ink), luminance(background))
        val darker = minOf(luminance(ink), luminance(background))
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun worst(ink: Int, backgrounds: IntArray): Double {
        var worst = Double.POSITIVE_INFINITY
        for (background in backgrounds) worst = minOf(worst, ratio(ink, background))
        return worst
    }

    private fun mix(ink: Int, target: Int, step: Int): Int {
        val keep = 16 - step
        val r = (((ink shr 16) and 255) * keep + ((target shr 16) and 255) * step + 8) / 16
        val g = (((ink shr 8) and 255) * keep + ((target shr 8) and 255) * step + 8) / 16
        val b = ((ink and 255) * keep + (target and 255) * step + 8) / 16
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun channelDist(a: Int, b: Int): Int {
        val dr = ((a shr 16) and 255) - ((b shr 16) and 255)
        val dg = ((a shr 8) and 255) - ((b shr 8) and 255)
        val db = (a and 255) - (b and 255)
        return dr * dr + dg * dg + db * db
    }

    private fun luminance(color: Int): Double {
        fun linear(channel: Int): Double {
            val c = channel / 255.0
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        val r = linear((color shr 16) and 255)
        val g = linear((color shr 8) and 255)
        val b = linear(color and 255)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }
}
