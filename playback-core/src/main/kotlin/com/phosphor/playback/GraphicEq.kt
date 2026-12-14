// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Ten peaking biquads at the Winamp band centers, plus a preamp gain.
 * The audio thread eases the gains toward whatever the UI last wrote, so a
 * slider does not swap coefficients in the middle of a sample.
 *
 * Band Q is 1.41. At a band's own center the cookbook response is the requested
 * gain; neighbors still overlap, which is what a graphic EQ does.
 * Gains at or above 45% of the sample rate are left as a wire — those centers
 * are past the point where this biquad stays well behaved.
 */
class GraphicEqEngine(
    sampleRate: Int = 44100,
    channels: Int = 2,
) {
    var sampleRate: Int = sampleRate
        private set
    var channels: Int = channels
        private set

    private val lock = Any()
    private var enabled = false
    private val target = DoubleArray(11)
    private val current = DoubleArray(11)
    private val applied = DoubleArray(11)
    private var sections = Array(channels) { Array(BANDS) { Biquad() } }
    private var preampGain = 1.0
    private var bypass = true
    private var sumIn = 0.0
    private var sumOut = 0.0
    private var sumSamples = 0

    init {
        configure(sampleRate, channels)
    }

    fun configure(sampleRate: Int, channels: Int) {
        if (sampleRate <= 0 || channels <= 0) return
        synchronized(lock) {
            val rateChanged = this.sampleRate != sampleRate
            val channelsChanged = this.channels != channels || sections.size != channels
            this.sampleRate = sampleRate
            this.channels = channels
            if (channelsChanged) {
                sections = Array(channels) { Array(BANDS) { Biquad() } }
            }
            if (rateChanged || channelsChanged) {
                rebuild(force = true)
                clearState()
            }
        }
    }

    /** [sliders] is preamp then ten bands, each 0..100. Off eases back to flat. */
    fun setFromSliders(eqOn: Boolean, sliders: IntArray) {
        synchronized(lock) {
            enabled = eqOn
            for (i in 0..BANDS) {
                val slider = sliders.getOrElse(i) { 50 }
                target[i] = if (eqOn) EqBandMapper.sliderToDb(slider) else 0.0
            }
        }
    }

    /** Tests and seeks: land on the targets immediately and drop filter memory. */
    fun snap() {
        synchronized(lock) {
            target.copyInto(current)
            rebuild(force = true)
            clearState()
            bypass = !enabled && current.all { abs(it) < 1e-6 }
        }
    }

    fun flush() {
        synchronized(lock) { clearState() }
    }

    fun process(input: FloatArray, output: FloatArray, frames: Int) {
        if (frames <= 0) return
        synchronized(lock) {
            var frame = 0
            while (frame < frames) {
                val count = min(SMOOTH_FRAMES, frames - frame)
                ease(count)
                val base = frame * channels
                if (bypass) {
                    copy(input, output, base, count * channels)
                } else {
                    filter(input, output, frame, count)
                }
                frame += count
            }
        }
    }

    /** Linear response of the current coefficients, in dB. Soft clip is not part of it. */
    fun responseDb(hz: Double): Double {
        synchronized(lock) {
            if (bypass) return 0.0
            var db = 20.0 * ln(preampGain.coerceAtLeast(1e-12)) / LN10
            for (band in 0 until BANDS) {
                db += sections[0][band].responseDb(hz, sampleRate)
            }
            return db
        }
    }

    fun takeRms(): Rms? {
        synchronized(lock) {
            if (sumSamples < 256) return null
            val denom = sumSamples.coerceAtLeast(1).toDouble()
            val snapshot = Rms(
                input = sqrt(sumIn / denom),
                output = sqrt(sumOut / denom),
                enabled = enabled,
                preampDb = current[0],
                bandDb = DoubleArray(BANDS) { current[it + 1] },
                sampleRate = sampleRate,
            )
            sumIn = 0.0
            sumOut = 0.0
            sumSamples = 0
            return snapshot
        }
    }

    private fun ease(frames: Int) {
        val dt = frames.toDouble() / sampleRate.coerceAtLeast(1)
        val alpha = 1.0 - exp(-dt / RAMP_SECONDS)
        for (i in target.indices) {
            current[i] += (target[i] - current[i]) * alpha
        }
        val settledFlat = !enabled && current.all { abs(it) < 0.05 } && target.all { abs(it) < 1e-6 }
        if (settledFlat) {
            if (!bypass) {
                bypass = true
                clearState()
            }
            return
        }
        bypass = false
        if (needsRebuild()) rebuild(force = false)
    }

    private fun needsRebuild(): Boolean {
        for (i in current.indices) {
            if (abs(current[i] - applied[i]) > 0.04) return true
        }
        return false
    }

    private fun rebuild(force: Boolean) {
        if (!force && !needsRebuild()) return
        current.copyInto(applied)
        preampGain = 10.0.pow(applied[0] / 20.0)
        val rate = sampleRate.toDouble()
        for (band in 0 until BANDS) {
            val freq = EqBandMapper.winampHz[band]
            val gain = applied[band + 1]
            for (channel in 0 until channels) {
                sections[channel][band].setPeaking(rate, freq, Q, gain)
            }
        }
    }

    private fun clearState() {
        for (channel in sections) {
            for (band in channel) band.reset()
        }
    }

    private fun copy(input: FloatArray, output: FloatArray, offset: Int, samples: Int) {
        var i = 0
        while (i < samples) {
            val index = offset + i
            if (index >= input.size || index >= output.size) return
            val sample = input[index]
            output[index] = sample
            sumIn += sample * sample
            sumOut += sample * sample
            sumSamples++
            i++
        }
    }

    private fun filter(input: FloatArray, output: FloatArray, frame: Int, frames: Int) {
        val gain = preampGain
        var n = 0
        while (n < frames) {
            val base = (frame + n) * channels
            for (channel in 0 until channels) {
                val index = base + channel
                if (index >= input.size || index >= output.size) return
                var x = input[index].toDouble()
                sumIn += x * x
                val bands = sections[channel]
                for (band in 0 until BANDS) {
                    x = bands[band].process(x)
                }
                val y = softClip((x * gain).toFloat())
                output[index] = y
                sumOut += y * y
                sumSamples++
            }
            n++
        }
    }

    data class Rms(
        val input: Double,
        val output: Double,
        val enabled: Boolean,
        val preampDb: Double,
        val bandDb: DoubleArray,
        val sampleRate: Int,
    )

    private class Biquad {
        private var b0 = 1.0
        private var b1 = 0.0
        private var b2 = 0.0
        private var a1 = 0.0
        private var a2 = 0.0
        private var z1 = 0.0
        private var z2 = 0.0

        fun reset() {
            z1 = 0.0
            z2 = 0.0
        }

        fun setPeaking(sampleRate: Double, freq: Double, q: Double, gainDb: Double) {
            if (freq <= 0.0 || freq >= sampleRate * 0.45 || abs(gainDb) < 1e-9) {
                b0 = 1.0
                b1 = 0.0
                b2 = 0.0
                a1 = 0.0
                a2 = 0.0
                return
            }
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * freq / sampleRate
            val alpha = sin(w0) / (2.0 * q)
            val cosw = cos(w0)
            val a0 = 1.0 + alpha / a
            b0 = (1.0 + alpha * a) / a0
            b1 = (-2.0 * cosw) / a0
            b2 = (1.0 - alpha * a) / a0
            a1 = (-2.0 * cosw) / a0
            a2 = (1.0 - alpha / a) / a0
        }

        fun process(x: Double): Double {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }

        fun responseDb(hz: Double, sampleRate: Int): Double {
            val w = 2.0 * PI * hz / sampleRate
            val c1 = cos(w)
            val s1 = sin(w)
            val c2 = cos(2.0 * w)
            val s2 = sin(2.0 * w)
            val nr = b0 + b1 * c1 + b2 * c2
            val ni = -(b1 * s1 + b2 * s2)
            val dr = 1.0 + a1 * c1 + a2 * c2
            val di = -(a1 * s1 + a2 * s2)
            val mag = hypot(nr, ni) / hypot(dr, di).coerceAtLeast(1e-20)
            return 20.0 * ln(mag) / LN10
        }
    }

    companion object {
        const val BANDS = 10
        const val Q = 1.41
        private const val RAMP_SECONDS = 0.02
        private const val SMOOTH_FRAMES = 32
        private val LN10 = ln(10.0)

        fun softClip(x: Float): Float {
            val ax = abs(x)
            if (ax <= 0.9f) return x
            val sign = if (x < 0f) -1f else 1f
            return sign * (0.9f + 0.1f * tanh((ax - 0.9f) / 0.1f))
        }
    }
}
