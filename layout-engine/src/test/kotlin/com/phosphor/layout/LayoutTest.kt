// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.layout

import com.phosphor.skin.FrameComposer
import com.phosphor.skin.LockScreenCard
import com.phosphor.skin.MainGeom
import com.phosphor.skin.PlRow
import com.phosphor.skin.RenderState
import com.phosphor.skin.SkinControl
import com.phosphor.skin.PopupPixels
import com.phosphor.skin.SkinImages
import com.phosphor.skin.SkinLoader
import com.phosphor.skin.SkinWindow
import com.phosphor.skin.TransportStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs

class LayoutTest {
    @Test
    fun portraitFitsWidthAndStacksPlaylistUnderTheEqualizer() {
        val layout = LayoutEngine.layout(LayoutRequest(viewportWidth = 550, viewportHeight = 1000, landscape = false))
        assertEquals(2f, layout.scale)
        assertEquals(listOf(SkinWindow.MAIN, SkinWindow.EQUALIZER, SkinWindow.PLAYLIST), layout.windows.map { it.id })
        val main = layout.windows[0]
        val eq = layout.windows[1]
        val pl = layout.windows[2]
        assertEquals(0f, main.screenY)
        assertEquals(232f, eq.screenY)
        assertEquals(464f, pl.screenY)
        assertEquals(275, pl.skinW)
        assertEquals(268, pl.skinH)
        assertEquals(1000, layout.contentHeight)
        assertTrue(layout.windows.all { it.scale == layout.scale })
    }

    @Test
    fun integerScaleSnapsDownAndStillStacks() {
        val layout = LayoutEngine.layout(
            LayoutRequest(viewportWidth = 600, viewportHeight = 900, landscape = false, scaleMode = ScaleMode.INTEGER),
        )
        assertEquals(2f, layout.scale)
        assertTrue(layout.windows.all { abs(it.screenW / it.skinW - 2f) < 0.01f })
    }

    @Test
    fun shortPortraitScrollsInsteadOfCropping() {
        val layout = LayoutEngine.layout(LayoutRequest(viewportWidth = 275, viewportHeight = 200, landscape = false))
        assertEquals(1f, layout.scale)
        assertTrue(layout.contentHeight > 200)
        assertTrue(layout.windows.last().skinH >= com.phosphor.skin.PlGeom.MIN_H)
    }

    @Test
    fun landscapePutsTheVisualizerOnTheRightAtTheSameScale() {
        val layout = LayoutEngine.layout(
            LayoutRequest(viewportWidth = 1100, viewportHeight = 722, landscape = true),
        )
        assertEquals(2f, layout.scale)
        assertEquals(SkinWindow.LIBRARY, layout.windows.last().id)
        val left = layout.windows.dropLast(1)
        val right = layout.windows.last()
        assertTrue(left.all { it.screenX == 0f })
        assertEquals(550f, right.screenX)
        assertTrue(left.all { it.scale == right.scale })
        assertTrue(right.skinW >= 275)
        assertTrue(right.skinH > left.last().skinH)
        assertTrue(layout.hotspots.any { it.window == SkinWindow.LIBRARY && it.control == SkinControl.VISUALIZER })
        assertTrue(layout.hotspots.none { it.window == SkinWindow.LIBRARY && it.control == SkinControl.PL_TRACK })
    }

    @Test
    fun aRightwardSwipeOpensTheVisualizerAndALeftwardSwipeClosesIt() {
        assertTrue(VisPaneMotion.settle(open = false, dx = 200f, dy = 10f, width = 300f, slop = 24f))
        assertFalse(VisPaneMotion.settle(open = true, dx = -200f, dy = 8f, width = 300f, slop = 24f))
        assertFalse(VisPaneMotion.settle(open = false, dx = 12f, dy = 4f, width = 300f, slop = 24f))
        assertFalse(VisPaneMotion.settle(open = false, dx = 40f, dy = 180f, width = 300f, slop = 24f))
        assertTrue(VisPaneMotion.settle(open = true, dx = 30f, dy = 200f, width = 300f, slop = 24f))
    }

    @Test
    fun emptyRightPanelStillUsesThePleditFrameSlot() {
        val layout = LayoutEngine.layout(
            LayoutRequest(
                viewportWidth = 1100,
                viewportHeight = 722,
                landscape = true,
                rightPanel = RightPanelContent.EMPTY_FRAME,
                trackCount = 8,
            ),
        )
        val rightTracks = layout.hotspots.filter { it.window == SkinWindow.LIBRARY && it.control == SkinControl.PL_TRACK }
        assertTrue(rightTracks.isEmpty())
        assertTrue(layout.hotspots.any { it.window == SkinWindow.LIBRARY && it.control == SkinControl.PL_ADD })
    }

