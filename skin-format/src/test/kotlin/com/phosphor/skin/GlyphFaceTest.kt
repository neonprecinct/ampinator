// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

class GlyphFaceTest {
    @Test
    fun pixelPetShadowIsNotMenuInk() {
        val sheet = load("pixel-pet-dreams.wsz").sheet("text")!!
        val face = GlyphFace.of(sheet)
        assertFalse(face.fallback)
        // M is column 12. Local (1,0) is the drop shadow beside the left stroke.
        assertEquals(1, face.role(12 * 5, 0))
        assertEquals(2, face.role(12 * 5 + 1, 0))
        val color = 0xFF6A3FA0.toInt()
        val before = paint("M", sheet, color, shadowAsInk = true)
        val after = paint("M", sheet, color, shadowAsInk = false)
        assertEquals(color, before.pixels[0])
        assertEquals(color, before.pixels[1])
        assertEquals(color, after.pixels[0])
        assertEquals(0, after.pixels[1])
        assertTrue(ink(before, color) > ink(after, color))
    }

    @Test
    fun emberFlatRecolorMatchesTheTwoColorSheet() {
        val sheet = load("ember.wsz").sheet("text")!!
        assertFalse(GlyphFace.of(sheet).fallback)
        val color = 0xFFFFAA50.toInt()
        val word = "MODULAR SYNTH RACK"
        val before = paint(word, sheet, color, shadowAsInk = true)
        val after = paint(word, sheet, color, shadowAsInk = false)
        assertTrue(before.pixels.contentEquals(after.pixels))
        // Integer blocks: scale 7 turns one source pixel into a 7×7 square and leaves the gap.
        val scaled = ArgbBuffer(40, 48)
        scaled.paintGlyphs(sheet, "M", 0, 0, color, RectI(0, 0, 40, 48), 7, false)
        for (y in 0 until 7) {
            for (x in 0 until 7) assertEquals(color, scaled.pixels[y * 40 + x])
        }
        assertEquals(0, scaled.pixels[7])
        assertTrue(scaled.pixels.all { it == 0 || it == color })
    }

    @Test
    fun solidBlockFontFallsBackToTheCrispAlphabet() {
        val sheet = solidSheet()
        assertTrue(GlyphFace.of(sheet).fallback)
        val color = 0xFFFFAA50.toInt()
        val after = paint("M", sheet, color, shadowAsInk = false)
        // Crisp M is #...# on the top row, so the second pixel stays a gap.
        assertEquals(color, after.pixels[0])
        assertEquals(0, after.pixels[1])
        val before = paint("M", sheet, color, shadowAsInk = true)
        assertEquals(color, before.pixels[1])
    }

    @Test
    fun bundledSheetsKeepTheirOwnCore() {
        for (name in listOf(
            "ember.wsz",
            "phosphor.wsz",
            "pixel-pet-dreams.wsz",
            "modular-synth-rack.wsz",
            "pocket-cassette-deck.wsz",
            "xt-5160.wsz",
        )) {
            val sheet = load(name).sheet("text")!!
            assertFalse(name, GlyphFace.of(sheet).fallback)
        }
    }

    @Test
    fun readableColorsKeepAPassingInkAndLiftOlive() {
        val ember = load("ember.wsz").playlist
        assertEquals(ember.normal, GlyphContrast.readable(ember.normal, ember.normalBg, ember.selectedBg))
        assertEquals(ember.menuFg, GlyphContrast.readable(ember.menuFg, ember.menuBg))
        val tama = load("pixel-pet-dreams.wsz").playlist
        assertEquals(tama.normal, GlyphContrast.readable(tama.normal, tama.menuBg, tama.selectedBg))
        val olive = argb(102, 93, 30)
        val bg = argb(9, 3, 12)
        val lifted = GlyphContrast.readable(olive, bg)
        assertNotEquals(olive, lifted)
        assertTrue(GlyphContrast.ratio(lifted, bg) >= GlyphContrast.MIN_RATIO)
        val r = (lifted shr 16) and 255
        val g = (lifted shr 8) and 255
        val b = lifted and 255
        assertTrue(r in 110..170)
        assertTrue(kotlin.math.abs(r - g) < 24)
        assertTrue(b < r - 30)
        val yellow = argb(255, 232, 74)
        val menu = argb(22, 8, 31)
        assertEquals(yellow, GlyphContrast.readable(yellow, menu))
    }

