// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlyphFoldTest {
    @Test
    fun punctuationAndAccentsUseARealCell() {
        assertTrue(CrispFont.rows('A')!!.contentEquals(arrayOf(".###.", "#...#", "#...#", "#####", "#...#", "#...#")))
        assertTrue(same(CrispFont.rows('-'), CrispFont.rows('\u2013')))
        assertTrue(same(CrispFont.rows('-'), CrispFont.rows('\u2014')))
        assertTrue(same(CrispFont.rows(':'), CrispFont.rows('\uFF1A')))
        assertTrue(same(CrispFont.rows('/'), CrispFont.rows('\u2044')))
        assertTrue(same(CrispFont.rows('\\'), CrispFont.rows('\uFF3C')))
        assertTrue(same(CrispFont.rows('&'), CrispFont.rows('\uFF06')))
        assertTrue(same(CrispFont.rows('('), CrispFont.rows('\uFF08')))
        assertTrue(same(CrispFont.rows(')'), CrispFont.rows('\uFF09')))
        assertTrue(same(CrispFont.rows('\''), CrispFont.rows('\u2019')))
        assertTrue(same(CrispFont.rows('\''), CrispFont.rows('`')))
        assertTrue(same(CrispFont.rows('E'), CrispFont.rows('é')))
        assertTrue(same(CrispFont.rows('A'), CrispFont.rows('à')))
        assertTrue(same(CrispFont.rows('O'), CrispFont.rows('ö')))
        assertTrue(same(CrispFont.rows('N'), CrispFont.rows('ñ')))
        assertNull(CrispFont.rows(' '))
        assertTrue(same(CrispFont.rows('?'), CrispFont.rows('★')))
        assertTrue(Glyphs.cell('\u2013') == Glyphs.cell('-'))
        assertTrue(Glyphs.cell('\u2019') == Glyphs.cell('\''))
        assertTrue(Glyphs.cell('é') == Glyphs.cell('E'))
        assertTrue(Glyphs.cell(':') != null)
        assertTrue(Glyphs.cell('/') != null)
        assertTrue(Glyphs.cell('&') != null)
        assertTrue(Glyphs.cell('(') != null)
        assertTrue(Glyphs.cell(')') != null)
    }

    private fun same(a: Array<String>?, b: Array<String>?): Boolean =
        a != null && b != null && a.contentEquals(b)
}