    @Test
    fun playButtonHitStaysOnThePlaySlotAtFractionalScale() {
        val width = 963
        val layout = LayoutEngine.layout(LayoutRequest(viewportWidth = width, viewportHeight = 1800, landscape = false))
        val play = layout.hotspots.first { it.control == SkinControl.PLAY }
        val hit = HitTester.hit(layout, play.centerX, play.centerY)
        assertEquals(SkinControl.PLAY, hit!!.control)
        val stop = layout.hotspots.first { it.control == SkinControl.STOP && it.window == SkinWindow.MAIN }
        assertEquals(SkinControl.STOP, HitTester.hit(layout, stop.centerX, stop.centerY)!!.control)
        val justOutside = HitTester.hit(layout, play.screenLeft - 2f, play.centerY)
        assertTrue(justOutside?.control != SkinControl.PLAY)
    }

    @Test
    fun playlistRowHitsFollowScroll() {
        val layout = LayoutEngine.layout(
            LayoutRequest(
                viewportWidth = 550,
                viewportHeight = 1000,
                landscape = false,
                trackCount = 40,
                scrollLeft = 3,
            ),
        )
        val rows = layout.hotspots.filter { it.window == SkinWindow.PLAYLIST && it.control == SkinControl.PL_TRACK }
        assertTrue(rows.isNotEmpty())
        assertEquals(3, rows.first().extra)
        val first = rows.first()
        assertEquals(3, HitTester.hit(layout, first.centerX, first.centerY)!!.extra)
    }

    @Test
    fun scrollingClampsAndDragDistanceMapsToRows() {
        assertEquals(0, PlaylistScroll.clamp(-4, 10, 30))
        assertEquals(20, PlaylistScroll.clamp(100, 10, 30))
        assertEquals(7, PlaylistScroll.scrollBy(5, 2, 10, 30))
        assertEquals(2, PlaylistScroll.rowsForPixels(13f * 2f * 2f, 2f))
        assertEquals(-1, PlaylistScroll.rowsForPixels(-13f * 2f, 2f))
        // A fraction of a row is not a row in either direction. floor(-0.5) is -1, which
        // made upward drags jump a row on every short sample.
        assertEquals(0, PlaylistScroll.rowsForPixels(13f, 2f))
        assertEquals(0, PlaylistScroll.rowsForPixels(-13f, 2f))
        assertEquals(1, PlaylistScroll.rowsForPixels(13f * 2f + 1f, 2f))
        assertEquals(-1, PlaylistScroll.rowsForPixels(-13f * 2f - 1f, 2f))
        assertEquals(0, PlaylistScroll.rowsForPixels(-1f, 2f))
        assertEquals(0, PlaylistScroll.rowsForPixels(1f, 2f))
    }