    @Test
    fun playlistRowsUseTheLiftedColor() {
        val style = PlaylistStyle(
            normal = argb(102, 93, 30),
            current = argb(25, 98, 92),
            normalBg = argb(9, 3, 12),
            selectedBg = argb(20, 10, 24),
            font = "Dim",
            menuFg = argb(255, 232, 74),
            menuBg = argb(22, 8, 31),
        )
        val state = RenderState(
            rows = listOf(PlRow("NEON BUBBLEGUM", "3:58", false, true)),
            focused = SkinWindow.PLAYLIST,
        )
        val ops = FrameComposer.composePlaylist(state, style, 275, 160, SkinWindow.PLAYLIST, 0, true)
        val row = ops.filterIsInstance<DrawOp.Glyphs>().first { it.text.contains("BUBBLEGUM") }
        val lifted = GlyphContrast.readable(style.current, style.normalBg, style.selectedBg)
        assertEquals(lifted, row.color)
        assertTrue(GlyphContrast.ratio(lifted, style.normalBg) >= GlyphContrast.MIN_RATIO)
    }

    @Test
    fun phoneMenusShowTheShadowFix() {
        val dir = File("/tmp/phosphor-font-preview")
        dir.mkdirs()
        val pixelPet = load("pixel-pet-dreams.wsz")
        val ember = load("ember.wsz")
        val sampleSheet = sampleSheet(pixelPet.sheet("text")!!)
        val sample = sampleStyle()
        val skins = skinNames()
        val menu = listOf("SKINS", "EQUALIZER", "VISUALIZER", "KEEP SCREEN ON", "OPEN SOURCE LICENSES", "SETTINGS")
        data class Shot(val name: String, val sheet: DecodedImage, val style: PlaylistStyle, val title: String, val lines: List<String>)
        val shots = listOf(
            Shot("pixel-pet-skins", pixelPet.sheet("text")!!, pixelPet.playlist, "SKINS", marked(skins, "PIXEL PET DREAMS")),
            Shot("pixel-pet-menu", pixelPet.sheet("text")!!, pixelPet.playlist, "AMPINATOR", menu),
            Shot("ember-skins", ember.sheet("text")!!, ember.playlist, "SKINS", marked(skins, "EMBER")),
            Shot("ember-menu", ember.sheet("text")!!, ember.playlist, "AMPINATOR", menu),
            Shot("imported-skins", sampleSheet, sample, "SKINS", marked(skins, "IMPORTED SKIN.WSZ")),
            Shot("imported-menu", sampleSheet, sample, "AMPINATOR", menu),
        )
        for (shot in shots) {
            val before = menuBitmap(shot.sheet, shot.style, shot.title, shot.lines, shadowAsInk = true)
            val after = menuBitmap(shot.sheet, shot.style, shot.title, shot.lines, shadowAsInk = false)
            writePhone(dir, "${shot.name}-before.png", before)
            writePhone(dir, "${shot.name}-after.png", after)
            if (shot.name.startsWith("ember")) {
                assertTrue(before.pixels.contentEquals(after.pixels))
            } else {
                val inkColor = shot.style.normal
                assertTrue("${shot.name} ink", ink(before, inkColor) > ink(after, inkColor))
            }
        }
        val tracks = listOf(
            "NEON WIND ACROSS THE QUAY" to "3:58",
            "DUST WAVE" to "2:11",
            "QUIET AFTERGLOW" to "4:01",
            "WARM COLORS" to "3:46",
            "SKY HOP" to "3:42",
            "WE ROWED PAST NINE" to "4:12",
        )
        val beforeList = playlistBitmap(sampleSheet, sample, tracks, shadowAsInk = true)
        val afterList = playlistBitmap(sampleSheet, sample, tracks, shadowAsInk = false)
        // The open menu used to lay 60% black over the playlist, which turned this yellow into olive.
        writePhone(dir, "sample-playlist-before.png", beforeList, scalePlaylist = true, scrim = 0x99)
        writePhone(dir, "sample-playlist-after.png", afterList, scalePlaylist = true, scrim = 0x55)
        val yellow = sample.normal
        assertTrue(ink(beforeList, yellow) > ink(afterList, yellow))
        assertTrue(ink(afterList, yellow) > 0)
    }

