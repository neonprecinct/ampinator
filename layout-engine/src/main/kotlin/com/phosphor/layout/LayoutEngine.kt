// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.layout

import com.phosphor.skin.EqGeom
import com.phosphor.skin.MainGeom
import com.phosphor.skin.PlGeom
import com.phosphor.skin.RectI
import com.phosphor.skin.SkinControl
import com.phosphor.skin.SkinMenu
import com.phosphor.skin.SkinWindow
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

enum class ScaleMode { FIT, INTEGER }

enum class RightPanelContent { FULL_PLAYLIST, EMPTY_FRAME, VISUALIZER }

/**
 * Landscape right-hand panel. VISUALIZER is the player: the pledit frame filled with
 * the analyzer, with no second playlist. FULL_PLAYLIST and EMPTY_FRAME remain for tests.
 */
object LayoutConfig {
    var rightPanel: RightPanelContent = RightPanelContent.VISUALIZER
}

data class LayoutRequest(
    val viewportWidth: Int,
    val viewportHeight: Int,
    val landscape: Boolean,
    val scaleMode: ScaleMode = ScaleMode.FIT,
    val showEq: Boolean = true,
    val showPlaylist: Boolean = true,
    val shadeMain: Boolean = false,
    val shadeEq: Boolean = false,
    val rightPanel: RightPanelContent = LayoutConfig.rightPanel,
    val stackScroll: Int = 0,
    val scrollLeft: Int = 0,
    val scrollRight: Int = 0,
    val trackCount: Int = 0,
    val openMenu: SkinMenu? = null,
    val menuWindow: SkinWindow? = null,
    /** Minimum touch size in screen pixels. 0 keeps the sprite rectangle. The view passes 48dp. */
    val minTouchPx: Float = 0f,
)

data class PlacedWindow(
    val id: SkinWindow,
    val skinW: Int,
    val skinH: Int,
    val screenX: Float,
    val screenY: Float,
    val screenW: Float,
    val screenH: Float,
    val scale: Float,
)

data class Hotspot(
    val window: SkinWindow,
    val control: SkinControl,
    val skin: RectI,
    val screenLeft: Float,
    val screenTop: Float,
    val screenRight: Float,
    val screenBottom: Float,
    val extra: Int = 0,
    val touchLeft: Float = screenLeft,
    val touchTop: Float = screenTop,
    val touchRight: Float = screenRight,
    val touchBottom: Float = screenBottom,
) {
    /** The drawn sprite, in screen pixels. Artwork is not resized. */
    fun containsVisual(x: Float, y: Float): Boolean =
        x >= screenLeft && y >= screenTop && x < screenRight && y < screenBottom

    /** Finger target. May be larger than the sprite. */
    fun containsTouch(x: Float, y: Float): Boolean =
        x >= touchLeft && y >= touchTop && x < touchRight && y < touchBottom

    val centerX: Float get() = (screenLeft + screenRight) / 2f
    val centerY: Float get() = (screenTop + screenBottom) / 2f

    /** Distance to the drawn sprite, so a long slider wins along its track and not only at its midpoint. */
    fun distance2(x: Float, y: Float): Float {
        val dx = when {
            x < screenLeft -> screenLeft - x
            x >= screenRight -> x - screenRight
            else -> 0f
        }
        val dy = when {
            y < screenTop -> screenTop - y
            y >= screenBottom -> y - screenBottom
            else -> 0f
        }
        return dx * dx + dy * dy
    }
}

data class LayoutResult(
    val scale: Float,
    val contentWidth: Int,
    val contentHeight: Int,
    val windows: List<PlacedWindow>,
    val hotspots: List<Hotspot>,
)

object HitTester {
    /**
     * A point on a drawn sprite hits that sprite. Overlapping sprites (the menu button
     * sits on the title bar) go to the nearer center, then to the higher-priority control.
     * Empty space around a small sprite uses the expanded touch rect, again by nearest center,
     * so neighbors split the gap instead of one target swallowing the other.
     */
    fun hit(layout: LayoutResult, x: Float, y: Float): Hotspot? {
        val ranked = layout.hotspots.mapNotNull { spot ->
            val rank = rank(spot, x, y)
            if (rank >= 3) null else spot to rank
        }
        if (ranked.isEmpty()) return null
        return ranked.minWith(
            compareBy<Pair<Hotspot, Int>> { it.second }
                .thenBy { it.first.distance2(x, y) }
                .thenBy { -TouchTargets.priority(it.first.control) },
        ).first
    }

