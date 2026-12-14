// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

/**
 * Same folding as the JVM [GlyphFold], without java.text.Normalizer.
 * Punctuation matches the phone player. Accented Latin letters drop to the base letter.
 */
object GlyphFold {
    fun isGap(ch: Char): Boolean {
        if (ch.isWhitespace()) return true
        val type = ch.category
        return type == CharCategory.SPACE_SEPARATOR ||
            type == CharCategory.LINE_SEPARATOR ||
            type == CharCategory.PARAGRAPH_SEPARATOR ||
            type == CharCategory.FORMAT ||
            type == CharCategory.CONTROL
    }

    fun candidates(ch: Char): List<Char> {
        val out = ArrayList<Char>(4)
        fun add(c: Char) {
            if (c != '\u0000' && c !in out) out += c
        }
        add(PUNCT[ch] ?: '\u0000')
        add(brackets(ch.uppercaseChar()))
        val compat = PUNCT[ch] ?: ch
        add(brackets(compat.uppercaseChar()))
        val stripped = BASE[compat] ?: BASE[compat.uppercaseChar()]?.lowercaseChar() ?: compat
        add(brackets(stripped.uppercaseChar()))
        return out
    }

    private fun brackets(ch: Char): Char = when (ch) {
        '<', '{' -> '['
        '>', '}' -> ']'
        else -> ch
    }

    private val BASE: Map<Char, Char> = mapOf(
        'À' to 'A', 'Á' to 'A', 'Â' to 'A', 'Ã' to 'A', 'Ä' to 'A', 'Å' to 'A',
        'à' to 'a', 'á' to 'a', 'â' to 'a', 'ã' to 'a', 'ä' to 'a', 'å' to 'a',
        'È' to 'E', 'É' to 'E', 'Ê' to 'E', 'Ë' to 'E',
        'è' to 'e', 'é' to 'e', 'ê' to 'e', 'ë' to 'e',
        'Ì' to 'I', 'Í' to 'I', 'Î' to 'I', 'Ï' to 'I',
        'ì' to 'i', 'í' to 'i', 'î' to 'i', 'ï' to 'i',
        'Ò' to 'O', 'Ó' to 'O', 'Ô' to 'O', 'Õ' to 'O', 'Ö' to 'O',
        'ò' to 'o', 'ó' to 'o', 'ô' to 'o', 'õ' to 'o', 'ö' to 'o',
        'Ù' to 'U', 'Ú' to 'U', 'Û' to 'U', 'Ü' to 'U',
        'ù' to 'u', 'ú' to 'u', 'û' to 'u', 'ü' to 'u',
        'Ñ' to 'N', 'ñ' to 'n', 'Ç' to 'C', 'ç' to 'c', 'Ý' to 'Y', 'ý' to 'y', 'ÿ' to 'y',
    )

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
