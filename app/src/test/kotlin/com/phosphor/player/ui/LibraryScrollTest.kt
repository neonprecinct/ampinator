// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.ui

import android.app.Activity
import android.os.Looper
import android.view.MotionEvent
import android.widget.LinearLayout
import android.widget.ScrollView
import com.phosphor.playback.PermissionGate
import com.phosphor.playback.PhoneLibrary
import com.phosphor.skin.PlRow
import com.phosphor.skin.RenderState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "port-mdpi")
class LibraryScrollTest {
    @Test
    fun libraryListScrollsTheSameDistanceBothWays() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val pane = LibraryPane(activity)
        val rows = List(40) { index ->
            PhoneLibrary.Row("library:$index", "SONG $index", subtitle = "ARTIST", trailing = "2:08", kind = PhoneLibrary.Kind.SONG)
        }
        pane.show(PhoneLibrary.Page(PhoneLibrary.ALBUMS, "", rows, emptyList()), resetScroll = true)
        val frame = android.widget.FrameLayout(activity)
        frame.addView(
            pane,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        val column = LinearLayout(activity)
        column.orientation = LinearLayout.VERTICAL
        column.addView(frame, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 520))
        column.addView(android.view.View(activity), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 2000))
        val outer = ScrollView(activity)
        outer.addView(column)
        activity.setContentView(outer)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("list can scroll ${pane.scrollOffset()}", pane.restoreAndMeasure() > 200)
        val origin = pane.restoreAndMeasure() / 2
        pane.restoreScroll(origin)
        var tapped = false
        pane.onRow = { tapped = true }
        val y = pane.listTop() + 80f
        for (span in listOf(40L, 90L, 200L, 480L)) {
            val up = travel(outer, pane, y, -140f, span)
            val down = travel(outer, pane, y, 140f, span)
            assertEquals("drag ${span}ms up=$up down=$down", abs(up.first).toDouble(), abs(down.first).toDouble(), 1.0)
            assertTrue("drag moved ${up.first}", abs(up.first) >= 139)
            assertEquals("fling ${span}ms up=$up down=$down", abs(up.second).toDouble(), abs(down.second).toDouble(), 48.0)
            assertEquals(0, outer.scrollY)
        }
        pane.restoreScroll(origin)
        tapped = false
        gesture(outer, 40f, y, 40f, y - 4f, 80, 2)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(tapped)
        assertEquals(origin, pane.scrollOffset())
        assertTrue(!pane.isLongClickable)
    }

    @Test
    fun audioBannerTapOpensPermissionsAndDoesNotSelectARow() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = SkinView(activity)
        activity.setContentView(view)
        shadowOf(Looper.getMainLooper()).idle()
        view.renderState = RenderState(rows = List(8) { PlRow("Track $it", "2:08", selected = false, current = false) })
        view.audioBanner = PermissionGate.AUDIO_BANNER
        view.invalidate()
        shadowOf(Looper.getMainLooper()).idle()
        val bounds = view.audioBannerBounds()
        assertNotNull(bounds)
        val events = ArrayList<UiEvent>()
        view.onEvent = { events += it }
        val x = bounds!!.centerX()
        val y = bounds.centerY()
        val down = MotionEvent.obtain(1_000, 1_000, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(1_000, 1_080, MotionEvent.ACTION_UP, x, y, 0)
        assertTrue(view.dispatchTouchEvent(down))
        assertTrue(view.dispatchTouchEvent(up))
        down.recycle()
        up.recycle()
        assertEquals(listOf("audio-access"), events.filterIsInstance<UiEvent.Overlay>().map { it.id })
        assertTrue(events.none { it is UiEvent.Track })
    }

    private fun LibraryPane.restoreAndMeasure(): Int {
        restoreScroll(100_000)
        return scrollOffset()
    }

    private var clock = 8_000L

    private fun travel(outer: ScrollView, pane: LibraryPane, y: Float, fingerDy: Float, spanMs: Long): Pair<Int, Int> {
        val origin = pane.restoreAndMeasure() / 2
        pane.restoreScroll(origin)
        outer.scrollTo(0, 0)
        val start = pane.scrollOffset()
        gesture(outer, 48f, y, 48f, y + fingerDy, spanMs, 18)
        val dragged = pane.scrollOffset() - start
        val atRelease = pane.scrollOffset()
        var frames = 0
        while (frames < 80 && pane.flingVelocity() != 0f) {
            ShadowSystemClock.advanceBy(16, TimeUnit.MILLISECONDS)
            shadowOf(Looper.getMainLooper()).idle()
            frames++
        }
        return dragged to (pane.scrollOffset() - atRelease)
    }

    private fun gesture(target: android.view.View, x0: Float, y0: Float, x1: Float, y1: Float, spanMs: Long, steps: Int) {
        val down = clock
        clock += spanMs + 1_000
        dispatch(target, down, down, MotionEvent.ACTION_DOWN, x0, y0)
        for (i in 1..steps) {
            val t = i / steps.toFloat()
            dispatch(target, down, down + spanMs * i / (steps + 1), MotionEvent.ACTION_MOVE, x0 + (x1 - x0) * t, y0 + (y1 - y0) * t)
        }
        dispatch(target, down, down + spanMs, MotionEvent.ACTION_UP, x1, y1)
    }

    private fun dispatch(target: android.view.View, down: Long, time: Long, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(down, time, action, x, y, 0)
        assertTrue(target.dispatchTouchEvent(event))
        event.recycle()
    }
}
