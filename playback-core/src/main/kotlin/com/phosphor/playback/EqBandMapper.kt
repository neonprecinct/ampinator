// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Winamp's equalizer is 10 fixed bands plus a preamp, each −12 dB to +12 dB.
 * [sliderToDb] is what the in-player biquad bank uses.
 * [mapMillibels] is the old device-band collapse. Playback no longer calls it.
 */
object EqBandMapper {
    val winampHz: DoubleArray = doubleArrayOf(
        60.0, 170.0, 310.0, 600.0, 1000.0, 3000.0, 6000.0, 12000.0, 14000.0, 16000.0,
    )

    fun sliderToDb(slider: Int): Double = (slider.coerceIn(0, 100) - 50) / 50.0 * 12.0

    fun dbToSlider(db: Double): Int = ((db / 12.0) * 50.0 + 50.0).roundToInt().coerceIn(0, 100)

    fun mapMillibels(sliders: IntArray, deviceHz: IntArray, minMb: Int, maxMb: Int): IntArray {
        require(sliders.size >= 10) { "expected 10 Winamp band sliders" }
        return IntArray(deviceHz.size) { index ->
            val db = interpolateDb(deviceHz[index].toDouble(), sliders)
            (db * 100.0).roundToInt().coerceIn(minMb, maxMb)
        }
    }

    fun preampMillibels(slider: Int, minMb: Int, maxMb: Int): Int =
        (sliderToDb(slider) * 100.0).roundToInt().coerceIn(minMb, maxMb)

    fun interpolateDb(hz: Double, sliders: IntArray): Double {
        val x = ln(hz.coerceAtLeast(1.0))
        val xs = DoubleArray(winampHz.size) { ln(winampHz[it]) }
        if (x <= xs.first()) return sliderToDb(sliders[0])
        if (x >= xs.last()) return sliderToDb(sliders[9])
        for (i in 0 until xs.lastIndex) {
            if (x <= xs[i + 1]) {
                val span = xs[i + 1] - xs[i]
                val t = if (span == 0.0) 0.0 else (x - xs[i]) / span
                val a = sliderToDb(sliders[i])
                val b = sliderToDb(sliders[i + 1])
                return a + (b - a) * t
            }
        }
        return 0.0
    }
}
