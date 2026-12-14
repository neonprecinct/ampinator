// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

/**
 * Winamp's shipped equalizer curves, from the v1.1 preset library (`winamp.q1`).
 * Each number is the file's 1..64 level: 33 is 0 dB, 1 is the bottom of the
 * slider, 64 is the top. Stored here as preamp then the ten bands, and turned
 * into the 0..100 sliders the skin already uses.
 *
 * Jazz is not in that file. The row below is a mild smile in the same units.
 */
object EqPresets {
    private val ROWS: List<Pair<String, IntArray>> = listOf(
        "Flat" to intArrayOf(33, 33, 33, 33, 33, 33, 33, 33, 33, 33, 33),
        "Rock" to intArrayOf(33, 45, 40, 23, 19, 26, 39, 47, 50, 50, 50),
        "Pop" to intArrayOf(33, 29, 40, 44, 45, 41, 30, 28, 28, 29, 29),
        "Jazz" to intArrayOf(33, 40, 36, 33, 30, 28, 30, 34, 38, 42, 44),
        "Classical" to intArrayOf(33, 33, 33, 33, 33, 33, 33, 20, 20, 20, 16),
        "Dance" to intArrayOf(33, 48, 44, 36, 32, 32, 22, 20, 20, 32, 32),
        "Full Bass" to intArrayOf(33, 48, 48, 48, 42, 35, 25, 18, 15, 14, 14),
        "Full Treble" to intArrayOf(33, 16, 16, 16, 25, 37, 50, 58, 58, 58, 60),
        "Laptop Speakers/Headphones" to intArrayOf(33, 40, 50, 41, 26, 28, 35, 40, 48, 53, 56),
        "Large Hall" to intArrayOf(33, 49, 49, 42, 42, 33, 24, 24, 24, 33, 33),
        "Live" to intArrayOf(33, 24, 33, 39, 41, 42, 42, 39, 37, 37, 36),
        "Party" to intArrayOf(33, 44, 44, 33, 33, 33, 33, 33, 33, 44, 44),
        "Reggae" to intArrayOf(33, 33, 33, 31, 22, 33, 43, 43, 33, 33, 33),
        "Ska" to intArrayOf(33, 28, 24, 25, 31, 39, 42, 47, 48, 50, 48),
        "Soft" to intArrayOf(33, 40, 35, 30, 28, 30, 39, 46, 48, 50, 52),
        "Soft Rock" to intArrayOf(33, 39, 39, 36, 31, 25, 23, 26, 31, 37, 47),
        "Techno" to intArrayOf(33, 45, 42, 33, 23, 24, 33, 45, 48, 48, 47),
        "Club" to intArrayOf(33, 33, 33, 38, 42, 42, 42, 38, 33, 33, 33),
        "Full Bass & Treble" to intArrayOf(33, 44, 42, 33, 20, 24, 35, 46, 50, 52, 52),
    )

    val names: List<String> = ROWS.map { it.first }

    fun sliders(name: String): IntArray? = sliders.get(name)?.copyOf()

    private val sliders: Map<String, IntArray> = ROWS.associate { (name, levels) ->
        name to IntArray(levels.size) { level(levels[it]) }
    }

    private fun level(eqf: Int): Int {
        val db = (eqf - 33) * 12.0 / 31.0
        return EqBandMapper.dbToSlider(db)
    }
}
