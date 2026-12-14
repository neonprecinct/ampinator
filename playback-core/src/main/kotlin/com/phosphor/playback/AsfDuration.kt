// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

/**
 * Song length from an ASF header. MediaStore and MediaMetadataRetriever often
 * report 0 for WMA. The File Properties object stores play duration in 100-ns
 * units and preroll in milliseconds. The length is play duration minus preroll,
 * which is the same number FFmpeg puts on the format (`duration_us / 1000`).
 */
object AsfDuration {
    private val FILE_PROPERTIES = byteArrayOf(
        0xA1.toByte(), 0xDC.toByte(), 0xAB.toByte(), 0x8C.toByte(),
        0x47, 0xA9.toByte(), 0xCF.toByte(), 0x11,
        0x8E.toByte(), 0xE4.toByte(), 0x00, 0xC0.toByte(),
        0x0C, 0x20, 0x53, 0x65,
    )

    /** Milliseconds. 0 when the numbers are missing or the preroll eats the play time. */
    fun millis(playDuration100ns: Long, prerollMs: Long): Long {
        if (playDuration100ns <= 0L || prerollMs < 0L) return 0L
        val playMs = playDuration100ns / 10_000L
        if (prerollMs >= playMs) return 0L
        return TrackText.duration(playMs - prerollMs)
    }

    /**
     * Walks the header object for File Properties. [bytes] must cover that
     * object. The header size is the little-endian qword at offset 16, and the
     * File Properties object is not always the first child.
     */
    fun fromHeader(bytes: ByteArray): Long {
        if (!AsfSniff.isAsf(bytes) || bytes.size < 30) return 0L
        val headerSize = u64(bytes, 16)
        if (headerSize < 30L) return 0L
        val span = minOf(bytes.size.toLong(), headerSize).toInt()
        var off = 30
        while (off + 24 <= span) {
            val size = u64(bytes, off + 16)
            if (size < 24L || size > (span - off).toLong()) return 0L
            if (matches(bytes, off, FILE_PROPERTIES)) {
                if (size < 88L || off + 88 > span) return 0L
                val play = u64(bytes, off + 64)
                val preroll = u64(bytes, off + 80)
                return millis(play, preroll)
            }
            off += size.toInt()
        }
        return 0L
    }

    /** Bytes to read so [fromHeader] can see the File Properties object. */
    fun headerBytes(prefix: ByteArray): Int {
        if (!AsfSniff.isAsf(prefix) || prefix.size < 24) return 0
        val headerSize = u64(prefix, 16)
        if (headerSize < 30L || headerSize > MAX_HEADER) return 0
        return headerSize.toInt()
    }

    private fun matches(bytes: ByteArray, offset: Int, guid: ByteArray): Boolean {
        if (offset + guid.size > bytes.size) return false
        for (i in guid.indices) if (bytes[offset + i] != guid[i]) return false
        return true
    }

    private fun u64(bytes: ByteArray, offset: Int): Long {
        if (offset < 0 || offset + 8 > bytes.size) return -1L
        var value = 0L
        for (i in 0 until 8) {
            value = value or ((bytes[offset + i].toLong() and 0xffL) shl (8 * i))
        }
        return value
    }

    private const val MAX_HEADER = 1024L * 1024L
}

/**
 * What the playlist row and the Android Auto queue store.
 * A positive MediaStore or retriever duration wins, so an MP3 is left alone.
 * Otherwise the ASF header, then a FFmpeg duration in microseconds.
 */
object TrackDuration {
    fun choose(reportedMs: Long, header: ByteArray?, ffmpegDurationUs: Long = 0L): Long {
        val reported = TrackText.duration(reportedMs)
        if (reported > 0L) return reported
        if (header != null) {
            val parsed = AsfDuration.fromHeader(header)
            if (parsed > 0L) return parsed
        }
        if (ffmpegDurationUs <= 0L) return 0L
        return TrackText.duration(ffmpegDurationUs / 1_000L)
    }
}
