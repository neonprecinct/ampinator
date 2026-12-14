// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

enum class PlayStatus { STOPPED, PLAYING, PAUSED }

enum class RepeatMode { OFF, ALL, ONE }

data class Track(
    val id: Long,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val playable: Boolean = true,
    /** Why playback rejected this row. Shown in the skip toast. Null when it played or the error was not recorded. */
    val failure: String? = null,
)

/** Titles and durations that come from a file or MediaStore, before they hit the queue. */
object TrackText {
    const val MAX_DURATION_MS = 12L * 60L * 60L * 1000L

    fun duration(ms: Long): Long = if (ms in 1..MAX_DURATION_MS) ms else 0L

    fun clean(raw: String?, fallback: String): String {
        val text = raw.orEmpty().replace("\u0000", "").trim().ifBlank { fallback }
        return text.take(180)
    }

    /** Playlist duration column. Unplayable rows stay SKIP even when a length is known. */
    fun rowLabel(playable: Boolean, durationMs: Long): String =
        if (!playable) "SKIP" else clock(durationMs)

    /** Android Auto queue metadata. Null when the row has no length yet. */
    fun queueMs(durationMs: Long): Long? = duration(durationMs).takeIf { it > 0L }

    fun clock(ms: Long): String {
        val safe = duration(ms)
        if (safe <= 0L) return "--:--"
        val seconds = safe / 1000L
        val hours = seconds / 3600L
        val minutes = (seconds % 3600L) / 60L
        val remain = seconds % 60L
        return if (hours > 0) {
            "$hours:${minutes.toString().padStart(2, '0')}:${remain.toString().padStart(2, '0')}"
        } else {
            "$minutes:${remain.toString().padStart(2, '0')}"
        }
    }
}

/**
 * Queue, selection, shuffle, and repeat. The Android service mirrors the result onto ExoPlayer.
 * Shuffle changes which track plays next. The visible order stays put so drag-reorder still makes sense.
 */
