// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.ui

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import com.phosphor.layout.LayoutEngine
import com.phosphor.layout.LayoutRequest
import com.phosphor.layout.ScaleMode
import com.phosphor.playback.AutoCatalog
import com.phosphor.playback.PermissionGate
import com.phosphor.playback.PhoneLibrary
import com.phosphor.playback.Track
import com.phosphor.player.skin.AndroidImages
import com.phosphor.skin.ArgbBuffer
import com.phosphor.skin.FrameComposer
import com.phosphor.skin.PlRow
import com.phosphor.skin.PopupPixels
import com.phosphor.skin.RenderState
import com.phosphor.skin.SkinImages
import com.phosphor.skin.SkinLoader
import com.phosphor.skin.SkinWindow
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

/**
 * Phone-sized grabs of the built screens.
 *
 * Robolectric's Canvas.drawBitmap(bitmap, src, dst) writes nothing, and that is the
 * call SkinView uses to put a window on screen. The grab therefore blits the same
 * FrameComposer buffers itself, nearest-neighbor, into the phone bitmap, then copies
 * the menu off a real SkinView draw (that uses the 1:1 bitmap call, which Robolectric
 * does paint). The banner and the library are the real views: both draw with
 * drawRect, which this runtime paints. Canvas.drawText still does not. MainActivity
 * is not started.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "port-xxhdpi")
class BuiltScreenGrabTest {
    @Test
    fun grabPhoneScreens() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val bytes = activity.assets.open("skins/phosphor.wsz").readBytes()
        val skin = SkinLoader.load(bytes, "Ampinator", AndroidImages)
        val out = File("/opt/cursor/artifacts").apply { mkdirs() }
        val also = File("/workspace/artifacts").apply { mkdirs() }

        fun save(name: String, bitmap: Bitmap) {
            assertDrawn(bitmap, name)
            for (dir in listOf(out, also)) {
                FileOutputStream(File(dir, name)).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            bitmap.recycle()
        }

        fun player(configure: (SkinView) -> Unit): SkinView {
            val view = SkinView(activity)
            view.skin = skin
            view.fallback = skin
            view.showEq = true
            view.showPlaylist = true
            view.renderState = RenderState(
                title = "AURORA LINE - NIGHT SIGNAL",
                rows = listOf(
                    PlRow("NIGHT SIGNAL", "3:02", selected = false, current = true),
                    PlRow("AMBER METER", "2:41", selected = false, current = false),
                    PlRow("DOCK LIGHT", "4:10", selected = false, current = false),
                    PlRow("PAPER KITE", "2:55", selected = false, current = false),
                    PlRow("GLASS HARBOR", "3:18", selected = false, current = false),
                    PlRow("COPPER LINE", "2:08", selected = false, current = false),
                ),
                totalLabel = "18:14",
            )
            configure(view)
            view.measure(
                View.MeasureSpec.makeMeasureSpec(PHONE_W, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(PHONE_H, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, PHONE_W, PHONE_H)
            return view
        }

        fun shootPlayer(name: String, configure: (SkinView) -> Unit) {
            val view = player(configure)
            val base = composeWindows(view)
            assertTrue("$name player chrome is blank", ink(base, 0, 80) > 20)
            if (view.menus.isNotEmpty()) scrim(base)
            val overlay = drawView(view)
            copyInk(overlay, base)
            overlay.recycle()
            paintBanner(base, view)
            save(name, base)
        }

        shootPlayer("phosphor-1.1.11-built-permissions-first-run.png") {
            it.menus = listOf(OverlayModel("PERMISSIONS", PermissionGate.introLines()))
        }
        shootPlayer("phosphor-1.1.11-built-permissions-denied.png") {
            it.menus = listOf(
                OverlayModel(
                    PermissionGate.deniedTitle(PermissionGate.Phase.DENIED),
                    PermissionGate.deniedLines(PermissionGate.Phase.DENIED),
                ),
            )
        }
        shootPlayer("phosphor-1.1.11-built-permissions-dont-ask.png") {
            it.menus = listOf(
                OverlayModel(
                    PermissionGate.deniedTitle(PermissionGate.Phase.PERMANENTLY_DENIED),
                    PermissionGate.deniedLines(PermissionGate.Phase.PERMANENTLY_DENIED),
                ),
            )
        }
        shootPlayer("phosphor-1.1.11-built-settings.png") {
            it.menus = listOf(
                OverlayModel(
                    "SETTINGS",
                    listOf(
                        "permissions" to "PERMISSIONS",
                        "open" to "OPEN FILES",
                        "folder" to "ADD FOLDER",
                        "library" to "MUSIC LIBRARY",
                        "scale" to "SCALE: FIT WIDTH",
                        "vis" to "ANALYZER: OFF",
                        "lockart" to "LOCK SCREEN: ALBUM ART",
                        "about" to "ABOUT",
                        "close" to "CLOSE",
                    ),
                ),
            )
        }
        shootPlayer("phosphor-1.1.11-built-settings-permissions.png") {
            it.menus = listOf(
                OverlayModel(
                    "PERMISSIONS",
                    PermissionGate.statusLines(
                        PermissionGate.Phase.PERMANENTLY_DENIED,
                        PermissionGate.Phase.NOT_ASKED,
                        PermissionGate.Phase.GRANTED,
                    ),
                ),
            )
        }
        shootPlayer("phosphor-1.1.11-built-audio-access-banner.png") {
            it.audioBanner = PermissionGate.AUDIO_BANNER
        }

        val snap = sampleLibrary()
        fun shootLibrary(name: String, page: PhoneLibrary.Page) {
            // Pixel 9 Pro XL is 1344 px wide. The pane is the real view, drawn with the
            // 5×6 masks (drawRect), which this runtime does paint.
            val pane = LibraryPane(activity)
            pane.show(page, true)
            pane.measure(
                View.MeasureSpec.makeMeasureSpec(1344, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2992, View.MeasureSpec.EXACTLY),
            )
            pane.layout(0, 0, 1344, 2992)
            val paneBmp = renderTree(pane)
            assertTrue("$name library did not paint", ink(paneBmp, 0, 400) > 10)
            save(name, paneBmp)
        }

        shootLibrary("phosphor-1.1.11-built-library-albums.png", PhoneLibrary.show(PhoneLibrary.ALBUMS, "", "", snap))
        shootLibrary("phosphor-1.1.11-built-library-artists.png", PhoneLibrary.show(PhoneLibrary.ARTISTS, "", "", snap))
        val albumId = PhoneLibrary.show(PhoneLibrary.ALBUMS, "", "", snap).rows.first { it.title == "NIGHT SIGNAL" }.id
        shootLibrary("phosphor-1.1.11-built-library-album.png", PhoneLibrary.show(PhoneLibrary.ALBUMS, albumId, "", snap))
        val artistId = PhoneLibrary.show(PhoneLibrary.ARTISTS, "", "", snap).rows.first { it.kind == PhoneLibrary.Kind.ARTIST }.id
        shootLibrary("phosphor-1.1.11-built-library-artist.png", PhoneLibrary.show(PhoneLibrary.ARTISTS, artistId, "", snap))
        shootLibrary("phosphor-1.1.11-built-library-songs.png", PhoneLibrary.show(PhoneLibrary.FOLDERS, "songs", "", snap))
        shootLibrary("phosphor-1.1.11-built-library-folders.png", PhoneLibrary.show(PhoneLibrary.FOLDERS, "", "", snap))
        shootButtons(skin)
        assertTrue(File(out, "phosphor-1.1.11-built-library-songs.png").length() > 10_000)
        assertTrue(File(out, "phosphor-1.1.11-built-audio-access-banner.png").length() > 10_000)
        assertTrue(File(out, "phosphor-1.1.11-built-permissions-grant-pressed.png").length() > 1_000)
    }

    /** The menu bitmap itself, so the amber boxes are in the file even if a window blit drops them. */
    private fun shootButtons(skin: com.phosphor.skin.LoadedSkin) {
        val images = SkinImages(skin, skin)
        val text = images.sheet("text")
        val pledit = images.sheet("pledit")
        fun shoot(name: String, title: String, lines: List<Pair<String, String>>, pressed: Int) {
            val scale = 4
            val row = 144
            val header = 84
            val longest = (listOf(title) + lines.map { it.second }).maxOf { it.length }.coerceAtLeast(8)
            val w = longest * 5 * scale + 24 * scale
            val h = header + lines.size * row
            val pixels = PopupPixels.paint(
                w, h, header, row, 0, title, lines.map { it.second },
                skin.playlist, text, pledit, pressed, scale,
                roles = lines.map { PermissionGate.menuRole(it.first) },
            )
            assertTrue("$name has no amber outline", pixels.any { it == PopupPixels.BUTTON_AMBER })
            if (pressed >= 0) {
                assertTrue("$name has no pressed fill", pixels.any { it == PopupPixels.BUTTON_PRESSED })
            }
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.setPixels(pixels, 0, w, 0, 0, w, h)
            for (dir in listOf(File("/opt/cursor/artifacts"), File("/workspace/artifacts"))) {
                dir.mkdirs()
                FileOutputStream(File(dir, name)).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            bmp.recycle()
        }
        shoot("phosphor-1.1.11-built-permissions-continue.png", "BEFORE ANY DIALOG", PermissionGate.introLines(), -1)
        shoot(
            "phosphor-1.1.11-built-permissions-grant.png",
            PermissionGate.deniedTitle(PermissionGate.Phase.DENIED),
            PermissionGate.deniedLines(PermissionGate.Phase.DENIED),
            -1,
        )
        shoot(
            "phosphor-1.1.11-built-permissions-grant-pressed.png",
            PermissionGate.deniedTitle(PermissionGate.Phase.DENIED),
            PermissionGate.deniedLines(PermissionGate.Phase.DENIED),
            PermissionGate.deniedLines(PermissionGate.Phase.DENIED).indexOfFirst { it.second == "GRANT" },
        )
        shoot(
            "phosphor-1.1.11-built-permissions-open-settings.png",
            PermissionGate.deniedTitle(PermissionGate.Phase.PERMANENTLY_DENIED),
            PermissionGate.deniedLines(PermissionGate.Phase.PERMANENTLY_DENIED),
            -1,
        )
        shoot(
            "phosphor-1.1.11-built-permissions-status.png",
            "PERMISSIONS",
            PermissionGate.statusLines(
                PermissionGate.Phase.DENIED,
                PermissionGate.Phase.NOT_ASKED,
                PermissionGate.Phase.PERMANENTLY_DENIED,
            ),
            -1,
        )
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val strip = object : View(activity) {
            override fun onDraw(canvas: Canvas) {
                AudioBanner.draw(
                    canvas,
                    android.graphics.RectF(0f, 0f, width.toFloat(), height.toFloat()),
                    pressed = false,
                    resources.displayMetrics.density,
                )
            }
        }
        strip.measure(
            View.MeasureSpec.makeMeasureSpec(1344, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(144, View.MeasureSpec.EXACTLY),
        )
        strip.layout(0, 0, 1344, 144)
        val banner = Bitmap.createBitmap(1344, 144, Bitmap.Config.ARGB_8888)
        strip.draw(Canvas(banner))
        val bannerPx = IntArray(1344 * 144)
        banner.getPixels(bannerPx, 0, 1344, 0, 0, 1344, 144)
        assertTrue("TAP TO FIX has no amber box", bannerPx.any { it == PopupPixels.BUTTON_AMBER })
        for (dir in listOf(File("/opt/cursor/artifacts"), File("/workspace/artifacts"))) {
            FileOutputStream(File(dir, "phosphor-1.1.11-built-tap-to-fix.png")).use {
                banner.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        banner.recycle()
    }

    private fun composeWindows(view: SkinView): Bitmap {
        val skin = view.skin ?: error("skin missing")
        val images = SkinImages(skin, view.fallback ?: skin)
        val density = view.resources.displayMetrics.density
        val layout = LayoutEngine.layout(
            LayoutRequest(
                viewportWidth = view.width,
                viewportHeight = view.height,
                landscape = false,
                scaleMode = ScaleMode.FIT,
                showEq = view.showEq,
                showPlaylist = view.showPlaylist,
                trackCount = view.renderState.rows.size,
                minTouchPx = 48f * density,
            ),
        )
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(view.width * view.height) { 0xFF000000.toInt() }
        val sheet = images.sheet("eqmain")
        val colors = IntArray(19) { y -> sheet?.pixel(115, 294 + y) ?: 0xFF50FFA0.toInt() }
        val state = view.renderState
        for (window in layout.windows) {
            val ops = when (window.id) {
                SkinWindow.MAIN -> FrameComposer.main(state, skin.visColors, skin.sheet("nums_ex") != null)
                SkinWindow.EQUALIZER -> FrameComposer.equalizer(state, colors)
                SkinWindow.PLAYLIST -> FrameComposer.composePlaylist(
                    state, skin.playlist, window.skinW, window.skinH, window.id, 0, true,
                )
                SkinWindow.LIBRARY -> emptyList()
            }
            val buffer = ArgbBuffer(window.skinW, window.skinH)
            buffer.draw(ops) { images.sheet(it) }
            blit(buffer.pixels, window.skinW, window.skinH, pixels, view.width, view.height, window)
        }
        bitmap.setPixels(pixels, 0, view.width, 0, 0, view.width, view.height)
        return bitmap
    }

    private fun blit(
        src: IntArray,
        sw: Int,
        sh: Int,
        dst: IntArray,
        dw: Int,
        dh: Int,
        window: com.phosphor.layout.PlacedWindow,
    ) {
        val x0 = window.screenX.roundToInt()
        val y0 = window.screenY.roundToInt()
        val x1 = (window.screenX + window.screenW).roundToInt()
        val y1 = (window.screenY + window.screenH).roundToInt()
        val destW = (x1 - x0).coerceAtLeast(1)
        val destH = (y1 - y0).coerceAtLeast(1)
        var y = y0
        while (y < y1) {
            if (y in 0 until dh) {
                val sy = ((y - y0).toLong() * sh / destH).toInt().coerceIn(0, sh - 1)
                val row = y * dw
                var x = x0
                while (x < x1) {
                    if (x in 0 until dw) {
                        val sx = ((x - x0).toLong() * sw / destW).toInt().coerceIn(0, sw - 1)
                        val color = src[sy * sw + sx]
                        if ((color ushr 24) != 0) dst[row + x] = color
                    }
                    x++
                }
            }
            y++
        }
    }

    private fun paintBanner(bitmap: Bitmap, view: SkinView) {
        val bounds = view.audioBannerBounds() ?: return
        val text = view.audioBanner ?: return
        val w = bounds.width().toInt().coerceAtLeast(1)
        val h = bounds.height().toInt().coerceAtLeast(1)
        val strip = object : View(view.context) {
            override fun onDraw(canvas: Canvas) {
                AudioBanner.draw(
                    canvas,
                    android.graphics.RectF(0f, 0f, width.toFloat(), height.toFloat()),
                    pressed = false,
                    resources.displayMetrics.density,
                )
            }
        }
        strip.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        strip.layout(0, 0, w, h)
        val stripBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        strip.draw(Canvas(stripBmp))
        val src = IntArray(w * h)
        stripBmp.getPixels(src, 0, w, 0, 0, w, h)
        val dw = bitmap.width
        val dh = bitmap.height
        val dest = IntArray(dw * dh)
        bitmap.getPixels(dest, 0, dw, 0, 0, dw, dh)
        val left = bounds.left.toInt().coerceAtLeast(0)
        val top = bounds.top.toInt().coerceAtLeast(0)
        var y = 0
        while (y < h) {
            val dy = top + y
            if (dy in 0 until dh) {
                val row = dy * dw
                var x = 0
                while (x < w && left + x < dw) {
                    dest[row + left + x] = src[y * w + x]
                    x++
                }
            }
            y++
        }
        bitmap.setPixels(dest, 0, dw, 0, 0, dw, dh)
        stripBmp.recycle()
    }

    private fun renderTree(view: View): Bitmap {
        val w = view.width.coerceAtLeast(1)
        val h = view.height.coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val color = (view.background as? android.graphics.drawable.ColorDrawable)?.color ?: 0
        if (color != 0) bitmap.eraseColor(color)
        if (view is android.view.ViewGroup && view.childCount > 0) {
            for (i in 0 until view.childCount) {
                val child = view.getChildAt(i)
                if (child.visibility != View.VISIBLE || child.width <= 0 || child.height <= 0) continue
                val childBmp = renderTree(child)
                blitAt(childBmp, bitmap, child.left, child.top)
                childBmp.recycle()
            }
        } else {
            view.draw(Canvas(bitmap))
        }
        return bitmap
    }

    private fun blitAt(src: Bitmap, dst: Bitmap, left: Int, top: Int) {
        val sw = src.width
        val sh = src.height
        val pixels = IntArray(sw * sh)
        src.getPixels(pixels, 0, sw, 0, 0, sw, sh)
        val dw = dst.width
        val dh = dst.height
        val dest = IntArray(dw * dh)
        dst.getPixels(dest, 0, dw, 0, 0, dw, dh)
        var y = 0
        while (y < sh) {
            val dy = top + y
            if (dy in 0 until dh) {
                val row = dy * dw
                var x = 0
                while (x < sw) {
                    val dx = left + x
                    if (dx in 0 until dw) dest[row + dx] = pixels[y * sw + x]
                    x++
                }
            }
            y++
        }
        dst.setPixels(dest, 0, dw, 0, 0, dw, dh)
    }

    private fun drawView(view: View): Bitmap {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        return bitmap
    }

    /** Menu scrim from SkinView: 0x55 black over the player, before the menu pixels. */
    private fun scrim(bitmap: Bitmap) {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val keep = 1f - (0x55 / 255f)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = ((c shr 16 and 0xFF) * keep).toInt()
            val g = ((c shr 8 and 0xFF) * keep).toInt()
            val b = ((c and 0xFF) * keep).toInt()
            pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    private fun copyInk(from: Bitmap, onto: Bitmap) {
        val w = from.width
        val h = from.height
        val src = IntArray(w * h)
        val dst = IntArray(w * h)
        from.getPixels(src, 0, w, 0, 0, w, h)
        onto.getPixels(dst, 0, w, 0, 0, w, h)
        for (i in src.indices) {
            if ((src[i] and 0x00FFFFFF) != 0) dst[i] = src[i]
        }
        onto.setPixels(dst, 0, w, 0, 0, w, h)
    }

    private fun ink(bitmap: Bitmap, top: Int, bottom: Int): Int {
        var count = 0
        val y0 = top.coerceAtLeast(0)
        val y1 = bottom.coerceAtMost(bitmap.height)
        var y = y0
        while (y < y1) {
            var x = 0
            while (x < bitmap.width) {
                if ((bitmap.getPixel(x, y) and 0x00FFFFFF) != 0) count++
                x += 16
            }
            y += 8
        }
        return count
    }

    private fun assertDrawn(bitmap: Bitmap, name: String) {
        assertTrue("$name has almost no ink", ink(bitmap, 0, bitmap.height) > 400)
    }

    private fun sampleLibrary(): PhoneLibrary.Snapshot {
        val night = listOf(
            song(1, "Night Signal", "Aurora Line", "Night Signal", 182_000),
            song(2, "Amber Meter", "Aurora Line", "Night Signal", 161_000),
            song(3, "Dock Light", "Aurora Line", "Night Signal", 250_000),
        )
        val choir = listOf(
            song(10, "Harbor Bells At Midnight", "North Choir Ensemble", "North Choir Winter Set", 3_904_000),
            song(11, "Quiet Bells Return", "North Choir Ensemble", "North Choir Winter Set", 252_000),
        )
        val highway = listOf(
            song(12, "Amber Highway Blues", "Lane Porter", "Amber Highway", 167_000),
            song(13, "I Still Wave Sometimes", "Lane Porter", "Amber Highway", 140_000),
        )
        val concert = listOf(
            song(14, "Blue Concerto No 1", "Field Ensemble Of The North Coast", "Blue Concertos", 1_122_000),
            song(15, "Blue Concerto No 3", "Field Ensemble Of The North Coast", "Blue Concertos Nos 1-6", 686_000),
        )
        val soft = listOf(song(4, "Paper Kite", "Aurora Line", "Soft Alarm", 175_000))
        val glass = listOf(
            song(5, "Glass Harbor", "Glass Harbor", "Glass Harbor", 198_000),
            song(6, "Buoy", "Glass Harbor", "Glass Harbor", 142_000),
        )
        val copper = listOf(song(7, "Copper Line", "Copper Choir", "Copper Line", 128_000))
        val late = listOf(song(8, "3am", "Night Desk", "3am", 204_000))
        val tracks = choir + highway + concert + night + soft + glass + copper + late
        return PhoneLibrary.Snapshot(
            tracks = tracks,
            albums = listOf(
                AutoCatalog.TrackGroup("20", "North Choir Winter Set From The Archive", choir, "North Choir Ensemble"),
                AutoCatalog.TrackGroup("21", "Amber Highway", highway, "Lane Porter"),
                AutoCatalog.TrackGroup("22", "Blue Concertos Nos 1-6 The Long Way", concert, "Field Ensemble Of The North Coast"),
                AutoCatalog.TrackGroup("9", "Night Signal", night, "Aurora Line"),
                AutoCatalog.TrackGroup("2", "Glass Harbor", glass, "Glass Harbor"),
                AutoCatalog.TrackGroup("1", "Copper Line", copper, "Copper Choir"),
                AutoCatalog.TrackGroup("3", "3am", late, "Night Desk"),
            ),
            artists = listOf(
                AutoCatalog.TrackGroup("Field Ensemble Of The North Coast", "Field Ensemble Of The North Coast", concert),
                AutoCatalog.TrackGroup("Aurora Line", "Aurora Line", night + soft),
                AutoCatalog.TrackGroup("Copper Choir", "Copper Choir", copper),
                AutoCatalog.TrackGroup("Glass Harbor", "Glass Harbor", glass),
                AutoCatalog.TrackGroup("Lane Porter", "Lane Porter", highway),
                AutoCatalog.TrackGroup("Night Desk", "Night Desk", late),
                AutoCatalog.TrackGroup("North Choir Ensemble", "North Choir Ensemble", choir),
            ),
            folders = listOf(AutoCatalog.TrackGroup("Music", "Music", tracks)),
        )
    }

    private fun song(id: Long, title: String, artist: String, album: String, ms: Long) =
        Track(id, "content://media/external/audio/media/$id", title, artist, album, ms)

    companion object {
        private const val PHONE_W = 1080
        private const val PHONE_H = 2400
    }
}
