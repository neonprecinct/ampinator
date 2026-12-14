// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Winamp blits cbuttons and posbar opaquely. A magenta key pixel is drawn as
 * solid #FF00FF on the phone, so none of the bundled skins may contain one.
 */
class NoMagentaTest {
    @Test
    fun bundledSkinsHaveNoMagentaInTheirSprites() {
        listOf(
            "phosphor.wsz" to "Ampinator",
            "phosphor-mine.wsz" to "Ampinator Mine",
            "neon-bubblegum.wsz" to "Neon Bubblegum",
            "ember.wsz" to "Ember",
            "xt-5160.wsz" to "XT 5160",
        ).forEach { (file, title) ->
            val skin = SkinLoader.load(resource(file), title)
            for (name in listOf("cbuttons", "posbar", "main", "titlebar", "playpaus", "monoster", "volume", "balance", "shufrep", "eqmain", "pledit", "text", "numbers", "nums_ex")) {
                val sheet = skin.sheet(name) ?: continue
                var hits = 0
                for (pixel in sheet.argb) {
                    if (isMagenta(pixel)) hits++
                }
                assertEquals("$title $name", 0, hits)
            }
        }
    }

    @Test
    fun phosphorFaceHasNoMagentaAndNoGreen() {
        val skin = SkinLoader.load(resource("phosphor.wsz"), "Ampinator")
        val state = RenderState(
            status = TransportStatus.PLAYING,
            positionMs = 55_000L,
            durationMs = 60_000L,
            kbps = "48",
            khz = "44",
            channels = 2,
            title = "SIDE A",
        )
        val buffer = ArgbBuffer(MainGeom.W, MainGeom.H)
        buffer.draw(FrameComposer.main(state, skin.visColors, true)) { skin.sheet(it) }
        var magenta = 0
        var green = 0
        for (pixel in buffer.pixels) {
            if (isMagenta(pixel)) magenta++
            val r = (pixel shr 16) and 255
            val g = (pixel shr 8) and 255
            val b = pixel and 255
            if (g > r + 15 && g > b + 15 && g > 40) green++
        }
        assertEquals(0, magenta)
        assertEquals(0, green)
        val corner = buffer.pixels[88 * MainGeom.W + 16]
        assertTrue(!isMagenta(corner))
    }

    private fun isMagenta(pixel: Int): Boolean {
        val r = (pixel shr 16) and 255
        val g = (pixel shr 8) and 255
        val b = pixel and 255
        return r >= 220 && b >= 220 && g <= 40
    }

    private fun resource(name: String) =
        checkNotNull(javaClass.classLoader.getResourceAsStream("skins/$name")).readBytes()
}
