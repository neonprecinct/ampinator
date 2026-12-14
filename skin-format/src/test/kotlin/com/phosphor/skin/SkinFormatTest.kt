// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkinFormatTest {
    @Test
    fun phosphorSkinDecodesEverySheet() {
        val skin = load("phosphor.wsz", "Ampinator")
        assertEquals(275, skin.sheet("main")!!.width)
        assertEquals(116, skin.sheet("main")!!.height)
        assertNotNull(skin.sheet("eqmain"))
        assertNotNull(skin.sheet("pledit"))
        assertNotNull(skin.sheet("text"))
        assertNotNull(skin.sheet("nums_ex"))
        assertEquals(24, skin.visColors.size)
        // The rack skin ships no region.txt. Windows stay the rectangular slots.
        assertTrue(skin.regions.polygons.isEmpty())
        assertTrue(skin.warnings.none { it.contains("no main") })
    }

    @Test
    fun pdp11SkinDecodesEveryStandardSheet() {
        val skin = load("pdp11-70.wsz", "PDP-11/70")
        assertEquals(275, skin.sheet("main")!!.width)
        assertEquals(116, skin.sheet("main")!!.height)
        assertEquals(136, skin.sheet("cbuttons")!!.width)
        assertEquals(36, skin.sheet("cbuttons")!!.height)
        assertEquals(99, skin.sheet("numbers")!!.width)
        assertEquals(13, skin.sheet("numbers")!!.height)
        assertEquals(108, skin.sheet("nums_ex")!!.width)
        assertEquals(155, skin.sheet("text")!!.width)
        assertEquals(18, skin.sheet("text")!!.height)
        assertEquals(68, skin.sheet("volume")!!.width)
        assertEquals(433, skin.sheet("volume")!!.height)
        assertEquals(275, skin.sheet("eqmain")!!.width)
        assertNotNull(skin.sheet("eq_ex"))
        assertNotNull(skin.sheet("pledit"))
        assertNotNull(skin.sheet("titlebar"))
        assertNotNull(skin.sheet("posbar"))
        assertNotNull(skin.sheet("balance"))
        assertNotNull(skin.sheet("shufrep"))
        assertNotNull(skin.sheet("monoster"))
        assertNotNull(skin.sheet("playpaus"))
        assertEquals(24, skin.visColors.size)
        assertTrue(skin.visColors[0].r < 16)
        assertTrue(skin.visColors[2].r > 200)
        assertTrue(skin.playlist.normalBg == 0xFF000000.toInt())
        assertTrue(skin.regions.polygons["normal"]!!.isNotEmpty())
        assertTrue(skin.warnings.none { it.contains("no main") })
    }

    @Test
    fun xtSkinDecodesTheBeigeCaseAndGreenPhosphor() {
        val skin = load("xt-5160.wsz", "XT 5160")
        assertEquals(275, skin.sheet("main")!!.width)
        assertEquals(116, skin.sheet("main")!!.height)
        assertEquals(136, skin.sheet("cbuttons")!!.width)
        assertEquals(155, skin.sheet("text")!!.width)
        assertEquals(18, skin.sheet("text")!!.height)
        assertEquals(90, skin.sheet("numbers")!!.width)
        assertEquals(108, skin.sheet("nums_ex")!!.width)
        assertEquals(68, skin.sheet("volume")!!.width)
        assertEquals(275, skin.sheet("eqmain")!!.width)
        assertNotNull(skin.sheet("pledit"))
        assertNotNull(skin.sheet("titlebar"))
        assertNotNull(skin.sheet("posbar"))
        assertEquals(24, skin.visColors.size)
        val glow = skin.visColors[17]
        assertTrue(glow.g > glow.r)
        assertTrue(glow.g > 180)
        assertEquals(0xFF3DFF62.toInt(), skin.playlist.normal)
        assertTrue(skin.regions.polygons["normal"]!!.isNotEmpty())
        assertTrue(skin.warnings.none { it.contains("no main") })
    }

    @Test
    fun emberUsesADifferentPalette() {
        val phosphor = load("phosphor.wsz", "Ampinator")
        val ember = load("ember.wsz", "Ember")
        assertTrue(phosphor.playlist.normal != ember.playlist.normal)
        assertEquals(136, ember.sheet("cbuttons")!!.width)
        assertEquals(275, ember.sheet("main")!!.width)
    }

    @Test
    fun nestedOddCaseSkinFindsRootlessFilesAndKeepsMissingSheetsAbsent() {
        val skin = load("nested-case.wsz", "Nested")
        assertNotNull(skin.sheet("main"))
        assertNotNull(skin.sheet("cbuttons"))
        assertNotNull(skin.sheet("text"))
        assertNull(skin.sheet("eqmain"))
        assertNull(skin.sheet("volume"))
        assertEquals(0xFFFF00AA.toInt(), skin.playlist.normal)
        assertEquals(0xFF00FFFF.toInt(), skin.playlist.current)
        assertEquals("OddFont", skin.playlist.font)
        assertEquals(9, skin.visColors.first().r)
        assertEquals(8, skin.visColors.first().g)
        assertEquals(7, skin.visColors.first().b)
    }

    @Test
    fun malformedSkinDropsZipSlipAndKeepsWhatItCan() {
        val bytes = resource("malformed.wsz")
        val read = SkinArchiveReader.read(bytes)
        assertTrue(read.warnings.any { it.contains("unsafe") })
        assertFalse(read.archive.paths.any { it.contains("..") || it.endsWith("secret.txt") })
        val skin = SkinLoader.fromArchive(read.archive, "Bad", read.warnings)
        assertNull(skin.sheet("main"))
        assertNotNull(skin.sheet("eqmain"))
        assertNotNull(skin.sheet("eq_ex"))
        assertEquals(0xFF00FF00.toInt(), skin.playlist.normal)
        assertEquals(0xFFFF00FF.toInt(), skin.playlist.current)
        assertEquals(SkinDefaults.playlist.normalBg, skin.playlist.normalBg)
        assertEquals(Rgb(1, 2, 3), skin.visColors[0])
        assertEquals(Rgb(255, 0, 0), skin.visColors[1])
        assertEquals(Rgb(10, 20, 30), skin.visColors[2])
        assertEquals(24, skin.visColors.size)
        val normal = skin.regions.polygons["normal"]
        assertEquals(1, normal!!.size)
        assertEquals(4, normal[0].size)
        val eq = skin.regions.polygons["equalizer"]!!
        assertEquals(1, eq.size)
        assertEquals(3, eq[0].size)
        assertFalse(skin.regions.polygons.containsKey("windowshade"))
    }

    @Test
    fun zipSlipAndSizeCap() {
        val bomb = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(bomb).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("../evil.bmp"))
            zip.write(byteArrayOf(1, 2, 3))
            zip.closeEntry()
            zip.putNextEntry(java.util.zip.ZipEntry("ok/main.bmp"))
            zip.write(byteArrayOf(9))
            zip.closeEntry()
        }
        val limited = SkinArchiveReader.read(bomb.toByteArray(), SkinArchiveReader.Limits(maxEntryBytes = 0))
        assertTrue(limited.archive.paths.isEmpty() || limited.warnings.isNotEmpty())
        val read = SkinArchiveReader.read(bomb.toByteArray())
        assertNull(read.archive.find("evil.bmp"))
        assertNotNull(read.archive.find("main.bmp"))
    }

    @Test
    fun pressedPlayUsesTheActiveSprite() {
        val ops = FrameComposer.main(RenderState(pressed = SkinControl.PLAY))
        val blits = ops.filterIsInstance<DrawOp.Blit>()
        assertTrue(blits.any { it.sheet == "cbuttons" && it.sx == 23 && it.sy == 18 && it.sw == 23 })
    }

    @Test
    fun missingTransportSheetFallsBackWhenTheResolverSaysSo() {
        val primary = load("nested-case.wsz", "Nested")
        val fallback = load("phosphor.wsz", "Ampinator")
        val images = SkinImages(primary, fallback)
        assertNull(primary.sheet("volume"))
        assertNotNull(images.sheet("volume"))
        val ops = FrameComposer.main(RenderState(status = TransportStatus.PLAYING, volume = 100))
        val buffer = ArgbBuffer(275, 116)
        buffer.draw(ops) { images.sheet(it) }
        assertTrue(buffer.pixels.any { it != 0 })
    }

    @Test
    fun spectrumPaintsViscolorFromTopToBottomAndAPeakCap() {
        val colors = SkinDefaults.visColors
        val full = VisualizerPixels.paint(
            VisFrame(VisMode.BARS, IntArray(19) { 16 }, IntArray(76), IntArray(19)),
            colors,
        )
        assertEquals(colors[2].argb, full[0])
        assertEquals(colors[17].argb, full[15 * 76])
        val peaked = VisualizerPixels.paint(
            VisFrame(VisMode.BARS, IntArray(19) { 8 }, IntArray(76), IntArray(19) { 12 }),
            colors,
        )
        assertEquals(colors[23].argb, peaked[(16 - 12) * 76])
        val scope = VisualizerPixels.paint(
            VisFrame(VisMode.SCOPE, IntArray(19), IntArray(76) { 0 }, IntArray(19)),
            colors,
        )
        assertEquals(colors[18].argb, scope[8 * 76])
    }

    @Test
    fun bitmapRoundTripKeepsAKnownPixel() {
        val skin = load("phosphor.wsz", "Ampinator")
        val text = skin.sheet("text")!!
        assertEquals(155, text.width)
        assertEquals(18, text.height)
        val corner = text.pixel(0, 0) and 0x00FFFFFF
        val ink = text.pixel(1, 0) and 0x00FFFFFF
        assertTrue(corner != ink)
    }

    private fun load(name: String, title: String) = SkinLoader.load(resource(name), title)

    private fun resource(name: String): ByteArray =
        checkNotNull(javaClass.classLoader.getResourceAsStream("skins/$name")) { name }.readBytes()
}
