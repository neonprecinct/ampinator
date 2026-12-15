// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every skin shipped in the apk must decode and paint with the classic sprite map. */
class BundledSkinTest {
    @Test
    fun everyBundledSkinParsesAndRenders() {
        val skins = listOf(
            "phosphor.wsz" to "Ampinator",
            "phosphor-mine.wsz" to "Ampinator Mine",
            "neon-bubblegum.wsz" to "Neon Bubblegum",
            "ember.wsz" to "Ember",
            "xt-5160.wsz" to "XT 5160",
            "shortwave.wsz" to "Shortwave",
            "cyberpunk-terminal.wsz" to "Cyberpunk Terminal",
            "pocket-cassette-deck.wsz" to "Pocket Cassette Deck",
            "pixel-pet-dreams.wsz" to "Pixel Pet Dreams",
            "modular-synth-rack.wsz" to "Modular Synth Rack",
            "vaporwave-mall-kiosk.wsz" to "Vaporwave Mall Kiosk",
            "brass-bedside-receiver.wsz" to "Brass Bedside Receiver",
            "smoked-glass.wsz" to "Smoked Glass",
            "kitchen-table-radio.wsz" to "Kitchen Table Radio",
            "candy-colored-pocket.wsz" to "Candy Colored Pocket",
            "phosphor-night-bus.wsz" to "Ampinator Night Bus",
            "bayside.wsz" to "Bayside",
        )
        assertEquals(17, skins.size)
        for ((file, title) in skins) {
            val skin = SkinLoader.load(resource(file), title)
            assertTrue("$title warnings ${skin.warnings}", skin.warnings.none { it.contains("decode") || it.contains("no main") })
            assertNotNull("$title main", skin.sheet("main"))
            assertEquals("$title main width", 275, skin.sheet("main")!!.width)
            assertEquals("$title main height", 116, skin.sheet("main")!!.height)
            assertEquals(24, skin.visColors.size)
            for ((sheet, sprite) in SpriteCatalog.every()) {
                val image = skin.sheet(SpriteCatalog.sheetKey(sheet)) ?: continue
                assertTrue(
                    "$title ${sprite.name} needs ${sprite.x + sprite.w}x${sprite.y + sprite.h} but ${sheet} is ${image.width}x${image.height}",
                    sprite.x + sprite.w <= image.width && sprite.y + sprite.h <= image.height,
                )
            }
            val state = RenderState(
                status = TransportStatus.PLAYING,
                positionMs = 157_000L,
                durationMs = 228_000L,
                kbps = "192",
                khz = "44",
                channels = 2,
                title = title.uppercase(),
                volume = 80,
                eqOn = true,
                rows = listOf(PlRow("LUNAR ECHOES", "4:25", false, true)),
                totalLabel = "4:25",
            )
            val main = ArgbBuffer(275, 116)
            main.draw(FrameComposer.main(state, skin.visColors, skin.sheet("nums_ex") != null)) { skin.sheet(it) }
            assertTrue("$title main frame is blank", main.pixels.any { it != 0 && it != main.pixels[0] })
            val eq = ArgbBuffer(275, 116)
            eq.draw(FrameComposer.equalizer(state)) { skin.sheet(it) }
            assertTrue("$title eq frame is blank", eq.pixels.any { it != 0 && it != eq.pixels[0] })
            val playlist = ArgbBuffer(275, 200)
            playlist.draw(FrameComposer.composePlaylist(state, skin.playlist, 275, 200, SkinWindow.PLAYLIST, 0, true)) { skin.sheet(it) }
            assertTrue("$title playlist frame is blank", playlist.pixels.any { it != 0 && it != playlist.pixels[0] })
            if (skin.regions.polygons.isNotEmpty()) {
                assertTrue("$title region", skin.regions.polygons["normal"].orEmpty().isNotEmpty())
            }
        }
    }

    private fun resource(name: String): ByteArray =
        checkNotNull(javaClass.classLoader.getResourceAsStream("skins/$name")) { name }.readBytes()
}