    private fun paint(text: String, sheet: DecodedImage, color: Int, shadowAsInk: Boolean): ArgbBuffer {
        val buffer = ArgbBuffer(text.length * Glyphs.WIDTH + 2, Glyphs.HEIGHT + 2)
        buffer.paintGlyphs(sheet, text, 0, 0, color, RectI(0, 0, buffer.width, buffer.height), 1, shadowAsInk)
        return buffer
    }

    private fun ink(buffer: ArgbBuffer, color: Int) = buffer.pixels.count { it == color }

    private fun solidSheet(): DecodedImage {
        val width = Glyphs.WIDTH * 31
        val height = Glyphs.HEIGHT * 3
        val pixels = IntArray(width * height) { 0xFFFFFFFF.toInt() }
        pixels[0] = 0xFF010203.toInt()
        return DecodedImage(width, height, pixels)
    }

    private fun sampleSheet(source: DecodedImage): DecodedImage {
        val face = GlyphFace.of(source)
        val pixels = IntArray(source.width * source.height)
        for (y in 0 until source.height) {
            for (x in 0 until source.width) {
                pixels[y * source.width + x] = when (face.role(x, y)) {
                    1 -> argb(255, 232, 74)
                    2 -> argb(40, 20, 40)
                    else -> argb(22, 8, 31)
                }
            }
        }
        return DecodedImage(source.width, source.height, pixels)
    }

    private fun sampleStyle() = PlaylistStyle(
        normal = argb(255, 232, 74),
        current = argb(62, 244, 229),
        normalBg = argb(22, 8, 31),
        selectedBg = argb(48, 20, 64),
        font = "Sample",
        menuFg = argb(255, 232, 74),
        menuBg = argb(22, 8, 31),
    )

    private fun skinNames() = listOf(
        "AMPINATOR",
        "EMBER",
        "BRASS BEDSIDE RECEIVER",
        "CANDY COLORED POCKET",
        "CYBERPUNK TERMINAL",
        "AMPINATOR MINE",
        "NEON BUBBLEGUM",
        "KITCHEN TABLE RADIO",
        "MODULAR SYNTH RACK",
        "AMPINATOR NIGHT BUS",
        "POCKET CASSETTE DECK",
        "SHORTWAVE",
        "SMOKED GLASS",
        "PIXEL PET DREAMS",
        "VAPORWAVE MALL KIOSK",
        "XT 5160",
        "IMPORTED SKIN.WSZ",
        "ANOTHER IMPORT.WSZ",
        "THIRD IMPORT.WSZ",
        "FOURTH IMPORT.WSZ",
        "IMPORT WSZ",
        "KEEP THIS SKIN",
        "USE AMPINATOR",
        "DELETE THIS SKIN",
        "CLOSE",
    )

    private fun marked(names: List<String>, selected: String) =
        names.map { name -> (if (name == selected) "> " else "  ") + name }

    private fun menuBitmap(
        sheet: DecodedImage,
        style: PlaylistStyle,
        title: String,
        lines: List<String>,
        shadowAsInk: Boolean,
    ): ArgbBuffer {
        val density = 2.625f
        val screenW = 1080f
        val screenH = 2400f
        val margin = 8f * density
        val windowScale = screenW / 275f
        val row = maxOf(48f * density, 20f * windowScale)
        val header = maxOf(28f * density, 20f * windowScale)
        val scale = ((row * 0.42f) / Glyphs.HEIGHT).toInt().coerceAtLeast(1)
        val longest = (listOf(title) + lines).maxOf { it.length }.coerceAtLeast(8)
        val scrollable = header + lines.size * row > screenH - margin * 2
        val gutter = if (scrollable) 14f * scale else 0f
        val switchExtra = if (lines.any { it == "KEEP SCREEN ON" }) 52f * density else 0f
        val width = (longest * 5f * scale + 24f * scale + gutter + switchExtra).coerceAtMost(screenW - margin * 2)
        val height = (header + lines.size * row).coerceAtMost(screenH - margin * 2)
        val pixels = PopupPixels.paint(
            width.toInt(),
            height.toInt(),
            header.toInt(),
            row.toInt(),
            0,
            title,
            lines,
            style,
            sheet,
            null,
            -1,
            scale,
            shadowAsInk,
        )
        return ArgbBuffer(width.toInt(), height.toInt()).also { it.pixels.indices.forEach { i -> it.pixels[i] = pixels[i] } }
    }

