// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Turns the player's PCM into the signed FFT and waveform bytes [SpectrumAnalyzer] already draws.
 * The tap sits after the equalizer, so the bars follow the audio the speakers actually get.
 * No microphone and no audio-session id: a pause simply stops delivering samples.
 */
class PcmAnalyzer(
    val fftSize: Int = FFT_SIZE,
    val waveWidth: Int = 76,
) {
    private val window = FloatArray(fftSize)
    private val hann = FloatArray(fftSize) { i ->
        (0.5 - 0.5 * cos(2.0 * PI * i / (fftSize - 1))).toFloat()
    }
    private val re = FloatArray(fftSize)
    private val im = FloatArray(fftSize)
    private var filled = 0

    var fftBytes: ByteArray = ByteArray(fftSize)
        private set
    var waveBytes: ByteArray = ByteArray(waveWidth)
        private set

    fun reset() {
        filled = 0
        window.fill(0f)
        fftBytes.fill(0)
        waveBytes.fill(0)
    }

    /**
     * Appends interleaved PCM in -1..1. Returns true when a new FFT frame was published.
     * Channels are averaged, so a stereo file and a mono file hit the same bins.
     */
    fun push(interleaved: FloatArray, frames: Int, channels: Int): Boolean {
        if (frames <= 0) return false
        val ch = channels.coerceAtLeast(1)
        var produced = false
        for (frame in 0 until frames) {
            var sample = 0f
            val base = frame * ch
            if (base + ch <= interleaved.size) {
                for (c in 0 until ch) sample += interleaved[base + c]
                sample /= ch
            }
            window[filled] = sample
            filled++
            if (filled == fftSize) {
                analyze()
                window.copyInto(window, destinationOffset = 0, startIndex = HOP, endIndex = fftSize)
                filled = fftSize - HOP
                produced = true
            }
        }
        return produced
    }

    private fun analyze() {
        for (i in 0 until fftSize) {
            re[i] = window[i] * hann[i]
            im[i] = 0f
        }
        fft(re, im)
        val bytes = ByteArray(fftSize)
        val norm = 4f / fftSize * BYTE_SCALE
        bytes[0] = quantize(re[0] * norm)
        val bins = fftSize / 2
        for (k in 1 until bins) {
            bytes[2 * k] = quantize(re[k] * norm)
            bytes[2 * k + 1] = quantize(im[k] * norm)
        }
        fftBytes = bytes
        val wave = ByteArray(waveWidth)
        for (i in 0 until waveWidth) {
            val index = (i * fftSize) / waveWidth
            val sample = window[index].coerceIn(-1f, 1f)
            val unsigned = ((sample + 1f) * 0.5f * 255f).toInt().coerceIn(0, 255)
            wave[i] = unsigned.toByte()
        }
        waveBytes = wave
    }

    private fun quantize(value: Float): Byte = value.toInt().coerceIn(-127, 127).toByte()

    companion object {
        const val FFT_SIZE = 1024
        const val HOP = 512
        private const val BYTE_SCALE = 90f

        fun fft(re: FloatArray, im: FloatArray) {
            val n = re.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) {
                    j = j xor bit
                    bit = bit shr 1
                }
                j = j xor bit
                if (i < j) {
                    val tr = re[i]
                    re[i] = re[j]
                    re[j] = tr
                    val ti = im[i]
                    im[i] = im[j]
                    im[j] = ti
                }
            }
            var len = 2
            while (len <= n) {
                val ang = -2.0 * PI / len
                val wlenRe = cos(ang).toFloat()
                val wlenIm = sin(ang).toFloat()
                var i = 0
                while (i < n) {
                    var wRe = 1f
                    var wIm = 0f
                    val half = len / 2
                    for (k in 0 until half) {
                        val ur = re[i + k]
                        val ui = im[i + k]
                        val vr = re[i + k + half] * wRe - im[i + k + half] * wIm
                        val vi = re[i + k + half] * wIm + im[i + k + half] * wRe
                        re[i + k] = ur + vr
                        im[i + k] = ui + vi
                        re[i + k + half] = ur - vr
                        im[i + k + half] = ui - vi
                        val nextRe = wRe * wlenRe - wIm * wlenIm
                        wIm = wRe * wlenIm + wIm * wlenRe
                        wRe = nextRe
                    }
                    i += len
                }
                len = len shl 1
            }
        }

        /** Bin index a pure tone of [hz] lands on at [sampleRate]. */
        fun binFor(hz: Double, sampleRate: Int, fftSize: Int = FFT_SIZE): Int =
            (hz * fftSize / sampleRate).toInt().coerceIn(1, fftSize / 2 - 2)

        fun peakBin(fft: ByteArray): Int {
            var best = 1
            var mag = 0f
            val bins = fft.size / 2
            for (k in 1 until bins - 1) {
                val re = fft.getOrElse(2 * k) { 0 }.toFloat()
                val im = fft.getOrElse(2 * k + 1) { 0 }.toFloat()
                val m = sqrt(re * re + im * im)
                if (m > mag) {
                    mag = m
                    best = k
                }
            }
            return best
        }
    }
}

/**
 * Latest PCM for the plugin pane, plus an FFT frame. The skin's small well does not read this.
 * The playback thread pushes; the GL thread drains new samples so projectM is not fed twice.
 */
class VisTap {
    private val pcm = PcmAnalyzer()
    private val lock = Any()
    private var fft = ByteArray(PcmAnalyzer.FFT_SIZE)
    private var wave = ByteArray(76)
    private var sequence = 0L
    private val ring = FloatArray(RING * 2)
    private var ringCount = 0
    private var ringRead = 0
    private var ringWrite = 0

    fun push(interleaved: FloatArray, frames: Int, channels: Int) {
        appendStereo(interleaved, frames, channels)
        if (!pcm.push(interleaved, frames, channels)) return
        synchronized(lock) {
            fft = pcm.fftBytes.copyOf()
            wave = pcm.waveBytes.copyOf()
            sequence++
        }
    }

    fun latest(): VisCapture? = synchronized(lock) {
        if (sequence == 0L) null else VisCapture(fft.copyOf(), wave.copyOf(), sequence)
    }

    /**
     * Copies new stereo frames into [dest] as interleaved left, right pairs and removes them.
     * Returns how many frames were copied. Mono sources come out with left equal to right.
     */
    fun drain(dest: FloatArray): Int = synchronized(lock) {
        val n = minOf(dest.size / 2, ringCount)
        for (i in 0 until n) {
            dest[2 * i] = ring[2 * ringRead]
            dest[2 * i + 1] = ring[2 * ringRead + 1]
            ringRead = (ringRead + 1) % RING
        }
        ringCount -= n
        n
    }

    fun reset() {
        pcm.reset()
        synchronized(lock) {
            sequence = 0L
            ringCount = 0
            ringRead = 0
            ringWrite = 0
        }
    }

    private fun appendStereo(interleaved: FloatArray, frames: Int, channels: Int) {
        val ch = channels.coerceAtLeast(1)
        synchronized(lock) {
            for (frame in 0 until frames) {
                val base = frame * ch
                if (base + ch > interleaved.size) break
                val left = interleaved[base]
                ring[2 * ringWrite] = left
                ring[2 * ringWrite + 1] = if (ch > 1) interleaved[base + 1] else left
                ringWrite = (ringWrite + 1) % RING
                if (ringCount == RING) ringRead = (ringRead + 1) % RING else ringCount++
            }
        }
    }

    companion object {
        private const val RING = 8192
    }
}

data class VisCapture(val fft: ByteArray, val wave: ByteArray, val sequence: Long)
