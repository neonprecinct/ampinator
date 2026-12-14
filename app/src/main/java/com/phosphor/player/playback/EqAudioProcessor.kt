// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback

import android.os.Handler
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import com.phosphor.playback.GraphicEqEngine
import com.phosphor.playback.VisTap
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ln

@UnstableApi
class EqAudioProcessor(
    private val eq: GraphicEqEngine,
) : BaseAudioProcessor() {
    private var floatIn = FloatArray(0)
    private var floatOut = FloatArray(0)
    private var lastLogMs = 0L
    private var loggedConfig = false

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val encoding = inputAudioFormat.encoding
        if (encoding != C.ENCODING_PCM_16BIT && encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        eq.configure(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        if (!loggedConfig) {
            loggedConfig = true
            Log.i(TAG, "eq processor sr=${inputAudioFormat.sampleRate} ch=${inputAudioFormat.channelCount} enc=$encoding")
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val output = replaceOutputBuffer(size)
        output.order(ByteOrder.LITTLE_ENDIAN)
        inputBuffer.order(ByteOrder.LITTLE_ENDIAN)
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val bytesPerSample = if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val frames = size / (bytesPerSample * channels)
        val samples = frames * channels
        if (samples > 0) {
            if (floatIn.size < samples) {
                floatIn = FloatArray(samples)
                floatOut = FloatArray(samples)
            }
            if (inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) {
                for (i in 0 until samples) floatIn[i] = inputBuffer.float
                eq.process(floatIn, floatOut, frames)
                for (i in 0 until samples) output.putFloat(floatOut[i])
            } else {
                for (i in 0 until samples) floatIn[i] = inputBuffer.short / 32768f
                eq.process(floatIn, floatOut, frames)
                for (i in 0 until samples) {
                    val scaled = (floatOut[i] * 32768f).toInt().coerceIn(-32768, 32767)
                    output.putShort(scaled.toShort())
                }
            }
            maybeLog()
        }
        inputBuffer.position(inputBuffer.limit())
        output.flip()
    }

    override fun onFlush() {
        eq.flush()
    }

    override fun onReset() {
        eq.flush()
    }

    private fun maybeLog() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastLogMs < 1000L) return
        val rms = eq.takeRms() ?: return
        lastLogMs = now
        val ratio = if (rms.input > 1e-7) 20.0 * ln(rms.output / rms.input) / LN10 else 0.0
        val band1k = rms.bandDb.getOrElse(4) { 0.0 }
        Log.i(
            TAG,
            "eq rms in=${fmt(rms.input)} out=${fmt(rms.output)} ratioDb=${fmt(ratio)} on=${rms.enabled} preampDb=${fmt(rms.preampDb)} band1000Db=${fmt(band1k)} sr=${rms.sampleRate}",
        )
    }

    private fun fmt(value: Double): String = "%.2f".format(value)

    companion object {
        private const val TAG = "Phosphor"
        private val LN10 = ln(10.0)
    }
}

/**
 * Copies the equalized PCM onward and hands the same samples to [tap].
 * It is chained after [EqAudioProcessor], so the analyzer follows the EQ.
 */
@UnstableApi
class VisAudioProcessor(
    private val tap: VisTap,
) : BaseAudioProcessor() {
    private var floats = FloatArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val copy = inputBuffer.duplicate()
        val output = replaceOutputBuffer(size)
        output.put(inputBuffer)
        output.flip()
        decode(copy)
    }

    override fun onFlush() {
        tap.reset()
    }

    override fun onReset() {
        tap.reset()
    }

    private fun decode(input: ByteBuffer) {
        input.order(ByteOrder.LITTLE_ENDIAN)
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val floatPcm = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (floatPcm) 4 else 2
        val frames = input.remaining() / (bytesPerSample * channels)
        if (frames <= 0) return
        val samples = frames * channels
        if (floats.size < samples) floats = FloatArray(samples)
        if (floatPcm) {
            for (i in 0 until samples) floats[i] = input.float
        } else {
            for (i in 0 until samples) floats[i] = input.short / 32768f
        }
        tap.push(floats, frames, channels)
    }
}

@UnstableApi
class PhosphorRenderersFactory(
    context: android.content.Context,
    private val processor: EqAudioProcessor,
    private val visualizer: VisAudioProcessor,
) : DefaultRenderersFactory(context) {
    init {
        // The stock PREFER path reflects FfmpegAudioRenderer in and swallows
        // ClassNotFoundException. Construct it here and keep extension mode off
        // so Media3 does not add a second copy.
        setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
    }

    override fun buildAudioRenderers(
        context: android.content.Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: java.util.ArrayList<Renderer>,
    ) {
        out.add(FfmpegAudioRenderer(eventHandler, eventListener, audioSink))
        WmaLog.i("stage=renderer FfmpegAudioRenderer installed ahead of MediaCodec")
        super.buildAudioRenderers(
            context,
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF,
            mediaCodecSelector,
            enableDecoderFallback,
            audioSink,
            eventHandler,
            eventListener,
            out,
        )
    }

    override fun buildAudioSink(
        context: android.content.Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink {
        return DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessors(arrayOf(processor, visualizer))
            .build()
    }
}
