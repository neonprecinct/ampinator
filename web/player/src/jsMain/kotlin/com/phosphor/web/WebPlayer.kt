// SPDX-License-Identifier: GPL-3.0-or-later

@file:OptIn(ExperimentalJsExport::class)

package com.phosphor.web

import com.phosphor.layout.HitTester
import com.phosphor.layout.LayoutEngine
import com.phosphor.layout.LayoutRequest
import com.phosphor.layout.PlaylistScroll
import com.phosphor.layout.RightPanelContent
import com.phosphor.playback.EqBandMapper
import com.phosphor.playback.EqPresets
import com.phosphor.playback.PlayStatus
import com.phosphor.playback.PlaylistController
import com.phosphor.playback.RepeatMode
import com.phosphor.playback.Track
import com.phosphor.playback.TrackText
import com.phosphor.skin.ArgbBuffer
import com.phosphor.skin.FrameComposer
import com.phosphor.skin.LoadedSkin
import com.phosphor.skin.PlGeom
import com.phosphor.skin.PlRow
import com.phosphor.skin.RectI
import com.phosphor.skin.RenderState
import com.phosphor.skin.SkinArchiveReader
import com.phosphor.skin.SkinControl
import com.phosphor.skin.SkinImages
import com.phosphor.skin.SkinLoader
import com.phosphor.skin.SkinWindow
import com.phosphor.skin.TransportStatus
import com.phosphor.skin.VisFrame
import com.phosphor.skin.VisMode
import kotlin.js.ExperimentalJsExport
import kotlin.js.JsExport

@JsExport
class RgbaImage(val width: Int, val height: Int, val rgba: ByteArray)

@JsExport
class WindowFrame(
    val id: String,
    val skinW: Int,
    val skinH: Int,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val rgba: ByteArray,
)

