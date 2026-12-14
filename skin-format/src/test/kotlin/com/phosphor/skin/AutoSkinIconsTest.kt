// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AutoSkinIconsTest {
    @Test
    fun paletteReadsPleditAndVisColors() {
        val style = PlaylistStyle(
            normal = argb(0, 255, 0),
            current = argb(255, 255, 255),
            normalBg = argb(0, 0, 0),
            selectedBg = argb(0, 0, 128),
            font = "Arial",
            menuFg = argb(0, 0, 0),
            menuBg = argb(192, 192, 192),
        )
        val palette = AutoSkinPalette.from(style, listOf(Rgb(255, 40, 40)), null)
        assertEquals(style.normalBg, palette.background)
        assertEquals(style.normal, palette.normal)
        assertEquals(style.current, palette.current)
        assertEquals(Rgb(255, 40, 40).argb, palette.accent)
    }

    @Test
    fun paletteFallsBackToTheMainWindow() {
        val style = PlaylistStyle(
            normal = argb(0, 0, 0),
            current = argb(0, 0, 0),
            normalBg = argb(0, 0, 0),
            selectedBg = argb(0, 0, 0),
            font = "Arial",
            menuFg = argb(0, 0, 0),
            menuBg = argb(0, 0, 0),
        )
        val red = argb(220, 10, 10)
        val image = DecodedImage(4, 4, IntArray(16) { red })
        val palette = AutoSkinPalette.from(style, listOf(Rgb(0, 0, 0)), image)
        assertNotEquals(0, palette.accent and 0x00FF0000)
    }

    @Test
    fun iconsChangeWithTheSkinAndStayDistinct() {
        val green = AutoSkinPalette(argb(0, 0, 0), argb(0, 255, 0), argb(255, 255, 255), argb(0, 255, 80))
        val red = green.copy(normal = argb(255, 0, 0), current = argb(255, 80, 80), accent = argb(255, 0, 0), background = argb(16, 0, 0))
        val now = AutoSkinIcons.nowPlaying(green)
        val other = AutoSkinIcons.nowPlaying(red)
        assertEquals(AutoSkinIcons.SIZE * AutoSkinIcons.SIZE, now.size)
        assertFalse(now.contentEquals(other))
        assertEquals(green.normal, now[0])
        assertFalse(now.contentEquals(AutoSkinIcons.allSongs(green)))
        assertFalse(now.contentEquals(AutoSkinIcons.track(green)))
    }

    private fun argb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}
