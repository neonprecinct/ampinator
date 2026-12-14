// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Places a skin's own sprites. It does not scale, and it does not invent bitmaps.
 * A missing sheet is simply absent from the draw list; [ArgbBuffer] fills that gap
 * from the default skin when the caller passes a fallback resolver.
 */
object FrameComposer {
    fun main(state: RenderState, visColors: List<Rgb> = SkinDefaults.visColors, numbersEx: Boolean = true): List<DrawOp> {
        if (state.shadeMain) return shadeMain(state)
        val ops = Ops()
        ops.blit("MAIN", "MAIN_WINDOW_BACKGROUND", 0, 0)
        val title = if (state.focused == SkinWindow.MAIN) "MAIN_TITLE_BAR_SELECTED" else "MAIN_TITLE_BAR"
        ops.blit("TITLEBAR", title, 0, 0)
        ops.button("TITLEBAR", "MAIN_OPTIONS_BUTTON", "MAIN_OPTIONS_BUTTON_DEPRESSED", MainGeom.menu, state.pressed == SkinControl.MENU)
        ops.button("TITLEBAR", "MAIN_MINIMIZE_BUTTON", "MAIN_MINIMIZE_BUTTON_DEPRESSED", MainGeom.minimize, state.pressed == SkinControl.MINIMIZE)
        ops.button("TITLEBAR", "MAIN_SHADE_BUTTON", "MAIN_SHADE_BUTTON_DEPRESSED", MainGeom.shade, state.pressed == SkinControl.SHADE)
        ops.button("TITLEBAR", "MAIN_CLOSE_BUTTON", "MAIN_CLOSE_BUTTON_DEPRESSED", MainGeom.close, state.pressed == SkinControl.CLOSE)
        ops.blit("TITLEBAR", "MAIN_CLUTTER_BAR_BACKGROUND", 10, 22)
        clutter(ops, state)

        if (state.status != TransportStatus.STOPPED && !state.blinkOff) {
            drawTime(ops, state, numbersEx)
            val indicator = when (state.status) {
                TransportStatus.PLAYING -> "MAIN_PLAYING_INDICATOR"
                TransportStatus.PAUSED -> "MAIN_PAUSED_INDICATOR"
                TransportStatus.STOPPED -> "MAIN_STOPPED_INDICATOR"
            }
            ops.blit("PLAYPAUS", indicator, 26, 28)
        }
        if (state.vis != null && state.vis.mode != VisMode.OFF) {
            ops.px(MainGeom.visualizer.x, MainGeom.visualizer.y, VisualizerPixels.WIDTH, VisualizerPixels.HEIGHT, VisualizerPixels.paint(state.vis, visColors))
        }
        val message = state.banner ?: state.title
        val shift = if (state.banner != null) 0 else state.marqueePx
        ops.glyphs(Marquee.loopText(message), MainGeom.marquee.x - shift, MainGeom.marquee.y, null, MainGeom.marquee)
        if (state.status != TransportStatus.STOPPED) {
            if (state.kbps.isNotEmpty()) ops.glyphs(state.kbps, MainGeom.kbps.x, MainGeom.kbps.y, null, MainGeom.kbps)
            if (state.khz.isNotEmpty()) ops.glyphs(state.khz, MainGeom.khz.x, MainGeom.khz.y, null, MainGeom.khz)
        }
        ops.blit(
            "MONOSTER",
            if (state.channels >= 2) "MAIN_STEREO_SELECTED" else "MAIN_STEREO",
            MainGeom.stereo.x,
            MainGeom.stereo.y,
        )
        ops.blit(
            "MONOSTER",
            if (state.channels == 1) "MAIN_MONO_SELECTED" else "MAIN_MONO",
            MainGeom.mono.x,
            MainGeom.mono.y,
        )

        val volY = SliderMath.volumeSourceY(state.volume)
        if (volY != null) ops.raw("volume", 0, volY, 68, 15, MainGeom.volume.x, MainGeom.volume.y)
        val volThumb = if (state.pressed == SkinControl.VOLUME) "MAIN_VOLUME_THUMB_SELECTED" else "MAIN_VOLUME_THUMB"
        val volSprite = SpriteCatalog.sprite("VOLUME", volThumb)
        if (volSprite != null) {
            val tx = SliderMath.thumbX(MainGeom.volume.x, 68, 14, state.volume / 100f)
            ops.raw("volume", volSprite.x, volSprite.y, volSprite.w, volSprite.h, tx, MainGeom.volume.y + 1)
        }
        ops.raw("balance", 9, SliderMath.balanceSourceY(state.balance), 38, 15, MainGeom.balance.x, MainGeom.balance.y)
        val balThumb = if (state.pressed == SkinControl.BALANCE) "MAIN_BALANCE_THUMB_ACTIVE" else "MAIN_BALANCE_THUMB"
        val balSprite = SpriteCatalog.sprite("BALANCE", balThumb)
        if (balSprite != null) {
            val fraction = (state.balance.coerceIn(-100, 100) + 100) / 200f
            val tx = SliderMath.thumbX(MainGeom.balance.x, 38, 14, fraction)
            ops.raw("balance", balSprite.x, balSprite.y, balSprite.w, balSprite.h, tx, MainGeom.balance.y + 1)
        }

        ops.button(
            "SHUFREP",
            if (state.eqVisible) "MAIN_EQ_BUTTON_SELECTED" else "MAIN_EQ_BUTTON",
            if (state.eqVisible) "MAIN_EQ_BUTTON_DEPRESSED_SELECTED" else "MAIN_EQ_BUTTON_DEPRESSED",
            MainGeom.eq,
            state.pressed == SkinControl.EQ_TOGGLE,
        )
        ops.button(
            "SHUFREP",
            if (state.plVisible) "MAIN_PLAYLIST_BUTTON_SELECTED" else "MAIN_PLAYLIST_BUTTON",
            if (state.plVisible) "MAIN_PLAYLIST_BUTTON_DEPRESSED_SELECTED" else "MAIN_PLAYLIST_BUTTON_DEPRESSED",
            MainGeom.playlist,
            state.pressed == SkinControl.PL_TOGGLE,
        )
        ops.blit("POSBAR", "MAIN_POSITION_SLIDER_BACKGROUND", MainGeom.seek.x, MainGeom.seek.y)
        if (state.status != TransportStatus.STOPPED && state.durationMs > 0) {
            val fraction = (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
            val name = if (state.pressed == SkinControl.SEEK) "MAIN_POSITION_SLIDER_THUMB_SELECTED" else "MAIN_POSITION_SLIDER_THUMB"
            val thumb = SpriteCatalog.sprite("POSBAR", name)
            if (thumb != null) {
                val tx = SliderMath.thumbX(MainGeom.seek.x, 248, 29, fraction)
                ops.raw("posbar", thumb.x, thumb.y, thumb.w, thumb.h, tx, MainGeom.seek.y)
            }
        }
        transport(ops, state)
        val shuf = quad(
            state.shuffle,
            state.pressed == SkinControl.SHUFFLE,
            "MAIN_SHUFFLE_BUTTON",
            "MAIN_SHUFFLE_BUTTON_DEPRESSED",
            "MAIN_SHUFFLE_BUTTON_SELECTED",
            "MAIN_SHUFFLE_BUTTON_SELECTED_DEPRESSED",
        )
        val rep = quad(
            state.repeatOn,
            state.pressed == SkinControl.REPEAT,
            "MAIN_REPEAT_BUTTON",
            "MAIN_REPEAT_BUTTON_DEPRESSED",
            "MAIN_REPEAT_BUTTON_SELECTED",
            "MAIN_REPEAT_BUTTON_SELECTED_DEPRESSED",
        )
        ops.blit("SHUFREP", shuf, MainGeom.shuffle.x, MainGeom.shuffle.y)
        ops.blit("SHUFREP", rep, MainGeom.repeat.x, MainGeom.repeat.y)
        return ops.list
    }

    fun equalizer(state: RenderState, graphColors: IntArray? = null): List<DrawOp> {
        if (state.shadeEq) return shadeEq(state)
        val ops = Ops()
        ops.blit("EQMAIN", "EQ_WINDOW_BACKGROUND", 0, 0)
        val title = if (state.focused == SkinWindow.EQUALIZER) "EQ_TITLE_BAR_SELECTED" else "EQ_TITLE_BAR"
        ops.blit("EQMAIN", title, 0, 0)
        ops.button("EQMAIN", "EQ_CLOSE_BUTTON", "EQ_CLOSE_BUTTON_ACTIVE", EqGeom.close, state.pressed == SkinControl.EQ_CLOSE)
        val on = quad(state.eqOn, state.pressed == SkinControl.EQ_ON, "EQ_ON_BUTTON", "EQ_ON_BUTTON_DEPRESSED", "EQ_ON_BUTTON_SELECTED", "EQ_ON_BUTTON_SELECTED_DEPRESSED")
        val auto = quad(state.eqAuto, state.pressed == SkinControl.EQ_AUTO, "EQ_AUTO_BUTTON", "EQ_AUTO_BUTTON_DEPRESSED", "EQ_AUTO_BUTTON_SELECTED", "EQ_AUTO_BUTTON_SELECTED_DEPRESSED")
        ops.blit("EQMAIN", on, EqGeom.on.x, EqGeom.on.y)
        ops.blit("EQMAIN", auto, EqGeom.auto.x, EqGeom.auto.y)
        ops.blit("EQMAIN", "EQ_GRAPH_BACKGROUND", EqGeom.graph.x, EqGeom.graph.y)
        ops.px(EqGeom.graph.x, EqGeom.graph.y, EqGeom.graph.w, EqGeom.graph.h, eqGraph(state, graphColors))
        val preset = if (state.pressed == SkinControl.EQ_PRESETS) "EQ_PRESETS_BUTTON_SELECTED" else "EQ_PRESETS_BUTTON"
        ops.blit("EQMAIN", preset, EqGeom.presets.x, EqGeom.presets.y)
        slider(ops, EqGeom.preamp, state.bands.getOrElse(0) { 50 }, state.pressed == SkinControl.EQ_PREAMP)
        for (i in 0 until 10) {
            slider(ops, EqGeom.band(i), state.bands.getOrElse(i + 1) { 50 }, state.pressed == SkinControl.EQ_BAND && state.pressedExtra == i)
        }
        return ops.list
    }

    fun playlist(
        state: RenderState,
        width: Int,
        height: Int,
        window: SkinWindow,
        scroll: Int,
        showRows: Boolean,
    ): List<DrawOp> {
        val w = width.coerceAtLeast(80)
        val h = height.coerceAtLeast(PlGeom.MIN_H)
        val ops = Ops()
        val active = state.focused == window
        pleditChrome(ops, w, h, active)

        val rows = if (showRows) state.rows else emptyList()
        val visible = PlGeom.visibleRows(h)
        val maxScroll = (rows.size - visible).coerceAtLeast(0)
        val clamped = scroll.coerceIn(0, maxScroll)
        val track = PlGeom.scrollTrack(w, h)
        val travel = (track.h - 18).coerceAtLeast(0)
        val handleY = track.y + if (maxScroll == 0) 0 else (clamped / maxScroll.toFloat() * travel).roundToInt()
        val handle = if (state.pressed == SkinControl.PL_SCROLL && state.focused == window) "PLAYLIST_SCROLL_HANDLE_SELECTED" else "PLAYLIST_SCROLL_HANDLE"
        ops.blit("PLEDIT", handle, track.x, handleY)

        if (showRows && rows.isEmpty()) {
            val clip = RectI(PlGeom.LEFT, PlGeom.TOP, w - PlGeom.LEFT - PlGeom.RIGHT, h - PlGeom.TOP - PlGeom.BOTTOM)
            ops.glyphs("NO FILES", PlGeom.LEFT + 4, PlGeom.TOP + 6, null, clip)
        }
        return paintRows(ops, state, w, h, window, scroll.coerceIn(0, maxScroll), showRows)
    }

    private fun paintRows(ops: Ops, state: RenderState, w: Int, h: Int, window: SkinWindow, scroll: Int, showRows: Boolean): List<DrawOp> {
        if (showRows) {
            val visible = PlGeom.visibleRows(h)
            for (i in 0 until visible) {
                val index = scroll + i
                if (index !in state.rows.indices) break
                val row = state.rows[index]
                val rect = PlGeom.rowRect(w, h, i)
                if (row.selected) {
                    ops.fill(1, rect.x, rect.y, rect.w, rect.h)
                }
                val text = "${index + 1}. ${row.title}"
                val clip = RectI(rect.x + 2, rect.y, (rect.w - 8 - row.duration.length * 5).coerceAtLeast(10), rect.h)
                ops.glyphsMarked(text, rect.x + 2, rect.y + 3, row.current, clip)
                val durX = rect.right - 4 - row.duration.length * Glyphs.WIDTH
                ops.glyphsMarked(row.duration, durX, rect.y + 3, row.current, RectI(rect.x, rect.y, rect.w - 2, rect.h))
            }
        }
        ops.glyphs(state.totalLabel, (w - 150 + 6).coerceAtLeast(0), h - PlGeom.BOTTOM + 12, null, RectI(0, h - PlGeom.BOTTOM, w, PlGeom.BOTTOM))
        return ops.list
    }

    private fun shadeMain(state: RenderState): List<DrawOp> {
        val ops = Ops()
        val bar = if (state.focused == SkinWindow.MAIN) "MAIN_SHADE_BACKGROUND_SELECTED" else "MAIN_SHADE_BACKGROUND"
        ops.blit("TITLEBAR", bar, 0, 0)
        val shadeName = if (state.pressed == SkinControl.SHADE) "MAIN_SHADE_BUTTON_SELECTED_DEPRESSED" else "MAIN_SHADE_BUTTON_SELECTED"
        ops.blit("TITLEBAR", shadeName, MainGeom.shade.x, MainGeom.shade.y)
        ops.button("TITLEBAR", "MAIN_CLOSE_BUTTON", "MAIN_CLOSE_BUTTON_DEPRESSED", MainGeom.close, state.pressed == SkinControl.CLOSE)
        ops.blit("TITLEBAR", "MAIN_SHADE_POSITION_BACKGROUND", MainGeom.shadeSeek.x, MainGeom.shadeSeek.y)
        if (state.durationMs > 0 && state.status != TransportStatus.STOPPED) {
            val fraction = (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f)
            val name = when {
                fraction < 0.33f -> "MAIN_SHADE_POSITION_THUMB_LEFT"
                fraction > 0.66f -> "MAIN_SHADE_POSITION_THUMB_RIGHT"
                else -> "MAIN_SHADE_POSITION_THUMB"
            }
            val sprite = SpriteCatalog.sprite("TITLEBAR", name)
            if (sprite != null) {
                val tx = SliderMath.thumbX(MainGeom.shadeSeek.x, 17, 3, fraction)
                ops.raw("titlebar", sprite.x, sprite.y, sprite.w, sprite.h, tx, MainGeom.shadeSeek.y)
            }
        }
        return ops.list
    }

    private fun shadeEq(state: RenderState): List<DrawOp> {
        val ops = Ops()
        val bar = if (state.focused == SkinWindow.EQUALIZER) "EQ_SHADE_BACKGROUND_SELECTED" else "EQ_SHADE_BACKGROUND"
        ops.blit("EQ_EX", bar, 0, 0)
        if (SpriteCatalog.sprite("EQ_EX", bar) == null) {
            ops.blit("EQMAIN", if (state.focused == SkinWindow.EQUALIZER) "EQ_TITLE_BAR_SELECTED" else "EQ_TITLE_BAR", 0, 0)
        }
        ops.blit("EQ_EX", "EQ_MAXIMIZE_BUTTON_ACTIVE", EqGeom.shade.x, EqGeom.shade.y)
        ops.button("EQ_EX", "EQ_SHADE_CLOSE_BUTTON", "EQ_SHADE_CLOSE_BUTTON_ACTIVE", EqGeom.close, state.pressed == SkinControl.EQ_CLOSE)
        return ops.list
    }

    private fun transport(ops: Ops, state: RenderState) {
        fun b(normal: String, active: String, rect: RectI, control: SkinControl) {
            ops.button("CBUTTONS", normal, active, rect, state.pressed == control)
        }
        b("MAIN_PREVIOUS_BUTTON", "MAIN_PREVIOUS_BUTTON_ACTIVE", MainGeom.previous, SkinControl.PREV)
        b("MAIN_PLAY_BUTTON", "MAIN_PLAY_BUTTON_ACTIVE", MainGeom.play, SkinControl.PLAY)
        b("MAIN_PAUSE_BUTTON", "MAIN_PAUSE_BUTTON_ACTIVE", MainGeom.pause, SkinControl.PAUSE)
        b("MAIN_STOP_BUTTON", "MAIN_STOP_BUTTON_ACTIVE", MainGeom.stop, SkinControl.STOP)
        b("MAIN_NEXT_BUTTON", "MAIN_NEXT_BUTTON_ACTIVE", MainGeom.next, SkinControl.NEXT)
        b("MAIN_EJECT_BUTTON", "MAIN_EJECT_BUTTON_ACTIVE", MainGeom.eject, SkinControl.EJECT)
    }

    private fun clutter(ops: Ops, state: RenderState) {
        fun mark(name: String, rect: RectI, control: SkinControl) {
            if (state.pressed == control) ops.blit("TITLEBAR", name, rect.x, rect.y)
        }
        mark("MAIN_CLUTTER_BAR_BUTTON_O_SELECTED", MainGeom.clutterO, SkinControl.CLUTTER_O)
        mark("MAIN_CLUTTER_BAR_BUTTON_A_SELECTED", MainGeom.clutterA, SkinControl.CLUTTER_A)
        mark("MAIN_CLUTTER_BAR_BUTTON_I_SELECTED", MainGeom.clutterI, SkinControl.CLUTTER_I)
        mark("MAIN_CLUTTER_BAR_BUTTON_D_SELECTED", MainGeom.clutterD, SkinControl.CLUTTER_D)
        mark("MAIN_CLUTTER_BAR_BUTTON_V_SELECTED", MainGeom.clutterV, SkinControl.CLUTTER_V)
    }

    private fun slider(ops: Ops, rect: RectI, value: Int, pressed: Boolean) {
        val (col, row) = SliderMath.eqCell(value)
        ops.raw("eqmain", 13 + col * 15, 164 + row * 65, 14, 63, rect.x, rect.y)
        val thumb = if (pressed) "EQ_SLIDER_THUMB_SELECTED" else "EQ_SLIDER_THUMB"
        val sprite = SpriteCatalog.sprite("EQMAIN", thumb) ?: return
        ops.raw("eqmain", sprite.x, sprite.y, sprite.w, sprite.h, rect.x + 1, SliderMath.eqThumbY(rect.y, value))
    }

    private fun tileH(ops: Ops, sheet: String, name: String, from: Int, to: Int, y: Int) {
        val sprite = SpriteCatalog.sprite(sheet, name) ?: return
        var x = from
        while (x < to) {
            val sw = min(sprite.w, to - x)
            ops.raw(SpriteCatalog.sheetKey(sheet), sprite.x, sprite.y, sw, sprite.h, x, y)
            x += sw
        }
    }

    private fun tileV(ops: Ops, sheet: String, name: String, x: Int, y: Int, height: Int) {
        val sprite = SpriteCatalog.sprite(sheet, name) ?: return
        var yy = y
        val end = y + height
        while (yy < end) {
            val sh = min(sprite.h, end - yy)
            ops.raw(SpriteCatalog.sheetKey(sheet), sprite.x, sprite.y, sprite.w, sh, x, yy)
            yy += sh
        }
    }

    private fun drawTime(ops: Ops, state: RenderState, numbersEx: Boolean) {
        val shown = if (state.remaining) (state.durationMs - state.positionMs).coerceAtLeast(0) else state.positionMs.coerceAtLeast(0)
        val totalSec = (shown / 1000L).toInt()
        val minutes = (totalSec / 60).coerceAtMost(99)
        val seconds = totalSec % 60
        val digits = charArrayOf(
            ('0'.code + minutes / 10).toChar(),
            ('0'.code + minutes % 10).toChar(),
            ('0'.code + seconds / 10).toChar(),
            ('0'.code + seconds % 10).toChar(),
        )
        val sheet = if (numbersEx) "NUMS_EX" else "NUMBERS"
        val suffix = if (numbersEx) "_EX" else ""
        if (state.remaining && numbersEx) {
            ops.blit("NUMS_EX", "MINUS_SIGN_EX", MainGeom.MINUS_X, MainGeom.DIGIT_Y)
        }
        digits.forEachIndexed { index, ch ->
            ops.blit(sheet, "DIGIT_$ch$suffix", MainGeom.digitX[index], MainGeom.DIGIT_Y)
        }
    }

    private fun quad(selected: Boolean, pressed: Boolean, normal: String, down: String, on: String, onDown: String): String =
        when {
            selected && pressed -> onDown
            selected -> on
            pressed -> down
            else -> normal
        }

    /**
     * Selected-row and current-track colors are applied by [recolorPlaylist], because the
     * composer does not own the decoded pledit palette at blit time... it does, via this hook.
     * Call after [playlist] if you want the placeholder fills replaced. The Android view and the
     * tests both call [composePlaylist], which does it in one step.
     */
    /** Pledit frame with a black interior. The plugin surface is drawn on top of this. */
    fun pluginFrame(width: Int, height: Int, focused: Boolean): List<DrawOp> {
        val w = width.coerceAtLeast(80)
        val h = height.coerceAtLeast(PlGeom.MIN_H)
        val ops = Ops()
        pleditChrome(ops, w, h, focused)
        ops.fill(0xFF000000.toInt(), PlGeom.LEFT, PlGeom.TOP, (w - PlGeom.LEFT - PlGeom.RIGHT).coerceAtLeast(1), (h - PlGeom.TOP - PlGeom.BOTTOM).coerceAtLeast(1))
        return ops.list
    }

    /** Pledit frame with the analyzer scaled into the list area. Used by layout previews. */
    fun visualizerPane(
        state: RenderState,
        visColors: List<Rgb> = SkinDefaults.visColors,
        width: Int,
        height: Int,
        window: SkinWindow = SkinWindow.LIBRARY,
    ): List<DrawOp> {
        val w = width.coerceAtLeast(80)
        val h = height.coerceAtLeast(PlGeom.MIN_H)
        val ops = Ops()
        pleditChrome(ops, w, h, state.focused == window)
        val frame = state.vis ?: VisFrame(VisMode.OFF, IntArray(19), IntArray(VisualizerPixels.WIDTH), IntArray(19))
        val interiorW = (w - PlGeom.LEFT - PlGeom.RIGHT).coerceAtLeast(1)
        val interiorH = (h - PlGeom.TOP - PlGeom.BOTTOM).coerceAtLeast(1)
        ops.px(PlGeom.LEFT, PlGeom.TOP, interiorW, interiorH, VisualizerPixels.scale(frame, visColors, interiorW, interiorH))
        return ops.list
    }

    private fun pleditChrome(ops: Ops, w: Int, h: Int, active: Boolean) {
        ops.fill(0xFF000000.toInt(), 0, 0, w, h)
        val left = if (active) "PLAYLIST_TOP_LEFT_SELECTED" else "PLAYLIST_TOP_LEFT_CORNER"
        val tile = if (active) "PLAYLIST_TOP_TILE_SELECTED" else "PLAYLIST_TOP_TILE"
        val title = if (active) "PLAYLIST_TITLE_BAR_SELECTED" else "PLAYLIST_TITLE_BAR"
        val right = if (active) "PLAYLIST_TOP_RIGHT_CORNER_SELECTED" else "PLAYLIST_TOP_RIGHT_CORNER"
        ops.blit("PLEDIT", left, 0, 0)
        val titleX = ((w - 100) / 2).coerceIn(25, (w - 125).coerceAtLeast(25))
        tileH(ops, "PLEDIT", tile, 25, titleX, 0)
        ops.blit("PLEDIT", title, titleX, 0)
        tileH(ops, "PLEDIT", tile, titleX + 100, w - 25, 0)
        ops.blit("PLEDIT", right, w - 25, 0)
        tileV(ops, "PLEDIT", "PLAYLIST_LEFT_TILE", 0, PlGeom.TOP, h - PlGeom.TOP - PlGeom.BOTTOM)
        tileV(ops, "PLEDIT", "PLAYLIST_RIGHT_TILE", w - 20, PlGeom.TOP, h - PlGeom.TOP - PlGeom.BOTTOM)
        ops.blit("PLEDIT", "PLAYLIST_BOTTOM_LEFT_CORNER", 0, h - PlGeom.BOTTOM)
        if (w > 275) tileH(ops, "PLEDIT", "PLAYLIST_BOTTOM_TILE", 125, w - 150, h - PlGeom.BOTTOM)
        ops.blit("PLEDIT", "PLAYLIST_BOTTOM_RIGHT_CORNER", (w - 150).coerceAtLeast(0), h - PlGeom.BOTTOM)
    }

    fun composePlaylist(
        state: RenderState,
        style: PlaylistStyle,
        width: Int,
        height: Int,
        window: SkinWindow,
        scroll: Int,
        showRows: Boolean,
    ): List<DrawOp> {
        val raw = playlist(state, width, height, window, scroll, showRows)
        return raw.map { op ->
            when (op) {
                is DrawOp.Fill -> if (op.color == 1) DrawOp.Fill(style.selectedBg, op.x, op.y, op.w, op.h) else op
                is DrawOp.Glyphs -> when (op.color) {
                    CURRENT_MARK -> DrawOp.Glyphs(op.text, op.x, op.y, GlyphContrast.readable(style.current, style.normalBg, style.selectedBg), op.clip)
                    NORMAL_MARK -> DrawOp.Glyphs(op.text, op.x, op.y, GlyphContrast.readable(style.normal, style.normalBg, style.selectedBg), op.clip)
                    else -> op
                }
                else -> op
            }
        }.also { ops ->
            // Interior background sits under the frame: insert it after the initial black fill.
        }.let { ops ->
            val bg = DrawOp.Fill(style.normalBg, PlGeom.LEFT, PlGeom.TOP, (width - PlGeom.LEFT - PlGeom.RIGHT).coerceAtLeast(1), (height - PlGeom.TOP - PlGeom.BOTTOM).coerceAtLeast(1))
            listOf(ops.first()) + bg + ops.drop(1)
        }
    }

    private const val CURRENT_MARK = 0x01000001
    private const val NORMAL_MARK = 0x01000002

    private class Ops {
        val list = ArrayList<DrawOp>()

        fun blit(sheet: String, name: String, dx: Int, dy: Int) {
            val sprite = SpriteCatalog.sprite(sheet, name) ?: return
            raw(SpriteCatalog.sheetKey(sheet), sprite.x, sprite.y, sprite.w, sprite.h, dx, dy)
        }

        fun raw(sheet: String, sx: Int, sy: Int, sw: Int, sh: Int, dx: Int, dy: Int) {
            if (sw <= 0 || sh <= 0) return
            list += DrawOp.Blit(sheet, sx, sy, sw, sh, dx, dy)
        }

        fun button(sheet: String, normal: String, pressedName: String, rect: RectI, pressed: Boolean) {
            blit(sheet, if (pressed) pressedName else normal, rect.x, rect.y)
        }

        fun fill(color: Int, x: Int, y: Int, w: Int, h: Int) {
            list += DrawOp.Fill(color, x, y, w, h)
        }

        fun glyphs(text: String, x: Int, y: Int, color: Int?, clip: RectI) {
            list += DrawOp.Glyphs(text, x, y, color, clip)
        }

        fun glyphsMarked(text: String, x: Int, y: Int, current: Boolean, clip: RectI) {
            list += DrawOp.Glyphs(text, x, y, if (current) CURRENT_MARK else NORMAL_MARK, clip)
        }

        fun px(x: Int, y: Int, w: Int, h: Int, argb: IntArray) {
            list += DrawOp.Pixels(x, y, w, h, argb)
        }
    }
}

object VisualizerPixels {
    const val WIDTH = 76
    const val HEIGHT = 16

