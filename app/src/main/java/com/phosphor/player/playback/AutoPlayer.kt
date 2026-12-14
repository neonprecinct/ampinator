// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback

import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.FlagSet
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.exoplayer.ExoPlayer

/**
 * The session player Android Auto talks to. Next, previous, play, and pause
 * go through the existing playlist. Seeking to a queue row jumps to that track.
 * There is still one ExoPlayer.
 */
internal class AutoPlayer(
    private val exo: ExoPlayer,
    private val bridge: () -> PlaybackService.Bridge?,
) : ForwardingPlayer(exo) {
    private val listeners = HashMap<Player.Listener, Player.Listener>()

    override fun addListener(listener: Player.Listener) {
        val wrapped = listeners.getOrPut(listener) { StableQueueListener(this, listener) }
        super.addListener(wrapped)
    }

    override fun removeListener(listener: Player.Listener) {
        super.removeListener(listeners.remove(listener) ?: listener)
    }

    override fun play() {
        val controls = bridge()
        if (controls == null) {
            super.play()
            return
        }
        controls.play()
    }

    override fun pause() {
        bridge()?.pause() ?: super.pause()
    }

    override fun seekToNext() {
        bridge()?.next() ?: super.seekToNext()
    }

    override fun seekToNextMediaItem() = seekToNext()

    override fun seekToPrevious() {
        bridge()?.previous() ?: super.seekToPrevious()
    }

    override fun seekToPreviousMediaItem() = seekToPrevious()

    override fun seekTo(positionMs: Long) {
        bridge()?.seekTo(positionMs)
        super.seekTo(positionMs)
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        val controls = bridge()
        if (controls == null) {
            super.seekTo(mediaItemIndex, positionMs)
            return
        }
        controls.playAt(mediaItemIndex)
        if (positionMs > 0L) controls.seekTo(positionMs)
    }

    override fun seekToDefaultPosition(mediaItemIndex: Int) {
        seekTo(mediaItemIndex, 0L)
    }

    override fun hasNextMediaItem(): Boolean = bridge()?.playlist?.tracks()?.isNotEmpty() == true

    override fun hasPreviousMediaItem(): Boolean = hasNextMediaItem()

    override fun getDuration(): Long {
        val live = super.getDuration()
        if (live != C.TIME_UNSET && live > 0) return live
        val known = currentMediaItem?.mediaMetadata?.durationMs
        return if (known != null && known > 0) known else live
    }

    override fun isCurrentMediaItemSeekable(): Boolean {
        if (super.isCurrentMediaItemSeekable()) return true
        val known = currentMediaItem?.mediaMetadata?.durationMs
        return known != null && known > 0
    }

    override fun getAvailableCommands(): Player.Commands {
        val commands = super.getAvailableCommands().buildUpon()
        commands.add(Player.COMMAND_PLAY_PAUSE)
        commands.add(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)
        commands.add(Player.COMMAND_GET_TIMELINE)
        commands.add(Player.COMMAND_SEEK_TO_MEDIA_ITEM)
        if (isCurrentMediaItemSeekable()) commands.add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
        if (mediaItemCount > 1 || hasNextMediaItem()) {
            commands.add(Player.COMMAND_SEEK_TO_NEXT)
            commands.add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            commands.add(Player.COMMAND_SEEK_TO_PREVIOUS)
            commands.add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
        }
        return commands.build()
    }

    override fun isCommandAvailable(command: Int): Boolean = availableCommands.contains(command)
}

/**
 * Media3 calls MediaSessionCompat.setQueue from every onTimelineChanged, then decodes each
 * item's artwork and calls setQueue again. Android Auto rebuilds the queue overlay on that
 * call and jumps back to the top. Position, duration, and artwork are not a new queue.
 * A timeline is published only when the ordered songs change. Duration still reaches the
 * session through onMediaMetadataChanged, which updates metadata and not the queue.
 */