    /**
     * 0 = finger is on a real control's sprite.
     * 1 = finger is in that control's expanded target.
     * 2 = finger is on a backdrop sprite (the title bar) and not on a button.
     * Buttons drawn on the title bar keep the surrounding pixels.
     */
    private fun rank(spot: Hotspot, x: Float, y: Float): Int {
        val onSprite = spot.containsVisual(x, y)
        val backdrop = spot.control == SkinControl.TITLE
        return when {
            onSprite && !backdrop -> 0
            !backdrop && spot.containsTouch(x, y) -> 1
            onSprite && backdrop -> 2
            else -> 3
        }
    }
}

object TouchTargets {
    private val horizontalSliders = setOf(SkinControl.SEEK, SkinControl.VOLUME, SkinControl.BALANCE)
    private val verticalSliders = setOf(SkinControl.EQ_PREAMP, SkinControl.EQ_BAND, SkinControl.PL_SCROLL)

    fun priority(control: SkinControl): Int = when (control) {
        SkinControl.PL_MENU_ITEM -> 80
        SkinControl.TITLE -> 0
        SkinControl.PL_TRACK -> 10
        SkinControl.VISUALIZER -> 12
        SkinControl.SEEK, SkinControl.VOLUME, SkinControl.BALANCE,
        SkinControl.EQ_PREAMP, SkinControl.EQ_BAND, SkinControl.PL_SCROLL -> 30
        else -> 60
    }

    fun expand(hotspots: List<Hotspot>, minTouchPx: Float): List<Hotspot> {
        if (minTouchPx <= 0f) return hotspots
        return hotspots.map { spot ->
            val halfW = halfExtent(spot.screenRight - spot.screenLeft, minTouchPx, generous = spot.control in verticalSliders)
            val halfH = halfExtent(spot.screenBottom - spot.screenTop, minTouchPx, generous = spot.control in horizontalSliders)
            val extraW = if (spot.control in horizontalSliders) minTouchPx * 0.25f else 0f
            val extraH = if (spot.control in verticalSliders) minTouchPx * 0.2f else 0f
            spot.copy(
                touchLeft = spot.centerX - halfW - extraW,
                touchRight = spot.centerX + halfW + extraW,
                touchTop = spot.centerY - halfH - extraH,
                touchBottom = spot.centerY + halfH + extraH,
            )
        }
    }

    private fun halfExtent(visual: Float, minTouchPx: Float, generous: Boolean): Float {
        val min = if (generous) minTouchPx * 1.5f else minTouchPx
        return max(visual, min) / 2f
    }
}

object PlaylistScroll {
    fun clamp(offset: Int, visible: Int, total: Int): Int =
        offset.coerceIn(0, (total - visible).coerceAtLeast(0))

    fun scrollBy(offset: Int, delta: Int, visible: Int, total: Int): Int =
        clamp(offset + delta, visible, total)

    /**
     * Whole rows in [dy] screen pixels. Truncates toward zero.
     * floor() would turn any negative fraction into a full row, so a finger moving up
     * scrolled a row on every tiny sample while a finger moving down waited for a whole row.
     */
    fun rowsForPixels(dy: Float, scale: Float): Int {
        val row = PlGeom.ROW * scale
        if (row <= 0f) return 0
        return (dy / row).toInt()
    }
}

object LayoutEngine {
    fun layout(req: LayoutRequest): LayoutResult =
        if (req.landscape) landscape(req) else portrait(req)

    private fun portrait(req: LayoutRequest): LayoutResult {
        val mainH = if (req.shadeMain) MainGeom.SHADE_H else MainGeom.H
        val eqH = eqHeight(req)
        val fit = req.viewportWidth / MainGeom.W.toFloat()
        val minStack = mainH + eqH + if (req.showPlaylist) PlGeom.MIN_H else 0
        val scale = chooseScale(fit, req.scaleMode, req.viewportHeight, minStack)
        val chrome = mainH + eqH
        val playlistH = if (!req.showPlaylist) 0 else {
            val avail = floor(req.viewportHeight / scale - chrome).toInt()
            max(PlGeom.MIN_H, avail)
        }
        val left = ((req.viewportWidth - MainGeom.W * scale) / 2f).coerceAtLeast(0f)
        return placeColumn(req, scale, left, 0f, mainH, eqH, playlistH, right = null)
    }

    private fun landscape(req: LayoutRequest): LayoutResult {
        val mainH = if (req.shadeMain) MainGeom.SHADE_H else MainGeom.H
        val eqH = eqHeight(req)
        val short = if (req.showPlaylist) PlGeom.SHORT_H else 0
        val target = (mainH + eqH + short).coerceAtLeast(1)
        var scale = req.viewportHeight / target.toFloat()
        val maxLeft = req.viewportWidth * 0.5f
        if (MainGeom.W * scale > maxLeft) scale = maxLeft / MainGeom.W.toFloat()
        if (req.scaleMode == ScaleMode.INTEGER) {
            val whole = floor(scale).toInt()
            if (whole >= 1) scale = whole.toFloat()
        }
        scale = scale.coerceAtLeast(0.25f)
        val playlistH = if (!req.showPlaylist) 0 else {
            val remain = req.viewportHeight - (mainH + eqH) * scale
            max(PlGeom.MIN_H, floor(remain / scale).toInt())
        }
        val leftWidth = MainGeom.W * scale
        val rightPx = (req.viewportWidth - leftWidth).coerceAtLeast(0f)
        val rightSkinW = max(PlGeom.MIN_W, floor(rightPx / scale).toInt())
        val rightSkinH = max(PlGeom.MIN_H, floor(req.viewportHeight / scale).toInt())
        val right = RightPane(rightSkinW, rightSkinH, leftWidth)
        return placeColumn(req, scale, 0f, 0f, mainH, eqH, playlistH, right)
    }

