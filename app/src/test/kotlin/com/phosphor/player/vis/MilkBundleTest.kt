// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.vis

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The shipped preset set is the idle preset plus the original Ampinator presets. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MilkBundleTest {
    @Test
    fun bundledPresetsParseAndDoNotFadeToBlack() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val names = context.assets.list("presets/milk")?.sorted().orEmpty()
        assertEquals(
            listOf(
                "00-projectM idle.milk",
                "34-Ampinator Tunnel.milk",
                "35-Liquid Aurora.milk",
                "36-Fractal Bloom.milk",
                "37-Cosmic Oscilloscope.milk",
                "38-Neon Bubblegum.milk",
                "39-Tick-Tock Glow.milk",
                "40-Pastel Sparkle.milk",
            ),
            names,
        )
        val bodies = HashSet<String>()
        for (name in names) {
            val text = context.assets.open("presets/milk/$name").bufferedReader().use { it.readText() }
            assertTrue(name, text.contains("[preset00]"))
            assertFalse(name, name.contains("transition to black", ignoreCase = true))
            assertFalse(name, text.contains("transition to black", ignoreCase = true))
            assertFalse(name, text.contains("eyes that will not see", ignoreCase = true))
            assertFalse(name, text.contains("\u0000"))
            assertTrue("duplicate preset $name", bodies.add(text))
            assertFalse(name, name.contains("Winamp", ignoreCase = true))
        }
        val idle = context.assets.open("presets/milk/00-projectM idle.milk").bufferedReader().use { it.readText() }
        assertTrue(idle.contains("idlem"))
        assertTrue(idle.contains("idleheadphones"))
        val textures = context.assets.list("presets/textures")
        assertTrue(textures == null || textures.isEmpty())
    }
}
