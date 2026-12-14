// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LockScreenCardTest {
    @Test
    fun renderUsesTheBitmapFontAndLeavesTheSheetsAlone() {
        val text = fontSheet()
        val digits = digitSheet()
        val textBefore = text.argb.copyOf()
        val digitsBefore = digits.argb.copyOf()
        val pixels = LockScreenCard.render(
            text = text,
            digits = digits,
            background = 0xFF101010.toInt(),
            border = 0xFF50FFA0.toInt(),
            title = "A",
            artist = "",
            album = "",
            duration = "1:02",
        )
        assertTrue(textBefore.contentEquals(text.argb))
        assertTrue(digitsBefore.contentEquals(digits.argb))
        assertEquals(LockScreenCard.SIZE * LockScreenCard.SIZE, pixels.size)
        assertTrue(pixels.any { it == 0xFFFFFFFF.toInt() })
        assertTrue(pixels.any { it == 0xFFFF3366.toInt() })
        assertEquals(0xFF101010.toInt(), LockScreenCard.backgroundOf(null, 0xFF101010.toInt()))
    }

    private fun fontSheet(): DecodedImage {
        val width = Glyphs.WIDTH * 31
        val height = Glyphs.HEIGHT * 3
        val pixels = IntArray(width * height) { 0xFF000000.toInt() }
        val image = DecodedImage(width, height, pixels)
        // 'A' is cell (0, 0). Pixel (0, 0) stays the chroma key; (1, 1) is ink.
        pixels[1 * width + 1] = 0xFFFFFFFF.toInt()
        return image
    }

    private fun digitSheet(): DecodedImage {
        val width = 9 * 10
        val height = 13
        val pixels = IntArray(width * height) { 0xFF000000.toInt() }
        pixels[1] = 0xFFFF3366.toInt()
        return DecodedImage(width, height, pixels)
    }
}
