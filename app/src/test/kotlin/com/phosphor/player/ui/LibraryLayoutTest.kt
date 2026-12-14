// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.ui

import com.phosphor.playback.PhoneLibrary
import com.phosphor.skin.CrispFont
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rows at the Pixel 9 Pro XL width. Text bounds come from the same 5×6 cell
 * size the view draws, so a long title cannot sit on top of a duration.
 */
class LibraryLayoutTest {
    @Test
    fun longTitlesStayOutOfTheIndexGutterAndOffEachOther() {
        val width = 1344
        val density = 3f
        val rows = listOf(
            PhoneLibrary.Row("s-a", "A", kind = PhoneLibrary.Kind.SECTION),
            PhoneLibrary.Row(
                "album:north",
                "A NORTH CHOIR WINTER BELLS FROM THE ARCHIVE OF THE HARBOR HALL CHOIR AND ORCHESTRA",
                subtitle = "NORTH CHOIR CHAMBER SINGERS",
                trailing = "17 SONGS  1:05:04",
                kind = PhoneLibrary.Kind.ALBUM,
            ),
            PhoneLibrary.Row("s-b", "B", kind = PhoneLibrary.Kind.SECTION),
            PhoneLibrary.Row(
                "album:amber",
                "AT AMBER STATION",
                subtitle = "LANE PORTER",
                trailing = "19 SONGS  47:21",
                kind = PhoneLibrary.Kind.ALBUM,
            ),
            PhoneLibrary.Row(
                "album:blue",
                "BLUE HARBORS EVENING CONCERTOS NOS 1 2 3 4 5 AND 6 RECORDED AT THE NORTH COAST HALL",
                subtitle = "FIELDS ENSEMBLE OF THE NORTH COAST",
                trailing = "6 SONGS  1:32:08",
                kind = PhoneLibrary.Kind.ALBUM,
            ),
            PhoneLibrary.Row("s-n", "N", kind = PhoneLibrary.Kind.SECTION),
            PhoneLibrary.Row(
                "song:1",
                "NIGHT SIGNAL",
                subtitle = "AURORA LINE",
                trailing = "3:02",
                kind = PhoneLibrary.Kind.SONG,
            ),
        )
        val frame = LibraryLayout.layout(width, 2400, rows, density, showIndex = true)
        val texts = frame.rows.flatMap { listOfNotNull(it.title, it.detail) }
        assertTrue(texts.size >= 8)
        for (ink in texts) {
            assertFalse("${ink.text} is empty", ink.bounds.isEmpty())
            assertTrue(
                "${ink.text} crosses the gutter ${ink.bounds.right} > ${frame.contentRight}",
                ink.bounds.right <= frame.contentRight,
            )
            assertFalse("${ink.text} intersects the index", ink.bounds.intersects(frame.gutter))
        }
        for (i in texts.indices) {
            for (j in i + 1 until texts.size) {
                assertFalse(
                    "${texts[i].text} overlaps ${texts[j].text}",
                    texts[i].bounds.intersects(texts[j].bounds),
                )
            }
        }
        val north = frame.rows[1]
        assertTrue(north.title!!.text.endsWith("..."))
        assertTrue(north.title!!.text.length < rows[1].title.length)
        assertEquals(LibraryLayout.width(north.title!!.text, north.title!!.scale), north.title!!.bounds.right - north.title!!.bounds.left)
        assertTrue(north.detail!!.text.contains("1:05:04"))
        assertTrue(north.detail!!.text.contains("17 SONGS"))
        assertTrue(north.detail!!.text.contains("NORTH CHOIR"))
        assertFalse(north.title!!.bounds.intersects(north.detail!!.bounds))
        val amber = frame.rows[3]
        assertEquals("AT AMBER STATION", amber.title!!.text)
        assertTrue(amber.detail!!.text.contains("47:21"))
        assertTrue(frame.rows.all { it.kind == PhoneLibrary.Kind.SECTION || it.height >= (48 * density).toInt() })
        val letters = frame.index
        assertEquals(LibraryLayout.INDEX, letters.map { it.letter })
        assertTrue(letters.all { it.bounds.left >= frame.gutter.left && it.bounds.right <= frame.gutter.right })
        assertTrue(letters.all { it.bounds.bottom <= 2400 })
        val steps = letters.zipWithNext { a, b -> b.bounds.top - a.bounds.top }
        assertTrue(steps.max() - steps.min() <= 1)
        assertTrue(letters.first { it.letter == "A" }.present)
        assertFalse(letters.first { it.letter == "Z" }.present)
        val header = frame.rows.first()
        assertTrue(header.divider != null)
        assertFalse(header.title!!.bounds.intersects(header.divider!!))
        // 1.1.10 was title 4 and detail 3 at this density. Titles are 1.5×.
        assertEquals(6, frame.metrics.titleScale)
        assertEquals(5, frame.metrics.detailScale)
        assertEquals(frame.metrics.titleScale, frame.metrics.indexScale)
        assertTrue(frame.rows[1].height >= frame.metrics.rowHeight)
        val tight = LibraryLayout.marks(520, 0, frame.metrics.gutter, setOf("A"), frame.metrics.indexScale)
        assertEquals(LibraryLayout.INDEX, tight.map { it.letter })
        assertTrue(tight.first().bounds.top >= 1)
        assertTrue(tight.last().bounds.bottom <= 520)
        for (i in 0 until tight.size - 1) {
            assertTrue(
                "${tight[i].letter} overlaps ${tight[i + 1].letter}",
                tight[i].bounds.bottom <= tight[i + 1].bounds.top,
            )
        }
        assertTrue(CrispFont.rows('A')!!.contentEquals(arrayOf(".###.", "#...#", "#...#", "#####", "#...#", "#...#")))
        assertTrue(CrispFont.rows('-')!!.contentEquals(CrispFont.rows('–')!!))
        assertTrue(CrispFont.rows('-')!!.contentEquals(CrispFont.rows('—')!!))
        assertTrue(CrispFont.rows(':')!!.contentEquals(CrispFont.rows('\uFF1A')!!))
        assertTrue(CrispFont.rows('/')!!.contentEquals(CrispFont.rows('\u2215')!!))
        assertTrue(CrispFont.rows('&')!!.contentEquals(CrispFont.rows('\uFF06')!!))
        assertTrue(CrispFont.rows('(')!!.contentEquals(CrispFont.rows('\uFF08')!!))
        assertTrue(CrispFont.rows(')')!!.contentEquals(CrispFont.rows('\uFF09')!!))
        assertTrue(CrispFont.rows('\'')!!.contentEquals(CrispFont.rows('\u2019')!!))
        assertTrue(CrispFont.rows('E')!!.contentEquals(CrispFont.rows('é')!!))
        assertTrue(CrispFont.rows('A')!!.contentEquals(CrispFont.rows('À')!!))
        val dashed = LibraryLayout.layout(
            width,
            800,
            listOf(
                PhoneLibrary.Row(
                    "album:live",
                    "BLUE: HARBOR LINE – LIVE",
                    subtitle = "ACADEMY",
                    trailing = "6 SONGS  39:08",
                    kind = PhoneLibrary.Kind.ALBUM,
                ),
            ),
            density,
            showIndex = true,
        )
        assertEquals("BLUE: HARBOR LINE – LIVE", dashed.rows.single().title!!.text)
    }

    @Test
    fun visibleRangeReadsTheWindowWithoutWalkingTheRest() {
        val rows = List(400) { index ->
            PhoneLibrary.Row("s$index", "SONG $index", subtitle = "ARTIST", trailing = "1:00", kind = PhoneLibrary.Kind.SONG)
        }
        val frame = LibraryLayout.layout(1344, 2000, rows, 3f, false)
        val height = frame.rows.first().height
        val range = LibraryLayout.visibleRange(frame.rows, height * 10, height * 13)
        assertEquals(10, range.first)
        assertTrue(range.last in 12..13)
        assertEquals(10, LibraryLayout.rowAt(frame.rows, frame.rows[10].top + 1))
        assertEquals(-1, LibraryLayout.rowAt(frame.rows, -1))
        assertEquals(-1, LibraryLayout.rowAt(frame.rows, frame.contentHeight))
        val all = LibraryLayout.visibleRange(frame.rows, 0, frame.contentHeight)
        assertEquals(0, all.first)
        assertEquals(frame.rows.lastIndex, all.last)
        assertTrue(LibraryLayout.visibleRange(frame.rows, 0, 0).isEmpty())
    }
}
