// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

/** The ASF header object GUID, as stored at the start of a .wma file. */
object AsfSniff {
    private val GUID = byteArrayOf(
        0x30, 0x26, 0xB2.toByte(), 0x75, 0x8E.toByte(), 0x66, 0xCF.toByte(), 0x11,
        0xA6.toByte(), 0xD9.toByte(), 0x00, 0xAA.toByte(), 0x00, 0x62, 0xCE.toByte(), 0x6C,
    )

    /**
     * Content Encryption Object and Extended Content Encryption Object.
     * The digital-signature GUID is one byte away from the first of these and
     * is not DRM.
     */
    private val CONTENT_ENCRYPTION = byteArrayOf(
        0xfb.toByte(), 0xb3.toByte(), 0x11, 0x22, 0x23, 0xbd.toByte(), 0xd2.toByte(), 0x11,
        0xb4.toByte(), 0xb7.toByte(), 0x00, 0xa0.toByte(), 0xc9.toByte(), 0x55, 0xfc.toByte(), 0x6e,
    )
    private val EXT_CONTENT_ENCRYPTION = byteArrayOf(
        0x14, 0xe6.toByte(), 0x8a.toByte(), 0x29, 0x22, 0x26, 0x17, 0x4c,
        0xb9.toByte(), 0x35, 0xda.toByte(), 0xe0.toByte(), 0x7e, 0xe9.toByte(), 0x28, 0x9c.toByte(),
    )

    fun isAsf(header: ByteArray): Boolean {
        if (header.size < 16) return false
        for (i in GUID.indices) if (header[i] != GUID[i]) return false
        return true
    }

    /**
     * True when the ASF header object contains a Windows Media DRM encryption
     * object. Audio payload is not scanned, so a random 16-byte match in the
     * compressed frames is not treated as DRM.
     */
    fun isDrm(file: ByteArray): Boolean {
        if (!isAsf(file) || file.size < 24) return false
        var headerSize = 0L
        for (i in 0 until 8) {
            headerSize = headerSize or ((file[16 + i].toLong() and 0xff) shl (8 * i))
        }
        if (headerSize < 24) return false
        val span = minOf(file.size.toLong(), headerSize, MAX_HEADER).toInt()
        return contains(file, span, CONTENT_ENCRYPTION) || contains(file, span, EXT_CONTENT_ENCRYPTION)
    }

    private fun contains(haystack: ByteArray, span: Int, needle: ByteArray): Boolean {
        if (span < needle.size) return false
        val last = span - needle.size
        for (i in 0..last) {
            var match = true
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) {
                    match = false
                    break
                }
            }
            if (match) return true
        }
        return false
    }

    private const val MAX_HEADER = 1024L * 1024L
}
