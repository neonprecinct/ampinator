// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpectrumTest {
    @Test
    fun quietBinsStayDownAndAHotBinFillsTheWell() {
        val spectrum = SpectrumAnalyzer()
        assertEquals(0, spectrum.heightForMagnitude(0f).toInt())
        assertTrue(spectrum.heightForMagnitude(4f) >= 4f)
        assertTrue(spectrum.heightForMagnitude(4f) < 12f)
        assertEquals(16, spectrum.heightForMagnitude(128f).toInt())
    }

    @Test
    fun peaksFallSlowerThanTheBarsAfterTheSignalDrops() {
        val spectrum = SpectrumAnalyzer()
        val loud = ByteArray(256)
        loud[8] = 90
        loud[9] = 40
        spectrum.ingestFft(loud, 1_000)
        val risen = spectrum.barHeights().max()
        val peaked = spectrum.peakHeights().max()
        assertTrue(risen >= 8)
        assertTrue(peaked >= risen)

        spectrum.ingestFft(ByteArray(256), 1_400)
        val barsLater = spectrum.barHeights().max()
        val peaksLater = spectrum.peakHeights().max()
        assertTrue(barsLater < risen)
        assertTrue(peaksLater > barsLater)
        assertTrue(peaksLater <= peaked)
    }

    @Test
    fun silenceDoesNotRaiseAPeak() {
        val spectrum = SpectrumAnalyzer()
        spectrum.ingestFft(ByteArray(256), 1_000)
        spectrum.step(2_000)
        assertEquals(0, spectrum.peakHeights().max())
        assertEquals(0, spectrum.barHeights().max())
        assertTrue(spectrum.isSettled())
    }

    @Test
    fun waveformBytesAreUnsigned() {
        val spectrum = SpectrumAnalyzer()
        val raw = ByteArray(76)
        raw[0] = 255.toByte()
        raw[1] = 0
        raw[2] = 128.toByte()
        spectrum.ingestWave(raw)
        val wave = spectrum.waveSamples()
        assertEquals(127, wave[0])
        assertEquals(-128, wave[1])
        assertEquals(0, wave[2])
    }

    @Test
    fun captureStaysOffForSessionZeroPauseBackgroundAndDenial() {
        assertFalse(VisCapturePolicy.shouldCapture(false, true, true, true, 0, true))
        assertFalse(VisCapturePolicy.shouldCapture(false, false, true, true, 49, true))
        assertFalse(VisCapturePolicy.shouldCapture(false, true, false, true, 49, true))
        assertFalse(VisCapturePolicy.shouldCapture(false, true, true, false, 49, true))
        assertFalse(VisCapturePolicy.shouldCapture(true, true, true, true, 49, true))
        assertFalse(VisCapturePolicy.shouldCapture(false, true, true, true, 49, false))
        assertTrue(VisCapturePolicy.shouldCapture(false, true, true, true, 49, true))
    }
}
