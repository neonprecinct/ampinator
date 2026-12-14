// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.ui

import android.content.Context
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.exp

/**
 * One vertical list that tracks the finger in pixels.
 *
 * A [android.widget.ScrollView] wrapped around another scroll view intercepts the
 * drag once it passes touch slop, even when the outer view has nothing to scroll.
 * The inner list then never moves. This view asks its parents to leave the gesture
 * alone and applies the same rules as the playlist: [scaledTouchSlop], a 1:1 delta
 * that is not floored in one direction, a symmetric fling, and a plain tap.
 * There is no long-press.
 */
class SymmetricScroller(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var dragging = false
    private var scrollPx = 0f
    private var tracker: VelocityTracker? = null
    private var flingPos = 0f
    private var flingV = 0f
    private var flingStamp = 0L

    init {
        isClickable = true
        isLongClickable = false
        clipToPadding = true
        clipChildren = true
        overScrollMode = OVER_SCROLL_NEVER
    }

    fun scrollOffset(): Int = scrollY

    /** Library rows record only the visible window, so they have to be told when this moves. */
    internal var onOffsetChanged: ((Int) -> Unit)? = null

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (t != oldt) onOffsetChanged?.invoke(t)
    }

    /** Pixels still being coasted. Zero once the fling has stopped. */
    fun flingVelocity(): Float = flingV

    fun restoreScroll(px: Int) {
        val max = maxOffset().toFloat()
        scrollPx = px.toFloat().coerceIn(0f, max)
        scrollTo(0, scrollPx.toInt())
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
        val heightMode = MeasureSpec.getMode(heightMeasureSpec)
        val height = when (heightMode) {
            MeasureSpec.UNSPECIFIED -> (parent as? View)?.height?.takeIf { it > 0 } ?: width
            else -> MeasureSpec.getSize(heightMeasureSpec).coerceAtLeast(1)
        }
        val child = getChildAt(0)
        if (child != null) {
            child.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )
        }
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val child = getChildAt(0) ?: return
        child.layout(0, 0, child.measuredWidth, child.measuredHeight)
        val max = maxOffset().toFloat()
        if (scrollPx > max) {
            scrollPx = max
            scrollTo(0, scrollPx.toInt())
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                stopFling()
                downX = ev.x
                downY = ev.y
                lastY = ev.y
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(true)
                tracker?.recycle()
                tracker = VelocityTracker.obtain()
                tracker?.addMovement(ev)
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging) return true
                val dy = ev.y - downY
                val dx = ev.x - downX
                if (abs(dy) > slop() && abs(dy) >= abs(dx)) {
                    dragging = true
                    // The next onTouchEvent applies from the finger-down point, so the
                    // slop pixels are part of the same 1:1 delta in both directions.
                    lastY = downY
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
            MotionEvent.ACTION_UP -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                stopFling()
                downX = event.x
                downY = event.y
                lastY = event.y
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(true)
                tracker?.recycle()
                tracker = VelocityTracker.obtain()
                tracker?.addMovement(event)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                tracker?.addMovement(event)
                val dy = event.y - downY
                val dx = event.x - downX
                if (!dragging && abs(dy) > slop() && abs(dy) >= abs(dx)) {
                    dragging = true
                    lastY = downY
                }
                if (dragging) {
                    val step = event.y - lastY
                    lastY = event.y
                    // Finger up is a negative step. Negating it raises the scroll. The
                    // other direction is the same subtraction, so neither sign is floored.
                    nudge(-step)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                tracker?.addMovement(event)
                if (dragging) maybeFling()
                dragging = false
                releaseTracker()
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                releaseTracker()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun nudge(delta: Float) {
        scrollPx = (scrollPx + delta).coerceIn(0f, maxOffset().toFloat())
        val shown = scrollPx.toInt()
        if (scrollY != shown) scrollTo(0, shown)
    }

    private fun maybeFling() {
        val velocity = tracker ?: return
        velocity.computeCurrentVelocity(1000)
        val velocityY = velocity.yVelocity
        val min = ViewConfiguration.get(context).scaledMinimumFlingVelocity.toFloat()
        if (abs(velocityY) < min) return
        val max = maxOffset().toFloat()
        if (max <= 0f) return
        // Finger velocity is positive downward. That decreases the scroll offset.
        // Decay multiplies flingV, so both signs slow down at the same rate.
        val coast = -velocityY
        if (scrollPx <= 0f && coast < 0f) return
        if (scrollPx >= max && coast > 0f) return
        flingPos = scrollPx
        flingV = coast
        flingStamp = SystemClock.uptimeMillis()
        removeCallbacks(fling)
        postDelayed(fling, 16)
    }

    private val fling = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            val dt = now - flingStamp
            if (dt <= 0L) {
                postDelayed(this, 16)
                return
            }
            flingStamp = now
            val stepMs = dt.coerceAtMost(34L)
            flingPos += flingV * stepMs / 1000f
            flingV *= exp(-stepMs / 140.0).toFloat()
            val max = maxOffset().toFloat()
            val clamped = flingPos.coerceIn(0f, max)
            if (clamped != flingPos) {
                flingPos = clamped
                flingV = 0f
            }
            scrollPx = flingPos
            val shown = scrollPx.toInt()
            if (scrollY != shown) scrollTo(0, shown)
            val intoEdge = (scrollPx <= 0f && flingV < 0f) || (scrollPx >= max && flingV > 0f)
            val min = ViewConfiguration.get(context).scaledMinimumFlingVelocity.toFloat()
            if (!intoEdge && abs(flingV) > min) postDelayed(this, 16) else stopFling()
        }
    }

    private fun stopFling() {
        flingV = 0f
        removeCallbacks(fling)
    }

    private fun releaseTracker() {
        tracker?.recycle()
        tracker = null
    }

    internal fun maxOffset(): Int {
        val child = getChildAt(0) ?: return 0
        return (child.height - height).coerceAtLeast(0)
    }

    private fun slop(): Float = ViewConfiguration.get(context).scaledTouchSlop.toFloat().coerceAtLeast(1f)

    override fun addView(child: View, index: Int, params: ViewGroup.LayoutParams) {
        if (childCount > 0) error("SymmetricScroller holds one content view")
        super.addView(child, index, params)
    }
}