    @Test
    fun expandedTargetsKeepSpriteCentersAndSplitNeighborGaps() {
        val minTouch = 48f * 3f
        for (width in listOf(275, 550, 963, 1080)) {
            val layout = LayoutEngine.layout(
                LayoutRequest(
                    viewportWidth = width,
                    viewportHeight = 2400,
                    landscape = false,
                    minTouchPx = minTouch,
                    trackCount = 12,
                ),
            )
            val menu = spot(layout, SkinControl.MENU, SkinWindow.MAIN)
            assertEquals(SkinControl.MENU, HitTester.hit(layout, menu.centerX, menu.centerY)!!.control)

            val close = spot(layout, SkinControl.CLOSE, SkinWindow.MAIN)
            val shade = spot(layout, SkinControl.SHADE, SkinWindow.MAIN)
            assertEquals(SkinControl.CLOSE, HitTester.hit(layout, close.centerX, close.centerY)!!.control)
            assertEquals(SkinControl.SHADE, HitTester.hit(layout, shade.centerX, shade.centerY)!!.control)
            assertTrue(close.touchBottom - close.touchTop >= minTouch - 0.5f)
            assertEquals(SkinControl.CLOSE, HitTester.hit(layout, mix(shade.centerX, close.centerX, 0.7f), close.centerY)!!.control)
            assertEquals(SkinControl.SHADE, HitTester.hit(layout, mix(shade.centerX, close.centerX, 0.3f), shade.centerY)!!.control)

            val on = spot(layout, SkinControl.EQ_ON, SkinWindow.EQUALIZER)
            val auto = spot(layout, SkinControl.EQ_AUTO, SkinWindow.EQUALIZER)
            assertEquals(SkinControl.EQ_ON, HitTester.hit(layout, on.centerX, on.centerY)!!.control)
            assertEquals(SkinControl.EQ_AUTO, HitTester.hit(layout, auto.centerX, auto.centerY)!!.control)
            assertEquals(SkinControl.EQ_ON, HitTester.hit(layout, mix(on.centerX, auto.centerX, 0.25f), on.centerY)!!.control)
            assertEquals(SkinControl.EQ_AUTO, HitTester.hit(layout, mix(on.centerX, auto.centerX, 0.75f), auto.centerY)!!.control)
            assertTrue(on.touchBottom - on.touchTop >= minTouch - 0.5f)

            val add = spot(layout, SkinControl.PL_ADD, SkinWindow.PLAYLIST)
            val rem = spot(layout, SkinControl.PL_REM, SkinWindow.PLAYLIST)
            assertEquals(SkinControl.PL_ADD, HitTester.hit(layout, add.centerX, add.centerY)!!.control)
            assertEquals(SkinControl.PL_REM, HitTester.hit(layout, rem.centerX, rem.centerY)!!.control)
            assertEquals(SkinControl.PL_ADD, HitTester.hit(layout, mix(add.centerX, rem.centerX, 0.25f), add.centerY)!!.control)
            assertEquals(SkinControl.PL_REM, HitTester.hit(layout, mix(add.centerX, rem.centerX, 0.75f), rem.centerY)!!.control)

            val seek = spot(layout, SkinControl.SEEK, SkinWindow.MAIN)
            assertEquals(SkinControl.SEEK, HitTester.hit(layout, seek.centerX, seek.centerY)!!.control)
            assertTrue(seek.touchBottom - seek.touchTop >= minTouch * 1.5f - 1f)
            val pastEnd = seek.screenLeft - minTouch * 0.15f
            assertEquals(SkinControl.SEEK, HitTester.hit(layout, pastEnd, seek.centerY)!!.control)

            val shuffle = spot(layout, SkinControl.SHUFFLE, SkinWindow.MAIN)
            val repeat = spot(layout, SkinControl.REPEAT, SkinWindow.MAIN)
            assertEquals(SkinControl.SHUFFLE, HitTester.hit(layout, shuffle.centerX, shuffle.centerY)!!.control)
            assertEquals(SkinControl.REPEAT, HitTester.hit(layout, repeat.centerX, repeat.centerY)!!.control)
            assertEquals(SkinControl.SHUFFLE, HitTester.hit(layout, mix(shuffle.centerX, repeat.centerX, 0.25f), shuffle.centerY)!!.control)
            assertEquals(SkinControl.REPEAT, HitTester.hit(layout, mix(shuffle.centerX, repeat.centerX, 0.75f), repeat.centerY)!!.control)
        }
    }