@JsExport
class Spot(
    val control: String,
    val extra: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

@JsExport
class PlayerFrame(
    val windows: Array<WindowFrame>,
    val spots: Array<Spot>,
    val interiorLeft: Float,
    val interiorTop: Float,
    val interiorRight: Float,
    val interiorBottom: Float,
    val hasInterior: Boolean,
)

@JsExport
class TrackView(
    val index: Int,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Int,
    val current: Boolean,
    val selected: Boolean,
    val playable: Boolean,
)

@JsExport
class WebPlayer {
    private val playlist = PlaylistController()
    private val pending = linkedMapOf<String, ByteArray>()
    private var skin: LoadedSkin? = null
    private var fallback: LoadedSkin? = null
    private var volume = 78
    private var balance = 0
    private var eqOn = true
    private var bands = IntArray(11) { 50 }
    private var bars = IntArray(19)
    private var wave = IntArray(76)
    private var visMode = VisMode.BARS
    private var peaks = IntArray(19)
    private var pressed: SkinControl? = null
    private var pressedExtra = -1
    private var showEq = true
    private var showPl = true
    private var shadeMain = false
    private var shadeEq = false
    private var plScroll = 0
    private var kbps = ""
    private var khz = ""
    private var channels = 2

    fun beginFiles() {
        pending.clear()
    }

    fun addFile(name: String, data: ByteArray) {
        val safe = SkinArchiveReader.safeName(name) ?: return
        pending[safe] = data.copyOf()
    }

    fun finishSkin(title: String, activate: Boolean): String {
        val read = SkinArchiveReader.fromFiles(pending)
        pending.clear()
        val loaded = SkinLoader.fromArchive(read.archive, title, read.warnings)
        if (fallback == null) fallback = loaded
        if (activate || skin == null) skin = loaded
        return loaded.warnings.joinToString("\n")
    }

    fun previewMain(title: String): RgbaImage {
        val read = SkinArchiveReader.fromFiles(pending)
        val loaded = SkinLoader.fromArchive(read.archive, title, read.warnings)
        val images = SkinImages(loaded, loaded)
        val demo = IntArray(19) { 6 + (it * 3) % 10 }
        val state = RenderState(
            status = TransportStatus.PLAYING,
            positionMs = 2 * 60_000L + 43_000L,
            durationMs = 3 * 60_000L + 12_000L,
            title = title.uppercase(),
            kbps = "320",
            khz = "44",
            channels = 2,
            volume = 70,
            eqOn = true,
            bands = intArrayOf(50, 62, 58, 54, 50, 48, 52, 60, 64, 58, 50),
            vis = VisFrame(VisMode.BARS, demo, IntArray(76), IntArray(19) { (demo[it] + 2).coerceAtMost(16) }),
        )
        val ops = FrameComposer.main(state, loaded.visColors, loaded.sheet("nums_ex") != null)
        val buffer = ArgbBuffer(275, 116)
        buffer.draw(ops) { images.sheet(it) }
        return RgbaImage(275, 116, rgba(buffer.pixels))
    }

    fun frame(width: Int, height: Int, landscape: Boolean): PlayerFrame {
        val active = skin ?: return PlayerFrame(emptyArray(), emptyArray(), 0f, 0f, 0f, 0f, false)
        val base = fallback ?: active
        val layout = layoutOf(width, height, landscape)
        val state = state()
        val windows = layout.windows.map { paintWindow(active, base, it, state) }.toTypedArray()
        val spots = layout.hotspots.map {
            Spot(it.control.name, it.extra, it.screenLeft, it.screenTop, it.screenRight, it.screenBottom)
        }.toTypedArray()
        val lib = layout.windows.find { it.id == SkinWindow.LIBRARY }
        return if (lib == null) {
            PlayerFrame(windows, spots, 0f, 0f, 0f, 0f, false)
        } else {
            val scale = lib.scale
            PlayerFrame(
                windows,
                spots,
                lib.screenX + PlGeom.LEFT * scale,
                lib.screenY + PlGeom.TOP * scale,
                lib.screenX + (lib.skinW - PlGeom.RIGHT) * scale,
                lib.screenY + (lib.skinH - PlGeom.BOTTOM) * scale,
                true,
            )
        }
    }

    fun hit(x: Float, y: Float, width: Int, height: Int, landscape: Boolean): Spot {
        val spot = HitTester.hit(layoutOf(width, height, landscape), x, y)
            ?: return Spot("", -1, 0f, 0f, 0f, 0f)
        return Spot(spot.control.name, spot.extra, spot.screenLeft, spot.screenTop, spot.screenRight, spot.screenBottom)
    }

    fun addTrack(uri: String, title: String, artist: String, album: String, durationMs: Int): Int {
        val index = playlist.tracks().size
        playlist.add(
            listOf(
                Track(
                    id = 0,
                    uri = uri,
                    title = TrackText.clean(title, "Untitled"),
                    artist = TrackText.clean(artist, ""),
                    album = TrackText.clean(album, ""),
                    durationMs = durationMs.coerceAtLeast(0).toLong(),
                ),
            ),
        )
        return index
    }

    fun playAt(index: Int) {
        playlist.clickSelect(index)
        playlist.playAt(index)
    }

    fun play() = playlist.play()
    fun pause() = playlist.pause()
    fun stop() = playlist.stop()
    fun next() = playlist.next()
    fun previous() = playlist.previous()

    fun onEnded() = playlist.onEnded()

    fun seekTo(ms: Int) = playlist.seekTo(ms.toLong())
    fun notePosition(ms: Int) = playlist.notePosition(ms.toLong())
    fun learnDuration(index: Int, ms: Int) {
        playlist.learnDuration(index, ms.toLong())
    }

    fun markUnplayable(index: Int) = playlist.markUnplayable(index, "could not decode")

    fun move(from: Int, to: Int) = playlist.move(from, to)

    fun selectAll() = playlist.selectAll()
    fun selectNone() = playlist.selectNone()
    fun invertSelection() = playlist.invertSelection()
    fun removeSelected() = playlist.removeSelected()
    fun cropPlaylist() = playlist.crop()
    fun clearPlaylist() = playlist.clear()
    fun removeDuplicates() = playlist.removeDuplicates()
    fun sortByTitle() = playlist.sortBy { it.title }

    fun trackCount(): Int = playlist.tracks().size

    fun track(index: Int): TrackView {
        val item = playlist.tracks().getOrNull(index)
            ?: return TrackView(-1, "", "", "", "", 0, false, false, false)
        return TrackView(
            index,
            item.uri,
            item.title,
            item.artist,
            item.album,
            item.durationMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            index == playlist.currentIndex,
            item.id in playlist.selectedIds(),
            item.playable,
        )
    }

    fun currentIndex(): Int = playlist.currentIndex
    fun positionMs(): Int = playlist.positionMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    fun durationMs(): Int = (playlist.current()?.durationMs ?: 0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    fun status(): String = playlist.status.name
    fun shuffleOn(): Boolean = playlist.shuffle
    fun toggleShuffle(): Boolean {
        playlist.toggleShuffle()
        return playlist.shuffle
    }

    fun repeatMode(): String = playlist.repeat.name
    fun cycleRepeat(): String = playlist.cycleRepeat().name

    fun volume(): Int = volume
    fun setVolume(value: Int) {
        volume = value.coerceIn(0, 100)
    }

    fun balance(): Int = balance
    fun setBalance(value: Int) {
        balance = value.coerceIn(-100, 100)
    }

    fun eqEnabled(): Boolean = eqOn
    fun setEqEnabled(on: Boolean) {
        eqOn = on
    }

    fun toggleEq() {
        eqOn = !eqOn
    }

    fun eqSlider(index: Int): Int = bands.getOrElse(index) { 50 }
    fun setEqSlider(index: Int, value: Int) {
        if (index !in bands.indices) return
        bands[index] = value.coerceIn(0, 100)
    }

    fun presetNames(): Array<String> = EqPresets.names.toTypedArray()
    fun applyPreset(name: String): Boolean {
        val sliders = EqPresets.sliders(name) ?: return false
        bands = IntArray(11) { sliders.getOrElse(it) { 50 } }
        eqOn = true
        return true
    }

    fun bandHz(index: Int): Double = EqBandMapper.winampHz.getOrElse(index) { 1000.0 }
    fun sliderDb(slider: Int): Double = EqBandMapper.sliderToDb(slider)

    /** Nineteen bar heights, 0..16, separated by commas. */
    fun setBars(packed: String) {
        val parts = packed.split(',')
        for (i in 0 until 19) {
            val value = parts.getOrNull(i)?.toIntOrNull()?.coerceIn(0, 16) ?: 0
            bars[i] = value
            if (value >= peaks[i]) peaks[i] = value else if (peaks[i] > 0) peaks[i] -= 1
        }
    }

    /** Scope samples, -128..127, one per pixel across the 76-wide well. */
    fun setWave(packed: String) {
        val parts = packed.split(',')
        for (i in wave.indices) wave[i] = parts.getOrNull(i)?.toIntOrNull()?.coerceIn(-128, 127) ?: 0
    }

    /** Classic analyzer cycle: bars, then oscilloscope, then off. */
    fun cycleAnalyzer(): String {
        visMode = when (visMode) {
            VisMode.BARS -> VisMode.SCOPE
            VisMode.SCOPE -> VisMode.OFF
            VisMode.OFF -> VisMode.BARS
        }
        return visMode.name
    }

    fun analyzerMode(): String = visMode.name

    /**
     * [byteLength] and [durationMs] estimate kbps as bits per millisecond,
     * which is file bytes × 8 / duration. The skin slots hold three digits and two.
     */
    fun setFormat(sampleRate: Int, channelCount: Int, byteLength: Int, durationMs: Int) {
        channels = channelCount.coerceIn(0, 2)
        val khzNum = if (sampleRate <= 0) 0 else (sampleRate + 500) / 1000
        khz = if (khzNum <= 0) "" else khzNum.toString()
        if (byteLength > 0 && durationMs > 0) {
            val kbpsNum = (byteLength.toLong() * 8L / durationMs.toLong()).toInt().coerceAtLeast(1)
            val text = kbpsNum.toString()
            kbps = if (text.length <= 3) text else text.take(3)
        }
    }

    fun setPressed(name: String, extra: Int) {
        pressed = control(name)
        pressedExtra = extra
    }

    fun clearPressed() {
        pressed = null
        pressedExtra = -1
    }

    fun toggleEqWindow() {
        showEq = !showEq
    }

    fun togglePlaylistWindow() {
        showPl = !showPl
    }

    fun toggleShadeMain() {
        shadeMain = !shadeMain
    }

    fun toggleShadeEq() {
        shadeEq = !shadeEq
    }

    fun wheel(dy: Float, width: Int, height: Int, landscape: Boolean) {
        val layout = layoutOf(width, height, landscape)
        scrollBy(PlaylistScroll.rowsForPixels(dy, layout.scale), width, height, landscape)
    }

    fun scrollBy(rows: Int, width: Int, height: Int, landscape: Boolean) {
        val layout = layoutOf(width, height, landscape)
        val window = layout.windows.find { it.id == SkinWindow.PLAYLIST } ?: return
        plScroll = PlaylistScroll.scrollBy(plScroll, rows, PlGeom.visibleRows(window.skinH), playlist.tracks().size)
    }

    fun displayTitle(): String {
        val current = playlist.current() ?: return "Ampinator"
        return if (current.artist.isBlank()) current.title else "${current.artist} — ${current.title}"
    }

    fun displayArtist(): String = playlist.current()?.artist ?: ""
    fun displayAlbum(): String = playlist.current()?.album ?: ""

    private fun paintWindow(
        active: LoadedSkin,
        base: LoadedSkin,
        window: com.phosphor.layout.PlacedWindow,
        state: RenderState,
    ): WindowFrame {
        val images = SkinImages(active, base)
        val graph = IntArray(19) { y -> images.sheet("eqmain")?.pixel(115, 294 + y) ?: 0xFFFFB030.toInt() }
        val ops = when (window.id) {
            SkinWindow.MAIN -> FrameComposer.main(state, active.visColors, active.sheet("nums_ex") != null)
            SkinWindow.EQUALIZER -> FrameComposer.equalizer(state, graph)
            SkinWindow.PLAYLIST -> FrameComposer.composePlaylist(
                state,
                active.playlist,
                window.skinW,
                window.skinH,
                window.id,
                plScroll,
                true,
            )
            SkinWindow.LIBRARY -> FrameComposer.pluginFrame(window.skinW, window.skinH, false)
        }
        val buffer = ArgbBuffer(window.skinW, window.skinH)
        buffer.draw(ops) { images.sheet(it) }
        return WindowFrame(
            window.id.name,
            window.skinW,
            window.skinH,
            window.screenX,
            window.screenY,
            window.screenW,
            window.screenH,
            rgba(buffer.pixels),
        )
    }

    private fun layoutOf(width: Int, height: Int, landscape: Boolean) = LayoutEngine.layout(
        LayoutRequest(
            viewportWidth = width.coerceAtLeast(1),
            viewportHeight = height.coerceAtLeast(1),
            landscape = landscape,
            showEq = showEq,
            showPlaylist = showPl,
            shadeMain = shadeMain,
            shadeEq = shadeEq,
            rightPanel = RightPanelContent.VISUALIZER,
            trackCount = playlist.tracks().size,
            minTouchPx = 48f,
        ),
    )

    private fun state(): RenderState {
        val tracks = playlist.tracks()
        val selected = playlist.selectedIds()
        val current = playlist.currentIndex
        val rows = tracks.mapIndexed { index, track ->
            PlRow(
                title = track.title,
                duration = TrackText.rowLabel(track.playable, track.durationMs),
                selected = track.id in selected,
                current = index == current,
            )
        }
        val total = tracks.sumOf { if (it.playable) it.durationMs else 0L }
        val transport = when (playlist.status) {
            PlayStatus.PLAYING -> TransportStatus.PLAYING
            PlayStatus.PAUSED -> TransportStatus.PAUSED
            PlayStatus.STOPPED -> TransportStatus.STOPPED
        }
        val item = playlist.current()
        val title = when {
            item == null -> "AMPINATOR - DROP AUDIO OR OPEN A FOLDER"
            item.artist.isBlank() -> item.title
            else -> "${item.artist} - ${item.title}"
        }
        val vis = VisFrame(visMode, bars.copyOf(), wave.copyOf(), peaks.copyOf())
        return RenderState(
            status = transport,
            positionMs = playlist.positionMs,
            durationMs = item?.durationMs ?: 0L,
            title = title,
            kbps = kbps,
            khz = khz,
            channels = if (transport == TransportStatus.STOPPED) 0 else channels,
            volume = volume,
            balance = balance,
            shuffle = playlist.shuffle,
            repeatOn = playlist.repeat != RepeatMode.OFF,
            eqOn = eqOn,
            bands = bands.copyOf(),
            pressed = pressed,
            pressedExtra = pressedExtra,
            shadeMain = shadeMain,
            shadeEq = shadeEq,
            eqVisible = showEq,
            plVisible = showPl,
            vis = vis,
            rows = rows,
            scrollLeft = plScroll,
            totalLabel = TrackText.clock(total),
        )
    }

    private fun control(name: String): SkinControl? =
        try {
            SkinControl.valueOf(name)
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun rgba(pixels: IntArray): ByteArray {
        val out = ByteArray(pixels.size * 4)
        var offset = 0
        for (pixel in pixels) {
            val a = (pixel ushr 24) and 255
            val r = (pixel shr 16) and 255
            val g = (pixel shr 8) and 255
            val b = pixel and 255
            val alpha = if (a == 0 && (r or g or b) != 0) 255 else a
            out[offset++] = r.toByte()
            out[offset++] = g.toByte()
            out[offset++] = b.toByte()
            out[offset++] = alpha.toByte()
        }
        return out
    }
}
