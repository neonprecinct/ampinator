// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback

import android.content.Context
import android.net.Uri
import com.phosphor.playback.AsfDuration
import com.phosphor.playback.AsfSniff
import com.phosphor.playback.Track
import com.phosphor.playback.TrackDuration
import com.phosphor.playback.TrackText
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Length for a playlist row. A positive duration from MediaStore or the
 * retriever is kept. A missing one is read from the ASF File Properties
 * object, then from FFmpeg if that object has no play duration.
 */
internal object TrackDurationSource {
    private const val CAP = 256 * 1024
    private const val FFMPEG_CAP = 32 * 1024 * 1024

    fun resolve(context: Context, uri: Uri, reportedMs: Long): Long {
        val known = TrackText.duration(reportedMs)
        if (known > 0L) return known
        val header = readHeader(context, uri) ?: return 0L
        val parsed = AsfDuration.fromHeader(header)
        if (parsed > 0L) {
            WmaLog.i("stage=duration asf ms=$parsed")
            return parsed
        }
        if (!AsfSniff.isAsf(header)) return 0L
        val ffmpeg = ffmpegMillis(context, uri)
        if (ffmpeg > 0L) WmaLog.i("stage=duration ffmpeg ms=$ffmpeg")
        return ffmpeg
    }

    private fun readHeader(context: Context, uri: Uri): ByteArray? {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val first = ByteArray(30)
                val got = readFully(input, first, 0, first.size)
                if (got < 30) return@use first.copyOf(got.coerceAtLeast(0))
                val want = AsfDuration.headerBytes(first)
                if (want <= 30) return@use first
                val capped = want.coerceAtMost(CAP)
                val all = ByteArray(capped)
                first.copyInto(all, endIndex = 30)
                val more = readFully(input, all, 30, capped - 30)
                all.copyOf(30 + more)
            }
        }.getOrNull()
    }

    private fun ffmpegMillis(context: Context, uri: Uri): Long {
        if (!WmaNative.available) return 0L
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (total < FFMPEG_CAP) {
                    val n = input.read(buf, 0, minOf(buf.size, FFMPEG_CAP - total))
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    total += n
                }
                out.toByteArray()
            }
        }.getOrNull() ?: return 0L
        if (bytes.size < 16 || !AsfSniff.isAsf(bytes)) return 0L
        val handle = WmaNative.nativeOpen(bytes)
        if (handle == 0L) return 0L
        return try {
            TrackDuration.choose(0L, null, WmaNative.nativeDurationUs(handle))
        } finally {
            WmaNative.nativeClose(handle)
        }
    }

    private fun readFully(input: InputStream, dest: ByteArray, offset: Int, length: Int): Int {
        var off = offset
        val end = offset + length
        while (off < end) {
            val n = input.read(dest, off, end - off)
            if (n < 0) return off - offset
            off += n
        }
        return length
    }
}

/** Rows already timed are not opened again. Missing lengths are filled before they are queued. */
internal fun withDurations(context: Context, tracks: List<Track>): List<Track> {
    if (tracks.none { it.durationMs <= 0L }) return tracks
    return tracks.map { track ->
        if (track.durationMs > 0L) track
        else {
            val uri = runCatching { Uri.parse(track.uri) }.getOrNull() ?: return@map track
            val ms = TrackDurationSource.resolve(context, uri, 0L)
            if (ms > 0L) track.copy(durationMs = ms) else track
        }
    }
}
