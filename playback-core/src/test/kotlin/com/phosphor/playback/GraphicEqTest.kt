// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class GraphicEqTest {
    @Test
    fun bandCentersHitTheRequestedGainAtBothRates() {
        for (rate in intArrayOf(44100, 48000)) {
            assertCenter(rate, 12.0, 12.0)
            assertCenter(rate, -12.0, -12.0)
            assertCenter(rate, 0.0, 0.0)
        }
    }

    @Test
    fun preampRaisesAndLowersAQuietSineWithoutClippingAHotOne() {
        val up = engine(44100, preamp = 100, band = 50)
        val boosted = sineGainDb(up, 1000.0, 0.05f)
        assertTrue("preamp +12 measured $boosted", abs(boosted - 12.0) < 0.6)

        val down = engine(44100, preamp = 0, band = 50)
        val cut = sineGainDb(down, 1000.0, 0.2f)
        assertTrue("preamp -12 measured $cut", abs(cut + 12.0) < 0.6)

        val hot = engine(44100, preamp = 100, band = 50)
        val input = FloatArray(4096) { 1f }
        val output = FloatArray(input.size)
        hot.process(input, output, input.size)
        assertTrue(output.all { abs(it) <= 1.0001f })
        assertTrue(output.any { it > 0.95f })
    }

    @Test
    fun bypassCopiesSamplesAndASliderDoesNotJumpOnTheFirstBlock() {
        val eq = GraphicEqEngine(44100, 1)
        eq.setFromSliders(false, IntArray(11) { 100 })
        eq.snap()
        val input = FloatArray(128) { i -> sin(i * 0.2).toFloat() * 0.25f }
        val output = FloatArray(input.size)
        eq.process(input, output, input.size)
        for (i in input.indices) assertEquals(input[i], output[i], 0f)

        val live = GraphicEqEngine(44100, 1)
        live.setFromSliders(true, IntArray(11) { 100 })
        val quiet = FloatArray(64) { 0.2f }
        val eased = FloatArray(quiet.size)
        live.process(quiet, eased, quiet.size)
        val ratio = rms(eased, 0, eased.size) / rms(quiet, 0, quiet.size)
        assertTrue("first block jumped by ${20 * log10(ratio)} dB", ratio < 1.5)
    }

    @Test
    fun classicPresetsLoadIntoRangeAndMoveTheSliders() {
        val required = listOf(
            "Flat", "Rock", "Pop", "Jazz", "Classical", "Dance", "Full Bass", "Full Treble",
            "Laptop Speakers/Headphones", "Large Hall", "Live", "Party", "Reggae", "Ska",
            "Soft", "Soft Rock", "Techno",
        )
        for (name in required) {
            val row = EqPresets.sliders(name)
            assertTrue("missing $name", row != null)
            assertEquals(11, row!!.size)
            assertTrue(row.all { it in 0..100 })
        }
        assertTrue(EqPresets.sliders("Flat")!!.all { it == 50 })
        val rock = EqPresets.sliders("Rock")!!
        assertTrue(rock[1] > 50)
        assertTrue(rock[4] < 50)
        assertTrue(EqPresets.names.containsAll(required))
    }

    private fun assertCenter(rate: Int, gainDb: Double, expected: Double) {
        val slider = EqBandMapper.dbToSlider(gainDb)
        for (band in EqBandMapper.winampHz.indices) {
            val hz = EqBandMapper.winampHz[band]
            if (hz >= rate * 0.45) continue
            val sliders = IntArray(11) { 50 }
            sliders[band + 1] = slider
            val eq = engine(rate, preamp = 50, band = 50, sliders = sliders)
            val response = eq.responseDb(hz)
            assertTrue("$rate Hz band $hz at $gainDb measured $response", abs(response - expected) < 0.5)
        }
        val preampOnly = engine(rate, preamp = slider, band = 50)
        val preamp = preampOnly.responseDb(1000.0)
        if (gainDb == 0.0) {
            assertTrue("$rate preamp flat measured $preamp", abs(preamp) < 0.5)
        }
    }

    private fun engine(rate: Int, preamp: Int, band: Int, sliders: IntArray? = null): GraphicEqEngine {
        val eq = GraphicEqEngine(rate, 1)
        val row = sliders ?: IntArray(11) { if (it == 0) preamp else band }
        eq.setFromSliders(true, row)
        eq.snap()
        return eq
    }

    private fun sineGainDb(eq: GraphicEqEngine, hz: Double, amplitude: Float): Double {
        val rate = 44100
        val frames = rate
        val input = FloatArray(frames) { i -> (amplitude * sin(2.0 * PI * hz * i / rate)).toFloat() }
        val output = FloatArray(frames)
        eq.process(input, output, frames)
        val start = rate / 5
        val inRms = rms(input, start, frames)
        val outRms = rms(output, start, frames)
        return 20.0 * log10(outRms / inRms)
    }

    private fun rms(samples: FloatArray, from: Int, until: Int): Double {
        var sum = 0.0
        var n = 0
        for (i in from until until) {
            sum += samples[i] * samples[i]
            n++
        }
        return sqrt(sum / n.coerceAtLeast(1))
    }
}
