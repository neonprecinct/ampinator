// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.TextWatcher
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.phosphor.playback.PhoneLibrary
import kotlin.math.abs

/**
 * Phone library. Albums, Artists, and Folders. Text is the 5×6 skin alphabet,
 * clipped to its column. The list is a [SymmetricScroller].
 */
class LibraryPane(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    var onRow: ((PhoneLibrary.Row) -> Unit)? = null
    var onQuery: ((String) -> Unit)? = null
    var onTab: ((String) -> Unit)? = null

    private val metrics = LibraryLayout.metrics(resources.displayMetrics.density)
    private val rows = RowCanvas(context, metrics)
    private val scroller = SymmetricScroller(context).apply {
        // The display list only has the rows in the window. A scroll has to record
        // the new window. Recording the whole child again is the freeze.
        onOffsetChanged = { rows.invalidate() }
    }
    private val tabs = TabStrip(context, metrics)
    private val crumb = PixelLine(context, metrics)
    private val letters = LetterIndex(context, metrics)
    private val search: PixelSearch
    private var suppressQuery = false
    private var page = PhoneLibrary.Page(PhoneLibrary.ALBUMS, "", emptyList(), emptyList())

    init {
        orientation = VERTICAL
        setBackgroundColor(LibraryLayout.BG)
        isLongClickable = false
        val pad = metrics.pad
        setPadding(pad, pad, pad, pad)
        tabs.onTab = { onTab?.invoke(it) }
        addView(tabs, LayoutParams(LayoutParams.MATCH_PARENT, metrics.minTap))
        crumb.setTextColor(LibraryLayout.DIM)
        addView(crumb, LayoutParams(LayoutParams.MATCH_PARENT, LibraryLayout.glyphHeight(metrics.titleScale) + pad / 2))
        search = PixelSearch(context, metrics)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (!suppressQuery) onQuery?.invoke(s?.toString().orEmpty())
            }
        })
        addView(search, LayoutParams(LayoutParams.MATCH_PARENT, metrics.minTap).apply { topMargin = pad / 2 })
        val body = FrameLayout(context)
        rows.onRow = { row ->
            rows.selectedId = row.id
            rows.invalidate()
            onRow?.invoke(row)
        }
        scroller.addView(rows)
        scroller.isLongClickable = false
        body.addView(scroller, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        letters.onLetter = { letter ->
            val index = page.rows.indexOfFirst { it.kind == PhoneLibrary.Kind.SECTION && it.title == letter }
            if (index >= 0) scroller.restoreScroll(rows.topOf(index))
        }
        val indexParams = FrameLayout.LayoutParams(metrics.gutter, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.END)
        body.addView(letters, indexParams)
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = pad / 2 })
    }

    fun show(next: PhoneLibrary.Page, resetScroll: Boolean) {
        page = next
        tabs.active = next.tab
        crumb.text = next.crumb
        crumb.visibility = if (next.crumb.isEmpty()) GONE else VISIBLE
        val indexed = next.rows.any { it.kind == PhoneLibrary.Kind.SECTION }
        rows.showIndex = indexed
        rows.rows = next.rows
        rows.selectedId = null
        letters.present = next.index.toSet()
        letters.visibility = if (indexed) VISIBLE else GONE
        if (resetScroll) scroller.restoreScroll(0)
        rows.requestLayout()
        invalidate()
    }

    fun scrollOffset(): Int = scroller.scrollOffset()

    fun flingVelocity(): Float = scroller.flingVelocity()

    fun restoreScroll(px: Int) = scroller.restoreScroll(px)

    fun clearQuery() {
        suppressQuery = true
        search.setText("")
        suppressQuery = false
    }

    /** Top of the scrolling list, in this view's coordinates. Tests swipe here. */
    fun listTop(): Int {
        val body = scroller.parent as? View ?: return scroller.top
        return body.top + scroller.top
    }

    /** Draws the rows in the scroll window and the cached index. No catalog query. */
    internal fun drawLibraryFrame(canvas: Canvas): Int {
        val drawn = rows.drawVisible(canvas)
        letters.drawCached(canvas)
        return drawn
    }

    private class TabStrip(context: Context, private val metrics: LibraryLayout.Metrics) : View(context) {
        var active: String = PhoneLibrary.ALBUMS
            set(value) {
                field = value
                invalidate()
            }
        var onTab: ((String) -> Unit)? = null
        private var downX = 0f

        init {
            isClickable = true
            isLongClickable = false
        }

        override fun onDraw(canvas: Canvas) {
            val count = PhoneLibrary.TABS.size
            if (count == 0 || width <= 0) return
            val cell = width / count
            val scale = metrics.titleScale
            val gh = LibraryLayout.glyphHeight(scale)
            val y = ((height - gh) / 2f - (2f * metrics.density)).coerceAtLeast(0f)
            for ((index, tab) in PhoneLibrary.TABS.withIndex()) {
                val selected = tab == active
                val color = if (selected) LibraryLayout.AMBER else LibraryLayout.DIM
                val textW = LibraryLayout.width(tab, scale)
                val x = index * cell + (cell - textW) / 2f
                canvas.save()
                canvas.clipRect(index * cell, 0, (index + 1) * cell, height)
                LibraryLayout.draw(canvas, tab, x, y, color, scale, (index + 1) * cell.toFloat())
                if (selected) {
                    val paint = Paint().apply { this.color = LibraryLayout.AMBER; isAntiAlias = false }
                    val line = (2f * metrics.density).coerceAtLeast(2f)
                    canvas.drawRect(x, y + gh + line, x + textW, y + gh + line * 2f, paint)
                }
                canvas.restore()
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (abs(event.x - downX) < 8f * metrics.density) onTab?.invoke(tabAt(event.x))
                    return true
                }
            }
            return true
        }

        private fun tabAt(x: Float): String {
            val count = PhoneLibrary.TABS.size
            if (count == 0 || width <= 0) return PhoneLibrary.ALBUMS
            val index = (x / (width / count.toFloat())).toInt().coerceIn(0, count - 1)
            return PhoneLibrary.TABS[index]
        }
    }

    private class PixelLine(context: Context, private val metrics: LibraryLayout.Metrics) : View(context) {
        var text: String = ""
            set(value) {
                field = value
                invalidate()
            }
        private var color = LibraryLayout.DIM

        fun setTextColor(value: Int) {
            color = value
        }

        override fun onDraw(canvas: Canvas) {
            val scale = metrics.detailScale
            val shown = LibraryLayout.ellipsize(text, scale, width)
            val y = ((height - LibraryLayout.glyphHeight(scale)) / 2f).coerceAtLeast(0f)
            canvas.save()
            canvas.clipRect(0, 0, width, height)
            LibraryLayout.draw(canvas, shown, 0f, y, color, scale, width.toFloat())
            canvas.restore()
        }
    }

    /**
     * The platform hint and the typed text are invisible. Both are painted with
     * the skin masks, so the hint is not a second font.
     */
    private class PixelSearch(context: Context, private val metrics: LibraryLayout.Metrics) : EditText(context) {
        init {
            hint = "SEARCH"
            setHintTextColor(0x00000000)
            setTextColor(0x00000000)
            setBackgroundColor(LibraryLayout.FIELD)
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            isLongClickable = false
            setTextIsSelectable(false)
            val inset = metrics.pad / 2
            setPadding(metrics.pad, inset, metrics.pad, inset)
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                textCursorDrawable = ColorDrawable(LibraryLayout.AMBER)
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val raw = if (text.isNullOrEmpty()) hint?.toString().orEmpty() else text.toString()
            val color = if (text.isNullOrEmpty()) LibraryLayout.DIM else LibraryLayout.FG
            val scale = metrics.titleScale
            val maxRight = (width - paddingRight).toFloat()
            val shown = LibraryLayout.ellipsize(raw.uppercase(), scale, (maxRight - paddingLeft).toInt())
            val y = ((height - LibraryLayout.glyphHeight(scale)) / 2f).coerceAtLeast(0f)
            canvas.save()
            canvas.clipRect(paddingLeft, 0, width - paddingRight, height)
            LibraryLayout.draw(canvas, shown, paddingLeft.toFloat(), y, color, scale, maxRight)
            if (isFocused && !text.isNullOrEmpty()) {
                val cursor = paddingLeft + LibraryLayout.width(shown, scale)
                val paint = Paint().apply { this.color = LibraryLayout.AMBER; isAntiAlias = false }
                canvas.drawRect(cursor.toFloat(), y, cursor + (2f * metrics.density).coerceAtLeast(2f), y + LibraryLayout.glyphHeight(scale), paint)
            }
            canvas.restore()
        }
    }

    private class LetterIndex(context: Context, private val metrics: LibraryLayout.Metrics) : View(context) {
        var present: Set<String> = emptySet()
            set(value) {
                field = value
                invalidate()
            }
        var onLetter: ((String) -> Unit)? = null
        private var markCache: List<LibraryLayout.Mark> = emptyList()
        private var markH = -1
        private var markW = -1
        private var markPresent: Set<String> = emptySet()

        init {
            isClickable = true
            isLongClickable = false
        }

        internal fun drawCached(canvas: Canvas) {
            for (mark in cachedMarks()) {
                val color = if (mark.present) LibraryLayout.FG else LibraryLayout.DIM
                val scale = ((mark.bounds.bottom - mark.bounds.top) / LibraryLayout.ROWS).coerceAtLeast(1)
                LibraryLayout.draw(
                    canvas,
                    mark.letter,
                    mark.bounds.left.toFloat(),
                    mark.bounds.top.toFloat(),
                    color,
                    scale,
                    width.toFloat(),
                )
            }
        }

        private fun cachedMarks(): List<LibraryLayout.Mark> {
            if (markH != height || markW != width || markPresent != present) {
                markCache = LibraryLayout.marks(height, 0, width, present, metrics.indexScale)
                markH = height
                markW = width
                markPresent = present
            }
            return markCache
        }

        override fun onDraw(canvas: Canvas) {
            drawCached(canvas)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_DOWN) {
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    val hit = cachedMarks().minByOrNull { abs((it.bounds.top + it.bounds.bottom) / 2f - event.y) }
                    if (hit != null && hit.present) onLetter?.invoke(hit.letter)
                }
                return true
            }
            return true
        }
    }

    private class RowCanvas(context: Context, private val metrics: LibraryLayout.Metrics) : View(context) {
        var rows: List<PhoneLibrary.Row> = emptyList()
        var selectedId: String? = null
        var showIndex: Boolean = false
        var onRow: ((PhoneLibrary.Row) -> Unit)? = null
        private var downY = 0f
        private var frame = LibraryLayout.layout(1, 1, emptyList(), metrics.density, false)

        init {
            isClickable = true
            isLongClickable = false
        }

        fun topOf(index: Int): Int = frame.rows.getOrNull(index)?.top ?: 0
        private val fillPaint = Paint().apply {
            isAntiAlias = false
            style = Paint.Style.FILL
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val measured = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
            frame = LibraryLayout.layout(measured, measured, rows, metrics.density, showIndex)
            setMeasuredDimension(measured, frame.contentHeight.coerceAtLeast(1))
        }

        internal fun drawVisible(canvas: Canvas): Int {
            val span = visibleSpan()
            for (index in span) drawPlaced(canvas, frame.rows[index], rows.getOrNull(index))
            return if (span.isEmpty()) 0 else span.last - span.first + 1
        }

        override fun onDraw(canvas: Canvas) {
            if (width > 0 && frame.rows.size != rows.size) {
                requestLayout()
                return
            }
            val span = visibleSpan()
            for (index in span) drawPlaced(canvas, frame.rows[index], rows.getOrNull(index))
        }

        /**
         * The recorded clip is the whole child, not the screen, so clipBounds cannot
         * decide what to draw. The window is the scroller's own viewport.
         */
        private fun visibleSpan(): IntRange {
            val scroller = parent as? View
            val viewport = scroller?.height ?: 0
            if (viewport <= 0 || frame.rows.isEmpty()) return IntRange.EMPTY
            val top = scroller?.scrollY ?: 0
            return LibraryLayout.visibleRange(frame.rows, top, top + viewport)
        }

        private fun drawPlaced(canvas: Canvas, placed: LibraryLayout.Placed, source: PhoneLibrary.Row?) {
            val selected = source != null && source.id == selectedId
            if (selected) {
                fillPaint.color = LibraryLayout.SELECTED
                canvas.drawRect(0f, placed.top.toFloat(), frame.contentRight.toFloat(), (placed.top + placed.height).toFloat(), fillPaint)
            }
            val title = placed.title
            if (title != null && !title.bounds.isEmpty()) {
                val color = if (selected && placed.kind != PhoneLibrary.Kind.SECTION) LibraryLayout.AMBER else title.color
                LibraryLayout.draw(
                    canvas,
                    title.text,
                    title.bounds.left.toFloat(),
                    title.bounds.top.toFloat(),
                    color,
                    title.scale,
                    frame.contentRight.toFloat(),
                )
            }
            val detail = placed.detail
            if (detail != null && !detail.bounds.isEmpty()) {
                LibraryLayout.draw(
                    canvas,
                    detail.text,
                    detail.bounds.left.toFloat(),
                    detail.bounds.top.toFloat(),
                    detail.color,
                    detail.scale,
                    frame.contentRight.toFloat(),
                )
            }
            val divider = placed.divider
            if (divider != null) {
                fillPaint.color = LibraryLayout.AMBER
                canvas.drawRect(divider.left.toFloat(), divider.top.toFloat(), divider.right.toFloat(), divider.bottom.toFloat(), fillPaint)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = event.y
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val index = LibraryLayout.rowAt(frame.rows, event.y.toInt())
                    if (index in rows.indices && abs(event.y - downY) <= frame.rows[index].height) {
                        onRow?.invoke(rows[index])
                    }
                    return true
                }
            }
            return true
        }
    }
}
