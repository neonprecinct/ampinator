// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.sin

class PluginRenderTest {
    @Test
    fun eelAssignsAndCallsSin() {
        val eel = Eel()
        eel.run("n=4; x=sin(\$PI/2); y=if(above(n, 3), 2, 0);")
        assertEquals(4.0, eel.vars["n"]!!, 0.001)
        assertEquals(1.0, eel.vars["x"]!!, 0.001)
        assertEquals(2.0, eel.vars["y"]!!, 0.001)
    }

    @Test
    fun avsPresetParsesScopeFadeAndClear() {
        val bytes = AvsPresetWriter.scopeRing()
        val preset = AvsPreset.parse(bytes, "Scope Ring")
        val list = preset.components.single() as AvsComponent.List
        assertEquals(3, list.children.size)
        assertTrue(list.children[0] is AvsComponent.Clear)
        assertTrue(list.children[1] is AvsComponent.Fade)
        assertTrue(list.children[2] is AvsComponent.Scope)
        val engine = AvsEngine()
        engine.load(bytes, "Scope Ring")
        val wave = FloatArray(64) { i -> sin(i / 4.0).toFloat() * 0.8f }
        val frame = engine.render(96, 64, wave, beat = true)
        val lit = frame.count { it and 0xFFFFFF != 0 }
        assertTrue("lit=$lit", lit > 20)
        writePng(File("build/vis-frames/avs-scope-ring.png"), 96, 64, frame)
    }

    @Test
    fun plasmaDriftWarpsThePreviousFrame() {
        val wave = FloatArray(48) { i -> sin(i / 3.0).toFloat() * 0.7f }
        val first = PlasmaDrift.render(80, 48, wave, frame = 1, previous = null)
        val second = PlasmaDrift.render(80, 48, wave, frame = 8, previous = first)
        assertTrue(first.any { it != second[first.indexOf(it)] } || !first.contentEquals(second))
        writePng(File("build/vis-frames/plasma-drift.png"), 80, 48, second)
    }

    @Test
    fun pcmDrainHandsSamplesToThePluginFeedOnce() {
        val tap = VisTap()
        val samples = FloatArray(PcmAnalyzer.FFT_SIZE) { 0.25f }
        tap.push(samples, samples.size, 1)
        val dest = FloatArray(200)
        val n = tap.drain(dest)
        assertEquals(100, n)
        assertEquals(0.25f, dest[0], 0.001f)
        assertEquals(0.25f, dest[1], 0.001f)
        var left = PcmAnalyzer.FFT_SIZE - n
        while (left > 0) left -= tap.drain(dest)
        assertEquals(0, tap.drain(dest))
    }

    @Test
    fun pcmDrainKeepsLeftAndRightApart() {
        val tap = VisTap()
        val frames = 64
        val stereo = FloatArray(frames * 2) { i -> if (i % 2 == 0) 0.5f else -0.25f }
        tap.push(stereo, frames, 2)
        val dest = FloatArray(frames * 2)
        assertEquals(frames, tap.drain(dest))
        for (i in 0 until frames) {
            assertEquals(0.5f, dest[2 * i], 0.0001f)
            assertEquals(-0.25f, dest[2 * i + 1], 0.0001f)
        }
    }

    private fun writePng(file: File, width: Int, height: Int, argb: IntArray) {
        file.parentFile?.mkdirs()
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, width, height, argb, 0, width)
        ImageIO.write(image, "png", file)
    }
}
