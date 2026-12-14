// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlyphClipTest {
    @Test
    fun marqueeScrollStaysInsideTheFixedRect() {
        val text = font()
        val buffer = ArgbBuffer(MainGeom.W, MainGeom.H)
        val title = "VERY LONG XT TITLE THAT SCROLLS PAST THE MARQUEE EDGE AND MUST STAY INSIDE"
        val shift = Marquee.offsetPx(title, 6, 0)
        buffer.glyphs(
            text,
            Marquee.loopText(title),
            MainGeom.marquee.x - shift,
            MainGeom.marquee.y,
            0xFF39FF62.toInt(),
            MainGeom.marquee,
        )
        assertTrue(buffer.pixels.any { it == 0xFF39FF62.toInt() })
        for (i in buffer.pixels.indices) {
            if (buffer.pixels[i] == 0) continue
            val x = i % MainGeom.W
            val y = i / MainGeom.W
            assertTrue("ink at $x,$y", MainGeom.marquee.contains(x.toFloat(), y.toFloat()))
        }
    }

    @Test
    fun playlistRowDoesNotRunIntoTheDurationOrOutOfTheRow() {
        val text = font()
        val width = 275
        val height = 200
        val state = RenderState(
            rows = listOf(PlRow("A PLAYLIST NAME LONG ENOUGH TO REACH THE DURATION COLUMN AND BEYOND", "59:59", false, true)),
            totalLabel = "59:59",
            focused = SkinWindow.PLAYLIST,
        )
        val style = PlaylistStyle(
            normal = 0xFF39FF62.toInt(),
            current = 0xFF39FF62.toInt(),
            normalBg = 0xFF000000.toInt(),
            selectedBg = 0xFF0C3A16.toInt(),
            font = "XT",
            menuFg = 0xFF2B2B2B.toInt(),
            menuBg = 0xFFE9E4D6.toInt(),
        )
        val ops = FrameComposer.composePlaylist(state, style, width, height, SkinWindow.PLAYLIST, 0, true)
        val buffer = ArgbBuffer(width, height)
        buffer.draw(ops) { name -> if (name == "text") text else null }
        val row = PlGeom.rowRect(width, height, 0)
        val durX = row.right - 4 - "59:59".length * Glyphs.WIDTH
        var titleInk = 0
        var durationInk = 0
        for (i in buffer.pixels.indices) {
            if (buffer.pixels[i] != 0xFF39FF62.toInt()) continue
            val x = i % width
            val y = i / width
            val inRow = y >= row.y && y < row.bottom
            val inBottom = y >= height - PlGeom.BOTTOM
            assertTrue("ink at $x,$y", inRow || inBottom)
            if (!inRow) continue
            if (x < durX) titleInk++ else durationInk++
            assertTrue(x < row.right)
        }
        assertTrue(titleInk > 0)
        assertTrue(durationInk > 0)
    }

    @Test
    fun xtDisplaysCoverTheStandardTextSlots() {
        val main = loadXt().sheet("main")!!
        assertEquals(275, main.width)
        assertEquals(116, main.height)
        hole(main, MainGeom.marquee)
        hole(main, MainGeom.kbps)
        hole(main, MainGeom.khz)
        hole(main, MainGeom.visualizer)
        hole(main, MainGeom.stereo)
        hole(main, MainGeom.mono)
        hole(main, RectI(MainGeom.MINUS_X, MainGeom.DIGIT_Y, 9, 13))
        for (x in MainGeom.digitX) hole(main, RectI(x, MainGeom.DIGIT_Y, 9, 13))
        val colon = main.pixel(72, 30)
        assertTrue("colon", ((colon shr 8) and 255) > 180)
        val text = loadXt().sheet("text")!!
        assertEquals(155, text.width)
        assertEquals(18, text.height)
        assertEquals(90, loadXt().sheet("numbers")!!.width)
        assertEquals(13, loadXt().sheet("numbers")!!.height)
        assertEquals(108, loadXt().sheet("nums_ex")!!.width)
    }

    @Test
    fun lockScreenLongTitleStaysOffTheBorder() {
        val text = font()
        val border = 0xFF1F4FA0.toInt()
        val pixels = LockScreenCard.render(
            text,
            null,
            0xFFD8D0BC.toInt(),
            border,
            "A VERY LONG LOCK SCREEN TITLE THAT MUST NOT CROSS THE FRAME",
            "ARTIST NAME THAT IS ALSO LONG",
            "ALBUM",
            "59:59",
        )
        val side = LockScreenCard.SIZE
        for (i in 0 until 10) {
            for (x in 0 until side) {
                assertEquals(border, pixels[i * side + x])
                assertEquals(border, pixels[(side - 1 - i) * side + x])
            }
        }
    }

    private fun hole(image: DecodedImage, rect: RectI) {
        for (y in rect.y until rect.bottom) {
            for (x in rect.x until rect.right) {
                val pixel = image.pixel(x, y)
                val r = (pixel shr 16) and 255
                val g = (pixel shr 8) and 255
                val b = pixel and 255
                assertTrue("($x,$y) is ${r},${g},${b}", r < 40 && g < 48 && b < 40)
            }
        }
    }

    private fun font(): DecodedImage {
        val width = Glyphs.WIDTH * 31
        val height = Glyphs.HEIGHT * 3
        val pixels = IntArray(width * height) { 0xFF000001.toInt() }
        for (row in 0 until 3) {
            for (col in 0 until 31) {
                pixels[(row * Glyphs.HEIGHT + 1) * width + col * Glyphs.WIDTH + 1] = 0xFF39FF62.toInt()
            }
        }
        return DecodedImage(width, height, pixels)
    }

    private fun loadXt() = SkinLoader.load(
        checkNotNull(javaClass.classLoader.getResourceAsStream("skins/xt-5160.wsz")).readBytes(),
        "XT 5160",
    )
}
