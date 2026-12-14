// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback

import android.content.Context
import android.os.Build
import android.system.Os
import android.system.OsConstants
import java.io.File

/**
 * Loads libc++_shared before libffmpegJNI. On a 16 KB device the classloader
 * namespace sometimes does not pull DT_NEEDED out of the APK, so the WMA
 * library looks missing and every other format still plays. The stored error
 * is the dlopen text, not a guess.
 */
internal object WmaNative {
    @Volatile private var attempted = false
    @Volatile private var retriedWithContext = false
    @Volatile private var nativeReady = false
    private var appContext: Context? = null
    private var loadError: String? = null

    fun attach(context: Context) {
        appContext = context.applicationContext
        ensure()
    }

    val available: Boolean
        get() {
            ensure()
            return nativeReady
        }

    @JvmStatic
    fun recordedLoadError(): String? {
        ensure()
        return loadError
    }

    @JvmStatic
    fun loadNativeLibrary(name: String) {
        if (name == "ffmpegJNI" || name == "c++_shared") {
            ensure()
            if (!nativeReady) {
                throw UnsatisfiedLinkError(loadError ?: "stage=lib load: $name")
            }
            return
        }
        System.loadLibrary(name)
    }

    @Synchronized
    private fun ensure() {
        if (nativeReady) return
        val withContext = appContext != null
        if (attempted && (!withContext || retriedWithContext)) return
        if (attempted) retriedWithContext = true
        attempted = true
        val page = runCatching { Os.sysconf(OsConstants._SC_PAGESIZE) }.getOrDefault(-1L)
        val dir = appContext?.applicationInfo?.nativeLibraryDir
        val ffmpegFile = dir?.let { File(it, "libffmpegJNI.so") }
        val cxxFile = dir?.let { File(it, "libc++_shared.so") }
        WmaLog.i(
            "stage=lib load abi=${Build.SUPPORTED_ABIS.joinToString()} sdk=${Build.VERSION.SDK_INT} " +
                "page=$page dir=${dir ?: "none"} " +
                "ffmpeg=${bytes(ffmpegFile)} cxx=${bytes(cxxFile)}",
        )
        val cxx = runCatching { loadOne("c++_shared") }
        if (cxx.isSuccess) {
            WmaLog.i("stage=lib load libc++_shared ok")
        } else {
            WmaLog.e("stage=lib load libc++_shared: ${cxx.exceptionOrNull()?.message}")
        }
        val ffmpeg = runCatching { loadOne("ffmpegJNI") }
        if (ffmpeg.isSuccess) {
            nativeReady = true
            loadError = null
            WmaLog.i("stage=lib load libffmpegJNI.so ok")
        } else {
            val error = ffmpeg.exceptionOrNull()
            loadError = "${error?.javaClass?.simpleName}: ${error?.message}"
            WmaLog.e("stage=lib load: $loadError")
        }
    }

    private fun loadOne(name: String) {
        try {
            System.loadLibrary(name)
        } catch (first: UnsatisfiedLinkError) {
            val file = appContext?.applicationInfo?.nativeLibraryDir?.let { File(it, "lib$name.so") }
            if (file != null && file.isFile) {
                WmaLog.e("stage=lib load loadLibrary($name) failed (${first.message}); trying ${file.absolutePath}")
                System.load(file.absolutePath)
            } else {
                throw first
            }
        }
    }

    private fun bytes(file: File?): Long = if (file != null && file.isFile) file.length() else -1L

    external fun nativeOpen(data: ByteArray): Long
    external fun nativeClose(handle: Long)
    external fun nativeCodec(handle: Long): String
    external fun nativeSampleRate(handle: Long): Int
    external fun nativeChannels(handle: Long): Int
    external fun nativeBlockAlign(handle: Long): Int
    external fun nativeBitRate(handle: Long): Long
    external fun nativeExtradata(handle: Long): ByteArray
    external fun nativeDurationUs(handle: Long): Long
    external fun nativeSeek(handle: Long, timeUs: Long): Boolean
    external fun nativeRead(handle: Long): ByteArray?
    external fun nativePtsUs(handle: Long): Long
    external fun nativeIsKey(handle: Long): Boolean
    external fun nativeLastError(): String
}
