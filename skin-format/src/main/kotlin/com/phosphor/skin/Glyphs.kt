// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

/** Cell map for text.bmp. Each cell is 5×6 and already contains the 1px gap. Row, then column. */
object Glyphs {
    const val WIDTH = 5
    const val HEIGHT = 6
    const val MARQUEE_CHARS = 31

    fun cell(ch: Char): Pair<Int, Int>? {
        if (GlyphFold.isGap(ch)) return CELLS[' ']
        for (cand in GlyphFold.candidates(ch)) {
            CELLS[cand]?.let { return it }
        }
        return null
    }

    private val CELLS: Map<Char, Pair<Int, Int>> = buildMap {
        "ABCDEFGHIJKLMNOPQRSTUVWXYZ\"@".forEachIndexed { index, ch -> put(ch, 0 to index) }
        put(' ', 0 to 30)
        val row1 = "0123456789….:()-'!_+\\/[]^&%,=\$#"
        check(row1.length == 31) { "bitmap font row 1 has ${row1.length} glyphs" }
        row1.forEachIndexed { index, ch -> put(ch, 1 to index) }
        "ÅÖÄ?*".forEachIndexed { index, ch -> put(ch, 2 to index) }
    }
}
