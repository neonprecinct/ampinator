// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

import org.junit.Assert.assertTrue
import org.junit.Test

/** GRANT is an amber outline. NOT ASKED is not. */
class PopupButtonTest {
    @Test
    fun buttonRowIsAnAmberBoxAndStatusIsNot() {
        val width = 480
        val header = 48
        val row = 144
        val pixels = PopupPixels.paint(
            width,
            header + row * 2,
            header,
            row,
            0,
            "PERMISSIONS",
            listOf("NOT ASKED", "GRANT"),
            SkinDefaults.playlist,
            null,
            null,
            pressed = -1,
            glyphScale = 3,
            roles = listOf(PermissionGateRole.STATUS, PermissionGateRole.BUTTON),
        )
        val statusAmber = count(pixels, width, header, header + row, PopupPixels.BUTTON_AMBER)
        val buttonAmber = count(pixels, width, header + row, header + row * 2, PopupPixels.BUTTON_AMBER)
        assertTrue("status row picked up the button color ($statusAmber)", statusAmber == 0)
        assertTrue("button row has no amber outline ($buttonAmber)", buttonAmber > 100)
        val pressed = PopupPixels.paint(
            width,
            header + row,
            header,
            row,
            0,
            "PERMISSIONS",
            listOf("GRANT"),
            SkinDefaults.playlist,
            null,
            null,
            pressed = 0,
            glyphScale = 3,
            roles = listOf(PermissionGateRole.BUTTON),
        )
        val mid = pressed[(header + row / 2) * width + width / 2]
        assertTrue("pressed fill $mid", mid == PopupPixels.BUTTON_PRESSED)
    }

    private fun count(pixels: IntArray, width: Int, top: Int, bottom: Int, color: Int): Int {
        var n = 0
        var y = top
        while (y < bottom) {
            var x = 0
            while (x < width) {
                if (pixels[y * width + x] == color) n++
                x++
            }
            y++
        }
        return n
    }
}

/** Mirrors [com.phosphor.playback.PermissionGate] role numbers without depending on that module. */
private object PermissionGateRole {
    const val STATUS = 1
    const val BUTTON = 2
}