    private fun playlistBitmap(
        sheet: DecodedImage,
        style: PlaylistStyle,
        tracks: List<Pair<String, String>>,
        shadowAsInk: Boolean,
    ): ArgbBuffer {
        val width = 275
        val height = PlGeom.TOP + tracks.size * PlGeom.ROW + PlGeom.BOTTOM
        val buffer = ArgbBuffer(width, height)
        buffer.fill(style.normalBg, 0, 0, width, height)
        tracks.forEachIndexed { index, (title, duration) ->
            val current = index == 0
            val raw = if (current) style.current else style.normal
            val color = if (shadowAsInk) raw else GlyphContrast.readable(raw, style.normalBg, style.selectedBg)
            val y = PlGeom.TOP + index * PlGeom.ROW + 3
            val label = "${index + 1}. $title"
            buffer.paintGlyphs(sheet, label, PlGeom.LEFT + 2, y, color, RectI(0, y - 3, width - 40, PlGeom.ROW), 1, shadowAsInk)
            val durX = width - 8 - duration.length * Glyphs.WIDTH
            buffer.paintGlyphs(sheet, duration, durX, y, color, RectI(durX - 2, y - 3, width - durX, PlGeom.ROW), 1, shadowAsInk)
        }
        return buffer
    }

    private fun writePhone(dir: File, name: String, buffer: ArgbBuffer, scalePlaylist: Boolean = false, scrim: Int = 0) {
        val screenW = 1080
        val screenH = 2400
        val image = BufferedImage(screenW, screenH, BufferedImage.TYPE_INT_RGB)
        val canvas = IntArray(screenW * screenH)
        val backdrop = darken(buffer.pixels.first())
        for (i in canvas.indices) canvas[i] = backdrop
        if (!scalePlaylist) {
            blit(canvas, screenW, buffer.pixels, buffer.width, buffer.height, 21, 21)
        } else {
            val destW = screenW
            val destH = buffer.height * screenW / buffer.width
            val scaled = IntArray(destW * destH)
            for (y in 0 until destH) {
                val sy = y * buffer.height / destH
                for (x in 0 until destW) {
                    val sx = x * buffer.width / destW
                    scaled[y * destW + x] = buffer.pixels[sy * buffer.width + sx]
                }
            }
            blit(canvas, screenW, scaled, destW, destH, 0, 360)
            if (scrim > 0) {
                val keep = 255 - scrim
                for (i in canvas.indices) {
                    val c = canvas[i]
                    val r = (((c shr 16) and 255) * keep + 127) / 255
                    val g = (((c shr 8) and 255) * keep + 127) / 255
                    val b = ((c and 255) * keep + 127) / 255
                    canvas[i] = argb(r, g, b)
                }
            }
        }
        image.setRGB(0, 0, screenW, screenH, canvas, 0, screenW)
        ImageIO.write(image, "png", File(dir, name))
    }

    private fun blit(dest: IntArray, destW: Int, src: IntArray, sw: Int, sh: Int, dx: Int, dy: Int) {
        for (y in 0 until sh) {
            val destY = dy + y
            if (destY !in 0 until (dest.size / destW)) continue
            for (x in 0 until sw) {
                val destX = dx + x
                if (destX !in 0 until destW) continue
                dest[destY * destW + destX] = src[y * sw + x]
            }
        }
    }

    private fun darken(color: Int): Int {
        val r = ((color shr 16) and 255) / 3
        val g = ((color shr 8) and 255) / 3
        val b = (color and 255) / 3
        return argb(r, g, b)
    }

    private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private fun load(name: String) = SkinLoader.load(
        checkNotNull(javaClass.classLoader.getResourceAsStream("skins/$name")).readBytes(),
        name.substringBefore('.'),
    )
}
