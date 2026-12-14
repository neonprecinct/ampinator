// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

import java.text.Normalizer

/**
 * Characters the 5×6 alphabet does not contain, folded onto a cell it does.
 * An en dash or a curly apostrophe used to advance a blank cell, which read
 * as a double space. Accented letters use the base letter. A space stays a gap.
 */
object GlyphFold {
    fun isGap(ch: Char): Boolean {
        if (ch.isWhitespace()) return true
        val type = Character.getType(ch).toInt()
        return type == Character.SPACE_SEPARATOR.toInt() ||
            type == Character.LINE_SEPARATOR.toInt() ||
            type == Character.PARAGRAPH_SEPARATOR.toInt() ||
            type == Character.FORMAT.toInt() ||
            type == Character.CONTROL.toInt()
    }

    /** First hit that has a glyph wins. */
    fun candidates(ch: Char): List<Char> {
        val out = ArrayList<Char>(4)
        fun add(c: Char) {
            if (c != '\u0000' && c !in out) out += c
        }
        add(PUNCT[ch] ?: '\u0000')
        add(brackets(ch.uppercaseChar()))
        val compat = Normalizer.normalize(ch.toString(), Normalizer.Form.NFKC).firstOrNull() ?: ch
        add(brackets(compat.uppercaseChar()))
        val stripped = Normalizer.normalize(compat.toString(), Normalizer.Form.NFD)
            .firstOrNull { Character.getType(it).toInt() != Character.NON_SPACING_MARK.toInt() }
            ?: compat
        add(brackets(stripped.uppercaseChar()))
        return out
    }

    private fun brackets(ch: Char): Char = when (ch) {
        '<', '{' -> '['
        '>', '}' -> ']'
        else -> ch
    }

    private val PUNCT: Map<Char, Char> = mapOf(
        '\u2010' to '-',
        '\u2011' to '-',
        '\u2012' to '-',
        '\u2013' to '-',
        '\u2014' to '-',
        '\u2015' to '-',
        '\u2212' to '-',
        '\uFE58' to '-',
        '\uFE63' to '-',
        '\uFF0D' to '-',
        '\u02D0' to ':',
        '\u02F8' to ':',
        '\u2236' to ':',
        '\uFE13' to ':',
        '\uFE55' to ':',
        '\uFF1A' to ':',
        '\u2044' to '/',
        '\u2215' to '/',
        '\uFF0F' to '/',
        '\u2216' to '\\',
        '\uFF3C' to '\\',
        '\uFF06' to '&',
        '\uFE60' to '&',
        '\uFF08' to '(',
        '\uFF09' to ')',
        '\uFE59' to '(',
        '\uFE5A' to ')',
        '\u2018' to '\'',
        '\u2019' to '\'',
        '\u201A' to '\'',
        '\u201B' to '\'',
        '\u2032' to '\'',
        '\u2035' to '\'',
        '\u00B4' to '\'',
        '`' to '\'',
        '\u02BC' to '\'',
        '\u02B9' to '\'',
        '\uFF07' to '\'',
        '\u201C' to '"',
        '\u201D' to '"',
        '\u201E' to '"',
        '\u201F' to '"',
        '\u2033' to '"',
        '\uFF02' to '"',
        '\u2219' to '·',
        '\u22C5' to '·',
        '\u2022' to '·',
        '\u22EF' to '…',
        '\uFF0B' to '+',
        '\uFF0A' to '*',
        '\uFF05' to '%',
        '\uFF1D' to '=',
        '\uFF3B' to '[',
        '\uFF3D' to ']',
        '\uFF0C' to ',',
        '\uFF0E' to '.',
        '\uFF01' to '!',
        '\uFF1F' to '?',
        '\uFF20' to '@',
        '\uFF03' to '#',
        '\uFF04' to '$',
        '\uFF3E' to '^',
        '\uFF3F' to '_',
    )
}