    fun paint(frame: VisFrame, colors: List<Rgb> = SkinDefaults.visColors): IntArray {
        val palette = if (colors.size >= 24) colors else SkinDefaults.visColors
        val out = IntArray(WIDTH * HEIGHT) { palette[0].argb }
        for (x in 0 until WIDTH step 2) {
            for (y in 1 until HEIGHT step 2) {
                out[y * WIDTH + x] = palette[1].argb
            }
        }
        when (frame.mode) {
            VisMode.OFF -> return out
            VisMode.BARS -> bars(out, frame, palette)
            VisMode.SCOPE -> scope(out, frame, palette)
        }
        return out
    }

    /** Nearest-neighbor scale of the 76×16 well so a large pane keeps the skin's viscolor pixels. */
    fun scale(frame: VisFrame, colors: List<Rgb>, width: Int, height: Int): IntArray {
        val src = paint(frame, colors)
        if (width == WIDTH && height == HEIGHT) return src
        val out = IntArray(width * height)
        for (y in 0 until height) {
            val sy = (y * HEIGHT / height).coerceIn(0, HEIGHT - 1)
            for (x in 0 until width) {
                val sx = (x * WIDTH / width).coerceIn(0, WIDTH - 1)
                out[y * width + x] = src[sy * WIDTH + sx]
            }
        }
        return out
    }

