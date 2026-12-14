// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class SkinSelectionTest {
    @Test
    fun importAndListSelectionAreWhatRelaunchReads() {
        val dir = tempDir()
        val file = File(dir, "skins/selected.txt")
        val id = SkinIds.idForImportedFile(SkinIds.importedFileName("Ember.wsz"))
        SkinSelection(file).write(id)
        val relaunch = SkinIds.resolve(SkinSelection(File(dir, "skins/selected.txt")).read()) { it == id }
        assertEquals(id, relaunch)
        dir.deleteRecursively()
    }

    @Test
    fun selectedSkinSurvivesANewInstance() {
        val dir = tempDir()
        val file = File(dir, "skins/selected.txt")
        SkinSelection(file).write(SkinIds.idForImportedFile("base_2.91.wsz"))
        // Process death, reboot, and adb install -r all keep this file and reopen it.
        val again = SkinSelection(File(dir, "skins/selected.txt"))
        assertEquals("file:base_2.91.wsz", again.read())
        dir.deleteRecursively()
    }

    @Test
    fun blankFileIsTreatedAsUnset() {
        val dir = tempDir()
        val file = File(dir, "selected.txt")
        file.writeText("   \n")
        assertNull(SkinSelection(file).read())
        dir.deleteRecursively()
    }

    @Test
    fun missingOrCorruptSelectionFallsBackToPhosphor() {
        assertEquals(SkinIds.PHOSPHOR, SkinIds.resolve(null) { true })
        assertEquals(SkinIds.PHOSPHOR, SkinIds.resolve("  ") { true })
        assertEquals(SkinIds.PHOSPHOR, SkinIds.resolve("file:gone.wsz") { false })
        assertEquals(SkinIds.PHOSPHOR, SkinIds.resolve("not-a-skin") { false })
    }

    @Test
    fun availableImportedSkinAndBundledSkinsAreKept() {
        assertEquals("file:my.wsz", SkinIds.resolve("file:my.wsz") { it == "file:my.wsz" })
        assertEquals(SkinIds.EMBER, SkinIds.resolve(SkinIds.EMBER) { false })
        assertEquals(SkinIds.PHOSPHOR, SkinIds.resolve(SkinIds.PHOSPHOR) { false })
        assertEquals(SkinIds.XT, SkinIds.resolve(SkinIds.XT) { false })
        assertEquals(SkinIds.PHOSPHOR_MINE, SkinIds.resolve(SkinIds.PHOSPHOR_MINE) { false })
        assertEquals(SkinIds.NEON_BUBBLEGUM, SkinIds.resolve(SkinIds.NEON_BUBBLEGUM) { false })
        assertEquals(SkinIds.SHORTWAVE, SkinIds.resolve(SkinIds.SHORTWAVE) { false })
        assertEquals(SkinIds.PIXEL_PET, SkinIds.resolve(SkinIds.PIXEL_PET) { false })
        assertEquals(SkinIds.NIGHT_BUS, SkinIds.resolve(SkinIds.NIGHT_BUS) { false })
    }

    @Test
    fun unknownSavedSkinFallsBackToPhosphor() {
        assertEquals(SkinIds.PHOSPHOR, SkinIds.resolve("retired-skin") { false })
        assertEquals(
            SkinIds.PHOSPHOR,
            SkinIds.resolve(SkinIds.migrate("retired-skin", 0, existingInstall = true)) { false },
        )
        assertEquals(
            SkinIds.PHOSPHOR,
            SkinIds.resolve(SkinIds.migrate("retired-skin", SkinIds.GENERATION, existingInstall = true)) { false },
        )
        assertEquals(LegacyNames.DEFAULT_MILK, LegacyNames.resolveMilk("missing-preset.milk") { false })
    }

    @Test
    fun importNamesAreStableFileNames() {
        assertEquals("base_2.91.wsz", SkinIds.importedFileName("Base 2.91.wsz"))
        assertEquals("my_skin.wsz", SkinIds.importedFileName("My Skin"))
        assertEquals("skin.wsz", SkinIds.importedFileName("..."))
        assertEquals("cool.wsz", SkinIds.importedFileName("folder/Cool.WSZ"))
    }

    @Test
    fun greenInstallsBecomeMineAndLaterPhosphorSelectionsFollowTheRackArt() {
        assertEquals(SkinIds.PHOSPHOR, SkinIds.migrate(null, 0, existingInstall = false))
        assertEquals(SkinIds.PHOSPHOR, SkinIds.migrate("", 0, existingInstall = false))
        assertEquals(SkinIds.PHOSPHOR, SkinIds.migrate("phosphor", 0, existingInstall = false))
        // 1.0.23 and anything that never wrote the 1.1.1 flag.
        assertEquals(SkinIds.PHOSPHOR_MINE, SkinIds.migrate("phosphor", 0, existingInstall = true))
        assertEquals(SkinIds.PHOSPHOR_MINE, SkinIds.migrate("phosphor", 1, existingInstall = true))
        assertEquals(SkinIds.PHOSPHOR_MINE, SkinIds.migrate(null, 0, existingInstall = true))
        assertEquals("retired-skin", SkinIds.migrate("retired-skin", 0, existingInstall = true))
        assertEquals("retired-skin", SkinIds.migrate("retired-skin", 1, existingInstall = true))
        assertEquals(SkinIds.EMBER, SkinIds.migrate(SkinIds.EMBER, 0, existingInstall = true))
        assertEquals(SkinIds.MODULAR_SYNTH, SkinIds.migrate(SkinIds.MODULAR_SYNTH, 0, existingInstall = true))
        // 1.1.1 wrote generation 2 while the silver file still used id "phosphor".
        assertEquals(SkinIds.PHOSPHOR, SkinIds.migrate(SkinIds.PHOSPHOR, SkinIds.AFTER_GREEN, existingInstall = true))
        assertEquals(SkinIds.PHOSPHOR_MINE, SkinIds.migrate(SkinIds.PHOSPHOR_MINE, SkinIds.AFTER_GREEN, existingInstall = true))
        assertEquals("retired-skin", SkinIds.migrate("retired-skin", SkinIds.AFTER_GREEN, existingInstall = true))
        assertEquals(SkinIds.EMBER, SkinIds.migrate(SkinIds.EMBER, SkinIds.AFTER_GREEN, existingInstall = true))
        assertEquals(SkinIds.PHOSPHOR, SkinIds.migrate(null, SkinIds.AFTER_GREEN, existingInstall = true))
        // 1.1.2 writes generation 3 and still does not remap a saved Phosphor.
        assertEquals(SkinIds.PHOSPHOR, SkinIds.migrate(SkinIds.PHOSPHOR, SkinIds.GENERATION, existingInstall = true))
        assertEquals(SkinIds.PHOSPHOR_MINE, SkinIds.migrate(SkinIds.PHOSPHOR_MINE, SkinIds.GENERATION, existingInstall = true))
    }

    @Test
    fun olderSaveCannotOverwriteANewerSkinSelection() {
        val gate = SaveGate()
        val first = gate.issue()
        val applied = gate.issue()
        val written = mutableListOf<String>()
        if (!gate.shouldSkip(applied)) {
            written += "file:imported.wsz"
            gate.markFinished(applied)
        }
        if (!gate.shouldSkip(first)) {
            written += "phosphor"
            gate.markFinished(first)
        }
        assertEquals(listOf("file:imported.wsz"), written)
        val later = gate.issue()
        assertFalse(gate.shouldSkip(later))
        written += "ember"
        gate.markFinished(later)
        assertEquals(listOf("file:imported.wsz", "ember"), written)
    }

    private fun tempDir(): File = File("build/skin-selection-${System.nanoTime()}").apply { mkdirs() }
}
