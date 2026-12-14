// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import com.phosphor.layout.HitTester
import com.phosphor.layout.Hotspot
import com.phosphor.layout.PopupFrame
import com.phosphor.layout.PopupLayout
import com.phosphor.skin.EqGeom
import com.phosphor.skin.PopupPixels
import com.phosphor.skin.SkinMenu
import com.phosphor.layout.LayoutEngine
import com.phosphor.layout.LayoutRequest
import com.phosphor.layout.RightPanelContent
import com.phosphor.layout.ScaleMode
import com.phosphor.layout.VisPaneMotion
import com.phosphor.skin.ArgbBuffer
import com.phosphor.skin.FrameComposer
import com.phosphor.skin.LoadedSkin
import com.phosphor.skin.PlGeom
import com.phosphor.skin.RenderState
import com.phosphor.skin.SkinControl
import com.phosphor.skin.SkinImages
import com.phosphor.skin.RectI
import com.phosphor.skin.SkinWindow
import com.phosphor.skin.SliderMath
import kotlin.math.abs
import kotlin.math.roundToInt

data class OverlayModel(
    val title: String,
    val lines: List<Pair<String, String>>,
    val anchor: SkinControl? = null,
    val anchorWindow: SkinWindow? = null,
    val preferAbove: Boolean = false,
    val child: Boolean = false,
    val playlistMenu: SkinMenu? = null,
    val sprites: List<String>? = null,
    val spriteOn: List<String>? = null,
)

