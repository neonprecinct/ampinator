// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.ParserException
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput
import com.phosphor.playback.AsfSniff
import com.phosphor.playback.BytePump

/**
 * Media3 1.5 has no ASF extractor. This one sniffs the header GUID, hands the
 * bytes to FFmpeg's ASF demuxer, and emits packets for [androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer].
 */
@UnstableApi
internal class AsfExtractor : Extractor {
    private var output: ExtractorOutput? = null
    private var track: TrackOutput? = null
    private var handle: Long = 0
    private var opened = false
    private var pendingSeekUs = C.TIME_UNSET

    override fun sniff(input: ExtractorInput): Boolean {
        val header = ByteArray(16)
        if (!input.peekFully(header, 0, 16, true)) return false
        val asf = AsfSniff.isAsf(header)
        if (!asf) return false
        // Claim the file even when the native library failed to load. read()
        // then throws a message the playlist can show, instead of every other
        // extractor rejecting the container as unrecognized.
        WmaLog.i(
            "stage=sniff asf lib=${WmaNative.available} guid=${header.joinToString("") { "%02x".format(it) }} load=${WmaNative.recordedLoadError() ?: "ok"}",
        )
        return true
    }

    override fun init(extractorOutput: ExtractorOutput) {
        output = extractorOutput
    }

    override fun seek(position: Long, timeUs: Long) {
        pendingSeekUs = timeUs
    }

    override fun release() {
        if (handle != 0L) {
            WmaNative.nativeClose(handle)
            handle = 0
        }
        opened = false
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        val extractorOutput = output ?: return Extractor.RESULT_END_OF_INPUT
        if (!opened) {
            val bytes = slurp(input)
            if (AsfSniff.isDrm(bytes)) {
                WmaLog.e("stage=extractor: DRM-protected WMA bytes=${bytes.size}")
                throw ParserException.createForUnsupportedContainerFeature("stage=extractor: DRM-protected WMA")
            }
            if (!WmaNative.available) {
                val message = "stage=lib load: ${WmaNative.recordedLoadError() ?: "ffmpegJNI failed to load"}"
                WmaLog.e(message)
                throw ParserException.createForUnsupportedContainerFeature(message)
            }
            val openedHandle = WmaNative.nativeOpen(bytes)
            if (openedHandle == 0L) {
                val why = runCatching { WmaNative.nativeLastError() }.getOrDefault("").ifBlank { "open failed" }
                val message = "stage=extractor: WMA open failed: $why"
                WmaLog.e(message)
                throw ParserException.createForUnsupportedContainerFeature(message)
            }
            handle = openedHandle
            opened = true
            val codec = WmaNative.nativeCodec(handle)
            val mime = mimeFor(codec)
                ?: throw ParserException.createForUnsupportedContainerFeature(
                    "stage=extractor: unsupported codec ${codec.ifBlank { "unknown" }}",
                )
            val extra = WmaNative.nativeExtradata(handle)
            val align = WmaNative.nativeBlockAlign(handle)
            val bitRate = WmaNative.nativeBitRate(handle)
            val channels = WmaNative.nativeChannels(handle).coerceAtLeast(1)
            val rate = WmaNative.nativeSampleRate(handle).coerceAtLeast(8000)
            val alignBytes = byteArrayOf(
                (align and 0xff).toByte(),
                ((align shr 8) and 0xff).toByte(),
                ((align shr 16) and 0xff).toByte(),
                ((align shr 24) and 0xff).toByte(),
            )
            val audio = extractorOutput.track(0, C.TRACK_TYPE_AUDIO)
            track = audio
            val inputSize = maxOf(64 * 1024, align + 64)
            val built = Format.Builder()
                .setId(0)
                .setSampleMimeType(mime)
                .setChannelCount(channels)
                .setSampleRate(rate)
                .setInitializationData(listOf(extra, alignBytes))
                .setMaxInputSize(inputSize)
            if (bitRate > 0) built.setAverageBitrate(bitRate.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            audio.format(built.build())
            val duration = WmaNative.nativeDurationUs(handle)
            WmaLog.i(
                "stage=extractor format mime=$mime codec=$codec rate=$rate ch=$channels align=$align " +
                    "bitrate=$bitRate extra=${extra.size} ${extra.toHex()} input=$inputSize durationUs=$duration",
            )
            extractorOutput.seekMap(AsfSeekMap(duration))
            extractorOutput.endTracks()
        }
        if (pendingSeekUs != C.TIME_UNSET) {
            WmaNative.nativeSeek(handle, pendingSeekUs.coerceAtLeast(0))
            pendingSeekUs = C.TIME_UNSET
        }
        val packet = WmaNative.nativeRead(handle) ?: return Extractor.RESULT_END_OF_INPUT
        val audio = track ?: return Extractor.RESULT_END_OF_INPUT
        audio.sampleData(ParsableByteArray(packet), packet.size)
        val flags = if (WmaNative.nativeIsKey(handle)) C.BUFFER_FLAG_KEY_FRAME else 0
        audio.sampleMetadata(WmaNative.nativePtsUs(handle).coerceAtLeast(0), flags, packet.size, 0, null)
        return Extractor.RESULT_CONTINUE
    }

    private fun slurp(input: ExtractorInput): ByteArray {
        val length = input.length
        val bytes = try {
            BytePump.collect(length, MAX_BYTES.toInt()) { dst, off, len -> input.read(dst, off, len) }
        } catch (_: BytePump.TooLarge) {
            throw ParserException.createForUnsupportedContainerFeature("stage=extractor: WMA file is too large")
        }
        if (length > 0 && bytes.size.toLong() != length) {
            WmaLog.e("stage=read short reported=$length bytes=${bytes.size}")
        } else {
            WmaLog.i("stage=extractor slurp reported=$length bytes=${bytes.size}")
        }
        return bytes
    }

    private class AsfSeekMap(private val durationUs: Long) : SeekMap {
        override fun isSeekable(): Boolean = durationUs > 0
        override fun getDurationUs(): Long = if (durationUs > 0) durationUs else C.TIME_UNSET
        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
            return SeekMap.SeekPoints(SeekPoint(timeUs.coerceAtLeast(0), 0))
        }
    }

    private companion object {
        const val MAX_BYTES = 64L * 1024L * 1024L

        fun mimeFor(codec: String): String? = when (codec) {
            "wmav1" -> "audio/x-ms-wma-v1"
            "wmav2" -> "audio/x-ms-wma"
            "wmapro" -> "audio/x-ms-wmapro"
            "wmalossless" -> "audio/x-ms-wma-lossless"
            else -> null
        }
    }
}

private fun ByteArray.toHex(): String = joinToString(separator = "") { "%02x".format(it) }
