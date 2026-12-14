// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player

import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity

/** The same privacy policy as privacy-policy.md, shown without a network request. */
class PrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = TextView(this)
        text.setTextColor(0xFFE8FFE0.toInt())
        text.setBackgroundColor(0xFF10140C.toInt())
        text.textSize = 15f
        val pad = (16 * resources.displayMetrics.density).toInt()
        text.setPadding(pad, pad, pad, pad)
        text.text = assets.open("privacy-policy.md").bufferedReader().use { it.readText() }
        val scroll = ScrollView(this)
        scroll.addView(text)
        setContentView(scroll)
    }
}
