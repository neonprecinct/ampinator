// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.vis

/** JNI face of libprojectM 4.1.4. Calls must run on the GL thread with a current GLES 3 context. */
internal object ProjectM {
    @Volatile var loaded = false
        private set

    fun load() {
        if (loaded) return
        System.loadLibrary("c++_shared")
        System.loadLibrary("projectM-4")
        System.loadLibrary("projectM-4-playlist")
        System.loadLibrary("phosphorvis")
        loaded = true
    }

    external fun nativeCreate(): Long
    external fun nativeDestroy(handle: Long)
    external fun nativeResize(handle: Long, width: Int, height: Int)
    /** [samples] holds interleaved left, right pairs; [frames] counts pairs. */
    external fun nativePcm(handle: Long, samples: FloatArray, frames: Int)
    external fun nativeRender(handle: Long)
    external fun nativeAddPath(handle: Long, path: String): Int
    external fun nativeSetTexturePath(handle: Long, path: String)
    external fun nativeShowFirst(handle: Long)
    external fun nativeClear(handle: Long)
    external fun nativeSelect(handle: Long, fileName: String): Boolean
    external fun nativeCurrentFile(handle: Long): String
    external fun nativeStep(handle: Long, direction: Int, hardCut: Boolean)
    external fun nativeLock(handle: Long, locked: Boolean)
    external fun nativePresetName(handle: Long): String
}
