// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

/** Fixed widget slots in skin pixels. Shared by the composer and the hit tester. */
object MainGeom {
    const val W = 275
    const val H = 116
    const val SHADE_H = 14

    val menu = RectI(6, 3, 9, 9)
    val minimize = RectI(244, 3, 9, 9)
    val shade = RectI(254, 3, 9, 9)
    val close = RectI(264, 3, 9, 9)
    val clutterO = RectI(10, 25, 8, 8)
    val clutterA = RectI(10, 33, 8, 7)
    val clutterI = RectI(10, 40, 8, 7)
    val clutterD = RectI(10, 47, 8, 8)
    val clutterV = RectI(10, 55, 8, 7)
    val time = RectI(39, 26, 60, 13)
    val visualizer = RectI(24, 43, 76, 16)
    val marquee = RectI(111, 27, 154, 6)
    val kbps = RectI(111, 43, 15, 6)
    val khz = RectI(156, 43, 10, 6)
    val stereo = RectI(212, 41, 29, 12)
    val mono = RectI(239, 41, 27, 12)
    val volume = RectI(107, 57, 68, 14)
    val balance = RectI(177, 57, 38, 14)
    val eq = RectI(219, 58, 23, 12)
    val playlist = RectI(242, 58, 23, 12)
    val seek = RectI(16, 72, 248, 10)
    val previous = RectI(16, 88, 23, 18)
    val play = RectI(39, 88, 23, 18)
    val pause = RectI(62, 88, 23, 18)
    val stop = RectI(85, 88, 23, 18)
    val next = RectI(108, 88, 22, 18)
    val eject = RectI(136, 89, 22, 16)
    val shuffle = RectI(164, 89, 46, 15)
    val repeat = RectI(210, 89, 28, 15)
    val title = RectI(0, 0, 240, 14)

    val shadePrevious = RectI(169, 2, 7, 10)
    val shadePlay = RectI(176, 2, 10, 10)
    val shadePause = RectI(186, 2, 9, 10)
    val shadeStop = RectI(195, 2, 9, 10)
    val shadeNext = RectI(204, 2, 10, 10)
    val shadeEject = RectI(215, 2, 10, 10)
    val shadeSeek = RectI(226, 4, 17, 7)

    val digitX = intArrayOf(48, 60, 78, 90)
    const val DIGIT_Y = 26
    const val MINUS_X = 36
}

object EqGeom {
    const val W = 275
    const val H = 116
    const val SHADE_H = 14

    val close = RectI(264, 3, 9, 9)
    val shade = RectI(254, 3, 9, 9)
    val on = RectI(14, 18, 26, 12)
    val auto = RectI(40, 18, 32, 12)
    val graph = RectI(86, 17, 113, 19)
    val presets = RectI(217, 18, 44, 12)
    val preamp = RectI(21, 38, 14, 63)
    val title = RectI(0, 0, 250, 14)
    val shadeVolume = RectI(61, 4, 97, 7)
    val shadeBalance = RectI(164, 4, 43, 7)

    fun band(index: Int): RectI = RectI(78 + index * 18, 38, 14, 63)

    val bandHz = intArrayOf(60, 170, 310, 600, 1000, 3000, 6000, 12000, 14000, 16000)
}

object PlGeom {
    const val TOP = 20
    const val BOTTOM = 38
    const val LEFT = 12
    const val RIGHT = 20
    const val ROW = 13
    const val MIN_W = 275
    const val MIN_H = TOP + BOTTOM + 6 + ROW
    const val SHORT_ROWS = 5
    const val SHORT_H = TOP + BOTTOM + 6 + ROW * SHORT_ROWS

    fun visibleRows(height: Int): Int = ((height - TOP - BOTTOM - 6) / ROW).coerceAtLeast(1)

