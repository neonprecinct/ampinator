// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

object SliderMath {
    /** Null when the volume fill frame would sit above the sheet (volume 0). */
    fun volumeSourceY(volume: Int): Int? {
        val sprite = (volume.coerceIn(0, 100) / 100f * 28f).roundToInt()
        if (sprite <= 0) return null
        return (sprite - 1) * 15
    }

    fun balanceSourceY(balance: Int): Int {
        val sprite = floor(abs(balance.coerceIn(-100, 100)) / 100f * 27f).toInt()
        return sprite * 15
    }

    fun thumbX(origin: Int, trackWidth: Int, thumbWidth: Int, fraction: Float): Int {
        val travel = (trackWidth - thumbWidth).coerceAtLeast(0)
        return origin + (fraction.coerceIn(0f, 1f) * travel).roundToInt()
    }

    /** value 100 is the top of the groove. Travel is 51px inside a 62px slider with an 11px thumb. */
    fun eqThumbY(originY: Int, value: Int): Int {
        val travel = 51f
        return originY + ((100 - value.coerceIn(0, 100)) / 100f * travel).roundToInt()
    }

    fun eqCell(value: Int): Pair<Int, Int> {
        val n = (value.coerceIn(0, 100) / 100f * 27f).roundToInt().coerceIn(0, 27)
        return (n % 14) to (n / 14)
    }

    fun fractionFromX(skinX: Float, origin: Int, trackWidth: Int, thumbWidth: Int): Float {
        val travel = (trackWidth - thumbWidth).coerceAtLeast(1)
        return ((skinX - origin - thumbWidth / 2f) / travel).coerceIn(0f, 1f)
    }

    fun valueFromY(skinY: Float, originY: Int): Int {
        val travel = 51f
        val fractionFromTop = ((skinY - originY) / travel).coerceIn(0f, 1f)
        return ((1f - fractionFromTop) * 100f).roundToInt().coerceIn(0, 100)
    }
}

object Marquee {
    const val SEPARATOR = "  ***  "

    fun isLong(text: String): Boolean = text.length >= Glyphs.MARQUEE_CHARS

    fun loopText(text: String): String =
        if (isLong(text)) text + SEPARATOR + text else text.padEnd(Glyphs.MARQUEE_CHARS, ' ')

    fun offsetPx(text: String, step: Int, dragPx: Int): Int {
        if (!isLong(text)) return 0
        val span = (text.length + SEPARATOR.length) * Glyphs.WIDTH
        if (span <= 0) return 0
        val raw = step * Glyphs.WIDTH + dragPx
        val mod = raw % span
        return if (mod < 0) mod + span else mod
    }
}
