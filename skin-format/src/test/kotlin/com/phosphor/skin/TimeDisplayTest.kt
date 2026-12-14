// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Winamp draws each time digit as a 9×13 cell. The four cells land at
 * x = 48, 60, 78, 90 and y = 26. The minus cell, only present on nums_ex,
 * lands at x = 36. Stereo is the 29×12 sprite at (212, 41); mono is 27×12
 * at (239, 41). The lit row is the top of monoster.bmp.
 */
class TimeDisplayTest {
    @Test
    fun elapsedDigitsCropNineByThirteenCellsAtTheWinampSlots() {
        val ops = FrameComposer.main(clock(59 * 60_000L + 59_000L, 60 * 60_000L, remaining = false), numbersEx = true)
        val digits = blits(ops, "nums_ex").filter { it.sx < 90 }
        assertEquals(listOf(48, 60, 78, 90), digits.map { it.dx })
        assertEquals(listOf(45, 81, 45, 81), digits.map { it.sx })
        digits.forEach {
            assertEquals(0, it.sy)
            assertEquals(9, it.sw)
            assertEquals(13, it.sh)
            assertEquals(MainGeom.DIGIT_Y, it.dy)
        }
        assertTrue(blits(ops, "nums_ex").none { it.sx == 99 })
    }

    @Test
    fun remainingMinusSitsAt36AndNumbersBmpIsTheFallback() {
        val remaining = FrameComposer.main(clock(0, 12 * 60_000L + 34_000L, remaining = true), numbersEx = true)
        val minus = blits(remaining, "nums_ex").first { it.sx == 99 }
        assertEquals(MainGeom.MINUS_X, minus.dx)
        assertEquals(MainGeom.DIGIT_Y, minus.dy)
        assertEquals(9, minus.sw)
        assertEquals(13, minus.sh)
        val digits = blits(remaining, "nums_ex").filter { it.sx < 90 }
        assertEquals(listOf(9, 18, 27, 36), digits.map { it.sx })
        assertEquals(listOf(48, 60, 78, 90), digits.map { it.dx })

        val fallback = FrameComposer.main(clock(0, 12 * 60_000L + 34_000L, remaining = true), numbersEx = false)
        assertTrue(blits(fallback, "nums_ex").isEmpty())
        val plain = blits(fallback, "numbers")
        assertEquals(listOf(48, 60, 78, 90), plain.map { it.dx })
        assertEquals(listOf(9, 18, 27, 36), plain.map { it.sx })
        plain.forEach {
            assertEquals(9, it.sw)
            assertEquals(13, it.sh)
        }
    }

    @Test
    fun stereoActiveUsesTheTopRowAt212AndMonoTheIdleRowAt239() {
        val ops = FrameComposer.main(clock(59 * 60_000L + 59_000L, 60 * 60_000L, remaining = false), numbersEx = true)
        val stereo = blits(ops, "monoster").first { it.sw == 29 }
        val mono = blits(ops, "monoster").first { it.sw == 27 }
        assertEquals(212, stereo.dx)
        assertEquals(41, stereo.dy)
        assertEquals(0, stereo.sx)
        assertEquals(0, stereo.sy)
        assertEquals(12, stereo.sh)
        assertEquals(239, mono.dx)
        assertEquals(41, mono.dy)
        assertEquals(29, mono.sx)
        assertEquals(12, mono.sy)
        assertEquals(12, mono.sh)
        assertTrue(ops.indexOf(stereo) < ops.indexOf(mono))
    }

