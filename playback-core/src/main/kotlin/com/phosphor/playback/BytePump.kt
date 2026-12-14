// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import java.io.ByteArrayOutputStream

/**
 * Reads a container into memory. A reported length that is longer than the
 * stream is a short read, not a hard failure: MediaStore has returned an
 * AssetFileDescriptor length that `readFully` cannot satisfy, and that used
 * to mark a fresh WMA unplayable while MP3 from the same store still streamed.
 */
object BytePump {
    class TooLarge : Exception()

    fun collect(reportedLength: Long, maxBytes: Int, read: (ByteArray, Int, Int) -> Int): ByteArray {
        if (reportedLength > maxBytes) throw TooLarge()
        if (reportedLength > 0) {
            val out = ByteArray(reportedLength.toInt())
            var off = 0
            while (off < out.size) {
                val n = read(out, off, out.size - off)
                if (n < 0 || n == 0) return if (off == 0) ByteArray(0) else out.copyOf(off)
                off += n
            }
            return out
        }
        val buf = ByteArrayOutputStream()
        val tmp = ByteArray(8192)
        while (true) {
            val n = read(tmp, 0, tmp.size)
            if (n < 0 || n == 0) break
            if (buf.size() + n > maxBytes) throw TooLarge()
            buf.write(tmp, 0, n)
        }
        return buf.toByteArray()
    }
}
