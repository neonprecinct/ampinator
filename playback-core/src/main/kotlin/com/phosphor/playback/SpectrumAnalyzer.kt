// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Classic 76×16 analyzer: 19 bars, a scope trace, and peak caps that fall slower than the bars.
 * Android's Visualizer only delivers FFTs at about 20 Hz. Calling [ingestFft] on each capture
 * and [step] on the frames in between is what makes the peaks fall smoothly.
 *
 * Magnitudes are the hypot of Visualizer's signed FFT bytes. A straight `ln(1+mag)*3.2`
 * stays near the bottom of the well for the small values that API actually returns.
 */
class SpectrumAnalyzer(
    val bars: Int = 19,
    val width: Int = 76,
    val height: Int = 16,
) {
    private val level = FloatArray(bars)
    private val peak = FloatArray(bars)
    private val peakHoldUntil = LongArray(bars)
    private val wave = IntArray(width)
    private var lastMs = 0L

    var barFallPxPerSec: Float = 48f
    var peakFallPxPerSec: Float = 14f
    var peakHoldMs: Long = 90L

    fun reset() {
        level.fill(0f)
        peak.fill(0f)
        peakHoldUntil.fill(0L)
        wave.fill(0)
        lastMs = 0L
    }

    fun isSettled(): Boolean = level.all { it < 0.5f } && peak.all { it < 0.5f }

    /** Log-spaced bands across bins 1..n/2-2. Bin 0 is DC and is not a bar. */
    fun bandBin(bar: Int, binCount: Int): Int {
        val min = 1.0
        val max = (binCount - 2).coerceAtLeast(2).toDouble()
        val t = bar / bars.toDouble()
        return (min * (max / min).pow(t)).toInt().coerceIn(1, (binCount - 2).coerceAtLeast(1))
    }

    fun binMagnitude(fft: ByteArray, bin: Int): Float {
        if (bin <= 0) return abs(fft.getOrNull(0)?.toInt() ?: 0).toFloat()
        val re = fft.getOrNull(2 * bin)?.toInt() ?: return 0f
        val im = fft.getOrNull(2 * bin + 1)?.toInt() ?: return 0f
        return hypot(re.toFloat(), im.toFloat())
    }

    fun magnitudes(fft: ByteArray): FloatArray {
        val out = FloatArray(bars)
        if (fft.size < 4) return out
        val binCount = fft.size / 2
        for (bar in 0 until bars) {
            val start = bandBin(bar, binCount)
            val end = bandBin(bar + 1, binCount).coerceAtLeast(start + 1)
            var mag = 0f
            var bin = start
            while (bin < end && bin < binCount) {
                mag = maxOf(mag, binMagnitude(fft, bin))
                bin++
            }
            out[bar] = mag
        }
        return out
    }

    fun maxMagnitude(fft: ByteArray): Float {
        if (fft.size < 4) return 0f
        var max = 0f
        val bins = fft.size / 2
        for (bin in 1 until bins - 1) max = maxOf(max, binMagnitude(fft, bin))
        return max
    }

    /**
     * Map a bin magnitude onto the 16px well.
     * 0 dB is magnitude 128 (a hot signed-byte bin). The floor is −42 dB, with a mild
     * curve so a quiet bin still leaves the bottom of the well.
     */
    fun heightForMagnitude(mag: Float): Float {
        if (mag < 1f) return 0f
        val db = 20.0 * ln(mag.toDouble() / 128.0) / LN10
        val norm = ((db - FLOOR_DB) / (0.0 - FLOOR_DB)).coerceIn(0.0, 1.0)
        return (norm.pow(0.8) * height).toFloat()
    }

    fun ingestFft(fft: ByteArray, nowMs: Long) {
        val dt = dt(nowMs)
        val mags = magnitudes(fft)
        for (i in 0 until bars) {
            val target = heightForMagnitude(mags[i])
            level[i] = if (target >= level[i]) target else (level[i] - barFallPxPerSec * dt).coerceAtLeast(target)
            if (level[i] >= peak[i]) {
                peak[i] = level[i]
                peakHoldUntil[i] = nowMs + peakHoldMs
            } else if (nowMs >= peakHoldUntil[i]) {
                peak[i] = (peak[i] - peakFallPxPerSec * dt).coerceAtLeast(level[i])
            }
        }
    }

    /** Waveform bytes from Visualizer are unsigned 0..255 stored in a signed array. */
    fun ingestWave(waveform: ByteArray) {
        if (waveform.isEmpty()) return
        for (i in wave.indices) {
            val sample = waveform[(i * waveform.size) / wave.size].toInt() and 0xFF
            wave[i] = sample - 128
        }
    }

    /** Fall bars and peaks when no new capture arrived, or after capture has stopped. */
    fun step(nowMs: Long) {
        val dt = dt(nowMs)
        if (dt == 0f) return
        for (i in 0 until bars) {
            level[i] = (level[i] - barFallPxPerSec * dt).coerceAtLeast(0f)
            if (nowMs >= peakHoldUntil[i]) {
                peak[i] = (peak[i] - peakFallPxPerSec * dt).coerceAtLeast(0f)
            }
            if (peak[i] < level[i]) peak[i] = level[i]
        }
    }

    fun barHeights(): IntArray = IntArray(bars) { level[it].roundToInt().coerceIn(0, height) }

    fun peakHeights(): IntArray = IntArray(bars) { peak[it].roundToInt().coerceIn(0, height) }

    fun waveSamples(): IntArray = wave.copyOf()

    fun copyInto(barsOut: IntArray, waveOut: IntArray, peaksOut: IntArray) {
        val barsNow = barHeights()
        val peaksNow = peakHeights()
        for (i in barsOut.indices) barsOut[i] = barsNow.getOrElse(i) { 0 }
        for (i in peaksOut.indices) peaksOut[i] = peaksNow.getOrElse(i) { 0 }
        for (i in waveOut.indices) waveOut[i] = wave.getOrElse(i) { 0 }
    }

    private fun dt(nowMs: Long): Float {
        if (lastMs == 0L) {
            lastMs = nowMs
            return 0f
        }
        val elapsed = (nowMs - lastMs).coerceIn(0L, 250L)
        lastMs = nowMs
        return elapsed / 1000f
    }

    companion object {
        private const val FLOOR_DB = -42.0
        private val LN10 = ln(10.0)
    }
}

/** When the spectrum is allowed to open a Visualizer. Session 0 is the global mix and is never used. */
object VisCapturePolicy {
    fun shouldCapture(
        modeOff: Boolean,
        playing: Boolean,
        foreground: Boolean,
        screenOn: Boolean,
        sessionId: Int,
        permitted: Boolean,
    ): Boolean = !modeOff && playing && foreground && screenOn && sessionId > 0 && permitted
}