    private fun bars(out: IntArray, frame: VisFrame, colors: List<Rgb>) {
        val count = 19
        for (i in 0 until count) {
            val height = frame.bars.getOrElse(i) { 0 }.coerceIn(0, HEIGHT)
            val peak = frame.peaks.getOrElse(i) { 0 }.coerceIn(0, HEIGHT)
            val x0 = i * 4
            for (yy in 0 until height) {
                val y = HEIGHT - 1 - yy
                // viscolor 2 is the top of a full bar and 17 is the bottom, matching the classic gradient.
                val colorIndex = (2 + y).coerceIn(2, 17)
                val color = colors[colorIndex].argb
                for (dx in 0 until 3) {
                    val x = x0 + dx
                    if (x < WIDTH) out[y * WIDTH + x] = color
                }
            }
            if (peak > 0) {
                val y = (HEIGHT - peak).coerceIn(0, HEIGHT - 1)
                for (dx in 0 until 3) {
                    val x = x0 + dx
                    if (x < WIDTH) out[y * WIDTH + x] = colors[23].argb
                }
            }
        }
    }

    private fun scope(out: IntArray, frame: VisFrame, colors: List<Rgb>) {
        var previous = HEIGHT / 2
        for (x in 0 until WIDTH) {
            val sample = frame.wave.getOrElse(x) { 0 }.coerceIn(-128, 127)
            val y = ((sample + 128) / 255f * (HEIGHT - 1)).roundToInt().coerceIn(0, HEIGHT - 1)
            val from = min(previous, y)
            val to = kotlin.math.max(previous, y)
            for (yy in from..to) out[yy * WIDTH + x] = colors[18].argb
            previous = y
        }
    }
}

private fun eqGraph(state: RenderState, graphColors: IntArray?): IntArray {
    val w = EqGeom.graph.w
    val h = EqGeom.graph.h
    val out = IntArray(w * h)
    fun colorAt(y: Int): Int {
        val sampled = graphColors?.getOrNull(y.coerceIn(0, (graphColors.size - 1).coerceAtLeast(0)))
        return sampled ?: argb(80, 255, 160)
    }
    val preamp = state.bands.getOrElse(0) { 50 }
    val py = ((100 - preamp) / 100f * (h - 1)).roundToInt().coerceIn(0, h - 1)
    for (x in 0 until w) out[py * w + x] = colorAt(py) and 0x66FFFFFF.toInt() or 0x66000000
    val xs = IntArray(10) { 2 + it * 11 }
    val ys = IntArray(10) {
        val value = state.bands.getOrElse(it + 1) { 50 }
        ((100 - value) / 100f * (h - 1)).roundToInt().coerceIn(0, h - 1)
    }
    for (i in 0 until 9) {
        val x0 = xs[i]
        val y0 = ys[i]
        val x1 = xs[i + 1]
        val y1 = ys[i + 1]
        val steps = (x1 - x0).coerceAtLeast(1)
        for (s in 0..steps) {
            val x = x0 + s
            if (x !in 0 until w) continue
            val y = (y0 + (y1 - y0) * s / steps).coerceIn(0, h - 1)
            out[y * w + x] = colorAt(y)
        }
    }
    return out
}