class PlaylistController(
    private val random: Random = Random(1),
) {
    private val tracks = mutableListOf<Track>()
    private var nextId = 1L
    var currentIndex: Int = -1
        private set
    var status: PlayStatus = PlayStatus.STOPPED
        private set
    var positionMs: Long = 0L
        private set
    var shuffle: Boolean = false
        private set
    var repeat: RepeatMode = RepeatMode.OFF
        private set

    private val selected = linkedSetOf<Long>()
    private var anchor = -1
    private var shuffleOrder = mutableListOf<Int>()
    private var shufflePos = -1

    /** Fired when the track list or its order changes. Selection-only edits do not fire it. */
    var onQueueChanged: (() -> Unit)? = null
    private var suppressQueueNotify = 0

    fun tracks(): List<Track> = tracks.toList()
    fun selectedIds(): Set<Long> = selected.toSet()
    fun current(): Track? = tracks.getOrNull(currentIndex)

    fun add(items: List<Track>, at: Int = tracks.size) {
        if (items.isEmpty()) return
        val index = at.coerceIn(0, tracks.size)
        val stored = items.map { item ->
            if (item.id > 0) {
                nextId = max(nextId, item.id + 1)
                item
            } else {
                item.copy(id = nextId++)
            }
        }
        tracks.addAll(index, stored)
        if (currentIndex >= index) currentIndex += stored.size
        if (shuffle) rebuildShuffle(keepCurrent = true)
        queueChanged()
    }

    /** Insert after the current track. The current track keeps playing. */
    fun insertNext(items: List<Track>) {
        if (items.isEmpty()) return
        val at = if (currentIndex in tracks.indices) currentIndex + 1 else tracks.size
        add(items, at)
    }

    /**
     * Drop one queue row. Removing the current track leaves the following track
     * in its place and keeps a playing queue playing.
     */
    fun removeAt(index: Int): Boolean {
        if (index !in tracks.indices) return false
        val removingCurrent = index == currentIndex
        val wasPlaying = status == PlayStatus.PLAYING
        tracks.removeAt(index)
        selected.removeAll { id -> tracks.none { it.id == id } }
        if (tracks.isEmpty()) {
            currentIndex = -1
            status = PlayStatus.STOPPED
            positionMs = 0
            shuffleOrder.clear()
            shufflePos = -1
            queueChanged()
            return true
        }
        if (removingCurrent) {
            currentIndex = index.coerceAtMost(tracks.lastIndex)
            positionMs = 0
            if (wasPlaying) status = PlayStatus.PLAYING
        } else if (currentIndex > index) {
            currentIndex -= 1
        }
        if (shuffle) rebuildShuffle(keepCurrent = currentIndex >= 0)
        queueChanged()
        return true
    }

    fun play() {
        if (tracks.isEmpty()) return
        if (status == PlayStatus.PAUSED && currentIndex in tracks.indices) {
            status = PlayStatus.PLAYING
            return
        }
        if (currentIndex !in tracks.indices) {
            currentIndex = if (shuffle && shuffleOrder.isNotEmpty()) shuffleOrder.first() else 0
            positionMs = 0
            syncShufflePos()
        }
        status = PlayStatus.PLAYING
    }

    fun pause() {
        if (status == PlayStatus.PLAYING) status = PlayStatus.PAUSED
    }

    fun stop() {
        status = PlayStatus.STOPPED
        positionMs = 0
    }

    fun playAt(index: Int) {
        if (index !in tracks.indices) return
        currentIndex = index
        positionMs = 0
        status = PlayStatus.PLAYING
        syncShufflePos()
    }

    fun toggleSelect(index: Int) {
        val id = tracks.getOrNull(index)?.id ?: return
        if (!selected.add(id)) selected.remove(id)
        anchor = index
    }

    fun clickSelect(index: Int) {
        val id = tracks.getOrNull(index)?.id ?: return
        if (id !in selected) {
            selected.clear()
            selected += id
        }
        anchor = index
    }

    fun shiftSelect(index: Int) {
        if (index !in tracks.indices) return
        val start = if (anchor in tracks.indices) anchor else index
        selected.clear()
        for (i in min(start, index)..max(start, index)) selected += tracks[i].id
    }

    fun selectAll() {
        selected.clear()
        tracks.forEach { selected += it.id }
    }

    fun selectNone() {
        selected.clear()
    }

    fun invertSelection() {
        val next = linkedSetOf<Long>()
        for (track in tracks) if (track.id !in selected) next += track.id
        selected.clear()
        selected += next
    }

    fun removeSelected() {
        if (selected.isEmpty()) return
        val currentId = current()?.id
        val removedCurrent = currentId != null && currentId in selected
        tracks.removeAll { it.id in selected }
        selected.clear()
        currentIndex = if (currentId == null) -1 else tracks.indexOfFirst { it.id == currentId }
        if (removedCurrent) {
            status = PlayStatus.STOPPED
            positionMs = 0
            currentIndex = currentIndex.coerceAtMost(tracks.lastIndex)
        }
        if (shuffle) rebuildShuffle(keepCurrent = currentIndex >= 0)
        queueChanged()
    }

    fun crop() {
        if (selected.isEmpty()) return
        val currentId = current()?.id
        tracks.removeAll { it.id !in selected }
        currentIndex = if (currentId == null) -1 else tracks.indexOfFirst { it.id == currentId }
        if (currentIndex < 0) {
            status = PlayStatus.STOPPED
            positionMs = 0
        }
        if (shuffle) rebuildShuffle(keepCurrent = currentIndex >= 0)
        queueChanged()
    }

    fun clear() {
        tracks.clear()
        selected.clear()
        currentIndex = -1
        status = PlayStatus.STOPPED
        positionMs = 0
        shuffleOrder.clear()
        shufflePos = -1
        queueChanged()
    }

    fun removeDuplicates() {
        val currentId = current()?.id
        val seen = hashSetOf<String>()
        val kept = tracks.filter { seen.add(it.uri) }
        tracks.clear()
        tracks += kept
        selected.retainAll(tracks.map { it.id }.toSet())
        currentIndex = if (currentId == null) -1 else tracks.indexOfFirst { it.id == currentId }
        if (shuffle) rebuildShuffle(keepCurrent = currentIndex >= 0)
        queueChanged()
    }

    /** Move one row to a new index. The current track keeps playing. */
    fun move(from: Int, to: Int) {
        if (from !in tracks.indices || to !in tracks.indices || from == to) return
        val currentId = current()?.id
        val item = tracks.removeAt(from)
        val dest = to.coerceIn(0, tracks.size)
        tracks.add(dest, item)
        currentIndex = if (currentId == null) -1 else tracks.indexOfFirst { it.id == currentId }
        if (shuffle) rebuildShuffle(keepCurrent = currentIndex >= 0)
        queueChanged()
    }

    fun moveSelected(delta: Int) {
        if (delta == 0 || selected.isEmpty()) return
        val currentId = current()?.id
        repeat(abs(delta)) {
            val idxs = tracks.indices.filter { tracks[it].id in selected }
            if (idxs.isEmpty()) return@repeat
            if (delta > 0) {
                if (idxs.last() >= tracks.lastIndex) return@repeat
                for (i in idxs.sortedDescending()) {
                    if (i < tracks.lastIndex && tracks[i + 1].id !in selected) swap(i, i + 1)
                }
            } else {
                if (idxs.first() <= 0) return@repeat
                for (i in idxs) {
                    if (i > 0 && tracks[i - 1].id !in selected) swap(i, i - 1)
                }
            }
        }
        currentIndex = if (currentId == null) -1 else tracks.indexOfFirst { it.id == currentId }
        if (shuffle) rebuildShuffle(keepCurrent = currentIndex >= 0)
        queueChanged()
    }

    fun sortBy(selector: (Track) -> String) {
        val currentId = current()?.id
        val sorted = tracks.sortedBy { selector(it).lowercase() }
        tracks.clear()
        tracks += sorted
        currentIndex = if (currentId == null) -1 else tracks.indexOfFirst { it.id == currentId }
        if (shuffle) rebuildShuffle(keepCurrent = currentIndex >= 0)
        queueChanged()
    }

    fun reverse() {
        val currentId = current()?.id
        tracks.reverse()
        currentIndex = if (currentId == null) -1 else tracks.indexOfFirst { it.id == currentId }
        if (shuffle) rebuildShuffle(keepCurrent = currentIndex >= 0)
        queueChanged()
    }

    /** The user chose this row. A stored skip must not turn the tap into silence. */
    /**
     * Fill a row that was stored with no length. A duration already cached from
     * the file is left alone, so a later player estimate does not rewrite it.
     */
    fun learnDuration(index: Int, durationMs: Long): Boolean {
        val track = tracks.getOrNull(index) ?: return false
        val next = TrackText.duration(durationMs)
        if (next <= 0L || track.durationMs > 0L) return false
        tracks[index] = track.copy(durationMs = next)
        queueChanged()
        return true
    }

    fun markPlayable(index: Int) {
        val track = tracks.getOrNull(index) ?: return
        if (track.playable && track.failure == null) return
        tracks[index] = track.copy(playable = true, failure = null)
    }

    fun markUnplayable(index: Int, reason: String? = null) {
        val track = tracks.getOrNull(index) ?: return
        val text = reason?.trim()?.take(400)?.ifBlank { null }
        if (!track.playable) {
            if (track.failure.isNullOrBlank() && text != null) tracks[index] = track.copy(failure = text)
            return
        }
        tracks[index] = track.copy(playable = false, failure = text ?: track.failure)
    }

    /**
     * Leave a track the decoder rejected. Repeat-one does not restart it.
     * Returns false when every remaining track is unplayable.
     */
    fun moveToPlayable(): Boolean {
        if (tracks.isEmpty()) return false
        if (currentIndex !in tracks.indices) {
            val first = tracks.indexOfFirst { it.playable }
            if (first < 0) return false
            currentIndex = first
            positionMs = 0
            status = PlayStatus.PLAYING
            syncShufflePos()
            return true
        }
        if (tracks[currentIndex].playable) return true
        val origin = currentIndex
        repeat(tracks.size) {
            val nxt = step(1) ?: return stopUnplayable()
            if (nxt == origin) return stopUnplayable()
            currentIndex = nxt
            positionMs = 0
            syncShufflePos()
            if (tracks[nxt].playable) {
                status = PlayStatus.PLAYING
                return true
            }
        }
        return stopUnplayable()
    }

    private fun stopUnplayable(): Boolean {
        status = PlayStatus.STOPPED
        positionMs = 0
        return false
    }

    fun next() {
        if (tracks.isEmpty()) return
        advance(1)
    }

    fun previous(restartThresholdMs: Long = 3_000) {
        if (tracks.isEmpty()) return
        if (positionMs > restartThresholdMs && currentIndex in tracks.indices) {
            positionMs = 0
            status = PlayStatus.PLAYING
            return
        }
        val prev = step(-1) ?: run {
            positionMs = 0
            status = PlayStatus.PLAYING
            return
        }
        currentIndex = prev
        positionMs = 0
        status = PlayStatus.PLAYING
    }

    /** End of a track. Repeat-one restarts it. Repeat-all wraps. Otherwise playback stops. */
    fun onEnded() {
        if (tracks.isEmpty()) {
            stop()
            return
        }
        if (repeat == RepeatMode.ONE && currentIndex in tracks.indices) {
            positionMs = 0
            status = PlayStatus.PLAYING
            return
        }
        val nxt = step(1)
        if (nxt == null) {
            status = PlayStatus.STOPPED
            positionMs = 0
            return
        }
        currentIndex = nxt
        positionMs = 0
        status = PlayStatus.PLAYING
    }

    fun seekTo(ms: Long) {
        val duration = current()?.durationMs ?: 0L
        positionMs = if (duration > 0) ms.coerceIn(0, duration) else ms.coerceAtLeast(0)
    }

    fun notePosition(ms: Long) {
        positionMs = ms.coerceAtLeast(0)
    }

    fun toggleShuffle() {
        shuffle = !shuffle
        if (shuffle) rebuildShuffle(keepCurrent = true) else {
            shuffleOrder.clear()
            shufflePos = -1
        }
    }

    fun cycleRepeat(): RepeatMode {
        repeat = when (repeat) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        return repeat
    }

    fun setRepeat(mode: RepeatMode) {
        repeat = mode
    }

    fun restore(items: List<Track>, index: Int, position: Long, playStatus: PlayStatus, shuffleOn: Boolean, repeatMode: RepeatMode) {
        suppressQueueNotify++
        try {
            tracks.clear()
            selected.clear()
            nextId = 1
            add(items, 0)
            shuffle = shuffleOn
            repeat = repeatMode
            currentIndex = index.coerceIn(-1, tracks.lastIndex)
            positionMs = position.coerceAtLeast(0)
            status = if (currentIndex < 0) PlayStatus.STOPPED else playStatus
            if (shuffle) rebuildShuffle(keepCurrent = true)
        } finally {
            suppressQueueNotify--
            queueChanged()
        }
    }

    private fun queueChanged() {
        if (suppressQueueNotify == 0) onQueueChanged?.invoke()
    }

    private fun advance(step: Int) {
        val nxt = step(step)
        if (nxt == null) {
            status = PlayStatus.STOPPED
            positionMs = 0
            return
        }
        currentIndex = nxt
        positionMs = 0
        status = PlayStatus.PLAYING
    }

    private fun step(delta: Int): Int? {
        if (tracks.isEmpty()) return null
        if (!shuffle) {
            if (currentIndex !in tracks.indices) return if (delta >= 0) 0 else tracks.lastIndex
            val n = currentIndex + delta
            if (n in tracks.indices) return n
            if (repeat == RepeatMode.ALL) return if (delta >= 0) 0 else tracks.lastIndex
            return null
        }
        if (shuffleOrder.isEmpty()) rebuildShuffle(keepCurrent = true)
        if (shufflePos !in shuffleOrder.indices) syncShufflePos()
        val n = shufflePos + delta
        if (n in shuffleOrder.indices) {
            shufflePos = n
            return shuffleOrder[n]
        }
        if (repeat == RepeatMode.ALL && tracks.isNotEmpty()) {
            rebuildShuffle(keepCurrent = false)
            shufflePos = if (delta >= 0) 0 else shuffleOrder.lastIndex
            return shuffleOrder.getOrNull(shufflePos)
        }
        return null
    }

    private fun syncShufflePos() {
        if (!shuffle) return
        if (shuffleOrder.isEmpty()) rebuildShuffle(keepCurrent = true)
        val at = shuffleOrder.indexOf(currentIndex)
        shufflePos = if (at >= 0) at else 0
    }

    private fun rebuildShuffle(keepCurrent: Boolean) {
        if (tracks.isEmpty()) {
            shuffleOrder.clear()
            shufflePos = -1
            return
        }
        val indices = tracks.indices.toMutableList()
        indices.shuffle(random)
        if (keepCurrent && currentIndex in tracks.indices) {
            indices.remove(currentIndex)
            indices.add(0, currentIndex)
            shufflePos = 0
        } else {
            shufflePos = 0
        }
        shuffleOrder = indices
    }

    private fun swap(a: Int, b: Int) {
        val tmp = tracks[a]
        tracks[a] = tracks[b]
        tracks[b] = tmp
    }
}
