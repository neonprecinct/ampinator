// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.ui

import android.app.Activity
import android.os.Looper
import android.view.MotionEvent
import android.view.ViewConfiguration
import com.phosphor.layout.HitTester
import com.phosphor.layout.LayoutEngine
import com.phosphor.layout.LayoutRequest
import com.phosphor.layout.LayoutResult
import com.phosphor.layout.PopupFrame
import com.phosphor.playback.AutoCatalog
import com.phosphor.playback.PlaylistController
import com.phosphor.playback.Track
import com.phosphor.skin.PlGeom
import com.phosphor.skin.PlRow
import com.phosphor.skin.RenderState
import com.phosphor.skin.SkinControl
import com.phosphor.skin.SkinMenu
import com.phosphor.skin.SkinWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.util.concurrent.TimeUnit
import kotlin.math.max

/**
 * Playlist rows use the platform touch slop. A short drift is still a tap.
 * Any vertical move past that slop scrolls, including a slow drag and a fling.
 * Reorder happens only while [SkinView.reorderRows] is on.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "port-mdpi")
class SkinTouchTest {
    private lateinit var view: SkinView
    private val events = ArrayList<UiEvent>()
    private var clock = 1_000L

    @Before
    fun setUp() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        view = SkinView(activity)
        activity.setContentView(view)
        shadowOf(Looper.getMainLooper()).idle()
        view.renderState = RenderState(
            rows = List(24) { PlRow("Track $it", "2:08", selected = false, current = it == 0) },
        )
        view.onEvent = { events += it }
        assertTrue("window ${view.width}x${view.height}", view.width >= 275 && view.height >= 400)
    }

    @Test
    fun tapsEveryMainButtonSliderEqualizerToggleAndPlaylistRow() {
        val layout = layoutOf(view)
        val mainButtons = listOf(
            SkinControl.MENU,
            SkinControl.MINIMIZE,
            SkinControl.SHADE,
            SkinControl.CLOSE,
            SkinControl.CLUTTER_O,
            SkinControl.CLUTTER_A,
            SkinControl.CLUTTER_I,
            SkinControl.CLUTTER_D,
            SkinControl.CLUTTER_V,
            SkinControl.TIME,
            SkinControl.VISUALIZER,
            SkinControl.EQ_TOGGLE,
            SkinControl.PL_TOGGLE,
            SkinControl.PREV,
            SkinControl.PLAY,
            SkinControl.PAUSE,
            SkinControl.STOP,
            SkinControl.NEXT,
            SkinControl.EJECT,
            SkinControl.SHUFFLE,
            SkinControl.REPEAT,
            SkinControl.TITLE,
        )
        for (control in mainButtons) {
            events.clear()
            val (x, y) = pointFor(layout, control, SkinWindow.MAIN)
            tap(x, y)
            val click = events.singleOrNull() as? UiEvent.Control
            assertEquals("tap $control produced $events", control, click?.control)
            assertEquals(SkinWindow.MAIN, click?.window)
        }

        dragSlider(layout, SkinControl.SEEK, SkinWindow.MAIN, horizontal = true)
        val seeks = events.filterIsInstance<UiEvent.Seek>()
        assertTrue(seeks.size >= 2)
        assertTrue(seeks.last().commit)
        assertTrue("seek ${seeks.map { it.fraction }}", seeks.last().fraction > seeks.first().fraction)
        assertTrue(events.none { it is UiEvent.Control })

        dragSlider(layout, SkinControl.VOLUME, SkinWindow.MAIN, horizontal = true)
        val volumes = events.filterIsInstance<UiEvent.Volume>()
        assertTrue(volumes.size >= 2)
        assertTrue(volumes.last().value > volumes.first().value)

        dragSlider(layout, SkinControl.BALANCE, SkinWindow.MAIN, horizontal = true)
        val balances = events.filterIsInstance<UiEvent.Balance>()
        assertTrue(balances.size >= 2)
        assertTrue(balances.last().value > balances.first().value)

        dragSlider(layout, SkinControl.EQ_PREAMP, SkinWindow.EQUALIZER, horizontal = false)
        val preamp = events.filterIsInstance<UiEvent.Band>().filter { it.index < 0 }
        assertTrue(preamp.size >= 2)
        assertTrue("preamp ${preamp.map { it.value }}", preamp.first().value > preamp.last().value)

        for (band in 0 until 10) {
            dragSlider(layout, SkinControl.EQ_BAND, SkinWindow.EQUALIZER, horizontal = false, extra = band)
            val values = events.filterIsInstance<UiEvent.Band>().filter { it.index == band }
            assertTrue("band $band $events", values.size >= 2)
            assertTrue(values.first().value > values.last().value)
        }

        for (control in listOf(
            SkinControl.EQ_ON,
            SkinControl.EQ_AUTO,
            SkinControl.EQ_PRESETS,
            SkinControl.EQ_CLOSE,
            SkinControl.EQ_SHADE,
        )) {
            events.clear()
            val (x, y) = pointFor(layout, control, SkinWindow.EQUALIZER)
            tap(x, y)
            val click = events.singleOrNull() as? UiEvent.Control
            assertEquals("tap $control produced $events", control, click?.control)
            assertEquals(SkinWindow.EQUALIZER, click?.window)
        }

        for (control in listOf(
            SkinControl.PL_ADD,
            SkinControl.PL_REM,
            SkinControl.PL_SEL,
            SkinControl.PL_MISC,
            SkinControl.PL_LIST,
        )) {
            events.clear()
            val (x, y) = pointFor(layout, control, SkinWindow.PLAYLIST)
            tap(x, y)
            val click = events.singleOrNull() as? UiEvent.Control
            assertEquals("tap $control produced $events", control, click?.control)
            assertEquals(SkinWindow.PLAYLIST, click?.window)
        }

        events.clear()
        val beforeDown = scrollLeft()
        val (downX, downY) = pointFor(layout, SkinControl.PL_SCROLL_DOWN, SkinWindow.PLAYLIST)
        tap(downX, downY)
        assertTrue(events.isEmpty())
        assertTrue(scrollLeft() > beforeDown)

        events.clear()
        val row = layoutOf(view).hotspots.first { it.window == SkinWindow.PLAYLIST && it.control == SkinControl.PL_TRACK }
        tap(row.centerX, row.centerY, gapMs = 160)
        val clicked = events.single() as UiEvent.Track
        assertEquals(row.extra, clicked.index)
        assertEquals("click", clicked.kind)

        events.clear()
        tap(row.centerX, row.centerY)
        val doubled = events.single() as UiEvent.Track
        assertEquals("double", doubled.kind)

        events.clear()
        setScroll(0)
        val again = trackSpots().first()
        val before = scrollLeft()
        val lift = fingerTravel()
        // A vertical drag scrolls. It does not also select the row, and it does not reorder.
        val down = clock
        clock += 1_000
        dispatch(down, down, MotionEvent.ACTION_DOWN, again.centerX, again.centerY)
        dispatch(down, down + 40, MotionEvent.ACTION_MOVE, again.centerX, again.centerY - lift)
        dispatch(down, down + 70, MotionEvent.ACTION_UP, again.centerX, again.centerY - lift - lift)
        assertTrue("scroll $before -> ${scrollLeft()}", scrollLeft() > before)
        assertTrue("scroll must not click $events", events.none { it is UiEvent.Track })
        assertTrue("scroll must not reorder $events", events.none { it is UiEvent.MoveTracks })

        events.clear()
        setScroll(0)
        val slow = trackSpots().first()
        val beforeSlow = scrollLeft()
        gesture(slow.centerX, slow.centerY, slow.centerX, slow.centerY - lift, spanMs = 260)
        assertTrue("slow scroll ${scrollLeft()} from $beforeSlow events $events", scrollLeft() > beforeSlow)
        assertTrue(events.none { it is UiEvent.MoveTracks })
        assertTrue(events.none { it is UiEvent.Track })
    }

    @Test
    fun aVerticalDragScrollsFromAnyRowAtAnySpeedAndNeverReorders() {
        val speeds = listOf(40L, 180L, 260L, 700L, 1400L)
        val travel = fingerTravel()
        for (speed in speeds) {
            for (spot in sampleRows()) {
                setScroll(0)
                events.clear()
                val before = scrollLeft()
                gesture(spot.centerX, spot.centerY, spot.centerX, spot.centerY - travel, spanMs = speed)
                assertTrue(
                    "speed $speed row ${spot.extra} scroll $before -> ${scrollLeft()} $events",
                    scrollLeft() > before,
                )
                assertTrue(events.none { it is UiEvent.MoveTracks })
                assertTrue(events.none { it is UiEvent.Track })
            }
        }

        setScroll(6)
        events.clear()
        val downFrom = sampleRows().first()
        val beforeDown = scrollLeft()
        gesture(downFrom.centerX, downFrom.centerY, downFrom.centerX, downFrom.centerY + travel, spanMs = 900)
        assertTrue("downward $beforeDown -> ${scrollLeft()}", scrollLeft() < beforeDown)
        assertTrue(events.none { it is UiEvent.MoveTracks })
        assertTrue(events.none { it is UiEvent.Track })

        // Just past the platform slop is a scroll, even when it has not crossed a whole row.
        setScroll(0)
        events.clear()
        val row = trackSpots().first()
        val nudge = rowSlop() + 1f
        gesture(row.centerX, row.centerY, row.centerX, row.centerY - nudge, spanMs = 300)
        assertTrue(events.none { it is UiEvent.Track })
        assertTrue(events.none { it is UiEvent.MoveTracks })
    }

    @Test(timeout = 20_000)
    fun upAndDownDragsAndFlingsMoveTheSameDistance() {
        view.renderState = RenderState(
            rows = List(80) { PlRow("Track $it", "2:08", selected = false, current = it == 0) },
        )
        val speeds = listOf(40L, 90L, 200L, 480L)
        for (speed in speeds) {
            val distance = rowPx() * 3.4f
            val up = travel(distance, speed, fingerUp = true)
            val down = travel(distance, speed, fingerUp = false)
            assertTrue(
                "drag speed $speed up ${up.dragged} down ${down.dragged}",
                kotlin.math.abs(up.dragged - down.dragged) <= 1,
            )
            assertTrue(
                "fling speed $speed up ${up.coasted} down ${down.coasted}",
                kotlin.math.abs(up.coasted - down.coasted) <= 1,
            )
            assertTrue("up drag should move at $speed (${up.dragged})", up.dragged >= 3)
            assertTrue(up.events.none { it is UiEvent.MoveTracks })
            assertTrue(down.events.none { it is UiEvent.MoveTracks })
        }
    }

    @Test(timeout = 15_000)
    fun aFlingKeepsThePlaylistMovingAfterTheFingerLifts() {
        setScroll(0)
        events.clear()
        val spot = trackSpots().first()
        val distance = max(rowPx() * 2f, rowSlop() + rowPx())
        gesture(spot.centerX, spot.centerY, spot.centerX, spot.centerY - distance, spanMs = 56)
        val dragged = scrollLeft()
        assertTrue("drag should move the list, scroll=$dragged", dragged > 0)
        assertTrue(events.none { it is UiEvent.MoveTracks })
        pumpFrames(12)
        assertTrue("fling $dragged -> ${scrollLeft()} events $events", scrollLeft() > dragged)
        assertTrue(events.none { it is UiEvent.MoveTracks })
        assertTrue(events.none { it is UiEvent.Track })

        setScroll(8)
        events.clear()
        val from = trackSpots().first()
        gesture(from.centerX, from.centerY, from.centerX, from.centerY + distance, spanMs = 56)
        val afterDrag = scrollLeft()
        assertTrue(afterDrag < 8)
        pumpFrames(12)
        assertTrue("downward fling $afterDrag -> ${scrollLeft()}", scrollLeft() < afterDrag)
        assertTrue(events.none { it is UiEvent.MoveTracks })
    }

    @Test
    fun aTapWithAFewPixelsOfDriftStillSelectsAndASecondTapPlays() {
        val spot = trackSpots().first()
        val slop = rowSlop()
        val drifts = listOf(2f to 1f, 3f to -2f, (slop - 1f).coerceAtLeast(1f) to 0f)
        for ((dx, dy) in drifts) {
            events.clear()
            driftTap(spot.centerX, spot.centerY, dx, dy, gapMs = 1_000)
            val click = events.single() as UiEvent.Track
            assertEquals("drift $dx,$dy events $events", spot.extra, click.index)
            assertEquals("click", click.kind)
            assertTrue(events.none { it is UiEvent.MoveTracks })
        }

        events.clear()
        driftTap(spot.centerX, spot.centerY, 2f, 3f, gapMs = 160)
        driftTap(spot.centerX, spot.centerY, -2f, 2f, gapMs = 1_000)
        val play = events.last() as UiEvent.Track
        assertEquals("double", play.kind)
        assertEquals(spot.extra, play.index)
        assertTrue(events.none { it is UiEvent.MoveTracks })
    }

    @Test
    fun reorderModeDragsRowsAndDoneLeavesTheOrderAndTheAutoQueueAlone() {
        val playlist = PlaylistController()
        playlist.add(List(24) { Track(0, "u$it", "Track $it", "artist", "album", 128_637) })
        var queueEvents = 0
        playlist.onQueueChanged = { queueEvents++ }
        val original = playlist.tracks().map { it.uri }
        val autoBefore = autoSnapshot(playlist)
        assertEquals(original, playlist.tracks().map { it.uri })
        assertEquals(0, queueEvents)

        setScroll(0)
        val spot = trackSpots().first { it.extra == 2 }
        events.clear()
        gesture(spot.centerX, spot.centerY, spot.centerX, spot.centerY + rowPx() * 3f, spanMs = 400)
        applyMoves(playlist)
        assertEquals(original, playlist.tracks().map { it.uri })
        assertEquals(autoBefore, autoSnapshot(playlist))
        assertEquals(0, queueEvents)
        assertTrue(events.none { it is UiEvent.MoveTracks })

        view.reorderRows = true
        events.clear()
        gesture(spot.centerX, spot.centerY, spot.centerX, spot.centerY + rowPx() * 3f, spanMs = 400)
        assertTrue("reorder drag $events", events.any { it is UiEvent.MoveTracks })
        applyMoves(playlist)
        val moved = playlist.tracks().map { it.uri }
        assertNotEquals(original, moved)
        assertEquals(original.toSet(), moved.toSet())
        assertTrue("u2 should move down, order $moved", moved.indexOf("u2") > original.indexOf("u2"))
        assertEquals(playlist.tracks().map { it.title }, AutoCatalog.nowPlayingEntries(playlist.tracks()).map { it.title })
        assertEquals(playlist.tracks().indices.map { "queue:$it" }, AutoCatalog.nowPlayingEntries(playlist.tracks()).map { it.id })
        assertTrue(queueEvents > 0)
        val settledAuto = autoSnapshot(playlist)
        val settledEvents = queueEvents

        events.clear()
        val done = view.reorderDoneBounds()
        assertTrue(done != null && done.width() > 0f)
        tap(done!!.centerX(), done.centerY())
        assertTrue(events.any { it is UiEvent.ReorderDone })
        assertFalse(view.reorderRows)
        assertEquals(moved, playlist.tracks().map { it.uri })

        events.clear()
        val after = trackSpots().first()
        gesture(after.centerX, after.centerY, after.centerX, after.centerY - fingerTravel(), spanMs = 500)
        assertTrue("exit then drag $events", events.none { it is UiEvent.MoveTracks })
        applyMoves(playlist)
        assertEquals(moved, playlist.tracks().map { it.uri })
        assertEquals(settledAuto, autoSnapshot(playlist))
        assertEquals(settledEvents, queueEvents)
        assertTrue("scroll still works ${scrollLeft()}", scrollLeft() > 0)
    }

    @Test
    fun miscMenuIncludesReorderAndDone() {
        view.reorderRows = false
        view.menus = listOf(miscMenu("REORDER"))
        events.clear()
        val reorder = menuRowCenter(3)
        tap(reorder.first, reorder.second)
        assertEquals(SkinView.REORDER_MENU, (events.single() as UiEvent.Overlay).id)

        view.reorderRows = true
        view.menus = listOf(miscMenu("DONE"))
        events.clear()
        val done = menuRowCenter(3)
        tap(done.first, done.second)
        assertEquals(SkinView.REORDER_MENU, (events.single() as UiEvent.Overlay).id)
        assertEquals(SkinView.REORDER_BANNER, "REORDER - TAP DONE")
    }

    @Test
    fun aHoldIsStillAClickAndNeverALongPress() {
        val layout = layoutOf(view)
        val timeout = ViewConfiguration.getLongPressTimeout().toLong()
        val play = pointFor(layout, SkinControl.PLAY, SkinWindow.MAIN)
        events.clear()
        hold(play.first, play.second, timeout + 80)
        val click = events.singleOrNull() as? UiEvent.Control
        assertEquals(SkinControl.PLAY, click?.control)
        assertTrue(events.none { it is UiEvent.Track })

        val row = layout.hotspots.first { it.window == SkinWindow.PLAYLIST && it.control == SkinControl.PL_TRACK }
        events.clear()
        hold(row.centerX, row.centerY, timeout + 80)
        val track = events.single() as UiEvent.Track
        assertEquals("click", track.kind)
        assertEquals(row.extra, track.index)
    }

    @Test
    fun anOpenMenuTakesItsOwnTapsAndADismissedMenuReturnsTheButtons() {
        view.menus = listOf(
            OverlayModel(
                title = "MAIN MENU",
                lines = listOf("skins" to "SKINS", "about" to "ABOUT", "close" to "CLOSE"),
            ),
        )
        events.clear()
        tap(view.width / 2f, view.height / 2f)
        val choice = events.single() as UiEvent.Overlay
        assertTrue(choice.id, choice.id in setOf("skins", "about", "close"))

        events.clear()
        tap(2f, 2f)
        assertEquals("", (events.single() as UiEvent.Overlay).id)

        view.menus = emptyList()
        events.clear()
        val play = pointFor(layoutOf(view), SkinControl.PLAY, SkinWindow.MAIN)
        tap(play.first, play.second)
        assertEquals(SkinControl.PLAY, (events.single() as UiEvent.Control).control)
    }

    @Test
    fun settingsSkinsAndLibraryMenusScrollTheSameDistanceBothWays() {
        view.menus = listOf(
            OverlayModel(
                title = "SETTINGS",
                lines = (1..40).map { "row$it" to "ROW $it" },
            ),
        )
        val frame = menuFrame()
        assertTrue("menu max ${frame.maxScroll}", frame.maxScroll > 200f)
        val mid = frame.maxScroll / 2f
        setMenuScroll(mid)
        val up = menuDelta(frame, -140f)
        setMenuScroll(mid)
        val down = menuDelta(frame, 140f)
        assertEquals(up, -down, 1.0)
        assertTrue("scrolled $up", up > 100.0)
        assertTrue(events.none { it is UiEvent.Overlay })
    }

    @Test
    fun aDragPastTouchSlopDoesNotClickTheButtonUnderTheFinger() {
        val layout = layoutOf(view)
        val play = pointFor(layout, SkinControl.PLAY, SkinWindow.MAIN)
        events.clear()
        gesture(play.first, play.second, play.first + fingerTravel(), play.second, spanMs = 40)
        assertTrue(events.none { it is UiEvent.Control })
        events.clear()
        tap(play.first, play.second)
        assertEquals(SkinControl.PLAY, (events.single() as UiEvent.Control).control)
    }

    private fun dragSlider(
        layout: LayoutResult,
        control: SkinControl,
        window: SkinWindow,
        horizontal: Boolean,
        extra: Int = 0,
    ) {
        events.clear()
        val spot = layout.hotspots.first { it.control == control && it.window == window && it.extra == extra }
        val x0: Float
        val y0: Float
        val x1: Float
        val y1: Float
        if (horizontal) {
            x0 = spot.screenLeft + 1f
            x1 = spot.screenRight - 1f
            y0 = spot.centerY
            y1 = spot.centerY
        } else {
            x0 = spot.centerX
            x1 = spot.centerX
            y0 = spot.screenTop + 1f
            y1 = spot.screenBottom - 1f
        }
        gesture(x0, y0, x1, y1, spanMs = 80)
    }

    private fun hold(x: Float, y: Float, elapsed: Long) {
        val down = clock
        clock += elapsed + 1_000
        dispatch(down, down, MotionEvent.ACTION_DOWN, x, y)
        shadowOf(Looper.getMainLooper()).idleFor(elapsed, TimeUnit.MILLISECONDS)
        dispatch(down, down + elapsed, MotionEvent.ACTION_UP, x, y)
    }

    private fun tap(x: Float, y: Float, gapMs: Long = 1_000) {
        val down = clock
        clock += gapMs
        dispatch(down, down, MotionEvent.ACTION_DOWN, x, y)
        dispatch(down, down + 30, MotionEvent.ACTION_UP, x, y)
    }

    private fun gesture(x0: Float, y0: Float, x1: Float, y1: Float, spanMs: Long, steps: Int = 4) {
        val down = clock
        clock += spanMs + 1_000
        dispatch(down, down, MotionEvent.ACTION_DOWN, x0, y0)
        for (i in 1..steps) {
            val t = i / steps.toFloat()
            dispatch(
                down,
                down + spanMs * i / (steps + 1),
                MotionEvent.ACTION_MOVE,
                x0 + (x1 - x0) * t,
                y0 + (y1 - y0) * t,
            )
        }
        dispatch(down, down + spanMs, MotionEvent.ACTION_UP, x1, y1)
    }

    private fun dispatch(down: Long, time: Long, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(down, time, action, x, y, 0)
        assertTrue(view.dispatchTouchEvent(event))
        event.recycle()
    }

    private fun pointFor(layout: LayoutResult, control: SkinControl, window: SkinWindow): Pair<Float, Float> {
        val spot = layout.hotspots.first { it.control == control && it.window == window }
        if (hits(layout, spot.centerX, spot.centerY, control, window)) return spot.centerX to spot.centerY
        var y = spot.screenTop + 0.5f
        while (y < spot.screenBottom) {
            var x = spot.screenLeft + 0.5f
            while (x < spot.screenRight) {
                if (hits(layout, x, y, control, window)) return x to y
                x += 2f
            }
            y += 2f
        }
        error("no tap point for $control in $window")
    }

    private fun hits(layout: LayoutResult, x: Float, y: Float, control: SkinControl, window: SkinWindow): Boolean {
        val hit = HitTester.hit(layout, x, y) ?: return false
        return hit.control == control && hit.window == window
    }

    private fun fingerTravel(): Float {
        val density = view.resources.displayMetrics.density
        val slop = max(
            ViewConfiguration.get(view.context).scaledTouchSlop * 3f,
            16f * density,
        )
        return slop + 80f
    }

    private fun scrollLeft(): Int {
        val field = SkinView::class.java.getDeclaredField("scrollLeft")
        field.isAccessible = true
        return field.getInt(view)
    }

    private fun setScroll(rows: Int) {
        val field = SkinView::class.java.getDeclaredField("scrollLeft")
        field.isAccessible = true
        field.setInt(view, rows)
        view.clampScroll()
    }

    private fun rowPx(): Float = PlGeom.ROW * layoutOf(view).scale

    private fun rowSlop(): Float = ViewConfiguration.get(view.context).scaledTouchSlop.toFloat().coerceAtLeast(1f)

    private fun trackSpots() = layoutOf(view).hotspots.filter {
        it.window == SkinWindow.PLAYLIST && it.control == SkinControl.PL_TRACK
    }

    private fun sampleRows(): List<com.phosphor.layout.Hotspot> {
        val spots = trackSpots()
        assertTrue("visible rows ${spots.size}", spots.size >= 3)
        return listOf(spots.first(), spots[spots.size / 2], spots.last())
    }

    private fun driftTap(x: Float, y: Float, dx: Float, dy: Float, gapMs: Long) {
        val down = clock
        clock += gapMs
        dispatch(down, down, MotionEvent.ACTION_DOWN, x, y)
        dispatch(down, down + 16, MotionEvent.ACTION_MOVE, x + dx, y + dy)
        dispatch(down, down + 32, MotionEvent.ACTION_UP, x + dx, y + dy)
    }

    private fun pumpFrames(frames: Int) {
        repeat(frames) {
            ShadowSystemClock.advanceBy(16, TimeUnit.MILLISECONDS)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private data class Travel(val dragged: Int, val coasted: Int, val events: List<UiEvent>)

    /** Equal finger distance up and down, in small steps, from the middle of a long list. */
    private fun travel(distance: Float, spanMs: Long, fingerUp: Boolean): Travel {
        setScroll(40)
        val spot = trackSpots().first()
        val endY = if (fingerUp) spot.centerY - distance else spot.centerY + distance
        events.clear()
        gesture(spot.centerX, spot.centerY, spot.centerX, endY, spanMs = spanMs, steps = 18)
        val dragged = kotlin.math.abs(scrollLeft() - 40)
        val beforeCoast = scrollLeft()
        finishFling()
        val coasted = kotlin.math.abs(scrollLeft() - beforeCoast)
        return Travel(dragged, coasted, events.toList())
    }

    private fun finishFling() {
        val velocity = SkinView::class.java.getDeclaredField("flingV")
        velocity.isAccessible = true
        repeat(80) {
            if (velocity.getFloat(view) == 0f) return
            ShadowSystemClock.advanceBy(16, TimeUnit.MILLISECONDS)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun applyMoves(playlist: PlaylistController) {
        for (event in events) {
            if (event is UiEvent.MoveTracks) {
                if (event.index >= 0) playlist.clickSelect(event.index)
                playlist.moveSelected(event.delta)
            }
        }
    }

    private fun autoSnapshot(playlist: PlaylistController): List<Pair<String, String>> =
        AutoCatalog.nowPlayingEntries(playlist.tracks()).map { it.id to it.title }

    private fun miscMenu(label: String) = OverlayModel(
        title = "",
        lines = listOf(
            "mi:0" to "",
            "mi:1" to "",
            "mi:2" to "",
            SkinView.REORDER_MENU to label,
        ),
        anchor = SkinControl.PL_MISC,
        anchorWindow = SkinWindow.PLAYLIST,
        preferAbove = true,
        playlistMenu = SkinMenu.MISC,
        sprites = listOf("PLAYLIST_SORT_LIST", "PLAYLIST_FILE_INFO", "PLAYLIST_MISC_OPTIONS"),
        spriteOn = listOf(
            "PLAYLIST_SORT_LIST_SELECTED",
            "PLAYLIST_FILE_INFO_SELECTED",
            "PLAYLIST_MISC_OPTIONS_SELECTED",
        ),
    )

    private fun menuFrame(): PopupFrame {
        val method = SkinView::class.java.getDeclaredMethod("menuFrames")
        method.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val frames = method.invoke(view) as List<PopupFrame>
        return frames.last()
    }

    private fun menuScrollY(): Float {
        val field = SkinView::class.java.getDeclaredField("menuScroll")
        field.isAccessible = true
        return (field.get(view) as FloatArray)[0]
    }

    private fun setMenuScroll(value: Float) {
        menuFrame()
        val field = SkinView::class.java.getDeclaredField("menuScroll")
        field.isAccessible = true
        (field.get(view) as FloatArray)[0] = value
    }

    private fun menuDelta(frame: PopupFrame, fingerDy: Float): Double {
        val x = frame.left + frame.width / 2f
        val y = frame.top + frame.headerPx + frame.bodyPx / 2f
        val before = menuScrollY()
        events.clear()
        gesture(x, y, x, y + fingerDy, spanMs = 900, steps = 12)
        return (menuScrollY() - before).toDouble()
    }

    private fun menuRowCenter(index: Int): Pair<Float, Float> {
        val method = SkinView::class.java.getDeclaredMethod("menuFrames")
        method.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val frames = method.invoke(view) as List<PopupFrame>
        val frame = frames.last()
        val y = frame.top + frame.headerPx + index * frame.rowPx + frame.rowPx / 2f
        return frame.left + frame.width / 2f to y
    }

    private fun layoutOf(view: SkinView): LayoutResult {
        val density = view.resources.displayMetrics.density
        val landscape = view.resources.configuration.orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val padL = view.paddingLeft
        val padT = view.paddingTop
        val layout = LayoutEngine.layout(
            LayoutRequest(
                viewportWidth = (view.width - padL - view.paddingRight).coerceAtLeast(1),
                viewportHeight = (view.height - padT - view.paddingBottom).coerceAtLeast(1),
                landscape = landscape,
                scaleMode = view.scaleMode,
                showEq = view.showEq,
                showPlaylist = view.showPlaylist,
                shadeMain = view.shadeMain,
                shadeEq = view.shadeEq,
                rightPanel = view.rightPanel,
                trackCount = view.renderState.rows.size,
                scrollLeft = scrollLeft(),
                minTouchPx = 48f * density,
            ),
        )
        return layout.copy(
            windows = layout.windows.map { it.copy(screenX = it.screenX + padL, screenY = it.screenY + padT) },
            hotspots = layout.hotspots.map {
                it.copy(
                    screenLeft = it.screenLeft + padL,
                    screenTop = it.screenTop + padT,
                    screenRight = it.screenRight + padL,
                    screenBottom = it.screenBottom + padT,
                    touchLeft = it.touchLeft + padL,
                    touchTop = it.touchTop + padT,
                    touchRight = it.touchRight + padL,
                    touchBottom = it.touchBottom + padT,
                )
            },
        )
    }
}