    @Test
    fun previewsOfTwoSkinsInBothOrientations() {
        val phosphor = skin("phosphor.wsz", "Ampinator")
        val ember = skin("ember.wsz", "Ember")
        val state = demoState()
        val dir = File("build/previews").apply { mkdirs() }
        render(phosphor, state, LayoutRequest(550, 1000, false), File(dir, "phosphor-portrait.png"))
        render(phosphor, state, LayoutRequest(1100, 722, true), File(dir, "phosphor-landscape.png"))
        render(ember, state, LayoutRequest(550, 1000, false), File(dir, "ember-portrait.png"))
        render(ember, state, LayoutRequest(1100, 722, true), File(dir, "ember-landscape.png"))
        renderMenu(phosphor, state, LayoutRequest(550, 1000, false), File(dir, "phosphor-portrait-menu.png"))
        renderMenu(phosphor, state, LayoutRequest(1100, 722, true), File(dir, "phosphor-landscape-menu.png"))
        renderMenu(ember, state, LayoutRequest(550, 1000, false), File(dir, "ember-portrait-menu.png"))
        renderMenu(ember, state, LayoutRequest(1100, 722, true), File(dir, "ember-landscape-menu.png"))
        assertTrue(File(dir, "phosphor-portrait.png").length() > 1000)
        assertTrue(File(dir, "ember-landscape.png").length() > 1000)
        assertTrue(File(dir, "phosphor-portrait-menu.png").length() > 1000)
        assertTrue(File(dir, "ember-landscape-menu.png").length() > 1000)
        val panel = skin("pdp11-70.wsz", "PDP-11/70")
        render(panel, state, LayoutRequest(550, 1000, false), File(dir, "pdp11-portrait.png"))
        render(panel, state, LayoutRequest(1100, 722, true), File(dir, "pdp11-landscape.png"))
        assertTrue(File(dir, "pdp11-portrait.png").length() > 1000)
        assertTrue(File(dir, "pdp11-landscape.png").length() > 1000)
        val xt = skin("xt-5160.wsz", "XT 5160")
        val stress = stressState()
        val remaining = remainingState()
        render(xt, stress, LayoutRequest(550, 1000, false), File(dir, "xt-portrait.png"))
        val elapsed = renderWindow(xt, stress, SkinWindow.MAIN, File(dir, "xt-main.png"), 1)
        renderWindow(xt, stress, SkinWindow.MAIN, File(dir, "xt-main-4x.png"), 4)
        val left = renderWindow(xt, remaining, SkinWindow.MAIN, File(dir, "xt-main-remaining.png"), 1)
        renderWindow(xt, remaining, SkinWindow.MAIN, File(dir, "xt-main-remaining-4x.png"), 4)
        writeCrop(elapsed, 275, 16, 22, 259, 34, File(dir, "xt-main-closeup.png"), 1)
        writeCrop(elapsed, 275, 16, 22, 259, 34, File(dir, "xt-main-closeup-4x.png"), 4)
        writeCrop(left, 275, 16, 22, 259, 34, File(dir, "xt-main-remaining-closeup.png"), 1)
        writeCrop(left, 275, 16, 22, 259, 34, File(dir, "xt-main-remaining-closeup-4x.png"), 4)
        renderWindow(xt, stress, SkinWindow.EQUALIZER, File(dir, "xt-eq.png"), 3)
        renderWindow(xt, stress, SkinWindow.PLAYLIST, File(dir, "xt-playlist.png"), 3)
        renderLock(xt, File(dir, "xt-lock.png"))
        renderWindow(phosphor, stress, SkinWindow.MAIN, File(dir, "phosphor-main.png"), 4)
        renderWindow(phosphor, stress, SkinWindow.EQUALIZER, File(dir, "phosphor-eq.png"), 4)
        renderWindow(phosphor, stress, SkinWindow.PLAYLIST, File(dir, "phosphor-playlist.png"), 4)
        val bubblegum = skin("neon-bubblegum.wsz", "Neon Bubblegum")
        renderWindow(bubblegum, stress, SkinWindow.MAIN, File(dir, "neon-bubblegum-main.png"), 4)
        renderWindow(bubblegum, stress, SkinWindow.PLAYLIST, File(dir, "neon-bubblegum-playlist.png"), 4)
        renderWindow(bubblegum, stress, SkinWindow.EQUALIZER, File(dir, "neon-bubblegum-eq.png"), 4)
        assertTrue(File(dir, "phosphor-main.png").length() > 1000)
        assertTrue(File(dir, "phosphor-playlist.png").length() > 1000)
        assertTrue(File(dir, "neon-bubblegum-main.png").length() > 1000)
        renderWindow(phosphor, stress, SkinWindow.MAIN, File(dir, "phosphor-main-time.png"), 1)
        renderWindow(ember, stress, SkinWindow.MAIN, File(dir, "ember-main-time.png"), 1)
        assertClock(elapsed, minus = false)
        assertClock(left, minus = true)
        val one = ImageIO.read(File(dir, "xt-main.png"))
        val four = ImageIO.read(File(dir, "xt-main-4x.png"))
        val close = ImageIO.read(File(dir, "xt-main-closeup-4x.png"))
        assertEquals(275, one.width)
        assertEquals(116, one.height)
        assertEquals(275 * 4, four.width)
        assertEquals(116 * 4, four.height)
        assertEquals(259 * 4, close.width)
        assertTrue(File(dir, "xt-eq.png").length() > 1000)
        assertTrue(File(dir, "xt-playlist.png").length() > 1000)
        assertTrue(File(dir, "xt-lock.png").length() > 1000)
        assertTrue(File(dir, "phosphor-main-time.png").length() > 1000)
        assertTrue(File(dir, "ember-main-time.png").length() > 1000)
    }

    @Test
    fun popupAnchorsNearTheButtonAndClampsToTheScreen() {
        val below = PopupLayout.place(8, 48f, 36f, 280f, 12f, 8f, 40f, 28f, false, null, 550f, 1000f, 8f)
        assertTrue(below.top >= 28f)
        assertTrue(below.left >= 8f)
        assertTrue(below.bottom <= 1000f)
        assertTrue(below.rowPx >= 48f)
        val above = PopupLayout.place(4, 48f, 8f, 160f, 40f, 900f, 90f, 940f, true, null, 550f, 1000f, 8f)
        assertTrue(above.bottom <= 900f)
        assertTrue(above.top >= 8f)
    }