class SkinView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var renderState: RenderState = RenderState()
    var skin: LoadedSkin? = null
    var fallback: LoadedSkin? = null
    var scaleMode: ScaleMode = ScaleMode.FIT
    var rightPanel: RightPanelContent = RightPanelContent.FULL_PLAYLIST
    var showEq: Boolean = true
    var showPlaylist: Boolean = true
    var shadeMain: Boolean = false
    var shadeEq: Boolean = false
    var menus: List<OverlayModel> = emptyList()
    var onEvent: ((UiEvent) -> Unit)? = null
    var onPluginPlace: ((android.graphics.RectF?, Float, Boolean) -> Unit)? = null

    private val paint = Paint().apply {
        isFilterBitmap = false
        isAntiAlias = false
        isDither = false
        isFakeBoldText = false
    }
    private val fillPaint = Paint()
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFakeBoldText = true }
    private val bitmaps = HashMap<String, Bitmap>()
    private var scrollLeft = 0
    private var scrollRight = 0
    private var stackScroll = 0
    private var pressed: SkinControl? = null
    private var pressedExtra = -1
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var downIndex = -1
    private var downWindow = SkinWindow.MAIN
    private var movedRows = 0
    /** Vertical playlist gesture past the platform touch slop. Scroll, unless [reorderRows] is on. */
    private var listDrag = false
    private var downOnDone = false
    private var gestureDownX = 0f
    private var gestureDownY = 0f
    private var rowAnchorY = 0f
    private var listSampleY = 0f
    private var listSampleT = 0L
    private var listVy = 0f
    private var listVelocity: VelocityTracker? = null
    private var flingWindow = SkinWindow.PLAYLIST
    private var flingRowPx = 1f
    private var flingPos = 0f
    private var flingV = 0f
    private var flingStamp = 0L
    /**
     * Explicit reorder mode. Off by default: a vertical drag scrolls and never emits [UiEvent.MoveTracks].
     * The playlist MISC menu turns it on. DONE, or a tap on the playlist title bar, turns it off.
     */
    var reorderRows = false
        set(value) {
            if (field == value) return
            field = value
            stopListFling()
            invalidate()
        }
    private var draggingSlider = false
    private var draggingScroll = false
    private var draggingStack = false
    private var downHit: Hotspot? = null
    private var lastTap = 0L
    private var lastTapIndex = -1
    private var menuGesture = false
    private var menuDragging = false
    private var menuOnGutter = false
    private var menuDownIndex = -1
    private val menuScroll = FloatArray(8)
    private var menuKey = ""
    private var menuScrollTop = 0f
    private val menuScroller = OverScroller(context)
    private var menuVelocity: VelocityTracker? = null
    private var visPane = 0f
    private var visOpen = false
    private var visDragging = false
    /** Landscape pane: 1 on the playlist, 0 slid off the right edge. */
    private var visReveal = 1f
    /** While a menu is open, the plugin pane slides away and comes back if it was showing. */
    var menuHidesVis = false
        set(value) {
            if (field == value) return
            if (value && !visOpen && visPane > 0.45f) visOpen = true
            field = value
            removeCallbacks(paneAnim)
            postOnAnimation(paneAnim)
        }
    var keepAwake = false
    /** Playlist strip shown until audio access is granted. Null hides it. */
    var audioBanner: String? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    private var bannerDown = false
    private val switchPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val paneAnim = object : Runnable {
        override fun run() {
            val portraitTarget = if (visOpen && !menuHidesVis) 1f else 0f
            val next = visPane + (portraitTarget - visPane) * 0.35f
            visPane = if (abs(next - portraitTarget) < 0.02f) portraitTarget else next
            val landTarget = if (menuHidesVis) 0f else 1f
            val landNext = visReveal + (landTarget - visReveal) * 0.35f
            visReveal = if (abs(landNext - landTarget) < 0.02f) landTarget else landNext
            invalidate()
            if (visPane != portraitTarget || visReveal != landTarget) postOnAnimation(this)
        }
    }

    fun isVisualizerOpen(): Boolean = visOpen || visPane > 0.45f

    fun openVisPane() {
        if (landscape()) return
        visOpen = true
        visDragging = false
        removeCallbacks(paneAnim)
        postOnAnimation(paneAnim)
    }

    /** Closes the portrait visualizer sheet. Returns false when it was already shut. */
    fun closeVisPane(): Boolean {
        if (landscape() || (visPane <= 0.01f && !visOpen)) return false
        visOpen = false
        visDragging = false
        removeCallbacks(paneAnim)
        postOnAnimation(paneAnim)
        return true
    }

    private val menuFling = object : Runnable {
        override fun run() {
            if (!menuScroller.computeScrollOffset()) return
            if (menus.isEmpty()) return
            menuScroll[menus.lastIndex.coerceAtMost(menuScroll.lastIndex)] = menuScroller.currY.toFloat()
            invalidate()
            postOnAnimation(this)
        }
    }

    /** Playlist coast. A frame with no clock advance reschedules instead of spinning. */
    private val listFling = object : Runnable {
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
            flingV *= kotlin.math.exp(-stepMs / 140.0).toFloat()
            val placed = currentLayout().windows.firstOrNull { it.id == flingWindow }
            if (placed == null) {
                stopListFling()
                return
            }
            val visible = PlGeom.visibleRows(placed.skinH)
            val raw = (flingPos / flingRowPx).toInt()
            val clamped = com.phosphor.layout.PlaylistScroll.clamp(raw, visible, renderState.rows.size)
            val max = (renderState.rows.size - visible).coerceAtLeast(0)
            if (clamped != raw) flingPos = clamped * flingRowPx
            if (flingWindow == SkinWindow.LIBRARY) scrollRight = clamped else scrollLeft = clamped
            invalidate()
            val intoEdge = (clamped <= 0 && flingV < 0f) || (clamped >= max && flingV > 0f)
            val min = ViewConfiguration.get(context).scaledMinimumFlingVelocity.toFloat()
            if (!intoEdge && abs(flingV) > min) postDelayed(this, 16) else stopListFling()
        }
    }

    fun clampScroll() {
        scrollLeft = scrollLeft.coerceAtLeast(0)
        scrollRight = scrollRight.coerceAtLeast(0)
        stackScroll = stackScroll.coerceAtLeast(0)
    }

    override fun onDraw(canvas: Canvas) {
        val skin = skin ?: return
        val fallback = fallback ?: skin
        val images = SkinImages(skin, fallback)
        val layout = currentLayout()
        val state = withGesture(renderState)
        val colors = graphColors(images)
        canvas.drawColor(0xFF000000.toInt())
        for (window in layout.windows) {
            val scroll = if (window.id == SkinWindow.LIBRARY) scrollRight else scrollLeft
            val ops = when (window.id) {
                SkinWindow.MAIN -> FrameComposer.main(state, skin.visColors, skin.sheet("nums_ex") != null)
                SkinWindow.EQUALIZER -> if (shadeEq) FrameComposer.equalizer(state, colors) else FrameComposer.equalizer(state, colors)
                SkinWindow.PLAYLIST -> FrameComposer.composePlaylist(state, skin.playlist, window.skinW, window.skinH, window.id, scrollLeft, true)
                SkinWindow.LIBRARY -> if (rightPanel == RightPanelContent.VISUALIZER) {
                    FrameComposer.pluginFrame(window.skinW, window.skinH, state.focused == window.id)
                } else {
                    FrameComposer.composePlaylist(
                        state,
                        skin.playlist,
                        window.skinW,
                        window.skinH,
                        window.id,
                        scrollRight,
                        rightPanel == RightPanelContent.FULL_PLAYLIST,
                    )
                }
            }
            val buffer = ArgbBuffer(window.skinW, window.skinH)
            buffer.draw(ops) { images.sheet(it) }
            val bitmap = bitmap(window.id.name, window.skinW, window.skinH)
            bitmap.setPixels(buffer.pixels, 0, window.skinW, 0, 0, window.skinW, window.skinH)
            val dst = RectF(window.screenX, window.screenY, window.screenX + window.screenW, window.screenY + window.screenH)
            canvas.drawBitmap(bitmap, Rect(0, 0, window.skinW, window.skinH), dst, paint)
        }
        publishPluginPlace(layout)
        drawReorderDone(canvas)
        drawAudioBanner(canvas)
        drawMenus(canvas, skin)
    }

    /** Screen rect of the audio-access strip. Null when the strip is hidden. */
    fun audioBannerBounds(): RectF? {
        val text = audioBanner ?: return null
        if (text.isEmpty()) return null
        val playlist = playlistWindow() ?: return null
        val scale = currentLayout().scale.coerceAtLeast(0.25f)
        val top = playlist.screenY + PlGeom.TOP * scale
        val height = maxOf(PlGeom.ROW * scale, 48f * resources.displayMetrics.density).coerceAtLeast(12f)
        return RectF(
            playlist.screenX + PlGeom.LEFT * scale,
            top,
            playlist.screenX + playlist.screenW - PlGeom.RIGHT * scale,
            top + height,
        )
    }

    fun mainWindowBottom(): Int {
        val main = currentLayout().windows.firstOrNull { it.id == SkinWindow.MAIN } ?: return 0
        return (main.screenY + main.screenH).toInt()
    }

    private fun drawAudioBanner(canvas: Canvas) {
        val bounds = audioBannerBounds() ?: return
        AudioBanner.draw(canvas, bounds, bannerDown, resources.displayMetrics.density)
    }

    private fun publishPluginPlace(layout: com.phosphor.layout.LayoutResult) {
        val listener = onPluginPlace ?: return
        if (landscape()) {
            val library = layout.windows.firstOrNull { it.id == SkinWindow.LIBRARY }
            listener(library?.let { windowRect(it) }, if (library == null) 0f else visReveal, true)
        } else {
            val playlist = layout.windows.firstOrNull { it.id == SkinWindow.PLAYLIST }
            if (playlist == null || visPane <= 0.01f) listener(null, visPane, false)
            else listener(windowRect(playlist), visPane, false)
        }
    }

    private fun windowRect(window: com.phosphor.layout.PlacedWindow) = RectF(
        window.screenX,
        window.screenY,
        window.screenX + window.screenW,
        window.screenY + window.screenH,
    )

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                beginPointer(x, y, event.eventTime)
                draggingSlider = false
                draggingScroll = false
                draggingStack = false
                visDragging = false
                if (menus.isNotEmpty()) {
                    beginMenu(x, y, event)
                    return true
                }
                if (audioBannerBounds()?.contains(x, y) == true) {
                    bannerDown = true
                    downHit = null
                    pressed = null
                    pressedExtra = -1
                    parent?.requestDisallowInterceptTouchEvent(true)
                    invalidate()
                    return true
                }
                bannerDown = false
                if (reorderRows && hitDone(x, y)) {
                    downOnDone = true
                    downHit = null
                    pressed = null
                    pressedExtra = -1
                    parent?.requestDisallowInterceptTouchEvent(true)
                    invalidate()
                    return true
                }
                var hit = HitTester.hit(currentLayout(), x, y)
                if (!landscape() && visPane > 0.5f && pointInPlaylist(x, y)) {
                    val playlist = playlistWindow()
                    if (playlist != null) {
                        hit = Hotspot(
                            window = SkinWindow.PLAYLIST,
                            control = SkinControl.VISUALIZER,
                            skin = RectI(0, 0, playlist.skinW, playlist.skinH),
                            screenLeft = playlist.screenX,
                            screenTop = playlist.screenY,
                            screenRight = playlist.screenX + playlist.screenW,
                            screenBottom = playlist.screenY + playlist.screenH,
                        )
                    }
                }
                downHit = hit
                pressed = hit?.control
                pressedExtra = hit?.extra ?: -1
                downIndex = if (hit?.control == SkinControl.PL_TRACK) hit.extra else -1
                downWindow = hit?.window ?: SkinWindow.MAIN
                draggingSlider = hit?.control in SLIDERS
                if (hit != null && hit.control != SkinControl.TITLE) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (hit != null && hit.control != SkinControl.TITLE && hit.control != SkinControl.PL_TRACK) {
                    performHapticFeedback(
                        if (draggingSlider) HapticFeedbackConstants.CLOCK_TICK else HapticFeedbackConstants.VIRTUAL_KEY,
                    )
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (bannerDown) return true
                if (menuGesture) {
                    moveMenu(x, y, event)
                    return true
                }
                if (downOnDone) return true
                listVelocity?.addMovement(event)
                if (trackVisSwipe(x, y)) return true
                val hit = downHit
                if (draggingSlider && hit != null) {
                    updateSlider(hit, x, y, commit = false)
                    return true
                }
                if (hit == null) {
                    maybeScrollStack(x, y)
                    return true
                }
                if (hit.control == SkinControl.PL_SCROLL) {
                    draggingScroll = true
                    val fraction = ((y - hit.touchTop) / (hit.touchBottom - hit.touchTop).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    onEvent?.invoke(UiEvent.ScrollFraction(hit.window, fraction))
                    applyScrollFraction(hit.window, fraction)
                } else if (hit.control == SkinControl.PL_TRACK) {
                    noteListSample(y, event.eventTime)
                    val dx = x - gestureDownX
                    val dy = y - gestureDownY
                    if (!listDrag && abs(dy) > rowSlop() && abs(dy) >= abs(dx)) listDrag = true
                    if (listDrag) dragPlaylist(y)
                } else if (hit.control == SkinControl.TITLE) {
                    maybeScrollStack(x, y)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val velocityY = takeVelocity(event)
                val released = event.actionMasked == MotionEvent.ACTION_UP
                if (menuGesture) {
                    finishMenu(x, y, event)
                    return true
                }
                if (bannerDown) {
                    val bounds = audioBannerBounds()
                    if (released && bounds != null && bounds.contains(x, y) &&
                        kotlin.math.hypot(x - gestureDownX, y - gestureDownY) <= rowSlop()
                    ) {
                        onEvent?.invoke(UiEvent.Overlay("audio-access"))
                    }
                    bannerDown = false
                    pressed = null
                    pressedExtra = -1
                    downHit = null
                    parent?.requestDisallowInterceptTouchEvent(false)
                    invalidate()
                    return true
                }
                if (downOnDone) {
                    if (released && kotlin.math.hypot(x - gestureDownX, y - gestureDownY) <= rowSlop()) {
                        reorderRows = false
                        onEvent?.invoke(UiEvent.ReorderDone())
                    }
                    downOnDone = false
                    pressed = null
                    pressedExtra = -1
                    downHit = null
                    parent?.requestDisallowInterceptTouchEvent(false)
                    invalidate()
                    return true
                }
                if (visDragging) {
                    val playlist = playlistWindow()
                    visOpen = VisPaneMotion.settle(
                        visOpen,
                        x - downX,
                        y - downY,
                        playlist?.screenW ?: width.toFloat(),
                        touchSlop(),
                    )
                    visDragging = false
                    removeCallbacks(paneAnim)
                    postOnAnimation(paneAnim)
                    pressed = null
                    pressedExtra = -1
                    downHit = null
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }
                val track = downHit?.control == SkinControl.PL_TRACK
                if (track) {
                    noteListSample(y, event.eventTime)
                    val dx = x - gestureDownX
                    val dy = y - gestureDownY
                    if (!listDrag && abs(dy) > rowSlop() && abs(dy) >= abs(dx)) listDrag = true
                    if (listDrag) {
                        dragPlaylist(y)
                        if (released && !reorderRows) {
                            maybeFling(downHit?.window ?: SkinWindow.PLAYLIST, velocityY, y)
                        }
                    }
                }
                val moved = if (track) {
                    kotlin.math.hypot(x - gestureDownX, y - gestureDownY)
                } else {
                    kotlin.math.hypot(x - downX, y - downY)
                }
                val slop = if (track) rowSlop() else touchSlop()
                if (draggingSlider) {
                    downHit?.let { updateSlider(it, x, y, commit = true) }
                } else if (!listDrag && !draggingScroll && !draggingStack && moved <= slop) {
                    downHit?.let { dispatchClick(it, event.eventTime) }
                }
                pressed = null
                pressedExtra = -1
                draggingSlider = false
                downHit = null
                parent?.requestDisallowInterceptTouchEvent(false)
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun dispatchClick(hit: com.phosphor.layout.Hotspot, time: Long) {
        when (hit.control) {
            SkinControl.PL_TRACK -> {
                if (hit.extra == lastTapIndex && time - lastTap < 300) {
                    onEvent?.invoke(UiEvent.Track(hit.extra, "double"))
                    lastTapIndex = -1
                } else {
                    onEvent?.invoke(UiEvent.Track(hit.extra, "click"))
                    lastTapIndex = hit.extra
                    lastTap = time
                }
            }
            SkinControl.PL_MENU_ITEM -> onEvent?.invoke(UiEvent.MenuItem(hit.extra))
            SkinControl.PL_SCROLL_UP -> nudgeScroll(hit.window, -4)
            SkinControl.PL_SCROLL_DOWN -> nudgeScroll(hit.window, 4)
            else -> onEvent?.invoke(UiEvent.Control(hit.control, hit.window))
        }
    }

    private fun updateSlider(hit: com.phosphor.layout.Hotspot, x: Float, y: Float, commit: Boolean) {
        val scale = currentLayout().scale
        val window = currentLayout().windows.first { it.id == hit.window }
        val skinX = (x - window.screenX) / scale
        val skinY = (y - window.screenY) / scale
        when (hit.control) {
            SkinControl.SEEK -> {
                val fraction = SliderMath.fractionFromX(skinX, hit.skin.x, hit.skin.w, if (hit.skin.w > 40) 29 else 3)
                onEvent?.invoke(UiEvent.Seek(fraction, commit))
            }
            SkinControl.VOLUME -> {
                val value = (SliderMath.fractionFromX(skinX, hit.skin.x, hit.skin.w, 14) * 100).roundToInt()
                onEvent?.invoke(UiEvent.Volume(value))
            }
            SkinControl.BALANCE -> {
                val fraction = SliderMath.fractionFromX(skinX, hit.skin.x, hit.skin.w, 14)
                onEvent?.invoke(UiEvent.Balance((fraction * 200 - 100).roundToInt()))
            }
            SkinControl.EQ_PREAMP, SkinControl.EQ_BAND -> {
                val index = eqIndexAt(skinX)
                val originY = if (index < 0) EqGeom.preamp.y else EqGeom.band(index).y
                pressed = if (index < 0) SkinControl.EQ_PREAMP else SkinControl.EQ_BAND
                pressedExtra = index
                onEvent?.invoke(UiEvent.Band(index, SliderMath.valueFromY(skinY, originY)))
                invalidate()
            }
            else -> Unit
        }
    }

    private fun eqIndexAt(skinX: Float): Int {
        var best = -1
        var bestDist = kotlin.math.abs(skinX - (EqGeom.preamp.x + EqGeom.preamp.w / 2f))
        for (i in 0 until 10) {
            val band = EqGeom.band(i)
            val dist = kotlin.math.abs(skinX - (band.x + band.w / 2f))
            if (dist < bestDist) {
                bestDist = dist
                best = i
            }
        }
        return best
    }

    private fun maybeScrollStack(x: Float, y: Float) {
        if (currentLayout().contentHeight <= height) return
        val dy = y - downY
        val dx = x - downX
        if (kotlin.math.abs(dy) < touchSlop()) return
        if (kotlin.math.abs(dy) < kotlin.math.abs(dx)) return
        draggingStack = true
        stackScroll = (stackScroll - dy).roundToInt().coerceAtLeast(0)
        downY = y
        downX = x
        invalidate()
    }

    private fun trackVisSwipe(x: Float, y: Float): Boolean {
        if (landscape() || menus.isNotEmpty() || draggingSlider) return false
        val dx = x - downX
        val dy = y - downY
        val fromPlaylist = downHit == null || downHit?.window == SkinWindow.PLAYLIST
        if (listDrag) return false
        if (!visDragging && fromPlaylist && abs(dx) > touchSlop() && abs(dx) > abs(dy)) {
            visDragging = true
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        if (!visDragging) return false
        val playlist = playlistWindow()
        val width = playlist?.screenW ?: this.width.toFloat()
        val base = if (visOpen) 1f else 0f
        visPane = (base + dx / width.coerceAtLeast(1f)).coerceIn(0f, 1f)
        invalidate()
        return true
    }

    private fun playlistWindow() = currentLayout().windows.firstOrNull { it.id == SkinWindow.PLAYLIST }

    private fun pointInPlaylist(x: Float, y: Float): Boolean {
        val playlist = playlistWindow() ?: return false
        return x >= playlist.screenX && y >= playlist.screenY &&
            x < playlist.screenX + playlist.screenW && y < playlist.screenY + playlist.screenH
    }

    private fun landscape() =
        resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    private fun touchSlop(): Float {
        val scaled = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        return maxOf(scaled * 3f, 16f * resources.displayMetrics.density)
    }

    /** Platform slop. A few pixels of drift stay a tap. Anything further on a row is a scroll. */
    private fun rowSlop(): Float = ViewConfiguration.get(context).scaledTouchSlop.toFloat().coerceAtLeast(1f)

    private fun beginPointer(x: Float, y: Float, time: Long) {
        gestureDownX = x
        gestureDownY = y
        rowAnchorY = y
        downX = x
        downY = y
        downTime = time
        movedRows = 0
        listDrag = false
        downOnDone = false
        listSampleY = y
        listSampleT = time
        listVy = 0f
        stopListFling()
        listVelocity?.recycle()
        listVelocity = VelocityTracker.obtain()
    }

    private fun noteListSample(y: Float, time: Long) {
        val dt = time - listSampleT
        if (dt in 1..100) {
            val instant = (y - listSampleY) / dt.toFloat() * 1000f
            listVy = if (listVy == 0f) instant else listVy * 0.4f + instant * 0.6f
        }
        if (dt > 0L) {
            listSampleY = y
            listSampleT = time
        }
    }

    private fun takeVelocity(event: MotionEvent): Float {
        val tracker = listVelocity
        tracker?.addMovement(event)
        tracker?.computeCurrentVelocity(1000)
        val tracked = tracker?.yVelocity ?: 0f
        tracker?.recycle()
        listVelocity = null
        return if (abs(tracked) >= abs(listVy)) tracked else listVy
    }

    private fun dragPlaylist(y: Float) {
        val hit = downHit ?: return
        if (hit.control != SkinControl.PL_TRACK) return
        val layout = currentLayout()
        val anchor = if (reorderRows) gestureDownY else rowAnchorY
        val rows = com.phosphor.layout.PlaylistScroll.rowsForPixels(y - anchor, layout.scale)
        if (reorderRows) {
            val delta = rows - movedRows
            if (delta != 0 && downIndex >= 0) {
                val index = if (movedRows == 0) downIndex else -1
                onEvent?.invoke(UiEvent.MoveTracks(delta, index))
                movedRows = rows
            }
        } else if (rows != 0) {
            nudgeScroll(hit.window, -rows)
            // Keep the unused pixels. Snapping the anchor to the finger throws that
            // fraction away, and with floor() it also invented a row on every upward sample.
            rowAnchorY += rows * (PlGeom.ROW * layout.scale)
        }
    }

    private fun maybeFling(window: SkinWindow, velocityY: Float, y: Float) {
        val min = ViewConfiguration.get(context).scaledMinimumFlingVelocity.toFloat()
        if (abs(velocityY) < min) return
        val layout = currentLayout()
        val placed = layout.windows.firstOrNull { it.id == window } ?: return
        val visible = PlGeom.visibleRows(placed.skinH)
        val max = (renderState.rows.size - visible).coerceAtLeast(0)
        if (max <= 0) return
        val rowPx = (PlGeom.ROW * layout.scale).coerceAtLeast(1f)
        val start = if (window == SkinWindow.LIBRARY) scrollRight else scrollLeft
        // Finger velocity is positive downward. That decreases the row offset.
        // Decay multiplies flingV, so the two signs slow down at the same rate.
        val coast = -velocityY
        // Leftover pixels the drag has not turned into a row yet. Same subtraction both ways.
        val pending = y - rowAnchorY
        val pos = (start * rowPx - pending).coerceIn(0f, max * rowPx)
        if (pos <= 0f && coast < 0f) return
        if (pos >= max * rowPx && coast > 0f) return
        flingWindow = window
        flingRowPx = rowPx
        flingPos = pos
        flingV = coast
        flingStamp = SystemClock.uptimeMillis()
        removeCallbacks(listFling)
        postDelayed(listFling, 16)
    }

    private fun stopListFling() {
        flingV = 0f
        removeCallbacks(listFling)
    }

    /** Playlist title strip, leaving the shade and close glyphs alone. Null when reorder mode is off. */
    fun reorderDoneBounds(): RectF? {
        if (!reorderRows) return null
        val playlist = playlistWindow() ?: return null
        val scale = currentLayout().scale.coerceAtLeast(0.25f)
        val left = playlist.screenX + 25f * scale
        val right = playlist.screenX + (playlist.skinW - 25f) * scale
        if (right - left < 8f) return null
        return RectF(left, playlist.screenY, right, playlist.screenY + PlGeom.TOP * scale)
    }

    private fun hitDone(x: Float, y: Float): Boolean {
        val bounds = reorderDoneBounds() ?: return false
        if (x < bounds.left || y < bounds.top || x >= bounds.right || y >= bounds.bottom) return false
        val hit = HitTester.hit(currentLayout(), x, y)
        return hit?.control != SkinControl.CLOSE && hit?.control != SkinControl.SHADE
    }

    private fun drawReorderDone(canvas: Canvas) {
        val bounds = reorderDoneBounds() ?: return
        fillPaint.color = 0xF0141008.toInt()
        canvas.drawRect(bounds, fillPaint)
        fillPaint.color = 0xFFFFC14A.toInt()
        canvas.drawRect(bounds.left, bounds.bottom - 2f, bounds.right, bounds.bottom, fillPaint)
        textPaint.color = 0xFFFFC14A.toInt()
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = (bounds.height() * 0.62f).coerceIn(10f, 28f)
        val baseline = bounds.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText("DONE", bounds.centerX(), baseline, textPaint)
        textPaint.textAlign = Paint.Align.LEFT
    }

    private fun nudgeScroll(window: SkinWindow, delta: Int) {
        val layout = currentLayout()
        val placed = layout.windows.firstOrNull { it.id == window } ?: return
        val visible = PlGeom.visibleRows(placed.skinH)
        if (window == SkinWindow.LIBRARY) {
            scrollRight = com.phosphor.layout.PlaylistScroll.scrollBy(scrollRight, delta, visible, renderState.rows.size)
        } else {
            scrollLeft = com.phosphor.layout.PlaylistScroll.scrollBy(scrollLeft, delta, visible, renderState.rows.size)
        }
        invalidate()
    }

    private fun applyScrollFraction(window: SkinWindow, fraction: Float) {
        val placed = currentLayout().windows.firstOrNull { it.id == window } ?: return
        val visible = PlGeom.visibleRows(placed.skinH)
        val max = (renderState.rows.size - visible).coerceAtLeast(0)
        val offset = (fraction * max).roundToInt()
        if (window == SkinWindow.LIBRARY) scrollRight = offset else scrollLeft = offset
        invalidate()
    }

    private fun currentLayout() = LayoutEngine.layout(
        LayoutRequest(
            viewportWidth = (width - paddingLeft - paddingRight).coerceAtLeast(1),
            viewportHeight = (height - paddingTop - paddingBottom).coerceAtLeast(1),
            landscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE,
            scaleMode = scaleMode,
            showEq = showEq,
            showPlaylist = showPlaylist,
            shadeMain = shadeMain,
            shadeEq = shadeEq,
            rightPanel = rightPanel,
            stackScroll = stackScroll,
            scrollLeft = scrollLeft,
            scrollRight = scrollRight,
            trackCount = renderState.rows.size,
            openMenu = renderState.openMenu,
            menuWindow = renderState.menuWindow,
            minTouchPx = 48f * resources.displayMetrics.density,
        ),
    ).let { layout ->
        layout.copy(
            windows = layout.windows.map {
                it.copy(screenX = it.screenX + paddingLeft, screenY = it.screenY + paddingTop)
            },
            hotspots = layout.hotspots.map {
                it.copy(
                    screenLeft = it.screenLeft + paddingLeft,
                    screenTop = it.screenTop + paddingTop,
                    screenRight = it.screenRight + paddingLeft,
                    screenBottom = it.screenBottom + paddingTop,
                    touchLeft = it.touchLeft + paddingLeft,
                    touchTop = it.touchTop + paddingTop,
                    touchRight = it.touchRight + paddingLeft,
                    touchBottom = it.touchBottom + paddingTop,
                )
            },
        )
    }

    private fun withGesture(base: RenderState) = RenderState(
        status = base.status,
        positionMs = base.positionMs,
        durationMs = base.durationMs,
        remaining = base.remaining,
        blinkOff = base.blinkOff,
        title = base.title,
        marqueePx = base.marqueePx,
        kbps = base.kbps,
        khz = base.khz,
        channels = base.channels,
        volume = base.volume,
        balance = base.balance,
        shuffle = base.shuffle,
        repeatOn = base.repeatOn,
        eqOn = base.eqOn,
        eqAuto = base.eqAuto,
        bands = base.bands,
        pressed = pressed,
        pressedExtra = pressedExtra,
        focused = base.focused,
        shadeMain = shadeMain,
        shadeEq = shadeEq,
        eqVisible = showEq,
        plVisible = showPlaylist,
        vis = base.vis,
        openMenu = base.openMenu,
        menuWindow = base.menuWindow,
        rows = base.rows,
        scrollLeft = scrollLeft,
        scrollRight = scrollRight,
        totalLabel = base.totalLabel,
        banner = base.banner,
    )

    private fun bitmap(key: String, w: Int, h: Int): Bitmap {
        val existing = bitmaps[key]
        if (existing != null && existing.width == w && existing.height == h) return existing
        existing?.recycle()
        val created = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bitmaps[key] = created
        return created
    }

    private fun graphColors(images: SkinImages): IntArray {
        val sheet = images.sheet("eqmain")
        return IntArray(19) { y -> sheet?.pixel(115, 294 + y) ?: 0xFF50FFA0.toInt() }
    }

    private fun drawMenus(canvas: Canvas, skin: LoadedSkin) {
        if (menus.isEmpty()) return
        // A 60% black scrim dropped playlist text under the menu to about 3:1.
        canvas.drawColor(0x55000000)
        val frames = menuFrames()
        val images = SkinImages(skin, fallback ?: skin)
        val text = images.sheet("text")
        val pledit = images.sheet("pledit")
        frames.forEachIndexed { index, frame ->
            val model = menus[index]
            val scroll = scrollOf(index).coerceIn(0f, frame.maxScroll)
            val pressed = if (index == menus.lastIndex && !menuDragging) menuDownIndex else -1
            if (model.sprites != null) drawSpriteMenu(canvas, images, model, frame, scroll, pressed)
            else drawTextMenu(canvas, skin, text, pledit, model, frame, scroll, pressed)
        }
    }

    private fun drawTextMenu(
        canvas: Canvas,
        skin: LoadedSkin,
        text: com.phosphor.skin.DecodedImage?,
        pledit: com.phosphor.skin.DecodedImage?,
        model: OverlayModel,
        frame: PopupFrame,
        scroll: Float,
        pressed: Int,
    ) {
        val scale = glyphScale(frame.rowPx)
        val w = frame.width.toInt().coerceAtLeast(1)
        val h = frame.height.toInt().coerceAtLeast(1)
        val pixels = PopupPixels.paint(
            w,
            h,
            frame.headerPx.toInt(),
            frame.rowPx.toInt().coerceAtLeast(1),
            scroll.toInt(),
            model.title,
            model.lines.map { it.second },
            skin.playlist,
            text,
            pledit,
            pressed,
            scale,
            roles = model.lines.map { com.phosphor.playback.PermissionGate.menuRole(it.first) },
        )
        val bmp = bitmap("menu-$w-$h", w, h)
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        canvas.drawBitmap(bmp, frame.left, frame.top, paint)
        val keepRow = model.lines.indexOfFirst { it.first == "keepscreen" }
        if (keepRow >= 0) {
            val y = frame.top + frame.headerPx + keepRow * frame.rowPx - scroll + frame.rowPx / 2f
            val visible = y > frame.top + frame.headerPx * 0.5f && y < frame.bottom
            if (visible) {
                val gutter = gutterPx(frame)
                drawKeepSwitch(canvas, frame.right - gutter - 8f * resources.displayMetrics.density, y, keepAwake)
            }
        }
    }

    private fun drawKeepSwitch(canvas: Canvas, right: Float, cy: Float, on: Boolean) {
        val density = resources.displayMetrics.density
        val w = 36f * density
        val h = 18f * density
        val left = right - w
        switchPaint.color = if (on) 0xFF1E4D24.toInt() else 0xFF1A1A1A.toInt()
        canvas.drawRoundRect(left, cy - h / 2f, left + w, cy + h / 2f, h / 2f, h / 2f, switchPaint)
        switchPaint.color = if (on) 0xFFB6FF4A.toInt() else 0xFF888888.toInt()
        val radius = h / 2f - 2f * density
        val knob = if (on) left + w - radius - 2f * density else left + radius + 2f * density
        canvas.drawCircle(knob, cy, radius, switchPaint)
    }

    private fun drawSpriteMenu(
        canvas: Canvas,
        images: SkinImages,
        model: OverlayModel,
        frame: PopupFrame,
        scroll: Float,
        pressedIndex: Int,
    ) {
        val sprites = model.sprites ?: return
        fillPaint.color = images.skin.playlist.menuBg
        canvas.drawRect(frame.left, frame.top, frame.right, frame.bottom, fillPaint)
        val windowScale = currentLayout().scale.coerceAtLeast(1f)
        model.lines.forEachIndexed { index, line ->
            val y = frame.top + frame.headerPx + index * frame.rowPx - scroll
            if (y + frame.rowPx <= frame.top + frame.headerPx || y >= frame.bottom) return@forEachIndexed
            if (index == pressedIndex) {
                fillPaint.color = images.skin.playlist.selectedBg
                canvas.drawRect(frame.left, y, frame.right, y + frame.rowPx, fillPaint)
            }
            val name = sprites.getOrNull(index)
            if (name != null) {
                val chosen = if (index == pressedIndex) model.spriteOn?.getOrNull(index) ?: name else name
                val bmp = spriteBitmap(images, "pledit", chosen)
                if (bmp != null) {
                    val dw = bmp.width * windowScale
                    val dh = bmp.height * windowScale
                    val dx = frame.left + 8f * windowScale
                    val dy = y + (frame.rowPx - dh) / 2f
                    canvas.drawBitmap(bmp, null, RectF(dx, dy, dx + dw, dy + dh), paint)
                }
            }
            if (line.second.isNotEmpty()) {
                textPaint.color = images.skin.playlist.menuFg
                textPaint.textAlign = Paint.Align.LEFT
                textPaint.textSize = (frame.rowPx * 0.42f).coerceIn(12f, 32f)
                val baseline = y + frame.rowPx * 0.68f
                canvas.drawText(line.second, frame.left + 10f * windowScale, baseline, textPaint)
            }
        }
    }

    private fun scrollOf(index: Int): Float = if (index in menuScroll.indices) menuScroll[index] else 0f

    private fun rememberMenuScroll() {
        val key = menus.joinToString("|") { "${it.title}:${it.lines.size}:${it.anchor}:${it.child}" }
        if (key == menuKey) return
        val previous = menuKey.split("|")
        val current = key.split("|")
        for (i in current.indices) {
            if (i >= previous.size || previous[i] != current[i]) {
                if (i in menuScroll.indices) menuScroll[i] = 0f
            }
        }
        menuKey = key
    }

    private fun beginMenu(x: Float, y: Float, event: MotionEvent) {
        menuGesture = true
        menuDragging = false
        menuOnGutter = false
        menuScroller.forceFinished(true)
        removeCallbacks(menuFling)
        val frames = menuFrames()
        val top = frames.lastOrNull()
        val scroll = if (menus.isNotEmpty()) scrollOf(menus.lastIndex) else 0f
        menuScrollTop = scroll
        menuDownIndex = -1
        if (top != null && top.contains(x, y)) {
            val handle = top.scrollHandle(scroll, gutterPx(top), top.rowPx * 0.45f)
            menuOnGutter = handle != null && x >= handle[0] - top.rowPx * 0.25f
            if (!menuOnGutter) menuDownIndex = top.rowAt(x, y, scroll) ?: -1
        }
        menuVelocity?.recycle()
        menuVelocity = VelocityTracker.obtain()
        menuVelocity?.addMovement(event)
        invalidate()
    }

    private fun moveMenu(x: Float, y: Float, event: MotionEvent) {
        val top = menuFrames().lastOrNull() ?: return
        menuVelocity?.addMovement(event)
        val dy = y - downY
        if (!menuDragging && kotlin.math.abs(dy) > touchSlop()) menuDragging = true
        if (!menuDragging && !menuOnGutter) return
        val index = menus.lastIndex.coerceAtMost(menuScroll.lastIndex)
        if (menuOnGutter && top.maxScroll > 0f) {
            val fraction = ((y - top.top - top.headerPx) / top.bodyPx).coerceIn(0f, 1f)
            menuScroll[index] = fraction * top.maxScroll
        } else if (menuDragging) {
            menuScroll[index] = (menuScrollTop - dy).coerceIn(0f, top.maxScroll)
            menuDownIndex = -1
        }
        invalidate()
    }

    private fun finishMenu(x: Float, y: Float, event: MotionEvent) {
        val top = menuFrames().lastOrNull()
        val tracker = menuVelocity
        tracker?.addMovement(event)
        tracker?.computeCurrentVelocity(1000)
        val velocity = tracker?.yVelocity ?: 0f
        tracker?.recycle()
        menuVelocity = null
        val index = menus.lastIndex
        if (top != null && menuDragging && kotlin.math.abs(velocity) > 200f && top.maxScroll > 0f) {
            val slot = index.coerceAtMost(menuScroll.lastIndex)
            menuScroller.fling(
                0,
                menuScroll[slot].toInt(),
                0,
                (-velocity).toInt(),
                0,
                0,
                0,
                top.maxScroll.toInt(),
            )
            postOnAnimation(menuFling)
        } else if (!menuDragging && !menuOnGutter && top != null && top.contains(x, y)) {
            val row = top.rowAt(x, y, scrollOf(index))
            val id = if (row == null || row < 0) "" else menus.getOrNull(index)?.lines?.getOrNull(row)?.first.orEmpty()
            if (id.isNotEmpty()) onEvent?.invoke(UiEvent.Overlay(id))
        } else if (!menuDragging) {
            onEvent?.invoke(UiEvent.Overlay(""))
        }
        menuGesture = false
        menuDragging = false
        menuDownIndex = -1
        invalidate()
    }

    private fun menuFrames(): List<PopupFrame> {
        rememberMenuScroll()
        val layout = currentLayout()
        val screenW = width.toFloat().coerceAtLeast(1f)
        val screenH = height.toFloat().coerceAtLeast(1f)
        val margin = 8f * resources.displayMetrics.density
        val frames = ArrayList<PopupFrame>(menus.size)
        menus.forEachIndexed { index, model ->
            val minRow = 48f * resources.displayMetrics.density
            val windowScale = layout.scale.coerceAtLeast(1f)
            val row = maxOf(minRow, if (model.sprites != null) 18f * windowScale else 20f * windowScale)
            val header = if (model.title.isBlank()) 6f * windowScale else maxOf(28f * resources.displayMetrics.density, 20f * windowScale)
            val scale = glyphScale(row)
            val longest = (listOf(model.title) + model.lines.map { it.second }).maxOf { it.length }.coerceAtLeast(8)
            val textWidth = longest * 5f * scale + 24f * scale
            val switchExtra = if (model.lines.any { it.first == "keepscreen" }) 52f * resources.displayMetrics.density else 0f
            val spriteWidth = 22f * windowScale + 24f * windowScale
            val full = header + model.lines.size * row
            val scrollable = full > screenH - margin * 2
            val gutter = if (scrollable && model.sprites == null) 14f * scale else 0f
            val labeled = model.lines.any { it.second.isNotEmpty() }
            val width = (when {
                model.sprites != null && labeled -> maxOf(spriteWidth, textWidth)
                model.sprites != null -> spriteWidth
                else -> textWidth + gutter + switchExtra
            }).coerceAtLeast(minRow + gutter)
            val anchor = anchorRect(layout, model)
            frames += PopupLayout.place(
                itemCount = model.lines.size,
                rowPx = row,
                headerPx = header,
                widthPx = width,
                anchorLeft = anchor[0],
                anchorTop = anchor[1],
                anchorRight = anchor[2],
                anchorBottom = anchor[3],
                preferAbove = model.preferAbove,
                parent = if (model.child) frames.lastOrNull() else null,
                screenW = screenW,
                screenH = screenH,
                margin = margin,
            )
        }
        return frames
    }

    private fun anchorRect(layout: com.phosphor.layout.LayoutResult, model: OverlayModel): FloatArray {
        val spot = layout.hotspots.firstOrNull { it.control == model.anchor && (model.anchorWindow == null || it.window == model.anchorWindow) }
        if (spot == null) return floatArrayOf(0f, 0f, 0f, 0f)
        return floatArrayOf(spot.screenLeft, spot.screenTop, spot.screenRight, spot.screenBottom)
    }

    private fun glyphScale(rowPx: Float): Int = ((rowPx * 0.42f) / 6f).toInt().coerceAtLeast(1)

    private fun gutterPx(frame: PopupFrame): Float = if (frame.maxScroll > 0f) 14f * glyphScale(frame.rowPx) else 0f

    private fun spriteBitmap(images: SkinImages, sheetName: String, spriteName: String): Bitmap? {
        val sheet = images.sheet(sheetName) ?: return null
        val sprite = com.phosphor.skin.SpriteCatalog.sprite(sheetName, spriteName) ?: return null
        val key = "sprite:$sheetName:$spriteName:${sheet.width}"
        val existing = bitmaps[key]
        if (existing != null && existing.width == sprite.w && existing.height == sprite.h) return existing
        val pixels = IntArray(sprite.w * sprite.h)
        for (yy in 0 until sprite.h) {
            for (xx in 0 until sprite.w) pixels[yy * sprite.w + xx] = sheet.pixel(sprite.x + xx, sprite.y + yy)
        }
        val created = Bitmap.createBitmap(sprite.w, sprite.h, Bitmap.Config.ARGB_8888)
        created.setPixels(pixels, 0, sprite.w, 0, 0, sprite.w, sprite.h)
        bitmaps[key] = created
        return created
    }

    companion object {
        const val REORDER_BANNER = "REORDER - TAP DONE"
        const val REORDER_MENU = "reorder"
        private val SLIDERS = setOf(
            SkinControl.SEEK,
            SkinControl.VOLUME,
            SkinControl.BALANCE,
            SkinControl.EQ_PREAMP,
            SkinControl.EQ_BAND,
        )
    }
}

sealed class UiEvent {
    class Control(val control: SkinControl, val window: SkinWindow) : UiEvent()
    class Seek(val fraction: Float, val commit: Boolean) : UiEvent()
    class Volume(val value: Int) : UiEvent()
    class Balance(val value: Int) : UiEvent()
    class Band(val index: Int, val value: Int) : UiEvent()
    class Track(val index: Int, val kind: String) : UiEvent()
    class MoveTracks(val delta: Int, val index: Int = -1) : UiEvent()
    /** Playlist title DONE, or the same control the activity wires to the MISC menu. */
    class ReorderDone : UiEvent()
    class MenuItem(val index: Int) : UiEvent()
    class ScrollFraction(val window: SkinWindow, val fraction: Float) : UiEvent()
    class Overlay(val id: String) : UiEvent()
}
