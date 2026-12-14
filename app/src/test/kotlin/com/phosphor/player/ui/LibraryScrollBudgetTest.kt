// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.ui

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Looper
import android.os.StrictMode
import android.view.View
import com.phosphor.playback.AutoCatalog
import com.phosphor.playback.PhoneLibrary
import com.phosphor.playback.Track
import com.phosphor.skin.CrispFont
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 5,000 tracks and 500 albums. A scroll frame may rasterize only the rows that
 * just entered the window, and that work has to stay inside 16 ms. The old draw
 * issued one rect per lit pixel of every row on the child, because the recorded
 * clip is the whole child.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "port-xxhdpi")
class LibraryScrollBudgetTest {
    @Test
    fun glyphStripIsSolidAndReused() {
        GlyphCache.evictAll()
        val bmp = Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888)
        bmp.density = Bitmap.DENSITY_NONE
        LibraryLayout.draw(Canvas(bmp), "A", 0f, 0f, LibraryLayout.FG, 4, 40f)
        assertEquals(LibraryLayout.FG, bmp.getPixel(6, 1))
        val misses = GlyphCache.misses
        LibraryLayout.draw(Canvas(bmp), "A", 0f, 0f, LibraryLayout.FG, 4, 40f)
        assertEquals(misses, GlyphCache.misses)
    }

    @Test
    fun fiveThousandTracksStayInsideAFrameWhileScrolling() {
        val density = 3f
        assertEquals(6, LibraryLayout.metrics(density).titleScale)
        assertEquals(5, LibraryLayout.metrics(density).detailScale)
        val snap = library(500, 10)
        assertEquals(5000, snap.tracks.size)
        assertEquals(500, snap.albums.size)

        val showAlbums = nanos { PhoneLibrary.show(PhoneLibrary.ALBUMS, "", "", snap) }
        val albums = showAlbums.second
        val showArtists = nanos { PhoneLibrary.show(PhoneLibrary.ARTISTS, "", "", snap) }
        val showFolders = nanos { PhoneLibrary.show(PhoneLibrary.FOLDERS, "", "", snap) }
        val showAlbum = nanos { PhoneLibrary.show(PhoneLibrary.ALBUMS, albums.rows.first { it.kind == PhoneLibrary.Kind.ALBUM }.id, "", snap) }
        val showSearch = nanos { PhoneLibrary.show(PhoneLibrary.ALBUMS, "", "TRACK", snap) }
        assertTrue("albums page ${ms(showAlbums.first)}ms", showAlbums.first <= 16_000_000L)
        assertTrue("artists page ${ms(showArtists.first)}ms", showArtists.first <= 16_000_000L)
        assertTrue("folders page ${ms(showFolders.first)}ms", showFolders.first <= 16_000_000L)
        assertTrue("album open ${ms(showAlbum.first)}ms", showAlbum.first <= 16_000_000L)
        assertTrue("search ${ms(showSearch.first)}ms", showSearch.first <= 16_000_000L)
        assertTrue(albums.rows.size > 400)

        val frame = LibraryLayout.layout(1344, 1800, albums.rows, density, true)
        val window = LibraryLayout.visibleRange(frame.rows, 0, 1800)
        val fullRects = frame.rows.sumOf { rects(it.title?.text) + rects(it.detail?.text) }
        val windowRects = (window.first..window.last).sumOf { index ->
            rects(frame.rows[index].title?.text) + rects(frame.rows[index].detail?.text)
        }
        assertTrue("window $window of ${frame.rows.size}", window.last < frame.rows.lastIndex - 20)
        assertTrue("full rects $fullRects window $windowRects", fullRects > windowRects * 8)
        assertTrue("full rects $fullRects", fullRects > 20_000)
        val sample = frame.rows.take(24).mapNotNull { it.title?.text }
        val uncachedSample = uncachedMillis(sample, frame.metrics.titleScale)

        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        assertEquals(3f, activity.resources.displayMetrics.density, 0.01f)
        val pane = LibraryPane(activity)
        activity.setContentView(pane)
        pane.show(albums, true)
        pane.measure(
            View.MeasureSpec.makeMeasureSpec(1344, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
        )
        pane.layout(0, 0, 1344, 2400)
        shadowOf(Looper.getMainLooper()).idle()
        pane.restoreScroll(1_000_000)
        val max = pane.scrollOffset()
        pane.restoreScroll(0)
        assertTrue("content shorter than the window ($max)", max > 5_000)

        GlyphCache.evictAll()
        repeat(8) { index ->
            GlyphCache.strip("WARM $index A LONG LIBRARY TITLE", 6, LibraryLayout.FG)
            GlyphCache.strip("WARM $index 10 SONGS", 5, LibraryLayout.DIM)
        }
        GlyphCache.evictAll()
        val target = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        target.density = Bitmap.DENSITY_NONE
        val canvas = Canvas(target)
        val first = nanos { pane.drawLibraryFrame(canvas) }
        assertTrue("first window drew ${first.second} rows", first.second in 1..30)
        val missesAfterFirst = GlyphCache.misses
        val cached = nanos { pane.drawLibraryFrame(canvas) }
        assertEquals(missesAfterFirst, GlyphCache.misses)

        val rowH = LibraryLayout.metrics(density).rowHeight
        val violations = mutableListOf<String>()
        val previous = StrictMode.getThreadPolicy()
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectDiskReads()
                .detectDiskWrites()
                .detectNetwork()
                .detectCustomSlowCalls()
                .penaltyListener(java.util.concurrent.Executor { it.run() }) { violation ->
                    violations += violation.javaClass.simpleName
                }
                .build(),
        )
        var worst = 0L
        var frames = 0
        var y = 0
        try {
            while (y < max && frames < 120) {
                pane.restoreScroll(y)
                val start = System.nanoTime()
                val drawn = pane.drawLibraryFrame(canvas)
                val took = System.nanoTime() - start
                if (took > worst) worst = took
                assertTrue("frame $frames at $y drew $drawn", drawn in 1..30)
                assertTrue("frame $frames at $y took ${ms(took)}ms", took <= 16_000_000L)
                y += rowH
                frames++
            }
            val beforeJump = GlyphCache.misses
            // A hard fling moves a few rows per frame, not the whole library.
            val jumpAt = (y + rowH * 4).coerceAtMost(max)
            pane.restoreScroll(jumpAt)
            val jumped = nanos { pane.drawLibraryFrame(canvas) }
            assertTrue("jump drew ${jumped.second}", jumped.second in 1..30)
            assertTrue("jump took ${ms(jumped.first)}ms", jumped.first <= 16_000_000L)
            assertTrue(
                "jump re-rasterized ${GlyphCache.misses - beforeJump}",
                GlyphCache.misses - beforeJump < 40,
            )
        } finally {
            StrictMode.setThreadPolicy(previous)
        }
        assertTrue(violations.joinToString(), violations.isEmpty())
        println(
            "LIBRARY BUDGET albums=${ms(showAlbums.first)}ms artists=${ms(showArtists.first)}ms " +
                "folders=${ms(showFolders.first)}ms open=${ms(showAlbum.first)}ms search=${ms(showSearch.first)}ms " +
                "rows=${albums.rows.size} fullRects=$fullRects windowRects=$windowRects " +
                "uncached24=${"%.2f".format(uncachedSample)}ms extrapolatedFull=${"%.0f".format(uncachedSample * frame.rows.size / 24.0)}ms " +
                "first=${ms(first.first)}ms repeat=${ms(cached.first)}ms worstScroll=${ms(worst)}ms frames=$frames max=$max",
        )
    }

    private fun library(albumCount: Int, perAlbum: Int): PhoneLibrary.Snapshot {
        val tracks = ArrayList<Track>(albumCount * perAlbum)
        val albums = ArrayList<AutoCatalog.TrackGroup>(albumCount)
        var id = 1L
        for (album in 0 until albumCount) {
            val letter = 'A' + (album % 26)
            val title = "$letter ALBUM $album WITH A LONG TITLE THAT HAS TO ELLIPSIZE"
            val artist = "ARTIST ${album % 100}"
            val songs = ArrayList<Track>(perAlbum)
            for (track in 0 until perAlbum) {
                songs += Track(
                    id = id,
                    uri = "file:///music/$id.mp3",
                    title = "$letter TRACK $track ON $title",
                    artist = artist,
                    album = title,
                    durationMs = 180_000L,
                )
                id++
            }
            tracks += songs
            albums += AutoCatalog.TrackGroup(album.toString(), title, songs, artist)
        }
        val artists = albums.groupBy { it.subtitle }.entries.map { (name, groups) ->
            AutoCatalog.TrackGroup(name, name, groups.flatMap { it.tracks })
        }.sortedBy { it.title.lowercase() }
        val folders = listOf(AutoCatalog.TrackGroup("Music", "Music", tracks))
        return PhoneLibrary.Snapshot(tracks, albums, artists, folders)
    }

    private fun rects(text: String?): Int {
        if (text.isNullOrEmpty()) return 0
        var count = 0
        for (ch in text) {
            val glyph = CrispFont.rows(ch) ?: continue
            for (row in glyph) {
                for (cell in row) if (cell == '#') count++
            }
        }
        return count
    }

    private fun drawUncached(canvas: Canvas, text: String, scale: Int, paint: Paint) {
        val step = scale.coerceAtLeast(1)
        var cursor = 0f
        for (ch in text) {
            val glyph = CrispFont.rows(ch)
            if (glyph != null) {
                for (yy in glyph.indices) {
                    val row = glyph[yy]
                    val n = minOf(row.length, LibraryLayout.COLS)
                    for (xx in 0 until n) {
                        if (row[xx] != '#') continue
                        val left = cursor + xx * step
                        val top = yy * step.toFloat()
                        canvas.drawRect(left, top, left + step, top + step, paint)
                    }
                }
            }
            cursor += step * LibraryLayout.COLS
        }
    }

    private fun uncachedMillis(texts: List<String>, scale: Int): Double {
        val canvas = Canvas(Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888))
        val paint = Paint()
        val start = System.nanoTime()
        for (text in texts) drawUncached(canvas, text, scale, paint)
        return (System.nanoTime() - start) / 1_000_000.0
    }

    private fun <T> nanos(block: () -> T): Pair<Long, T> {
        val start = System.nanoTime()
        val value = block()
        return (System.nanoTime() - start) to value
    }

    private fun ms(nanos: Long): String = "%.2f".format(nanos / 1_000_000.0)
}