    fun rowRect(width: Int, height: Int, visibleIndex: Int): RectI {
        val y = TOP + 3 + visibleIndex * ROW
        return RectI(LEFT, y, (width - LEFT - RIGHT).coerceAtLeast(1), ROW)
    }

    fun addButton(height: Int) = RectI(14, height - 30, 22, 18)
    fun remButton(height: Int) = RectI(43, height - 30, 22, 18)
    fun selButton(height: Int) = RectI(72, height - 30, 22, 18)
    fun miscButton(height: Int) = RectI(101, height - 30, 22, 18)
    fun listButton(width: Int, height: Int) = RectI(width - 44, height - 30, 22, 18)
    fun scrollUp(width: Int, height: Int) = RectI(width - 15, height - 36, 8, 5)
    fun scrollDown(width: Int, height: Int) = RectI(width - 15, height - 30, 8, 5)
    fun scrollTrack(width: Int, height: Int): RectI {
        val h = (height - TOP - BOTTOM).coerceAtLeast(18)
        return RectI(width - 15, TOP, 8, h)
    }

    fun closeButton(width: Int) = RectI(width - 11, 3, 9, 9)
    fun shadeButton(width: Int) = RectI(width - 21, 3, 9, 9)

    fun menuItem(button: RectI, indexFromTop: Int, count: Int): RectI {
        val y = button.y - count * 18 + indexFromTop * 18
        return RectI(button.x, y, 22, 18)
    }

    fun menuButton(menu: SkinMenu, width: Int, height: Int): RectI = when (menu) {
        SkinMenu.ADD -> addButton(height)
        SkinMenu.REMOVE -> remButton(height)
        SkinMenu.SELECT -> selButton(height)
        SkinMenu.MISC -> miscButton(height)
        SkinMenu.LIST -> listButton(width, height)
    }

    fun menuSprites(menu: SkinMenu): List<Pair<String, String>> = when (menu) {
        SkinMenu.ADD -> listOf(
            "PLAYLIST_ADD_URL" to "PLAYLIST_ADD_URL_SELECTED",
            "PLAYLIST_ADD_DIR" to "PLAYLIST_ADD_DIR_SELECTED",
            "PLAYLIST_ADD_FILE" to "PLAYLIST_ADD_FILE_SELECTED",
        )
        SkinMenu.REMOVE -> listOf(
            "PLAYLIST_REMOVE_ALL" to "PLAYLIST_REMOVE_ALL_SELECTED",
            "PLAYLIST_CROP" to "PLAYLIST_CROP_SELECTED",
            "PLAYLIST_REMOVE_SELECTED" to "PLAYLIST_REMOVE_SELECTED_SELECTED",
            "PLAYLIST_REMOVE_MISC" to "PLAYLIST_REMOVE_MISC_SELECTED",
        )
        SkinMenu.SELECT -> listOf(
            "PLAYLIST_INVERT_SELECTION" to "PLAYLIST_INVERT_SELECTION_SELECTED",
            "PLAYLIST_SELECT_ZERO" to "PLAYLIST_SELECT_ZERO_SELECTED",
            "PLAYLIST_SELECT_ALL" to "PLAYLIST_SELECT_ALL_SELECTED",
        )
        SkinMenu.MISC -> listOf(
            "PLAYLIST_SORT_LIST" to "PLAYLIST_SORT_LIST_SELECTED",
            "PLAYLIST_FILE_INFO" to "PLAYLIST_FILE_INFO_SELECTED",
            "PLAYLIST_MISC_OPTIONS" to "PLAYLIST_MISC_OPTIONS_SELECTED",
        )
        SkinMenu.LIST -> listOf(
            "PLAYLIST_NEW_LIST" to "PLAYLIST_NEW_LIST_SELECTED",
            "PLAYLIST_SAVE_LIST" to "PLAYLIST_SAVE_LIST_SELECTED",
            "PLAYLIST_LOAD_LIST" to "PLAYLIST_LOAD_LIST_SELECTED",
        )
    }
}
