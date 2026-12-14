// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player

import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity

/** Notices for the libraries shipped in the app. */
class LicensesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = TextView(this)
        text.setTextColor(0xFFE8FFE0.toInt())
        text.setBackgroundColor(0xFF10140C.toInt())
        text.textSize = 13f
        val pad = (16 * resources.displayMetrics.density).toInt()
        text.setPadding(pad, pad, pad, pad)
        text.text = buildString {
            append(read("licenses/NOTICE.txt"))
            append("\n\n—— FFmpeg, GNU LGPL 2.1 ——\n\n")
            append(read("licenses/FFmpeg-LGPL-2.1.txt"))
            append("\n\n—— projectM, GNU LGPL 2.1 ——\n\n")
            append(read("licenses/projectM-LGPL-2.1.txt"))
            append("\n\n—— projectm-eval, MIT ——\n\n")
            append(read("licenses/projectm-eval-MIT.txt"))
            append("\n\n—— Apache License 2.0 ——\n")
            append("Covers AndroidX, Media3 ExoPlayer and the media session, the vendored ")
            append("Media3 FFmpeg decoder classes, Kotlin coroutines, and the Apache terms of the NDK C++ library.\n\n")
            append(read("licenses/Apache-2.0.txt"))
            append("\n\n—— Android NDK / LLVM libc++ ——\n\n")
            append(read("licenses/ndk-llvm-NOTICE.txt"))
        }
        val scroll = ScrollView(this)
        scroll.addView(text)
        setContentView(scroll)
    }

    private fun read(path: String): String = assets.open(path).bufferedReader().use { it.readText() }
}