    private fun placeColumn(
        req: LayoutRequest,
        scale: Float,
        originX: Float,
        originY: Float,
        mainH: Int,
        eqH: Int,
        playlistH: Int,
        right: RightPane?,
    ): LayoutResult {
        val windows = mutableListOf<PlacedWindow>()
        val hotspots = mutableListOf<Hotspot>()
        var y = 0
        val main = window(SkinWindow.MAIN, MainGeom.W, mainH, originX, originY + y * scale - req.stackScroll, scale)
        windows += main
        hotspots += mainHotspots(main, req.shadeMain)
        y += mainH
        if (eqH > 0) {
            val eq = window(SkinWindow.EQUALIZER, EqGeom.W, eqH, originX, originY + y * scale - req.stackScroll, scale)
            windows += eq
            hotspots += eqHotspots(eq, req.shadeEq)
            y += eqH
        }
        if (playlistH > 0) {
            val pl = window(SkinWindow.PLAYLIST, MainGeom.W, playlistH, originX, originY + y * scale - req.stackScroll, scale)
            windows += pl
            hotspots += playlistHotspots(pl, req.scrollLeft, req.trackCount, true)
            y += playlistH
        }
        var contentW = (originX + MainGeom.W * scale).roundToInt()
        if (right != null) {
            val lib = window(
                SkinWindow.LIBRARY,
                right.skinW,
                right.skinH,
                right.screenX,
                originY - req.stackScroll,
                scale,
            )
            windows += lib
            if (req.rightPanel == RightPanelContent.VISUALIZER) {
                hotspots += add(lib, SkinControl.VISUALIZER, RectI(0, 0, right.skinW, right.skinH))
            } else {
                val showRows = req.rightPanel == RightPanelContent.FULL_PLAYLIST
                hotspots += playlistHotspots(lib, req.scrollRight, req.trackCount, showRows)
            }
            contentW = req.viewportWidth
        }
        val contentH = max(req.viewportHeight, (y * scale).roundToInt())
        return LayoutResult(scale, contentW, contentH, windows, TouchTargets.expand(hotspots, req.minTouchPx))
    }

    private fun window(id: SkinWindow, skinW: Int, skinH: Int, x: Float, y: Float, scale: Float) = PlacedWindow(
        id = id,
        skinW = skinW,
        skinH = skinH,
        screenX = x,
        screenY = y,
        screenW = skinW * scale,
        screenH = skinH * scale,
        scale = scale,
    )

    private fun eqHeight(req: LayoutRequest): Int = when {
        !req.showEq -> 0
        req.shadeEq -> EqGeom.SHADE_H
        else -> EqGeom.H
    }

    private fun chooseScale(fit: Float, mode: ScaleMode, viewportHeight: Int, minStackSkin: Int): Float {
        if (mode == ScaleMode.INTEGER) {
            val whole = floor(fit).toInt()
            if (whole >= 1) return whole.toFloat()
        }
        return fit.coerceAtLeast(0.25f)
    }

    private fun add(window: PlacedWindow, control: SkinControl, skin: RectI, extra: Int = 0): Hotspot {
        val s = window.scale
        return Hotspot(
            window = window.id,
            control = control,
            skin = skin,
            screenLeft = window.screenX + skin.x * s,
            screenTop = window.screenY + skin.y * s,
            screenRight = window.screenX + skin.right * s,
            screenBottom = window.screenY + skin.bottom * s,
            extra = extra,
        )
    }

