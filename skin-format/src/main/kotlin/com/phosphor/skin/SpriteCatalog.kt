// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

/**
 * Source rectangles inside classic 2.x sprite sheets.
 * The numbers are the format, shared by every skin; the pixels belong to the skin.
 */
object SpriteCatalog {
    data class Sprite(val name: String, val x: Int, val y: Int, val w: Int, val h: Int)

    private val sheets: Map<String, Map<String, Sprite>>

    init {
        fun s(name: String, x: Int, y: Int, w: Int, h: Int) = Sprite(name, x, y, w, h)
        fun sheet(vararg sprites: Sprite) = sprites.associateBy { it.name }
        sheets = mapOf(
            "MAIN" to sheet(s("MAIN_WINDOW_BACKGROUND", 0, 0, 275, 116)),
            "TITLEBAR" to sheet(
                s("MAIN_TITLE_BAR", 27, 15, 275, 14),
                s("MAIN_TITLE_BAR_SELECTED", 27, 0, 275, 14),
                s("MAIN_OPTIONS_BUTTON", 0, 0, 9, 9),
                s("MAIN_OPTIONS_BUTTON_DEPRESSED", 0, 9, 9, 9),
                s("MAIN_MINIMIZE_BUTTON", 9, 0, 9, 9),
                s("MAIN_MINIMIZE_BUTTON_DEPRESSED", 9, 9, 9, 9),
                s("MAIN_SHADE_BUTTON", 0, 18, 9, 9),
                s("MAIN_SHADE_BUTTON_DEPRESSED", 9, 18, 9, 9),
                s("MAIN_CLOSE_BUTTON", 18, 0, 9, 9),
                s("MAIN_CLOSE_BUTTON_DEPRESSED", 18, 9, 9, 9),
                s("MAIN_SHADE_BACKGROUND", 27, 42, 275, 14),
                s("MAIN_SHADE_BACKGROUND_SELECTED", 27, 29, 275, 14),
                s("MAIN_SHADE_BUTTON_SELECTED", 0, 27, 9, 9),
                s("MAIN_SHADE_BUTTON_SELECTED_DEPRESSED", 9, 27, 9, 9),
                s("MAIN_SHADE_POSITION_BACKGROUND", 0, 36, 17, 7),
                s("MAIN_SHADE_POSITION_THUMB", 20, 36, 3, 7),
                s("MAIN_SHADE_POSITION_THUMB_LEFT", 17, 36, 3, 7),
                s("MAIN_SHADE_POSITION_THUMB_RIGHT", 23, 36, 3, 7),
                s("MAIN_CLUTTER_BAR_BACKGROUND", 304, 0, 8, 43),
                s("MAIN_CLUTTER_BAR_BACKGROUND_DISABLED", 312, 0, 8, 43),
                s("MAIN_CLUTTER_BAR_BUTTON_O_SELECTED", 304, 47, 8, 8),
                s("MAIN_CLUTTER_BAR_BUTTON_A_SELECTED", 312, 55, 8, 7),
                s("MAIN_CLUTTER_BAR_BUTTON_I_SELECTED", 320, 62, 8, 7),
                s("MAIN_CLUTTER_BAR_BUTTON_D_SELECTED", 328, 69, 8, 8),
                s("MAIN_CLUTTER_BAR_BUTTON_V_SELECTED", 336, 77, 8, 7),
            ),
            "CBUTTONS" to sheet(
                s("MAIN_PREVIOUS_BUTTON", 0, 0, 23, 18),
                s("MAIN_PREVIOUS_BUTTON_ACTIVE", 0, 18, 23, 18),
                s("MAIN_PLAY_BUTTON", 23, 0, 23, 18),
                s("MAIN_PLAY_BUTTON_ACTIVE", 23, 18, 23, 18),
                s("MAIN_PAUSE_BUTTON", 46, 0, 23, 18),
                s("MAIN_PAUSE_BUTTON_ACTIVE", 46, 18, 23, 18),
                s("MAIN_STOP_BUTTON", 69, 0, 23, 18),
                s("MAIN_STOP_BUTTON_ACTIVE", 69, 18, 23, 18),
                s("MAIN_NEXT_BUTTON", 92, 0, 23, 18),
                s("MAIN_NEXT_BUTTON_ACTIVE", 92, 18, 22, 18),
                s("MAIN_EJECT_BUTTON", 114, 0, 22, 16),
                s("MAIN_EJECT_BUTTON_ACTIVE", 114, 16, 22, 16),
            ),
            "NUMBERS" to sheet(
                s("DIGIT_0", 0, 0, 9, 13),
                s("DIGIT_1", 9, 0, 9, 13),
                s("DIGIT_2", 18, 0, 9, 13),
                s("DIGIT_3", 27, 0, 9, 13),
                s("DIGIT_4", 36, 0, 9, 13),
                s("DIGIT_5", 45, 0, 9, 13),
                s("DIGIT_6", 54, 0, 9, 13),
                s("DIGIT_7", 63, 0, 9, 13),
                s("DIGIT_8", 72, 0, 9, 13),
                s("DIGIT_9", 81, 0, 9, 13),
            ),
            "NUMS_EX" to sheet(
                s("DIGIT_0_EX", 0, 0, 9, 13),
                s("DIGIT_1_EX", 9, 0, 9, 13),
                s("DIGIT_2_EX", 18, 0, 9, 13),
                s("DIGIT_3_EX", 27, 0, 9, 13),
                s("DIGIT_4_EX", 36, 0, 9, 13),
                s("DIGIT_5_EX", 45, 0, 9, 13),
                s("DIGIT_6_EX", 54, 0, 9, 13),
                s("DIGIT_7_EX", 63, 0, 9, 13),
                s("DIGIT_8_EX", 72, 0, 9, 13),
                s("DIGIT_9_EX", 81, 0, 9, 13),
                s("NO_MINUS_SIGN_EX", 90, 0, 9, 13),
                s("MINUS_SIGN_EX", 99, 0, 9, 13),
            ),
            "PLAYPAUS" to sheet(
                s("MAIN_PLAYING_INDICATOR", 0, 0, 9, 9),
                s("MAIN_PAUSED_INDICATOR", 9, 0, 9, 9),
                s("MAIN_STOPPED_INDICATOR", 18, 0, 9, 9),
            ),
            "MONOSTER" to sheet(
                s("MAIN_STEREO", 0, 12, 29, 12),
                s("MAIN_STEREO_SELECTED", 0, 0, 29, 12),
                s("MAIN_MONO", 29, 12, 27, 12),
                s("MAIN_MONO_SELECTED", 29, 0, 27, 12),
            ),
            "POSBAR" to sheet(
                s("MAIN_POSITION_SLIDER_BACKGROUND", 0, 0, 248, 10),
                s("MAIN_POSITION_SLIDER_THUMB", 248, 0, 29, 10),
                s("MAIN_POSITION_SLIDER_THUMB_SELECTED", 278, 0, 29, 10),
            ),
            "VOLUME" to sheet(
                s("MAIN_VOLUME_BACKGROUND", 0, 0, 68, 420),
                s("MAIN_VOLUME_THUMB", 15, 422, 14, 11),
                s("MAIN_VOLUME_THUMB_SELECTED", 0, 422, 14, 11),
            ),
            "BALANCE" to sheet(
                s("MAIN_BALANCE_BACKGROUND", 9, 0, 38, 420),
                s("MAIN_BALANCE_THUMB", 15, 422, 14, 11),
                s("MAIN_BALANCE_THUMB_ACTIVE", 0, 422, 14, 11),
            ),
            "SHUFREP" to sheet(
                s("MAIN_REPEAT_BUTTON", 0, 0, 28, 15),
                s("MAIN_REPEAT_BUTTON_DEPRESSED", 0, 15, 28, 15),
                s("MAIN_REPEAT_BUTTON_SELECTED", 0, 30, 28, 15),
                s("MAIN_REPEAT_BUTTON_SELECTED_DEPRESSED", 0, 45, 28, 15),
                s("MAIN_SHUFFLE_BUTTON", 28, 0, 47, 15),
                s("MAIN_SHUFFLE_BUTTON_DEPRESSED", 28, 15, 47, 15),
                s("MAIN_SHUFFLE_BUTTON_SELECTED", 28, 30, 47, 15),
                s("MAIN_SHUFFLE_BUTTON_SELECTED_DEPRESSED", 28, 45, 47, 15),
                s("MAIN_EQ_BUTTON", 0, 61, 23, 12),
                s("MAIN_EQ_BUTTON_SELECTED", 0, 73, 23, 12),
                s("MAIN_EQ_BUTTON_DEPRESSED", 46, 61, 23, 12),
                s("MAIN_EQ_BUTTON_DEPRESSED_SELECTED", 46, 73, 23, 12),
                s("MAIN_PLAYLIST_BUTTON", 23, 61, 23, 12),
                s("MAIN_PLAYLIST_BUTTON_SELECTED", 23, 73, 23, 12),
                s("MAIN_PLAYLIST_BUTTON_DEPRESSED", 69, 61, 23, 12),
                s("MAIN_PLAYLIST_BUTTON_DEPRESSED_SELECTED", 69, 73, 23, 12),
            ),
            "EQMAIN" to sheet(
                s("EQ_WINDOW_BACKGROUND", 0, 0, 275, 116),
                s("EQ_TITLE_BAR", 0, 149, 275, 14),
                s("EQ_TITLE_BAR_SELECTED", 0, 134, 275, 14),
                s("EQ_SLIDER_BACKGROUND", 13, 164, 209, 129),
                s("EQ_SLIDER_THUMB", 0, 164, 11, 11),
                s("EQ_SLIDER_THUMB_SELECTED", 0, 176, 11, 11),
                s("EQ_CLOSE_BUTTON", 0, 116, 9, 9),
                s("EQ_CLOSE_BUTTON_ACTIVE", 0, 125, 9, 9),
                s("EQ_ON_BUTTON", 10, 119, 26, 12),
                s("EQ_ON_BUTTON_DEPRESSED", 128, 119, 26, 12),
                s("EQ_ON_BUTTON_SELECTED", 69, 119, 26, 12),
                s("EQ_ON_BUTTON_SELECTED_DEPRESSED", 187, 119, 26, 12),
                s("EQ_AUTO_BUTTON", 36, 119, 32, 12),
                s("EQ_AUTO_BUTTON_DEPRESSED", 154, 119, 32, 12),
                s("EQ_AUTO_BUTTON_SELECTED", 95, 119, 32, 12),
                s("EQ_AUTO_BUTTON_SELECTED_DEPRESSED", 213, 119, 32, 12),
                s("EQ_GRAPH_BACKGROUND", 0, 294, 113, 19),
                s("EQ_GRAPH_LINE_COLORS", 115, 294, 1, 19),
                s("EQ_PRESETS_BUTTON", 224, 164, 44, 12),
                s("EQ_PRESETS_BUTTON_SELECTED", 224, 176, 44, 12),
                s("EQ_PREAMP_LINE", 0, 314, 113, 1),
            ),
            "EQ_EX" to sheet(
                s("EQ_SHADE_BACKGROUND_SELECTED", 0, 0, 275, 14),
                s("EQ_SHADE_BACKGROUND", 0, 15, 275, 14),
                s("EQ_SHADE_CLOSE_BUTTON", 11, 38, 9, 9),
                s("EQ_SHADE_CLOSE_BUTTON_ACTIVE", 11, 47, 9, 9),
                s("EQ_MAXIMIZE_BUTTON_ACTIVE", 1, 38, 9, 9),
                s("EQ_MINIMIZE_BUTTON_ACTIVE", 1, 47, 9, 9),
            ),
            "PLEDIT" to sheet(
                s("PLAYLIST_TOP_LEFT_CORNER", 0, 21, 25, 20),
                s("PLAYLIST_TITLE_BAR", 26, 21, 100, 20),
                s("PLAYLIST_TOP_TILE", 127, 21, 25, 20),
                s("PLAYLIST_TOP_RIGHT_CORNER", 153, 21, 25, 20),
                s("PLAYLIST_TOP_LEFT_SELECTED", 0, 0, 25, 20),
                s("PLAYLIST_TITLE_BAR_SELECTED", 26, 0, 100, 20),
                s("PLAYLIST_TOP_TILE_SELECTED", 127, 0, 25, 20),
                s("PLAYLIST_TOP_RIGHT_CORNER_SELECTED", 153, 0, 25, 20),
                s("PLAYLIST_LEFT_TILE", 0, 42, 12, 29),
                s("PLAYLIST_RIGHT_TILE", 31, 42, 20, 29),
                s("PLAYLIST_BOTTOM_TILE", 179, 0, 25, 38),
                s("PLAYLIST_BOTTOM_LEFT_CORNER", 0, 72, 125, 38),
                s("PLAYLIST_BOTTOM_RIGHT_CORNER", 126, 72, 150, 38),
                s("PLAYLIST_SCROLL_HANDLE", 52, 53, 8, 18),
                s("PLAYLIST_SCROLL_HANDLE_SELECTED", 61, 53, 8, 18),
                s("PLAYLIST_ADD_URL", 0, 111, 22, 18),
                s("PLAYLIST_ADD_URL_SELECTED", 23, 111, 22, 18),
                s("PLAYLIST_ADD_DIR", 0, 130, 22, 18),
                s("PLAYLIST_ADD_DIR_SELECTED", 23, 130, 22, 18),
                s("PLAYLIST_ADD_FILE", 0, 149, 22, 18),
                s("PLAYLIST_ADD_FILE_SELECTED", 23, 149, 22, 18),
                s("PLAYLIST_REMOVE_ALL", 54, 111, 22, 18),
                s("PLAYLIST_REMOVE_ALL_SELECTED", 77, 111, 22, 18),
                s("PLAYLIST_CROP", 54, 130, 22, 18),
                s("PLAYLIST_CROP_SELECTED", 77, 130, 22, 18),
                s("PLAYLIST_REMOVE_SELECTED", 54, 149, 22, 18),
                s("PLAYLIST_REMOVE_SELECTED_SELECTED", 77, 149, 22, 18),
                s("PLAYLIST_REMOVE_MISC", 54, 168, 22, 18),
                s("PLAYLIST_REMOVE_MISC_SELECTED", 77, 168, 22, 18),
                s("PLAYLIST_INVERT_SELECTION", 104, 111, 22, 18),
                s("PLAYLIST_INVERT_SELECTION_SELECTED", 127, 111, 22, 18),
                s("PLAYLIST_SELECT_ZERO", 104, 130, 22, 18),
                s("PLAYLIST_SELECT_ZERO_SELECTED", 127, 130, 22, 18),
                s("PLAYLIST_SELECT_ALL", 104, 149, 22, 18),
                s("PLAYLIST_SELECT_ALL_SELECTED", 127, 149, 22, 18),
                s("PLAYLIST_SORT_LIST", 154, 111, 22, 18),
                s("PLAYLIST_SORT_LIST_SELECTED", 177, 111, 22, 18),
                s("PLAYLIST_FILE_INFO", 154, 130, 22, 18),
                s("PLAYLIST_FILE_INFO_SELECTED", 177, 130, 22, 18),
                s("PLAYLIST_MISC_OPTIONS", 154, 149, 22, 18),
                s("PLAYLIST_MISC_OPTIONS_SELECTED", 177, 149, 22, 18),
                s("PLAYLIST_NEW_LIST", 204, 111, 22, 18),
                s("PLAYLIST_NEW_LIST_SELECTED", 227, 111, 22, 18),
                s("PLAYLIST_SAVE_LIST", 204, 130, 22, 18),
                s("PLAYLIST_SAVE_LIST_SELECTED", 227, 130, 22, 18),
                s("PLAYLIST_LOAD_LIST", 204, 149, 22, 18),
                s("PLAYLIST_LOAD_LIST_SELECTED", 227, 149, 22, 18),
                s("PLAYLIST_CLOSE_SELECTED", 52, 42, 9, 9),
            ),
        )
    }

    fun sprite(sheet: String, name: String): Sprite? = sheets[sheet.uppercase()]?.get(name)

    /** Every classic sprite rectangle, so a skin test can check the sheet is large enough. */
    fun every(): List<Pair<String, Sprite>> =
        sheets.flatMap { (sheet, sprites) -> sprites.values.map { sheet to it } }

    fun sheetKey(sheet: String): String = when (sheet.uppercase()) {
        "EQ_EX" -> "eq_ex"
        "NUMS_EX" -> "nums_ex"
        else -> sheet.lowercase()
    }
}