private class StableQueueListener(
    private val player: Player,
    private val delegate: Player.Listener,
) : Player.Listener {
    private val window = Timeline.Window()
    private var published: List<String>? = null
    private var publishedDuration = C.TIME_UNSET
    private var publishedSeekable = false
    private var suppressTimelineEvent = false

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        val signature = signature(timeline)
        if (signature == published) {
            suppressTimelineEvent = true
            Log.i("PhosphorAuto", "timeline unchanged reason=$reason windows=${signature.size}")
            val duration = player.duration
            val seekable = player.isCurrentMediaItemSeekable
            if (duration != publishedDuration || seekable != publishedSeekable) {
                publishedDuration = duration
                publishedSeekable = seekable
                delegate.onMediaMetadataChanged(player.mediaMetadata)
            }
            return
        }
        suppressTimelineEvent = false
        published = signature
        publishedDuration = player.duration
        publishedSeekable = player.isCurrentMediaItemSeekable
        Log.i("PhosphorAuto", "timeline published reason=$reason windows=${signature.size}")
        delegate.onTimelineChanged(timeline, reason)
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (!suppressTimelineEvent || !events.contains(Player.EVENT_TIMELINE_CHANGED)) {
            suppressTimelineEvent = false
            delegate.onEvents(player, events)
            return
        }
        suppressTimelineEvent = false
        val flags = FlagSet.Builder()
        for (index in 0 until events.size()) {
            val event = events.get(index)
            if (event != Player.EVENT_TIMELINE_CHANGED) flags.add(event)
        }
        val rest = Player.Events(flags.build())
        if (rest.size() > 0) delegate.onEvents(player, rest)
    }

    /** Song identity only. Artwork bytes and duration are not part of the queue. */
    private fun signature(timeline: Timeline): List<String> {
        return List(timeline.windowCount) { index ->
            val item = timeline.getWindow(index, window).mediaItem
            val meta = item.mediaMetadata
            listOf(
                item.mediaId,
                item.localConfiguration?.uri?.toString().orEmpty(),
                meta.title?.toString().orEmpty(),
                meta.artist?.toString().orEmpty(),
                meta.albumTitle?.toString().orEmpty(),
            ).joinToString("\u0000")
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = delegate.onMediaItemTransition(mediaItem, reason)
    override fun onTracksChanged(tracks: Tracks) = delegate.onTracksChanged(tracks)
    override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) = delegate.onMediaMetadataChanged(mediaMetadata)
    override fun onPlaylistMetadataChanged(mediaMetadata: MediaMetadata) = delegate.onPlaylistMetadataChanged(mediaMetadata)
    override fun onIsLoadingChanged(isLoading: Boolean) = delegate.onIsLoadingChanged(isLoading)
    override fun onAvailableCommandsChanged(availableCommands: Player.Commands) = delegate.onAvailableCommandsChanged(availableCommands)
    override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) = delegate.onTrackSelectionParametersChanged(parameters)
    override fun onPlaybackStateChanged(playbackState: Int) = delegate.onPlaybackStateChanged(playbackState)
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = delegate.onPlayWhenReadyChanged(playWhenReady, reason)
    override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) = delegate.onPlaybackSuppressionReasonChanged(playbackSuppressionReason)
    override fun onIsPlayingChanged(isPlaying: Boolean) = delegate.onIsPlayingChanged(isPlaying)
    override fun onRepeatModeChanged(repeatMode: Int) = delegate.onRepeatModeChanged(repeatMode)
    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = delegate.onShuffleModeEnabledChanged(shuffleModeEnabled)
    override fun onPlayerError(error: PlaybackException) = delegate.onPlayerError(error)
    override fun onPlayerErrorChanged(error: PlaybackException?) = delegate.onPlayerErrorChanged(error)
    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) =
        delegate.onPositionDiscontinuity(oldPosition, newPosition, reason)
    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) = delegate.onPlaybackParametersChanged(playbackParameters)
    override fun onSeekBackIncrementChanged(seekBackIncrementMs: Long) = delegate.onSeekBackIncrementChanged(seekBackIncrementMs)
    override fun onSeekForwardIncrementChanged(seekForwardIncrementMs: Long) = delegate.onSeekForwardIncrementChanged(seekForwardIncrementMs)
    override fun onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs: Long) = delegate.onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs)
    override fun onAudioSessionIdChanged(audioSessionId: Int) = delegate.onAudioSessionIdChanged(audioSessionId)
    override fun onAudioAttributesChanged(audioAttributes: AudioAttributes) = delegate.onAudioAttributesChanged(audioAttributes)
    override fun onVolumeChanged(volume: Float) = delegate.onVolumeChanged(volume)
    override fun onSkipSilenceEnabledChanged(skipSilenceEnabled: Boolean) = delegate.onSkipSilenceEnabledChanged(skipSilenceEnabled)
    override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) = delegate.onDeviceInfoChanged(deviceInfo)
    override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) = delegate.onDeviceVolumeChanged(volume, muted)
    override fun onVideoSizeChanged(videoSize: VideoSize) = delegate.onVideoSizeChanged(videoSize)
    override fun onSurfaceSizeChanged(width: Int, height: Int) = delegate.onSurfaceSizeChanged(width, height)
    override fun onRenderedFirstFrame() = delegate.onRenderedFirstFrame()
    override fun onCues(cueGroup: CueGroup) = delegate.onCues(cueGroup)
    override fun onMetadata(metadata: Metadata) = delegate.onMetadata(metadata)
}
