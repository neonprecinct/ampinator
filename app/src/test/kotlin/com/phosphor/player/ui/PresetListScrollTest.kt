// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.ui

import android.app.Activity
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.junit.Assert.assertEquals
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
import kotlin.math.abs

/**
 * The MilkDrop preset list sits inside the visualizer card's scroll view.
 * A vertical swipe has to move that list, by the same distance in both directions.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "port-mdpi")
class PresetListScrollTest {
    private lateinit var activity: Activity
    private lateinit var outer: ScrollView
    private lateinit var list: SymmetricScroller
    private var clock = 5_000L
    private var tapped = -1

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        list = SymmetricScroller(activity)
        val rows = LinearLayout(activity)
        rows.orientation = LinearLayout.VERTICAL
        repeat(40) { index ->
            val row = TextView(activity)
            row.text = "Preset $index"
            row.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                ROW,
            )
            row.isLongClickable = false
            row.setOnClickListener { tapped = index }
            rows.addView(row)
        }
        list.addView(rows)
        val column = LinearLayout(activity)
        column.orientation = LinearLayout.VERTICAL
        column.addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, VIEWPORT))
        column.addView(View(activity), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 2000))
        outer = ScrollView(activity)
        outer.addView(column)
        activity.setContentView(outer)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("viewport ${list.width}x${list.height}", list.width > 0 && list.height >= VIEWPORT - 2)
        assertTrue("content taller than the window", list.maxOffset() > 800)
        list.restoreScroll(origin())
        assertEquals(origin(), list.scrollOffset())
    }

    @Test
    fun swipesBothWaysMoveTheListTheSameDistance() {
        val distance = 140f
        for (span in listOf(40L, 90L, 200L, 480L)) {
            val up = travel(-distance, span)
            val down = travel(distance, span)
            assertEquals("drag ${span}ms up=$up down=$down", abs(up.first).toDouble(), abs(down.first).toDouble(), 1.0)
            assertTrue("drag moved ${up.first}", abs(up.first) >= distance.toInt() - 1)
            assertEquals("fling ${span}ms up=$up down=$down", abs(up.second).toDouble(), abs(down.second).toDouble(), ROW.toDouble())
            assertEquals("outer stole the drag", 0, outer.scrollY)
        }
    }

    @Test
    fun aTapSelectsAndAShortDriftIsStillATap() {
        list.restoreScroll(0)
        val slop = ViewConfiguration.get(activity).scaledTouchSlop
        tapped = -1
        gesture(30f, 20f, 30f, 20f + slop / 2f, spanMs = 80, steps = 2)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, tapped)
        assertEquals(0, list.scrollOffset())
        assertTrue(!rowsLongClickable())

        list.restoreScroll(origin())
        tapped = -1
        val before = list.scrollOffset()
        gesture(30f, 80f, 30f, 80f - slop * 4f, spanMs = 200, steps = 8)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(-1, tapped)
        assertTrue("scroll ${list.scrollOffset()} from $before", list.scrollOffset() > before)
        assertEquals(0, outer.scrollY)
    }

    private fun origin(): Int = list.maxOffset() / 2

    private fun travel(fingerDy: Float, spanMs: Long): Pair<Int, Int> {
        list.restoreScroll(origin())
        outer.scrollTo(0, 0)
        val start = list.scrollOffset()
        gesture(40f, 40f, 40f, 40f + fingerDy, spanMs, steps = 18)
        val dragged = list.scrollOffset() - start
        val atRelease = list.scrollOffset()
        finishFling()
        val coasted = list.scrollOffset() - atRelease
        return dragged to coasted
    }

    private fun finishFling() {
        repeat(80) {
            if (list.flingVelocity() == 0f) return
            ShadowSystemClock.advanceBy(16, TimeUnit.MILLISECONDS)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun gesture(x0: Float, y0: Float, x1: Float, y1: Float, spanMs: Long, steps: Int) {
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
        assertTrue(outer.dispatchTouchEvent(event))
        event.recycle()
    }

    private fun rowsLongClickable(): Boolean {
        val content = list.getChildAt(0) as LinearLayout
        for (i in 0 until content.childCount) {
            if (content.getChildAt(i).isLongClickable) return true
        }
        return false
    }

    companion object {
        private const val ROW = 48
        private const val VIEWPORT = 180
    }
}