    @Test
    fun submenuSitsBesideTheParentAndLongListsScroll() {
        val parent = PopupLayout.place(8, 48f, 36f, 240f, 16f, 20f, 48f, 48f, false, null, 800f, 500f, 8f)
        val child = PopupLayout.place(6, 48f, 36f, 240f, 0f, 0f, 0f, 0f, false, parent, 800f, 500f, 8f)
        assertTrue(child.left >= parent.right - 1f)
        assertTrue(child.right <= 800f)
        assertTrue(child.bottom <= 500f)
        val cramped = PopupLayout.place(20, 48f, 32f, 220f, 8f, 8f, 40f, 28f, false, null, 320f, 240f, 8f)
        assertTrue(cramped.maxScroll > 0f)
        assertTrue(cramped.bottom <= 240f)
        assertEquals(3, cramped.rowAt(cramped.left + 8f, cramped.top + cramped.headerPx + cramped.rowPx * 3 + 4f, 0f))
        val scrolled = cramped.rowAt(cramped.left + 8f, cramped.top + cramped.headerPx + 4f, cramped.rowPx * 4)
        assertEquals(4, scrolled)
        assertNotNull(cramped.scrollHandle(cramped.maxScroll / 2f, 16f, 24f))
    }

    private fun spot(layout: LayoutResult, control: SkinControl, window: SkinWindow) =
        layout.hotspots.first { it.control == control && it.window == window }

