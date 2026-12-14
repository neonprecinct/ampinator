// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class LegacyNamesTest {
    @Test
    fun unknownPresetFallsBackToTheIdlePreset() {
        assertEquals(LegacyNames.DEFAULT_MILK, LegacyNames.resolveMilk(null) { true })
        assertEquals(LegacyNames.DEFAULT_MILK, LegacyNames.resolveMilk("  ") { true })
        assertEquals(LegacyNames.DEFAULT_MILK, LegacyNames.resolveMilk("no-such-preset.milk") { false })
        assertEquals(LegacyNames.DEFAULT_MILK, LegacyNames.resolveMilk("retired-name") { false })
        assertEquals(
            "38-Neon Bubblegum.milk",
            LegacyNames.resolveMilk("38-Neon Bubblegum.milk") { it == "38-Neon Bubblegum.milk" },
        )
        assertEquals("presets", LegacyNames.pluginMode("no-such-mode"))
        assertEquals("presets", LegacyNames.pluginMode(null))
        assertEquals("morning", LegacyNames.pluginMode("morning"))
        assertEquals("scopes", LegacyNames.pluginMode("scopes"))
        assertEquals("plasma", LegacyNames.pluginMode("plasma"))
    }

    @Test
    fun importedPresetNamesStayFileNames() {
        assertEquals("00-projectM idle.milk", LegacyNames.safeMilkName("00-projectM idle.milk"))
        assertEquals("My Preset.milk", LegacyNames.safeMilkName("folder/My Preset"))
        assertEquals("preset.milk", LegacyNames.safeMilkName("..."))
    }
}
