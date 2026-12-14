// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.Bundle
import android.system.Os
import android.system.OsConstants
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import com.phosphor.playback.WmaProbe
import com.phosphor.playback.WmaReport
import com.phosphor.player.playback.WmaLog
import com.phosphor.player.playback.WmaNative
import java.io.File

/** Settings, About, WMA diagnostics. The copy button uses the in-process log. */
class WmaDiagnosticsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WmaNative.attach(this)
        val report = WmaReport.text(probe())
        val pad = (16 * resources.displayMetrics.density).toInt()
        val copy = Button(this)
        copy.text = "Copy"
        copy.setOnClickListener {
            val clipboard = getSystemService(ClipboardManager::class.java)
            clipboard.setPrimaryClip(ClipData.newPlainText("WMA diagnostics", report))
            Toast.makeText(this, "Copied WMA diagnostics", Toast.LENGTH_SHORT).show()
        }
        val text = TextView(this)
        text.setTextColor(0xFFE8FFE0.toInt())
        text.setBackgroundColor(0xFF10140C.toInt())
        text.textSize = 13f
        text.setPadding(pad, pad, pad, pad)
        text.text = report
        val scroll = ScrollView(this)
        scroll.addView(text)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(0xFF10140C.toInt())
        root.addView(copy)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ),
        )
        setContentView(root)
    }

    private fun probe(): WmaProbe {
        val loaded = runCatching { FfmpegLibrary.isAvailable() }.getOrDefault(false)
        val version = if (loaded) runCatching { FfmpegLibrary.getVersion() }.getOrNull() else null
        val decoders = DECODERS.map { (name, mime) ->
            val yes = loaded && runCatching { FfmpegLibrary.supportsFormat(mime) }.getOrDefault(false)
            name to if (yes) "yes" else "no"
        } + ("wmavoice" to "not built")
        val dir = applicationInfo.nativeLibraryDir ?: ""
        val info = runCatching { packageManager.getPackageInfo(packageName, 0) }.getOrNull()
        return WmaProbe(
            versionName = info?.versionName ?: "unknown",
            model = Build.MODEL ?: "unknown",
            sdk = Build.VERSION.SDK_INT,
            abis = Build.SUPPORTED_ABIS.joinToString(),
            pageBytes = runCatching { Os.sysconf(OsConstants._SC_PAGESIZE) }.getOrDefault(-1L),
            nativeDir = dir.ifBlank { "none" },
            ffmpegBytes = fileBytes(File(dir, "libffmpegJNI.so")),
            cxxBytes = fileBytes(File(dir, "libc++_shared.so")),
            loaded = loaded,
            loadError = WmaNative.recordedLoadError(),
            ffmpegVersion = version,
            decoders = decoders,
            recent = WmaLog.recent(),
        )
    }

    private fun fileBytes(file: File): Long = if (file.isFile) file.length() else -1L

    private companion object {
        val DECODERS = listOf(
            "wmav1" to "audio/x-ms-wma-v1",
            "wmav2" to "audio/x-ms-wma",
            "wmapro" to "audio/x-ms-wmapro",
            "wmalossless" to "audio/x-ms-wma-lossless",
        )
    }
}