    @Test
    fun marqueeClipDoesNotEatTheDigitCells() {
        val numbers = cellSheet(90, 10)
        val text = DecodedImage(155, 18, IntArray(155 * 18) { 0xFFFF00FF.toInt() }.also { it[0] = 0xFF000001.toInt() })
        val state = RenderState(
            status = TransportStatus.PLAYING,
            positionMs = 59 * 60_000L + 59_000L,
            durationMs = 60 * 60_000L,
            title = "A".repeat(80),
            marqueePx = 80,
            channels = 2,
        )
        val ops = FrameComposer.main(state, numbersEx = false)
        val buffer = ArgbBuffer(MainGeom.W, MainGeom.H)
        buffer.draw(ops) { name ->
            when (name) {
                "numbers" -> numbers
                "text" -> text
                else -> null
            }
        }
        assertEquals(marker(5), buffer.pixels[markerIndex(48)])
        assertEquals(marker(9), buffer.pixels[markerIndex(60)])
        assertEquals(marker(5), buffer.pixels[markerIndex(78)])
        assertEquals(marker(9), buffer.pixels[markerIndex(90)])
        for (i in buffer.pixels.indices) {
            if (buffer.pixels[i] != 0xFFFF00FF.toInt()) continue
            val x = i % MainGeom.W
            val y = i / MainGeom.W
            assertTrue("marquee ink at $x,$y", MainGeom.marquee.contains(x.toFloat(), y.toFloat()))
        }
    }

    @Test
    fun phosphorEmberAndXtClocksStayBrightInsideTheDigitCells() {
        listOf(
            "phosphor.wsz" to "Ampinator",
            "phosphor-mine.wsz" to "Ampinator Mine",
            "neon-bubblegum.wsz" to "Neon Bubblegum",
            "ember.wsz" to "Ember",
            "xt-5160.wsz" to "XT 5160",
        ).forEach { (file, title) ->
            val skin = load(file, title)
            val images = SkinImages(skin, skin)
            val elapsed = paint(skin, images, clock(59 * 60_000L + 59_000L, 60 * 60_000L, remaining = false))
            for (x in MainGeom.digitX) {
                assertTrue("$title digit $x", bright(elapsed, x, MainGeom.DIGIT_Y, 9, 13) >= 8)
            }
            assertTrue("$title stereo", differs(elapsed, skin.sheet("main")!!, MainGeom.stereo) > 8)
            val remaining = paint(skin, images, clock(0, 12 * 60_000L + 34_000L, remaining = true))
            for (x in MainGeom.digitX) {
                assertTrue("$title remaining $x", bright(remaining, x, MainGeom.DIGIT_Y, 9, 13) >= 8)
            }
            if (skin.sheet("nums_ex") != null) {
                // Ampinator's minus is a one-pixel amber stroke, so only its core clears 160.
                val minus = if (file == "phosphor.wsz") 4 else 8
                assertTrue("$title minus", bright(remaining, MainGeom.MINUS_X, MainGeom.DIGIT_Y, 9, 13) >= minus)
            }
        }
    }

    @Test
    fun xtDigitsContrastWithTheBayAndTheIndicatorsSitInsideIt() {
        val skin = load("xt-5160.wsz", "XT 5160")
        val main = skin.sheet("main")!!
        val frame = paint(skin, SkinImages(skin, skin), clock(59 * 60_000L + 59_000L, 60 * 60_000L, remaining = false))
        for (x in MainGeom.digitX) {
            assertTrue("ink $x", phosphor(frame, x, MainGeom.DIGIT_Y, 9, 13) >= 20)
            assertTrue("ground $x", dark(frame, x, MainGeom.DIGIT_Y, 9, 13) >= 20)
        }
        assertTrue(phosphor(frame, MainGeom.stereo.x, MainGeom.stereo.y, MainGeom.stereo.w, MainGeom.stereo.h) >= 8)
        assertTrue(phosphor(frame, MainGeom.kbps.x, MainGeom.kbps.y, MainGeom.kbps.w, MainGeom.kbps.h) >= 4)
        assertTrue(beige(main.pixel(110, 45)))
        assertTrue(beige(main.pixel(266, 45)))
        assertTrue(darkPixel(main.pixel(212, 45)))
        assertTrue(darkPixel(main.pixel(265, 45)))
        val nums = skin.sheet("nums_ex")!!
        assertEquals(108, nums.width)
        assertEquals(13, nums.height)
        assertTrue(phosphor(nums.argb, 0, 0, 9, 13, 108) >= 20)
        assertTrue(dark(nums.argb, 90, 0, 9, 13, 108) >= 100)
        assertTrue(phosphor(nums.argb, 99, 0, 9, 13, 108) >= 8)
    }

