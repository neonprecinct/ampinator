// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class PcmAnalyzerTest {
    @Test
    fun aPureTonePeaksOnItsBinAndRaisesABar() {
        val pcm = PcmAnalyzer()
        val bin = 32
        val samples = sine(bin, amplitude = 0.85f)
        assertTrue(pcm.push(samples, samples.size, 1))
        val peak = PcmAnalyzer.peakBin(pcm.fftBytes)
        assertTrue("peak bin $peak", kotlin.math.abs(peak - bin) <= 1)
        val spectrum = SpectrumAnalyzer()
        spectrum.ingestFft(pcm.fftBytes, 1_000)
        assertTrue(spectrum.barHeights().max() >= 8)
        assertTrue(spectrum.peakHeights().max() >= spectrum.barHeights().max())
    }

    @Test
    fun silenceDoesNotPublishEnergyAndALouderToneIsTaller() {
        val quiet = PcmAnalyzer()
        quiet.push(FloatArray(PcmAnalyzer.FFT_SIZE), PcmAnalyzer.FFT_SIZE, 1)
        val quietSpectrum = SpectrumAnalyzer()
        quietSpectrum.ingestFft(quiet.fftBytes, 1_000)
        assertEquals(0, quietSpectrum.barHeights().max())

        val soft = analyze(sine(32, 0.08f))
        val loud = analyze(sine(32, 0.9f))
        assertTrue(loud > soft)
        assertTrue(soft > 0)
    }

    @Test
    fun stereoIsDownmixedAndTheScopeTracksTheWave() {
        val frames = PcmAnalyzer.FFT_SIZE
        val interleaved = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val s = sin(2.0 * PI * 24 * i / frames).toFloat() * 0.9f
            interleaved[i * 2] = s
            interleaved[i * 2 + 1] = 0f
        }
        val pcm = PcmAnalyzer()
        assertTrue(pcm.push(interleaved, frames, 2))
        val spectrum = SpectrumAnalyzer()
        spectrum.ingestWave(pcm.waveBytes)
        val wave = spectrum.waveSamples()
        assertTrue(wave.max() > 40)
        assertTrue(wave.min() < -40)
    }

    @Test
    fun aFlushDropsTheFrameUntilNewAudioArrives() {
        val tap = VisTap()
        assertNull(tap.latest())
        val samples = sine(16, 0.8f)
        tap.push(samples, samples.size, 1)
        val first = tap.latest()
        assertTrue(first != null && first.sequence == 1L)
        tap.reset()
        assertNull(tap.latest())
        tap.push(samples, samples.size, 1)
        assertEquals(1L, tap.latest()?.sequence)
    }

    @Test
    fun theNextHopStillCarriesTheTone() {
        val pcm = PcmAnalyzer()
        val tone = sine(40, 0.8f, frames = PcmAnalyzer.FFT_SIZE + PcmAnalyzer.HOP)
        assertTrue(pcm.push(tone, tone.size, 1))
        val first = PcmAnalyzer.peakBin(pcm.fftBytes)
        val more = sine(40, 0.8f, frames = PcmAnalyzer.HOP)
        assertTrue(pcm.push(more, more.size, 1))
        val second = PcmAnalyzer.peakBin(pcm.fftBytes)
        assertTrue(kotlin.math.abs(first - 40) <= 2)
        assertTrue(kotlin.math.abs(second - 40) <= 2)
    }

    private fun analyze(samples: FloatArray): Int {
        val pcm = PcmAnalyzer()
        pcm.push(samples, samples.size, 1)
        val spectrum = SpectrumAnalyzer()
        spectrum.ingestFft(pcm.fftBytes, 1_000)
        return spectrum.barHeights().max()
    }

    private fun sine(bin: Int, amplitude: Float, frames: Int = PcmAnalyzer.FFT_SIZE): FloatArray {
        return FloatArray(frames) { i ->
            sin(2.0 * PI * bin * (i % PcmAnalyzer.FFT_SIZE) / PcmAnalyzer.FFT_SIZE).toFloat() * amplitude
        }
    }
}