    private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun render(skin: com.phosphor.skin.LoadedSkin, state: RenderState, request: LayoutRequest, file: File) {
        val layout = LayoutEngine.layout(request.copy(trackCount = state.rows.size))
        val image = BufferedImage(request.viewportWidth, request.viewportHeight, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
        g.color = Color.BLACK
        g.fillRect(0, 0, image.width, image.height)
        val images = SkinImages(skin, skin)
        val colors = IntArray(19) { y -> images.sheet("eqmain")?.pixel(115, 294 + y) ?: 0xFF50FFA0.toInt() }
        for (window in layout.windows) {
            val scroll = if (window.id == SkinWindow.LIBRARY) 0 else 0
            val ops = when (window.id) {
                SkinWindow.MAIN -> FrameComposer.main(state, skin.visColors, skin.sheet("nums_ex") != null)
                SkinWindow.EQUALIZER -> FrameComposer.equalizer(state, colors)
                SkinWindow.PLAYLIST -> FrameComposer.composePlaylist(state, skin.playlist, window.skinW, window.skinH, window.id, 0, true)
                SkinWindow.LIBRARY -> if (request.rightPanel == RightPanelContent.VISUALIZER) {
                    FrameComposer.visualizerPane(state, skin.visColors, window.skinW, window.skinH, window.id)
                } else {
                    FrameComposer.composePlaylist(
                        state,
                        skin.playlist,
                        window.skinW,
                        window.skinH,
                        window.id,
                        scroll,
                        request.rightPanel == RightPanelContent.FULL_PLAYLIST,
                    )
                }
            }
            val buffer = com.phosphor.skin.ArgbBuffer(window.skinW, window.skinH)
            buffer.draw(ops) { images.sheet(it) }
            val sprite = BufferedImage(window.skinW, window.skinH, BufferedImage.TYPE_INT_RGB)
            sprite.setRGB(0, 0, window.skinW, window.skinH, buffer.pixels, 0, window.skinW)
            g.drawImage(
                sprite,
                window.screenX.toInt(),
                window.screenY.toInt(),
                window.screenW.toInt(),
                window.screenH.toInt(),
                null,
            )
        }
        g.dispose()
        ImageIO.write(image, "png", file)
        assertNotNull(file)
    }

    private fun renderMenu(skin: com.phosphor.skin.LoadedSkin, state: RenderState, request: LayoutRequest, file: File) {
        val layout = LayoutEngine.layout(request.copy(trackCount = state.rows.size))
        val image = BufferedImage(request.viewportWidth, request.viewportHeight, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
        g.color = Color.BLACK
        g.fillRect(0, 0, image.width, image.height)
        val images = SkinImages(skin, skin)
        val colors = IntArray(19) { y -> images.sheet("eqmain")?.pixel(115, 294 + y) ?: 0xFF50FFA0.toInt() }
        for (window in layout.windows) {
            val ops = when (window.id) {
                SkinWindow.MAIN -> FrameComposer.main(state, skin.visColors, skin.sheet("nums_ex") != null)
                SkinWindow.EQUALIZER -> FrameComposer.equalizer(state, colors)
                SkinWindow.PLAYLIST -> FrameComposer.composePlaylist(state, skin.playlist, window.skinW, window.skinH, window.id, 0, true)
                SkinWindow.LIBRARY -> if (request.rightPanel == RightPanelContent.VISUALIZER) {
                    FrameComposer.visualizerPane(state, skin.visColors, window.skinW, window.skinH, window.id)
                } else {
                    FrameComposer.composePlaylist(
                        state,
                        skin.playlist,
                        window.skinW,
                        window.skinH,
                        window.id,
                        0,
                        request.rightPanel == RightPanelContent.FULL_PLAYLIST,
                    )
                }
            }
            val buffer = com.phosphor.skin.ArgbBuffer(window.skinW, window.skinH)
            buffer.draw(ops) { images.sheet(it) }
            val sprite = BufferedImage(window.skinW, window.skinH, BufferedImage.TYPE_INT_RGB)
            sprite.setRGB(0, 0, window.skinW, window.skinH, buffer.pixels, 0, window.skinW)
            g.drawImage(sprite, window.screenX.toInt(), window.screenY.toInt(), window.screenW.toInt(), window.screenH.toInt(), null)
        }
        g.color = Color(0, 0, 0, 150)
        g.fillRect(0, 0, image.width, image.height)
        val anchor = layout.hotspots.first { it.control == SkinControl.MENU }
        val lines = listOf(
            "OPEN FILES", "ADD FOLDER", "MUSIC LIBRARY", "SKINS",
            "SCALE: FIT WIDTH", "VISUALIZER: BARS", "CLOSE",
        )
        val row = 48f
        val header = 36f
        val frame = PopupLayout.place(
            lines.size, row, header, 320f,
            anchor.screenLeft, anchor.screenTop, anchor.screenRight, anchor.screenBottom,
            false, null, request.viewportWidth.toFloat(), request.viewportHeight.toFloat(), 8f,
        )
        val pixels = PopupPixels.paint(
            frame.width.toInt(),
            frame.height.toInt(),
            header.toInt(),
            row.toInt(),
            0,
            "AMPINATOR",
            lines,
            skin.playlist,
            images.sheet("text"),
            images.sheet("pledit"),
            -1,
            2,
        )
        val menu = BufferedImage(frame.width.toInt(), frame.height.toInt(), BufferedImage.TYPE_INT_ARGB)
        menu.setRGB(0, 0, menu.width, menu.height, pixels, 0, menu.width)
        g.drawImage(menu, frame.left.toInt(), frame.top.toInt(), null)
        g.dispose()
        ImageIO.write(image, "png", file)
    }

    @Test
    fun skinPickerScrollsTheBundledList() {
        val phosphor = skin("phosphor.wsz", "Ampinator")
        val lines = listOf(
            "Ampinator",
            "Ember",
            "Brass Bedside Receiver",
            "Candy Colored Pocket",
            "Cyberpunk Terminal",
            "Ampinator Mine",
            "Neon Bubblegum",
            "Kitchen Table Radio",
            "Modular Synth Rack",
            "Ampinator Night Bus",
            "Pocket Cassette Deck",
            "Shortwave",
            "Smoked Glass",
            "Pixel Pet Dreams",
            "Vaporwave Mall Kiosk",
            "XT 5160",
            "IMPORT WSZ",
            "KEEP THIS SKIN",
            "USE AMPINATOR",
            "DELETE THIS SKIN",
            "CLOSE",
        )
        val dir = File("build/previews").apply { mkdirs() }
        val file = File(dir, "skin-picker.png")
        val request = LayoutRequest(550, 900, false)
        val layout = LayoutEngine.layout(request)
        val image = BufferedImage(request.viewportWidth, request.viewportHeight, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
        g.color = Color.BLACK
        g.fillRect(0, 0, image.width, image.height)
        val images = SkinImages(phosphor, phosphor)
        val state = demoState()
        for (window in layout.windows) {
            val ops = when (window.id) {
                SkinWindow.MAIN -> FrameComposer.main(state, phosphor.visColors, phosphor.sheet("nums_ex") != null)
                SkinWindow.EQUALIZER -> FrameComposer.equalizer(state)
                else -> FrameComposer.composePlaylist(state, phosphor.playlist, window.skinW, window.skinH, window.id, 0, true)
            }
            val buffer = com.phosphor.skin.ArgbBuffer(window.skinW, window.skinH)
            buffer.draw(ops) { images.sheet(it) }
            val sprite = BufferedImage(window.skinW, window.skinH, BufferedImage.TYPE_INT_RGB)
            sprite.setRGB(0, 0, window.skinW, window.skinH, buffer.pixels, 0, window.skinW)
            g.drawImage(sprite, window.screenX.toInt(), window.screenY.toInt(), window.screenW.toInt(), window.screenH.toInt(), null)
        }
        val anchor = layout.hotspots.first { it.control == SkinControl.MENU }
        val row = 48f
        val header = 36f
        val frame = PopupLayout.place(
            lines.size, row, header, 420f,
            anchor.screenLeft, anchor.screenTop, anchor.screenRight, anchor.screenBottom,
            false, null, request.viewportWidth.toFloat(), request.viewportHeight.toFloat(), 8f,
        )
        assertTrue("picker should scroll", frame.maxScroll > row)
        val pixels = PopupPixels.paint(
            frame.width.toInt(),
            frame.height.toInt(),
            header.toInt(),
            row.toInt(),
            0,
            "SKINS",
            lines,
            phosphor.playlist,
            images.sheet("text"),
            images.sheet("pledit"),
            -1,
            2,
        )
        val menu = BufferedImage(frame.width.toInt(), frame.height.toInt(), BufferedImage.TYPE_INT_ARGB)
        menu.setRGB(0, 0, menu.width, menu.height, pixels, 0, menu.width)
        g.drawImage(menu, frame.left.toInt(), frame.top.toInt(), null)
        g.dispose()
        ImageIO.write(image, "png", file)
        assertTrue(file.length() > 1000)
    }

    private fun demoState(): RenderState {
        val rows = listOf(
            PlRow("Night Signal", "3:12", false, true),
            PlRow("Glass Harbor", "4:01", true, false),
            PlRow("Copper Line", "2:44", false, false),
            PlRow("Low Orbit", "5:18", false, false),
            PlRow("Paper Kite", "3:55", false, false),
            PlRow("North Stair", "4:12", false, false),
            PlRow("Soft Alarm", "3:03", false, false),
            PlRow("Yard Light", "6:40", false, false),
        )
        return RenderState(
            status = TransportStatus.PLAYING,
            positionMs = 2 * 60_000L + 43_000L,
            durationMs = 3 * 60_000L + 12_000L,
            title = "AMPINATOR - NIGHT SIGNAL",
            kbps = "320",
            khz = "44",
            channels = 2,
            volume = 78,
            balance = -20,
            shuffle = true,
            repeatOn = true,
            eqOn = true,
            bands = intArrayOf(50, 62, 58, 54, 50, 48, 52, 60, 64, 58, 50),
            rows = rows,
            totalLabel = "33:05",
        )
    }

    private fun stressState(): RenderState {
        val title = "VERY LONG XT TITLE THAT SCROLLS PAST THE MARQUEE EDGE AND MUST STAY INSIDE"
        val rows = listOf(
            PlRow("A PLAYLIST NAME LONG ENOUGH TO REACH THE DURATION COLUMN AND BEYOND", "59:59", false, true),
            PlRow("SECOND LINE ALSO FAR TOO WIDE FOR THE ROW", "59:59", true, false),
            PlRow("COPPER LINE", "2:44", false, false),
        )
        return RenderState(
            status = TransportStatus.PLAYING,
            positionMs = 59 * 60_000L + 59_000L,
            durationMs = 60 * 60_000L,
            title = title,
            marqueePx = com.phosphor.skin.Marquee.offsetPx(title, 6, 0),
            kbps = "320",
            khz = "44",
            channels = 2,
            volume = 70,
            balance = -20,
            shuffle = true,
            repeatOn = true,
            eqOn = true,
            bands = intArrayOf(50, 62, 58, 54, 50, 48, 52, 60, 64, 58, 50),
            rows = rows,
            totalLabel = "59:59",
            vis = com.phosphor.skin.VisFrame(
                com.phosphor.skin.VisMode.BARS,
                IntArray(19) { 8 + it % 5 },
                IntArray(76),
                IntArray(19) { 12 },
            ),
        )
    }

    private fun remainingState(): RenderState {
        val title = "VERY LONG XT TITLE THAT SCROLLS PAST THE MARQUEE EDGE AND MUST STAY INSIDE"
        return RenderState(
            status = TransportStatus.PLAYING,
            positionMs = 0,
            durationMs = 12 * 60_000L + 34_000L,
            remaining = true,
            title = title,
            marqueePx = com.phosphor.skin.Marquee.offsetPx(title, 6, 0),
            kbps = "320",
            khz = "44",
            channels = 2,
            volume = 70,
            balance = -20,
            shuffle = true,
            repeatOn = true,
            eqOn = true,
            bands = intArrayOf(50, 62, 58, 54, 50, 48, 52, 60, 64, 58, 50),
            rows = stressState().rows,
            totalLabel = "12:34",
        )
    }

    private fun renderWindow(
        skin: com.phosphor.skin.LoadedSkin,
        state: RenderState,
        window: SkinWindow,
        file: File,
        scale: Int = 3,
    ): IntArray {
        val images = SkinImages(skin, skin)
        val colors = IntArray(19) { y -> images.sheet("eqmain")?.pixel(115, 294 + y) ?: 0xFF3DFF62.toInt() }
        val ops = when (window) {
            SkinWindow.MAIN -> FrameComposer.main(state, skin.visColors, skin.sheet("nums_ex") != null)
            SkinWindow.EQUALIZER -> FrameComposer.equalizer(state, colors)
            SkinWindow.PLAYLIST -> FrameComposer.composePlaylist(state, skin.playlist, 275, 200, window, 0, true)
            else -> FrameComposer.main(state, skin.visColors, skin.sheet("nums_ex") != null)
        }
        val w = 275
        val h = if (window == SkinWindow.PLAYLIST) 200 else 116
        val buffer = com.phosphor.skin.ArgbBuffer(w, h)
        buffer.draw(ops) { images.sheet(it) }
        writeScaled(buffer.pixels, w, h, file, scale)
        return buffer.pixels
    }

    private fun writeCrop(pixels: IntArray, srcW: Int, x: Int, y: Int, w: Int, h: Int, file: File, scale: Int) {
        val cropped = IntArray(w * h)
        for (yy in 0 until h) {
            for (xx in 0 until w) {
                cropped[yy * w + xx] = pixels[(y + yy) * srcW + (x + xx)]
            }
        }
        writeScaled(cropped, w, h, file, scale)
    }

    private fun writeScaled(pixels: IntArray, w: Int, h: Int, file: File, scale: Int) {
        val image = BufferedImage(w * scale, h * scale, BufferedImage.TYPE_INT_RGB)
        val sprite = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        sprite.setRGB(0, 0, w, h, pixels, 0, w)
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
        g.drawImage(sprite, 0, 0, w * scale, h * scale, null)
        g.dispose()
        ImageIO.write(image, "png", file)
    }

    private fun assertClock(pixels: IntArray, minus: Boolean) {
        for (x in MainGeom.digitX) {
            var bright = 0
            for (y in MainGeom.DIGIT_Y until MainGeom.DIGIT_Y + 13) {
                for (xx in x until x + 9) {
                    val p = pixels[y * MainGeom.W + xx]
                    val r = (p shr 16) and 255
                    val gch = (p shr 8) and 255
                    if (gch > 180 && gch > r + 40) bright++
                }
            }
            assertTrue("digit $x bright=$bright", bright >= 8)
        }
        val bar = pixels[(MainGeom.DIGIT_Y + 6) * MainGeom.W + MainGeom.MINUS_X + 4]
        val gch = (bar shr 8) and 255
        val r = (bar shr 16) and 255
        if (minus) assertTrue("minus", gch > 180 && gch > r) else assertTrue(gch < 80)
    }

    private fun renderLock(skin: com.phosphor.skin.LoadedSkin, file: File) {
        val text = skin.sheet("text") ?: return
        val digits = skin.sheet("nums_ex")
        val pixels = LockScreenCard.render(
            text,
            digits,
            if (skin.sheet("head") != null) 0xFF76D61C.toInt() else 0xFFD8D0BC.toInt(),
            skin.playlist.normal,
            "NIGHT DRIVE",
            "FIELD NOTES",
            "SIDE B",
            "3:42",
            skin.sheet("head"),
        )
        val side = kotlin.math.sqrt(pixels.size.toDouble()).toInt()
        val image = BufferedImage(side, side, BufferedImage.TYPE_INT_RGB)
        image.setRGB(0, 0, side, side, pixels, 0, side)
        ImageIO.write(image, "png", file)
    }

    private fun skin(name: String, title: String): com.phosphor.skin.LoadedSkin {
        val file = File("../skin-format/src/test/resources/skins/$name")
        return SkinLoader.load(file.readBytes(), title)
    }
}