    private fun paint(skin: LoadedSkin, images: SkinImages, state: RenderState): IntArray {
        val ops = FrameComposer.main(state, skin.visColors, skin.sheet("nums_ex") != null)
        val buffer = ArgbBuffer(MainGeom.W, MainGeom.H)
        buffer.draw(ops) { images.sheet(it) }
        return buffer.pixels
    }

    private fun clock(positionMs: Long, durationMs: Long, remaining: Boolean) = RenderState(
        status = TransportStatus.PLAYING,
        positionMs = positionMs,
        durationMs = durationMs,
        remaining = remaining,
        title = "VERY LONG XT TITLE THAT SCROLLS PAST THE MARQUEE EDGE",
        kbps = "320",
        khz = "44",
        channels = 2,
    )

    private fun blits(ops: List<DrawOp>, sheet: String) =
        ops.filterIsInstance<DrawOp.Blit>().filter { it.sheet == sheet }

    private fun cellSheet(width: Int, cells: Int): DecodedImage {
        val pixels = IntArray(width * 13)
        for (y in 0 until 13) {
            for (x in 0 until width) {
                val cell = x / 9
                val mark = x % 9 == 4 && y == 6 && cell < cells
                val tone = (cell + 1) * 0x11
                pixels[y * width + x] = if (mark) {
                    (0xFF shl 24) or (tone shl 16) or (tone shl 8) or tone
                } else {
                    0xFF010101.toInt()
                }
            }
        }
        return DecodedImage(width, 13, pixels)
    }

    private fun marker(cell: Int): Int {
        val tone = (cell + 1) * 0x11
        return (0xFF shl 24) or (tone shl 16) or (tone shl 8) or tone
    }

    private fun markerIndex(dx: Int): Int {
        val x = dx + 4
        val y = MainGeom.DIGIT_Y + 6
        return y * MainGeom.W + x
    }

    private fun bright(pixels: IntArray, x: Int, y: Int, w: Int, h: Int): Int {
        var n = 0
        for (yy in y until y + h) {
            for (xx in x until x + w) {
                val p = pixels[yy * MainGeom.W + xx]
                val r = (p shr 16) and 255
                val g = (p shr 8) and 255
                val b = p and 255
                if (maxOf(r, g, b) > 160) n++
            }
        }
        return n
    }

    private fun phosphor(pixels: IntArray, x: Int, y: Int, w: Int, h: Int, stride: Int = MainGeom.W): Int {
        var n = 0
        for (yy in y until y + h) {
            for (xx in x until x + w) {
                if (green(pixels[yy * stride + xx])) n++
            }
        }
        return n
    }

    private fun dark(pixels: IntArray, x: Int, y: Int, w: Int, h: Int, stride: Int = MainGeom.W): Int {
        var n = 0
        for (yy in y until y + h) {
            for (xx in x until x + w) {
                if (darkPixel(pixels[yy * stride + xx])) n++
            }
        }
        return n
    }

    private fun differs(frame: IntArray, main: DecodedImage, rect: RectI): Int {
        var n = 0
        for (y in rect.y until rect.bottom) {
            for (x in rect.x until rect.right) {
                if (frame[y * MainGeom.W + x] != main.pixel(x, y)) n++
            }
        }
        return n
    }

    private fun green(pixel: Int): Boolean {
        val r = (pixel shr 16) and 255
        val g = (pixel shr 8) and 255
        return g > 180 && g > r + 40
    }

    private fun darkPixel(pixel: Int): Boolean {
        val r = (pixel shr 16) and 255
        val g = (pixel shr 8) and 255
        val b = pixel and 255
        return r < 40 && g < 48 && b < 40
    }

    private fun beige(pixel: Int): Boolean {
        val r = (pixel shr 16) and 255
        val g = (pixel shr 8) and 255
        return r > 140 && r + 8 >= g
    }

    private fun load(name: String, title: String) = SkinLoader.load(
        checkNotNull(javaClass.classLoader.getResourceAsStream("skins/$name")).readBytes(),
        title,
    )
}
