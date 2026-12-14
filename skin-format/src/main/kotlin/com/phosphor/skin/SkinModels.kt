// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

data class RectI(val x: Int, val y: Int, val w: Int, val h: Int) {
    val right: Int get() = x + w
    val bottom: Int get() = y + h

    fun contains(px: Float, py: Float): Boolean =
        px >= x && py >= y && px < right && py < bottom
}

data class Rgb(val r: Int, val g: Int, val b: Int) {
    val argb: Int get() = (0xFF shl 24) or ((r and 255) shl 16) or ((g and 255) shl 8) or (b and 255)

    companion object {
        fun parse(raw: String): Rgb? {
            var text = raw.trim()
            val cut = text.indexOf("//").let { if (it >= 0) text.substring(0, it) else text }
            text = cut.trim()
            if (text.isEmpty()) return null
            val parts = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size != 3) return null
            val nums = parts.map { it.toIntOrNull() ?: return null }
            if (nums.any { it !in 0..255 }) return null
            return Rgb(nums[0], nums[1], nums[2])
        }
    }
}

class DecodedImage(val width: Int, val height: Int, val argb: IntArray) {
    fun pixel(x: Int, y: Int): Int {
        if (x !in 0 until width || y !in 0 until height) return 0
        return argb[y * width + x]
    }
}

data class PlaylistStyle(
    val normal: Int,
    val current: Int,
    val normalBg: Int,
    val selectedBg: Int,
    val font: String,
    val menuFg: Int,
    val menuBg: Int,
)

data class RegionSet(
    val polygons: Map<String, List<List<Pair<Int, Int>>>> = emptyMap(),
)

class LoadedSkin(
    val name: String,
    val sheets: Map<String, DecodedImage>,
    val playlist: PlaylistStyle,
    val visColors: List<Rgb>,
    val regions: RegionSet,
    val warnings: List<String>,
) {
    fun sheet(name: String): DecodedImage? = sheets[name.lowercase()]
}

enum class TransportStatus { STOPPED, PLAYING, PAUSED }

enum class SkinWindow { MAIN, EQUALIZER, PLAYLIST, LIBRARY }

enum class SkinMenu { ADD, REMOVE, SELECT, MISC, LIST }

enum class VisMode { BARS, SCOPE, OFF }

enum class SkinControl {
    MENU, MINIMIZE, SHADE, CLOSE,
    CLUTTER_O, CLUTTER_A, CLUTTER_I, CLUTTER_D, CLUTTER_V,
    TIME, VISUALIZER, SEEK, VOLUME, BALANCE,
    EQ_TOGGLE, PL_TOGGLE,
    PREV, PLAY, PAUSE, STOP, NEXT, EJECT,
    SHUFFLE, REPEAT,
    EQ_ON, EQ_AUTO, EQ_PRESETS, EQ_CLOSE, EQ_SHADE, EQ_PREAMP, EQ_BAND,
    PL_ADD, PL_REM, PL_SEL, PL_MISC, PL_LIST,
    PL_SCROLL, PL_SCROLL_UP, PL_SCROLL_DOWN,
    PL_TRACK, PL_MENU_ITEM,
    TITLE,
}

data class PlRow(
    val title: String,
    val duration: String,
    val selected: Boolean,
    val current: Boolean,
)

class VisFrame(
    val mode: VisMode,
    val bars: IntArray,
    val wave: IntArray,
    val peaks: IntArray,
)

class RenderState(
    val status: TransportStatus = TransportStatus.STOPPED,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val remaining: Boolean = false,
    val blinkOff: Boolean = false,
    val title: String = "AMPINATOR  -  OPEN FILES TO PLAY",
    val marqueePx: Int = 0,
    val kbps: String = "",
    val khz: String = "",
    val channels: Int = 0,
    val volume: Int = 75,
    val balance: Int = 0,
    val shuffle: Boolean = false,
    val repeatOn: Boolean = false,
    val eqOn: Boolean = false,
    val eqAuto: Boolean = false,
    /** Index 0 is preamp. Indexes 1..10 are the ten Winamp bands. Values are 0..100. */
    val bands: IntArray = IntArray(11) { 50 },
    val pressed: SkinControl? = null,
    val pressedExtra: Int = -1,
    val focused: SkinWindow = SkinWindow.MAIN,
    val shadeMain: Boolean = false,
    val shadeEq: Boolean = false,
    val eqVisible: Boolean = true,
    val plVisible: Boolean = true,
    val vis: VisFrame? = null,
    val openMenu: SkinMenu? = null,
    val menuWindow: SkinWindow? = null,
    val rows: List<PlRow> = emptyList(),
    val scrollLeft: Int = 0,
    val scrollRight: Int = 0,
    val totalLabel: String = "0:00",
    val banner: String? = null,
)

object SkinDefaults {
    val playlist = PlaylistStyle(
        normal = argb(0, 255, 0),
        current = argb(255, 255, 255),
        normalBg = argb(0, 0, 0),
        selectedBg = argb(0, 0, 192),
        font = "Arial",
        menuFg = argb(0, 0, 0),
        menuBg = argb(192, 192, 192),
    )

    /** Classic 24-color default used when a skin ships no viscolor.txt. */
    val visColors: List<Rgb> = listOf(
        Rgb(0, 0, 0),
        Rgb(24, 33, 41),
        Rgb(239, 49, 16),
        Rgb(206, 41, 16),
        Rgb(214, 90, 0),
        Rgb(214, 102, 0),
        Rgb(214, 115, 0),
        Rgb(198, 123, 8),
        Rgb(222, 165, 24),
        Rgb(214, 181, 33),
        Rgb(189, 222, 41),
        Rgb(148, 222, 33),
        Rgb(41, 206, 16),
        Rgb(50, 190, 16),
        Rgb(57, 181, 16),
        Rgb(49, 156, 8),
        Rgb(41, 148, 0),
        Rgb(24, 132, 8),
        Rgb(255, 255, 255),
        Rgb(214, 214, 222),
        Rgb(181, 189, 189),
        Rgb(160, 170, 175),
        Rgb(148, 156, 165),
        Rgb(150, 150, 150),
    )
}

fun argb(r: Int, g: Int, b: Int, a: Int = 255): Int =
    (a shl 24) or ((r and 255) shl 16) or ((g and 255) shl 8) or (b and 255)