    private fun mainHotspots(window: PlacedWindow, shade: Boolean): List<Hotspot> {
        if (shade) {
            return listOf(
                add(window, SkinControl.SHADE, MainGeom.shade),
                add(window, SkinControl.CLOSE, MainGeom.close),
                add(window, SkinControl.PREV, MainGeom.shadePrevious),
                add(window, SkinControl.PLAY, MainGeom.shadePlay),
                add(window, SkinControl.PAUSE, MainGeom.shadePause),
                add(window, SkinControl.STOP, MainGeom.shadeStop),
                add(window, SkinControl.NEXT, MainGeom.shadeNext),
                add(window, SkinControl.EJECT, MainGeom.shadeEject),
                add(window, SkinControl.SEEK, MainGeom.shadeSeek),
            )
        }
        return listOf(
            add(window, SkinControl.MENU, MainGeom.menu),
            add(window, SkinControl.MINIMIZE, MainGeom.minimize),
            add(window, SkinControl.SHADE, MainGeom.shade),
            add(window, SkinControl.CLOSE, MainGeom.close),
            add(window, SkinControl.CLUTTER_O, MainGeom.clutterO),
            add(window, SkinControl.CLUTTER_A, MainGeom.clutterA),
            add(window, SkinControl.CLUTTER_I, MainGeom.clutterI),
            add(window, SkinControl.CLUTTER_D, MainGeom.clutterD),
            add(window, SkinControl.CLUTTER_V, MainGeom.clutterV),
            add(window, SkinControl.TIME, MainGeom.time),
            add(window, SkinControl.VISUALIZER, MainGeom.visualizer),
            add(window, SkinControl.VOLUME, MainGeom.volume),
            add(window, SkinControl.BALANCE, MainGeom.balance),
            add(window, SkinControl.EQ_TOGGLE, MainGeom.eq),
            add(window, SkinControl.PL_TOGGLE, MainGeom.playlist),
            add(window, SkinControl.SEEK, MainGeom.seek),
            add(window, SkinControl.PREV, MainGeom.previous),
            add(window, SkinControl.PLAY, MainGeom.play),
            add(window, SkinControl.PAUSE, MainGeom.pause),
            add(window, SkinControl.STOP, MainGeom.stop),
            add(window, SkinControl.NEXT, MainGeom.next),
            add(window, SkinControl.EJECT, MainGeom.eject),
            add(window, SkinControl.SHUFFLE, MainGeom.shuffle),
            add(window, SkinControl.REPEAT, MainGeom.repeat),
            add(window, SkinControl.TITLE, MainGeom.title),
        )
    }

    private fun eqHotspots(window: PlacedWindow, shade: Boolean): List<Hotspot> {
        if (shade) {
            return listOf(
                add(window, SkinControl.EQ_SHADE, EqGeom.shade),
                add(window, SkinControl.EQ_CLOSE, EqGeom.close),
                add(window, SkinControl.VOLUME, EqGeom.shadeVolume),
                add(window, SkinControl.BALANCE, EqGeom.shadeBalance),
            )
        }
        val spots = mutableListOf(
            add(window, SkinControl.EQ_CLOSE, EqGeom.close),
            add(window, SkinControl.EQ_SHADE, EqGeom.shade),
            add(window, SkinControl.EQ_ON, EqGeom.on),
            add(window, SkinControl.EQ_AUTO, EqGeom.auto),
            add(window, SkinControl.EQ_PRESETS, EqGeom.presets),
            add(window, SkinControl.EQ_PREAMP, EqGeom.preamp),
            add(window, SkinControl.TITLE, EqGeom.title),
        )
        for (i in 0 until 10) spots += add(window, SkinControl.EQ_BAND, EqGeom.band(i), i)
        return spots
    }

    private fun playlistHotspots(
        window: PlacedWindow,
        scroll: Int,
        trackCount: Int,
        showRows: Boolean,
    ): List<Hotspot> {
        val w = window.skinW
        val h = window.skinH
        val spots = mutableListOf(
            add(window, SkinControl.CLOSE, PlGeom.closeButton(w)),
            add(window, SkinControl.SHADE, PlGeom.shadeButton(w)),
            add(window, SkinControl.PL_ADD, PlGeom.addButton(h)),
            add(window, SkinControl.PL_REM, PlGeom.remButton(h)),
            add(window, SkinControl.PL_SEL, PlGeom.selButton(h)),
            add(window, SkinControl.PL_MISC, PlGeom.miscButton(h)),
            add(window, SkinControl.PL_LIST, PlGeom.listButton(w, h)),
            add(window, SkinControl.PL_SCROLL_UP, PlGeom.scrollUp(w, h)),
            add(window, SkinControl.PL_SCROLL_DOWN, PlGeom.scrollDown(w, h)),
            add(window, SkinControl.PL_SCROLL, PlGeom.scrollTrack(w, h)),
        )
        if (showRows) {
            val visible = PlGeom.visibleRows(h)
            val maxScroll = (trackCount - visible).coerceAtLeast(0)
            val top = scroll.coerceIn(0, maxScroll)
            for (i in 0 until visible) {
                val index = top + i
                if (index >= trackCount) break
                spots += add(window, SkinControl.PL_TRACK, PlGeom.rowRect(w, h, i), index)
            }
        }
        return spots
    }

    private data class RightPane(val skinW: Int, val skinH: Int, val screenX: Float)
}
