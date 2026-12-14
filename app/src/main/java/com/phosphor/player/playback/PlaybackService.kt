// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.audiofx.Visualizer
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.phosphor.playback.ARTWORK_RENDERER_VERSION
import com.phosphor.playback.AutoArtwork
import com.phosphor.playback.AutoCatalog
import com.phosphor.playback.ArtworkCacheKey
import com.phosphor.playback.EqBandMapper
import com.phosphor.playback.M3uPlaylist
import com.phosphor.playback.EqPresets
import com.phosphor.playback.GraphicEqEngine
import com.phosphor.playback.PhoneLibrary
import com.phosphor.playback.PlayStatus
import com.phosphor.playback.VisTap
import com.phosphor.playback.PlaylistController
import com.phosphor.playback.RepeatMode
import com.phosphor.playback.SaveGate
import com.phosphor.playback.SkinIds
import com.phosphor.playback.SkipStage
import com.phosphor.playback.SkinSelection
import com.phosphor.playback.SpectrumAnalyzer
import com.phosphor.playback.Track
import com.phosphor.playback.TrackText
import com.phosphor.playback.VisCapturePolicy
import com.phosphor.player.MainActivity
import com.phosphor.player.R
import com.phosphor.player.data.PlayerStore
import com.phosphor.player.skin.SkinLibrary
import com.phosphor.skin.ArgbBuffer
import com.phosphor.skin.AutoSkinIcons
import com.phosphor.skin.AutoSkinPalette
import com.phosphor.skin.FrameComposer
import com.phosphor.skin.LoadedSkin
import com.phosphor.skin.LockScreenCard
import com.phosphor.skin.MainGeom
import com.phosphor.skin.RenderState
import com.phosphor.skin.TransportStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDateTime
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * One ExoPlayer, one MediaSession, and the playlist controller.
 * The session drives the notification, lock screen, headset buttons, and Android Auto.
 * The activity binds locally for the skin UI. Auto sees playback only.
 */
class PlaybackService : MediaLibraryService() {
    inner class LocalBinder : Binder() {
        fun bridge(): Bridge = this@PlaybackService.bridge

        /** Cached snapshot. Does not query MediaStore. A miss is empty and a load is scheduled. */
        fun phoneCatalog(): PhoneLibrary.Snapshot = this@PlaybackService.phoneCatalog()

        fun requestPhoneCatalog(force: Boolean) = this@PlaybackService.requestPhoneCatalog(force)

        fun setPhoneCatalogListener(listener: ((PhoneLibrary.Snapshot, String) -> Unit)?) {
            this@PlaybackService.setPhoneCatalogListener(listener)
        }
    }

    lateinit var bridge: Bridge
        private set
    private var noisyReceiver: BroadcastReceiver? = null

    private var mediaSession: MediaLibrarySession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var store: PlayerStore
    private lateinit var wakeLock: PowerManager.WakeLock
    private var foreground = false
    @Volatile private var libraryCount = 0
    @Volatile private var folderCount = 0
    @Volatile private var playlistCount = 0
    @Volatile private var searchQuery = ""
    @Volatile private var searchHits: List<Track> = emptyList()

    private val alive = object : Runnable {
        override fun run() {
            val player = mediaSession?.player
            if (player != null && (player.isPlaying || foreground)) {
                Log.i(
                    TAG,
                    "alive pos=${player.currentPosition} playing=${player.isPlaying} fgs=$foreground state=${player.playbackState} items=${player.mediaItemCount}",
                )
            }
            handler.postDelayed(this, 30_000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        WmaNative.attach(this)
        createChannel()
        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "phosphor:playback")
            .apply { setReferenceCounted(false) }
        store = PlayerStore(this)
        val eq = GraphicEqEngine()
        val processor = EqAudioProcessor(eq)
        val visTap = VisTap()
        val player = ExoPlayer.Builder(this)
            .setRenderersFactory(PhosphorRenderersFactory(this, processor, VisAudioProcessor(visTap)))
            .setMediaSourceFactory(PhosphorMediaSourceFactory(this) {
                if (::bridge.isInitialized) bridge.playlist.tracks() else emptyList()
            })
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.pauseAtEndOfMediaItems = true
        player.setPlaylistMetadata(MediaMetadata.Builder().setTitle("Now Playing Queue").build())
        Log.i(TAG, "player created wake=LOCAL noisy=true focus=true")
        WmaLog.i(
            "stage=renderer player ffmpeg=${FfmpegLibrary.isAvailable()} version=${FfmpegLibrary.getVersion()} " +
                "wmav2=${FfmpegLibrary.supportsFormat("audio/x-ms-wma")} " +
                "wma=${FfmpegLibrary.supportsFormat("audio/wma")} " +
                "wmav1=${FfmpegLibrary.supportsFormat("audio/x-ms-wma-v1")} " +
                "wmapro=${FfmpegLibrary.supportsFormat("audio/x-ms-wmapro")} " +
                "lossless=${FfmpegLibrary.supportsFormat("audio/x-ms-wma-lossless")} " +
                "renderers=explicit",
        )
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val sessionPlayer = AutoPlayer(player) { if (::bridge.isInitialized) bridge else null }
        mediaSession = MediaLibrarySession.Builder(this, sessionPlayer, libraryCallback)
            .setSessionActivity(sessionActivity)
            .setSessionExtras(transportSlotExtras())
            .setMediaButtonPreferences(AutoButtons.playback())
            .setCustomLayout(AutoButtons.playback())
            .setCommandButtonsForMediaItems(AutoButtons.rows())
            .stableAutoQueue()
            .build()
        Log.i("PhosphorAuto", "session periodicPositionUpdates=false")
        val selection = SkinSelection(File(filesDir, "skins/selected.txt"))
        val artwork = ArtworkDiskCache(File(filesDir, "artwork-cache"))
        bridge = Bridge(player, store, scope, applicationContext, selection, eq, artwork, visTap, ::syncForeground)
        player.addListener(bridge.playerListener)
        val saved = runBlocking(Dispatchers.IO) { store.load() }
        bridge.restore(saved)
        bridge.onPlaylistsChanged = {
            autoBrowse.invalidateFamily("playlists")
            notifyBrowse(AutoCatalog.PLAYLISTS, bridge.playlists?.list()?.size ?: 0)
        }
        bridge.onNowPlayingChanged = { pushNotification() }
        bridge.playlists = PlaylistLibrary(File(filesDir, "playlists"))
        registerNoisyRoute()
        bridge.refreshAutoSkin()
        bridge.playlist.onQueueChanged = {
            handler.post {
                if (::bridge.isInitialized) {
                    autoBrowse.invalidateFamily("queue")
                    bridge.syncTimeline()
                    notifyBrowse(AutoCatalog.NOW_PLAYING, bridge.playlist.tracks().size)
                }
            }
        }
        handler.post(alive)
        handler.post(keepForeground)
    }

    private val browseNotify = LinkedHashMap<String, Int>()
    private val flushBrowse = Runnable {
        val session = mediaSession ?: return@Runnable
        val pending = browseNotify.toMap()
        browseNotify.clear()
        for ((id, count) in pending) {
            android.util.Log.i("PhosphorAuto", "notifyChildren parent=$id count=$count")
            session.notifyChildrenChanged(id, count, null)
        }
    }

    /**
     * Reload one browse node after its contents change. Debounced so a burst is a single refresh.
     * The count is the real child count. Int.MAX_VALUE makes Auto treat the node as changed
     * even when the caller is only refreshing. Album, artist, and folder nodes are not notified:
     * a refresh there rebuilds the page and the rotary jumps from the back arrow to the first row.
     */
    private fun notifyBrowse(parentId: String, itemCount: Int) {
        browseNotify[parentId] = itemCount.coerceAtLeast(0)
        handler.removeCallbacks(flushBrowse)
        handler.postDelayed(flushBrowse, 400)
    }

    private fun pushNotification() {
        val session = mediaSession ?: return
        if (!::bridge.isInitialized) return
        val notification = buildNotification(session)
        if (foreground || bridge.wantsForeground()) {
            val manager = getSystemService(NotificationManager::class.java)
            if (!foreground) {
                try {
                    if (Build.VERSION.SDK_INT >= 29) {
                        startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
                    } else {
                        startForeground(NOTIF_ID, notification)
                    }
                    foreground = true
                } catch (t: Throwable) {
                    Log.w(TAG, "fgs refresh failed ${t.message}")
                }
            } else {
                manager.notify(NOTIF_ID, notification)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = mediaSession

    override fun onBind(intent: Intent?): IBinder? {
        val action = intent?.action
        return if (
            action == MediaLibraryService.SERVICE_INTERFACE ||
            action == MediaSessionService.SERVICE_INTERFACE ||
            action == BROWSER_SERVICE
        ) {
            super.onBind(intent)
        } else {
            LocalBinder()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val result = super.onStartCommand(intent, flags, startId)
        Log.i(TAG, "onStartCommand nullIntent=${intent == null} action=${intent?.action}")
        if (intent == null && ::bridge.isInitialized) bridge.resumeAfterProcessDeath()
        if (::bridge.isInitialized) syncForeground(bridge.wantsForeground())
        return result
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (::bridge.isInitialized) bridge.saveNow()
        val player = mediaSession?.player
        val keep = player != null && player.mediaItemCount > 0 &&
            ::bridge.isInitialized && bridge.playlist.status != PlayStatus.STOPPED
        Log.i(TAG, "onTaskRemoved keep=$keep playing=${player?.playWhenReady}")
        if (!keep) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        } else if (bridge.wantsForeground()) {
            syncForeground(true)
        }
    }

    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        super.onUpdateNotification(session, startInForegroundRequired)
        if (::bridge.isInitialized && bridge.wantsForeground()) {
            syncForeground(true)
            pushNotification()
        }
    }

    override fun onDestroy() {
        noisyReceiver?.let { runCatching { unregisterReceiver(it) } }
        noisyReceiver = null
        handler.removeCallbacks(alive)
        handler.removeCallbacks(keepForeground)
        handler.removeCallbacks(reloadLibrary)
        libraryObserver?.let { runCatching { contentResolver.unregisterContentObserver(it) } }
        libraryObserver = null
        phoneListener = null
        libraryIo.shutdownNow()
        if (wakeLock.isHeld) wakeLock.release()
        if (::bridge.isInitialized) {
            bridge.saveNow()
            bridge.release()
        }
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    private fun registerNoisyRoute() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && ::bridge.isInitialized) {
                    bridge.phoneOutput.onRouteLost("becoming noisy")
                }
            }
        }
        noisyReceiver = receiver
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(receiver, filter)
        }
    }

    private val keepForeground = object : Runnable {
        override fun run() {
            if (::bridge.isInitialized && bridge.wantsForeground() && !serviceInForeground()) {
                Log.i(TAG, "fgs missing while playing, promoting")
                foreground = false
                syncForeground(true)
            }
            handler.postDelayed(this, 2_000L)
        }
    }

    @Suppress("DEPRECATION")
    private fun serviceInForeground(): Boolean {
        val manager = getSystemService(ActivityManager::class.java) ?: return foreground
        return manager.getRunningServices(24).any { info ->
            info.service.className == javaClass.name && info.foreground
        }
    }

    private fun syncForeground(wants: Boolean) {
        if (wants) {
            if (!foreground) {
                val session = mediaSession ?: return
                val notification = buildNotification(session)
                try {
                    if (Build.VERSION.SDK_INT >= 29) {
                        startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
                    } else {
                        startForeground(NOTIF_ID, notification)
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "fgs start failed ${t.javaClass.simpleName}: ${t.message}")
                    return
                }
                foreground = true
                Log.i(TAG, "fgs started")
            }
            if (!wakeLock.isHeld) {
                wakeLock.acquire()
                Log.i(TAG, "wake held")
            }
        } else {
            if (wakeLock.isHeld) {
                wakeLock.release()
                Log.i(TAG, "wake released")
            }
            if (foreground || serviceInForeground()) {
                val remove = ::bridge.isInitialized && bridge.playlist.status == PlayStatus.STOPPED
                stopForeground(if (remove) STOP_FOREGROUND_REMOVE else STOP_FOREGROUND_DETACH)
                Log.i(TAG, "fgs stopped remove=$remove")
                foreground = false
                if (remove) stopSelf()
            }
        }
    }

    private fun buildNotification(session: MediaSession): Notification {
        val track = if (::bridge.isInitialized) bridge.playlist.current() else null
        val meta = session.player.mediaMetadata
        val title = track?.title?.takeIf { it.isNotBlank() }
            ?: meta.title?.toString()?.takeIf { it.isNotBlank() }
            ?: "Ampinator"
        val artist = track?.artist?.takeIf { it.isNotBlank() } ?: meta.artist?.toString().orEmpty()
        val album = track?.album?.takeIf { it.isNotBlank() } ?: meta.albumTitle?.toString().orEmpty()
        val bytes = meta.artworkData?.takeIf { it.isNotEmpty() }
            ?: SkinArtStore.bytes(SkinArtStore.FACE)
            ?: if (::bridge.isInitialized) bridge.lastLockArt else null
        val bitmap = if (bytes != null && bytes.isNotEmpty()) {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } else {
            null
        }
        return transportNotification(
            context = this,
            channelId = CHANNEL_ID,
            smallIcon = R.drawable.ic_notification,
            session = session,
            title = title,
            text = listOf(artist, album).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { artist },
            playing = session.player.playWhenReady,
            largeIcon = bitmap,
        )
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val channel = NotificationChannel(CHANNEL_ID, "Playback", NotificationManager.IMPORTANCE_LOW)
        channel.setSound(null, null)
        channel.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    class Bridge(
        val player: ExoPlayer,
        private val store: PlayerStore,
        private val scope: CoroutineScope,
        private val context: android.content.Context,
        private val skinSelection: SkinSelection,
        private val eq: GraphicEqEngine,
        private val artwork: ArtworkDiskCache,
        private val visTap: VisTap,
        private val onForeground: (Boolean) -> Unit,
    ) {
        val playlist = PlaylistController()
        var volume: Int = 75
        var balance: Int = 0
        var eqOn: Boolean = false
        var eqAuto: Boolean = false
        val bands = IntArray(11) { 50 }
        var remaining: Boolean = false
        var kbps: String = ""
        var khz: String = ""
        var channels: Int = 0
        var artist: String = ""
        var album: String = ""
        var art: ByteArray? = null
        @Volatile var useEmbeddedArt: Boolean = false
        /**
         * True while Gearhead holds a session. The phone visualizer must not read this.
         * Disconnect is not guaranteed, so a stuck true value used to hide the GL view
         * until the process was force-stopped.
         */
        @Volatile var carConnected: Boolean = false
        private var carControllers = 0
        var lastLockArt: ByteArray? = null
            private set
        val visBars = IntArray(19)
        val visWave = IntArray(76)
        val visPeaks = IntArray(19)
        var listener: (() -> Unit)? = null
        var onPlaylistsChanged: (() -> Unit)? = null
        var onNowPlayingChanged: (() -> Unit)? = null
        var onSkipMessage: ((String) -> Unit)? = null
        var playlists: PlaylistLibrary? = null
        var visModeName: String = "bars"
        var visPrompted: Boolean = false
        var timelineSource: String = AutoCatalog.QUEUE
        internal val phoneOutput = PhoneOutput()

        private val saveGate = SaveGate()
        private val saveMutex = Mutex()
        private var resumeIfRestarted = false
        private var artToken = 0
        private var artSkinId: String? = null
        private var artSkin: LoadedSkin? = null
        private val skins by lazy { SkinLibrary(context) }
        private var applying = false
        private var visualizer: Visualizer? = null
        private var sessionId: Int = 0
        private var boundSession: Int = 0
        private val spectrum = SpectrumAnalyzer()
        private val visLock = Any()
        private val fftLock = Any()
        private var listenerFft: ByteArray? = null
        private var listenerWave: ByteArray? = null
        private var listenerCallbacks: Int = 0
        private var pollFft = ByteArray(0)
        private var pollWave = ByteArray(0)
        private var visWanted = false
        private var visPermitted = false
        private var visForeground = false
        private var visScreenOn = true
        private var lastVisKey = ""
        private var lastVisLogMs = 0L
        private var visPolls = 0
        private var loggedReadFail = false
        private var loggedFrame = false
        private var finishingTrack = false
        private var ignorePauseUntilMs = 0L

        val playerListener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) finishTrack()
                noteLearnedDuration()
                publishFormat()
                runCatching { syncVisualizer() }.onFailure { Log.w(TAG, "vis sync failed ${it.message}") }
                changed()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                    player.playbackState != Player.STATE_ENDED
                ) {
                    finishTrack()
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) recoveries = 0
                Log.i(TAG, "playing=$isPlaying state=${player.playbackState} session=${player.audioSessionId}")
                val duration = player.duration
                val atEnd = duration > 0 && player.currentPosition >= duration - 800
                val echoingTrackEnd = android.os.SystemClock.elapsedRealtime() < ignorePauseUntilMs
                if (!applying && !finishingTrack && !echoingTrackEnd && !isPlaying && playlist.status == PlayStatus.PLAYING &&
                    player.playbackState != Player.STATE_ENDED && !atEnd
                ) {
                    playlist.pause()
                }
                runCatching { syncVisualizer() }.onFailure { Log.w(TAG, "vis sync failed ${it.message}") }
                noteForeground()
                changed()
            }

            override fun onPlayerError(error: PlaybackException) {
                val detail = QueueGuard.describe(error)
                val text = SkipStage.message(error.errorCodeName, error.errorCode, detail)
                WmaLog.e(text)
                Log.w(TAG, "playback error ${error.errorCodeName}: ${error.message}")
                if (!QueueGuard.sourceFailure(error)) {
                    phoneOutput.onRouteLost(error.errorCodeName)
                    return
                }
                reportSkip(text)
                val tracks = playlist.tracks()
                if (recoveries > tracks.size + 1) {
                    playlist.pause()
                    player.pause()
                    changed()
                    return
                }
                recoveries++
                val index = failedWindow(error)
                val uri = tracks.getOrNull(index)?.uri ?: playlist.current()?.uri.orEmpty()
                if (index in tracks.indices) playlist.markUnplayable(index, text)
                saveSoon()
                skipNotice = SkipStage.banner(error.errorCode, detail, uri)
                skipNoticeUntil = android.os.SystemClock.elapsedRealtime() + 8_000L
                val currentFailed = index == playlist.currentIndex || player.currentMediaItemIndex == index
                if (currentFailed && !playlist.moveToPlayable()) {
                    playlist.pause()
                    player.pause()
                    changed()
                    return
                }
                playCurrent(keepPosition = !currentFailed, autoplay = playlist.status == PlayStatus.PLAYING, resetRoute = false)
            }

            override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
                if (playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_UNSUITABLE_AUDIO_OUTPUT) {
                    phoneOutput.onRouteLost("suppression=$playbackSuppressionReason")
                }
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                sessionId = audioSessionId
                Log.i(TAG, "vis session changed id=$audioSessionId")
                runCatching { rebindVisualizer("session") }.onFailure { Log.w(TAG, "vis rebind failed ${it.message}") }
            }
        }

        /** End of one queued track. The playlist decides the next index, including shuffle and repeat. */
        private fun finishTrack() {
            if (applying || finishingTrack) return
            finishingTrack = true
            ignorePauseUntilMs = android.os.SystemClock.elapsedRealtime() + 1_500L
            try {
                playlist.onEnded()
                if (playlist.status == PlayStatus.PLAYING) playCurrent(keepPosition = false) else player.pause()
            } finally {
                finishingTrack = false
            }
        }

        fun restore(saved: PlayerStore.Saved) {
            volume = saved.volume
            balance = saved.balance
            eqOn = saved.eqOn
            eqAuto = saved.eqAuto
            saved.bands.copyInto(bands)
            remaining = saved.remaining
            playlist.restore(
                withDurations(context, saved.tracks),
                saved.currentIndex,
                saved.positionMs,
                PlayStatus.PAUSED,
                saved.shuffle,
                saved.repeat,
            )
            val fromFile = skinSelection.read()
            val existing = saved.skinWasSet || fromFile != null || saved.tracks.isNotEmpty() || saved.skinGeneration > 0
            val remembered = fromFile ?: if (saved.skinWasSet) saved.skinId else null
            val migrated = SkinIds.migrate(remembered, saved.skinGeneration, existing)
            skinId = SkinIds.resolve(migrated) { candidate ->
                candidate in SkinIds.BUNDLED || candidate.startsWith("file:")
            }
            skinGeneration = SkinIds.GENERATION
            if (fromFile != skinId) skinSelection.write(skinId)
            if (saved.skinGeneration < SkinIds.GENERATION || saved.skinId != skinId || !saved.skinWasSet) {
                runBlocking(Dispatchers.IO) { store.commitSkin(skinId, SkinIds.GENERATION) }
            }
            Log.i("Phosphor", "skin loaded at startup id=$skinId file=$fromFile datastore=${saved.skinId} gen=${saved.skinGeneration}")
            scaleFit = saved.scaleFit
            showEq = saved.showEq
            showPlaylist = saved.showPlaylist
            rightPlaylist = saved.rightPlaylist
            visModeName = saved.visMode
            visPrompted = saved.visPrompted
            useEmbeddedArt = saved.useEmbeddedArt
            resumeIfRestarted = saved.status == PlayStatus.PLAYING
            player.volume = volume / 100f
            if (playlist.current() != null) playCurrent(keepPosition = true, autoplay = false)
            applyEq()
        }

        fun resumeAfterProcessDeath() {
            if (!resumeIfRestarted) return
            resumeIfRestarted = false
            Log.i(TAG, "resume after process death")
            play()
        }

        fun wantsForeground(): Boolean {
            if (playlist.status == PlayStatus.STOPPED) return false
            if (player.mediaItemCount == 0) return false
            return player.playWhenReady && player.playbackState != Player.STATE_ENDED
        }

        fun play() {
            playlist.play()
            if (playlist.current() == null) return
            playCurrent(keepPosition = true)
        }

        fun pause() {
            playlist.pause()
            player.pause()
            syncVisualizer()
            noteForeground()
            saveSoon()
            changed()
        }

        fun stop() {
            playlist.stop()
            player.pause()
            player.seekTo(0)
            syncVisualizer()
            noteForeground()
            saveSoon()
            changed()
        }

        fun next() {
            playlist.next()
            if (playlist.status == PlayStatus.PLAYING) playCurrent(keepPosition = false) else stop()
        }

        fun previous() {
            playlist.previous()
            playCurrent(keepPosition = true)
        }

        fun playAt(index: Int) {
            playlist.markPlayable(index)
            playlist.playAt(index)
            playCurrent(keepPosition = false)
        }

        private fun reportSkip(text: String) {
            val listener = onSkipMessage
            if (listener != null) {
                runCatching { listener.invoke(text) }.onFailure {
                    Toast.makeText(context.applicationContext, text, Toast.LENGTH_LONG).show()
                }
            } else {
                Toast.makeText(context.applicationContext, text, Toast.LENGTH_LONG).show()
            }
        }

        fun seekTo(positionMs: Long) {
            playlist.seekTo(positionMs)
            player.seekTo(positionMs)
            changed()
        }

        fun enqueue(tracks: List<Track>, next: Boolean) {
            if (tracks.isEmpty()) return
            val timed = withDurations(context, tracks)
            if (next) playlist.insertNext(timed) else playlist.add(timed)
        }

        fun removeQueued(index: Int) {
            val wasCurrent = index == playlist.currentIndex
            val position = player.currentPosition
            if (!playlist.removeAt(index)) return
            if (playlist.tracks().isEmpty()) {
                applying = true
                player.clearMediaItems()
                applying = false
                onNowPlayingChanged?.invoke()
                return
            }
            if (wasCurrent) playCurrent(keepPosition = false, autoplay = playlist.status == PlayStatus.PLAYING)
            else {
                syncTimeline()
                if (player.currentMediaItemIndex == playlist.currentIndex) {
                    // Timeline ids shifted. Seek back onto the same song if the player jumped.
                    applying = true
                    player.seekTo(playlist.currentIndex.coerceAtLeast(0), position.coerceAtLeast(0))
                    applying = false
                }
                onNowPlayingChanged?.invoke()
            }
        }

        fun saveCarPlaylist(): String? {
            val tracks = playlist.tracks()
            if (tracks.isEmpty()) return null
            val now = LocalDateTime.now()
            val name = M3uPlaylist.carName(now.year, now.monthValue, now.dayOfMonth, now.hour, now.minute)
            playlists?.save(name, tracks)
            Log.i(TAG, "saved car playlist $name tracks=${tracks.size}")
            onPlaylistsChanged?.invoke()
            return name
        }

        /** Replace the queue with [tracks] and start at [startIndex]. The timeline lists every track. */
        fun playResolved(tracks: List<Track>, startIndex: Int, source: String) {
            if (tracks.isEmpty()) return
            val timed = withDurations(context, tracks)
            timelineSource = source
            val index = startIndex.coerceIn(0, timed.lastIndex)
            playlist.restore(timed, index, 0L, PlayStatus.PLAYING, playlist.shuffle, playlist.repeat)
            playCurrent(keepPosition = false, autoplay = true)
        }

        fun timelineSnapshot(): List<MediaItem> = itemsFor(timelineSource, playlist.tracks())

        /** Keep ExoPlayer's timeline aligned with the playlist without restarting the current track. */
        fun syncTimeline() {
            player.pauseAtEndOfMediaItems = true
            val tracks = playlist.tracks()
            if (tracks.isEmpty()) {
                if (player.mediaItemCount > 0) {
                    applying = true
                    player.clearMediaItems()
                    applying = false
                }
                return
            }
            val items = itemsFor(timelineSource, tracks)
            val index = playlist.currentIndex.coerceIn(0, tracks.lastIndex)
            val same = sameTimeline(items)
            if (same) {
                ensureQueueTitle()
                return
            }
            applying = true
            val currentId = items[index].mediaId
            val pos = if (player.currentMediaItem?.mediaId == currentId) player.currentPosition else playlist.positionMs
            val playing = playlist.status == PlayStatus.PLAYING && player.playWhenReady
            android.util.Log.i("PhosphorAuto", "setMediaItems count=${items.size} index=$index reason=sync")
            player.setMediaItems(items, index, pos.coerceAtLeast(0))
            player.prepare()
            if (playing) player.play() else if (playlist.status != PlayStatus.PLAYING) player.pause()
            applying = false
            ensureQueueTitle()
        }

        fun seekFraction(fraction: Float) {
            val duration = player.duration.takeIf { it > 0 } ?: playlist.current()?.durationMs ?: 0L
            val ms = (duration * fraction.coerceIn(0f, 1f)).toLong()
            playlist.seekTo(ms)
            player.seekTo(ms)
            changed()
        }

        fun updateVolume(value: Int) {
            volume = value.coerceIn(0, 100)
            player.volume = volume / 100f
            saveSoon()
            changed()
        }

        fun updateBalance(value: Int) {
            balance = value.coerceIn(-100, 100)
            // ExoPlayer has no balance control. The skin slider still moves and is persisted.
            // A Stereo balance would need a custom audio processor; see LIMITATIONS.
            saveSoon()
            changed()
        }

        fun setBand(index: Int, value: Int) {
            val slot = if (index < 0) 0 else index + 1
            if (slot !in bands.indices) return
            bands[slot] = value.coerceIn(0, 100)
            if (eqAuto) tamePreamp()
            applyEq()
            saveSoon()
            changed()
        }

        fun applyPreset(values: IntArray) {
            values.copyInto(bands, endIndex = minOf(values.size, bands.size))
            applyEq()
            saveSoon()
            changed()
        }

        fun toggleShuffle() {
            playlist.toggleShuffle()
            saveSoon()
            changed()
        }

        fun cycleRepeat(): RepeatMode {
            val mode = playlist.cycleRepeat()
            saveSoon()
            changed()
            return mode
        }

        fun toggleEqPower() {
            eqOn = !eqOn
            applyEq()
            saveSoon()
            changed()
        }

        fun toggleAuto() {
            eqAuto = !eqAuto
            if (eqAuto) tamePreamp()
            applyEq()
            saveSoon()
            changed()
        }

        fun addTracks(tracks: List<Track>, playNow: Boolean) {
            val timed = withDurations(context, tracks)
            val start = playlist.tracks().size
            playlist.add(timed)
            if (playNow) {
                playlist.playAt(start)
                playCurrent(keepPosition = false)
            }
            saveSoon()
            changed()
        }

        fun notePosition() {
            if (player.isPlaying) playlist.notePosition(player.currentPosition)
        }

        /** The extractor learned a length the row did not have at add time. */
        private fun noteLearnedDuration() {
            if (applying) return
            val ms = player.duration
            if (ms <= 0L) return
            val index = playlist.currentIndex
            if (index < 0 || index != player.currentMediaItemIndex) return
            if (!playlist.learnDuration(index, ms)) return
            Log.i(TAG, "duration learned index=$index ms=$ms")
            saveSoon()
            changed()
        }

        /**
         * [wanted] is the spectrum or scope being on. [permitted] is RECORD_AUDIO.
         * Capture still waits for playback, a foreground screen, and a real session id.
         * The plugin pane does not use this effect; it reads [drainPluginPcm].
         */
        fun setVisDesired(wanted: Boolean, permitted: Boolean) {
            visWanted = wanted
            visPermitted = permitted
            syncVisualizer()
        }

        fun setVisHost(foreground: Boolean, screenOn: Boolean) {
            visForeground = foreground
            visScreenOn = screenOn
            syncVisualizer()
        }

        /** Drop the effect and open it again. Used for a new track, a new session, and a skin change. */
        fun rebindVisualizer(reason: String) {
            val sid = liveSessionId()
            Log.i(TAG, "vis rebind reason=$reason session=$sid")
            synchronized(visLock) { releaseVisLocked() }
            lastVisKey = ""
            syncVisualizer()
        }

        /**
         * Interleaved stereo PCM since the last call, for the preset, scope, plasma, and Morning Route panes.
         * Returns frames, not floats. Not the skin well.
         */
        fun drainPluginPcm(dest: FloatArray): Int = visTap.drain(dest)

        /**
         * One animation frame. Polls the latest FFT (the platform callback is only ~20 Hz)
         * and lets peaks fall on the frames in between. Returns true while capture is live
         * or the caps are still falling.
         */
        fun advanceVis(nowMs: Long): Boolean {
            var fft: ByteArray? = null
            var wave: ByteArray? = null
            var live = false
            val vis = synchronized(visLock) { visualizer }
            if (vis != null) {
                try {
                    live = vis.enabled
                    if (live) {
                        val n = vis.captureSize.coerceAtLeast(128)
                        if (pollFft.size != n) pollFft = ByteArray(n)
                        if (pollWave.size != n) pollWave = ByteArray(n)
                        if (vis.getFft(pollFft) == Visualizer.SUCCESS) fft = pollFft
                        if (vis.getWaveForm(pollWave) == Visualizer.SUCCESS) wave = pollWave
                        visPolls++
                    }
                } catch (t: Throwable) {
                    if (!loggedReadFail) {
                        loggedReadFail = true
                        Log.w(TAG, "vis read failed ${t.javaClass.simpleName}: ${t.message}")
                    }
                }
            }
            val heard = synchronized(fftLock) { listenerFft }
            if (heard != null && (fft == null || peakAbs(fft) < 1 && peakAbs(heard) >= 1)) fft = heard
            if (wave == null) wave = synchronized(fftLock) { listenerWave }
            if (fft != null && live) {
                spectrum.ingestFft(fft, nowMs)
                logVis(fft, nowMs)
            } else {
                spectrum.step(nowMs)
            }
            if (wave != null && live) spectrum.ingestWave(wave)
            spectrum.copyInto(visBars, visWave, visPeaks)
            return live || !spectrum.isSettled()
        }

        fun copyVis(bars: IntArray, wave: IntArray, peaks: IntArray) {
            spectrum.copyInto(bars, wave, peaks)
        }

        fun pollMetadata() {
            publishFormat()
        }

        /** Writes the skin id to app-private storage before returning, then flushes preferences. */
        fun updateSkin(id: String) {
            skinId = id
            skinSelection.write(id)
            Log.i("Phosphor", "skin persisted id=$id")
            artSkin = null
            artSkinId = null
            saveNow()
            rebindVisualizer("skin")
            refreshAutoSkin()
            refreshLockArt()
        }

        fun saveSoon() {
            val snapshot = capture()
            val generation = saveGate.issue()
            scope.launch(Dispatchers.IO) {
                saveMutex.withLock {
                    if (saveGate.shouldSkip(generation)) return@withLock
                    store.save(snapshot)
                    saveGate.markFinished(generation)
                }
            }
        }

        fun saveNow() {
            val snapshot = capture()
            val generation = saveGate.issue()
            runBlocking(Dispatchers.IO) {
                saveMutex.withLock {
                    if (saveGate.shouldSkip(generation)) return@withLock
                    store.save(snapshot)
                    saveGate.markFinished(generation)
                }
            }
        }

        private fun capture() = PlayerStore.Saved(
            volume = volume,
            balance = balance,
            eqOn = eqOn,
            eqAuto = eqAuto,
            bands = bands.copyOf(),
            shuffle = playlist.shuffle,
            repeat = playlist.repeat,
            remaining = remaining,
            skinId = skinId,
            skinGeneration = skinGeneration,
            scaleFit = scaleFit,
            showEq = showEq,
            showPlaylist = showPlaylist,
            rightPlaylist = rightPlaylist,
            visMode = visModeName,
            visPrompted = visPrompted,
            useEmbeddedArt = useEmbeddedArt,
            positionMs = playlist.positionMs,
            currentIndex = playlist.currentIndex,
            status = playlist.status,
            tracks = playlist.tracks(),
        )

        var skinId: String = "phosphor"
        var skinGeneration: Int = SkinIds.GENERATION
        var skipNotice: String? = null
        var skipNoticeUntil: Long = 0L
        private var recoveries = 0

        fun skipBanner(): String? =
            skipNotice?.takeIf { android.os.SystemClock.elapsedRealtime() < skipNoticeUntil }
        var scaleFit: Boolean = true
        var showEq: Boolean = true
        var showPlaylist: Boolean = true
        var rightPlaylist: Boolean = true

        fun changed() {
            listener?.invoke()
        }

        fun setEqEnabled(on: Boolean) {
            eqOn = on
            applyEq()
            saveSoon()
            changed()
        }

        fun applyEqSpec(spec: String) {
            when {
                spec == "off" -> setEqEnabled(false)
                spec == "on" -> setEqEnabled(true)
                spec.startsWith("preset:") -> {
                    val name = spec.removePrefix("preset:")
                    val row = EqPresets.sliders(name)
                    if (row == null) Log.w(TAG, "eq preset missing $name")
                    else {
                        eqOn = true
                        applyPreset(row)
                    }
                }
                spec.startsWith("on,") -> {
                    val parts = spec.split(',')
                    val hz = parts.getOrNull(1)?.toDoubleOrNull()
                    val slider = parts.getOrNull(2)?.toIntOrNull() ?: 100
                    eqOn = true
                    val index = if (hz == null) -2 else EqBandMapper.winampHz.indexOfFirst { it == hz }
                    if (index >= 0) setBand(index, slider) else {
                        applyEq()
                        saveSoon()
                        changed()
                    }
                }
                else -> Log.w(TAG, "eq spec ignored $spec")
            }
        }

        fun carControllerChanged(delta: Int) {
            carControllers = (carControllers + delta).coerceAtLeast(0)
            val connected = carControllers > 0
            if (connected == carConnected) return
            carConnected = connected
            Log.i(TAG, "android auto connected=$connected")
            if (!connected) {
                phoneOutput.onRouteLost("android auto disconnect")
                Log.i(
                    TAG,
                    "android auto disconnected, player kept state=${player.playbackState} ready=${player.playWhenReady}",
                )
            }
            refreshLockArt()
        }

        fun setLockArtEmbedded(embedded: Boolean) {
            useEmbeddedArt = embedded
            saveSoon()
            refreshLockArt()
            changed()
        }

        fun release() {
            synchronized(visLock) { releaseVisLocked() }
            visTap.reset()
        }

        private fun playCurrent(keepPosition: Boolean, autoplay: Boolean = true, resetRoute: Boolean = true) {
            if (playlist.current()?.playable == false && !playlist.moveToPlayable()) {
                applying = true
                player.pause()
                applying = false
                changed()
                return
            }
            val track = playlist.current() ?: return
            applying = true
            player.pauseAtEndOfMediaItems = true
            val items = itemsFor(timelineSource, playlist.tracks())
            val index = playlist.currentIndex.coerceIn(0, items.lastIndex)
            val pos = if (keepPosition) playlist.positionMs.coerceAtLeast(0) else 0L
            val same = sameTimeline(items)
            val resume = autoplay && playlist.status == PlayStatus.PLAYING
            if (!same) {
                android.util.Log.i("PhosphorAuto", "setMediaItems count=${items.size} index=$index reason=play")
                player.setMediaItems(items, index, pos)
                player.prepare()
                if (resetRoute) phoneOutput.clearRouteLost()
                if (resume) player.play() else player.pause()
            } else if (phoneOutput.needsRebuild(player)) {
                phoneOutput.rebuild(player, resume)
            } else {
                if (player.currentMediaItemIndex != index || !keepPosition) {
                    player.seekTo(index, pos)
                }
                if (resume) player.play() else player.pause()
            }
            applying = false
            ensureQueueTitle()
            onNowPlayingChanged?.invoke()
            noteForeground()
            loadTags(track)
            runCatching { rebindVisualizer("track") }.onFailure { Log.w(TAG, "vis rebind failed ${it.message}") }
            saveSoon()
            changed()
        }

        private fun itemsFor(source: String, tracks: List<Track>): List<MediaItem> {
            // Artwork bytes on a timeline item make Media3 decode them and call setQueue
            // again when the bitmaps finish. A stable URI is enough for the skin still.
            val face = SkinArtStore.uri(SkinArtStore.FACE)
            return tracks.mapIndexed { index, track ->
                val parsed = runCatching { Uri.parse(track.uri) }.getOrNull()
                val playUri = if (parsed == null) track.uri else ContentWma.resolve(context, parsed).toString()
                MediaItem.Builder()
                    .setUri(playUri)
                    .setMediaId(AutoCatalog.itemId(source, index))
                    .setTag(if (track.playable) "play" else "skip")
                    .setMediaMetadata(metadataFor(track, face))
                    .build()
            }
        }

        private fun sameTimeline(items: List<MediaItem>): Boolean {
            if (player.mediaItemCount != items.size) return false
            for (i in items.indices) {
                val have = player.getMediaItemAt(i)
                val want = items[i]
                if (have.mediaId != want.mediaId) return false
                if (have.localConfiguration?.uri != want.localConfiguration?.uri) return false
                if (have.localConfiguration?.tag != want.localConfiguration?.tag) return false
                if ((have.mediaMetadata.durationMs ?: -1L) != (want.mediaMetadata.durationMs ?: -1L)) return false
            }
            return true
        }

        private fun failedWindow(error: PlaybackException): Int {
            val exo = error as? ExoPlaybackException ?: return playlist.currentIndex
            val uid = exo.mediaPeriodId?.periodUid ?: return playlist.currentIndex
            val timeline = player.currentTimeline
            val periodIndex = timeline.getIndexOfPeriod(uid)
            if (periodIndex == C.INDEX_UNSET) return playlist.currentIndex
            return timeline.getPeriod(periodIndex, Timeline.Period()).windowIndex
        }

        private fun ensureQueueTitle() {
            if (player.playlistMetadata.title?.toString() == "Now Playing Queue") return
            player.setPlaylistMetadata(MediaMetadata.Builder().setTitle("Now Playing Queue").build())
        }

        private fun metadataFor(track: Track, artwork: Uri? = null): MediaMetadata {
            val metadata = MediaMetadata.Builder()
                .setTitle(track.title.ifBlank { "Untitled" })
                .setArtist(track.artist)
                .setAlbumTitle(track.album)
                .setDurationMs(TrackText.queueMs(track.durationMs))
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            if (artwork != null) metadata.setArtworkUri(artwork)
            return metadata.build()
        }

        private fun loadTags(track: Track) {
            val token = ++artToken
            val uri = runCatching { Uri.parse(track.uri) }.getOrNull()
            scope.launch(Dispatchers.IO) {
                var foundArtist = track.artist
                var foundAlbum = track.album
                var picture: ByteArray? = null
                if (uri != null) {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(context, uri)
                        foundArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: foundArtist
                        foundAlbum = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM) ?: foundAlbum
                        picture = retriever.embeddedPicture
                    } catch (_: Throwable) {
                        // Unreadable tags still leave the filename title in the playlist.
                    } finally {
                        runCatching { retriever.release() }
                    }
                }
                val lock = runCatching { lockArtBytes(track, foundArtist, foundAlbum, picture) }.getOrNull()
                val bytes = runCatching {
                    AutoArtwork.forSession(picture, lock, SkinArtStore.bytes(SkinArtStore.FACE))
                }.getOrElse {
                    Log.w(TAG, "lock art failed ${it.message}")
                    null
                }
                withContext(Dispatchers.Main) {
                    if (token != artToken) return@withContext
                    artist = foundArtist
                    album = foundAlbum
                    art = picture
                    if (bytes != null) publishArtwork(track, bytes)
                    changed()
                }
            }
        }

        fun refreshLockArt() {
            val track = playlist.current() ?: return
            loadTags(track)
        }

        private fun lockArtBytes(track: Track, artistName: String, albumName: String, picture: ByteArray?): ByteArray {
            if (useEmbeddedArt && picture != null && picture.isNotEmpty()) {
                Log.i(TAG, "lock art embedded bytes=${picture.size} track=${track.id}")
                lastLockArt = picture
                return picture
            }
            if (useEmbeddedArt) Log.i(TAG, "lock art no embedded picture, using skin font track=${track.id}")
            val key = ArtworkCacheKey(track.id, skinId, ARTWORK_RENDERER_VERSION)
            artwork.get(key)?.let {
                Log.i(TAG, "lock art cache hit bytes=${it.size} track=${track.id} skin=$skinId")
                lastLockArt = it
                return it
            }
            val skin = skinForArt()
            val text = skin.sheet("text") ?: skins.fallback.sheet("text")
                ?: error("skin has no text.bmp")
            val digits = skin.sheet("nums_ex") ?: skin.sheet("numbers") ?: skins.fallback.sheet("nums_ex")
            val portrait = skin.sheet("head")
            val background = if (portrait != null) {
                0xFF76D61C.toInt()
            } else {
                LockScreenCard.backgroundOf(skin.sheet("main"), skin.playlist.normalBg)
            }
            val pixels = LockScreenCard.render(
                text = text,
                digits = digits,
                background = background,
                border = skin.playlist.normal,
                title = track.title,
                artist = artistName,
                album = albumName,
                duration = clock(track.durationMs),
                portrait = portrait,
            )
            val png = encodeArgbPng(pixels, LockScreenCard.SIZE)
            artwork.put(key, png)
            lastLockArt = png
            Log.i(TAG, "lock art generated bytes=${png.size} track=${track.id} skin=$skinId")
            return png
        }

        private fun skinForArt(): LoadedSkin {
            val cached = artSkin
            if (cached != null && artSkinId == skinId) return cached
            val loaded = skins.load(skinId)
            artSkin = loaded
            artSkinId = skinId
            return loaded
        }

        /** Rebuild Auto's icons and the main-window fallback, then point the timeline at the new URIs. */
        fun refreshAutoSkin() {
            val skin = runCatching { skinForArt() }.getOrElse {
                Log.w(TAG, "auto skin failed ${it.message}")
                return
            }
            val palette = AutoSkinPalette.from(skin.playlist, skin.visColors, skin.sheet("main"))
            SkinArtStore.put(SkinArtStore.NOW_PLAYING, encodeArgbPng(AutoSkinIcons.nowPlaying(palette), AutoSkinIcons.SIZE))
            SkinArtStore.put(SkinArtStore.ALL_SONGS, encodeArgbPng(AutoSkinIcons.allSongs(palette), AutoSkinIcons.SIZE))
            SkinArtStore.put(SkinArtStore.TRACK, encodeArgbPng(AutoSkinIcons.track(palette), AutoSkinIcons.SIZE))
            SkinArtStore.put(SkinArtStore.FOLDERS, encodeArgbPng(AutoSkinIcons.folders(palette), AutoSkinIcons.SIZE))
            SkinArtStore.put(SkinArtStore.PLAYLISTS, encodeArgbPng(AutoSkinIcons.playlists(palette), AutoSkinIcons.SIZE))
            SkinArtStore.put(SkinArtStore.FACE, renderMainFace(skin))
            SkinArtStore.bump()
            SkinArtStore.grant(context)
            Log.i(TAG, "auto skin art id=$skinId gen=${SkinArtStore.generation}")
        }

        private fun renderMainFace(skin: LoadedSkin): ByteArray {
            val state = RenderState(
                status = TransportStatus.PLAYING,
                title = skin.name.ifBlank { "AMPINATOR" },
                volume = volume,
                balance = balance,
                shuffle = playlist.shuffle,
                repeatOn = playlist.repeat != RepeatMode.OFF,
                eqOn = eqOn,
                eqAuto = eqAuto,
                bands = bands.copyOf(),
                eqVisible = showEq,
                plVisible = showPlaylist,
            )
            val buffer = ArgbBuffer(MainGeom.W, MainGeom.H)
            val fallback = skins.fallback
            buffer.draw(FrameComposer.main(state, skin.visColors, skin.sheet("nums_ex") != null)) { name ->
                skin.sheet(name) ?: fallback.sheet(name)
            }
            val scaled = AutoSkinIcons.scale(buffer.pixels, buffer.width, buffer.height, 2)
            return encodeArgbPng(scaled, buffer.width * 2, buffer.height * 2)
        }

        private fun publishArtwork(track: Track, bytes: ByteArray) {
            // Kept for the notification. The live media item is not replaced: that calls
            // MediaSessionCompat.setQueue and Android Auto jumps the queue to the top.
            lastLockArt = bytes
            android.util.Log.i(
                "PhosphorAuto",
                "artwork cached track=${track.id} bytes=${bytes.size} replaceMediaItem=false",
            )
            onNowPlayingChanged?.invoke()
        }

        private fun noteForeground() {
            onForeground(wantsForeground())
        }

        private fun clock(ms: Long): String = TrackText.clock(ms)

        private fun publishFormat() {
            val format = player.audioFormat
            if (format != null) {
                val bits = format.bitrate
                kbps = if (bits > 0) (bits / 1000).coerceAtMost(999).toString() else ""
                khz = if (format.sampleRate > 0) (format.sampleRate / 1000).toString() else ""
                channels = format.channelCount
            }
        }

        private fun applyEq() {
            eq.setFromSliders(eqOn, bands)
            Log.i(TAG, "eq apply on=$eqOn preamp=${bands[0]} bands=${bands.copyOfRange(1, 11).joinToString(",")}")
        }

        /** When Auto is on, pull the preamp down if the bands are mostly boosted so the sum clips less. */
        private fun tamePreamp() {
            val average = (1..10).map { bands[it] }.average()
            if (average > 60) bands[0] = (bands[0] - (average - 60)).roundToInt().coerceIn(0, 100)
        }

        private fun liveSessionId(): Int {
            val fromPlayer = player.audioSessionId
            return if (fromPlayer != 0) fromPlayer else sessionId
        }

        private fun syncVisualizer() {
            val sid = liveSessionId()
            if (sid != 0) sessionId = sid
            val playing = player.isPlaying
            val capture = VisCapturePolicy.shouldCapture(
                modeOff = !visWanted,
                playing = playing,
                foreground = visForeground,
                screenOn = visScreenOn,
                sessionId = sid,
                permitted = visPermitted,
            )
            val key = "$capture:$sid:$visWanted:$playing:$visForeground:$visScreenOn:$visPermitted"
            val missing = synchronized(visLock) { capture && (visualizer == null || boundSession != sid) }
            if (key == lastVisKey && !missing) return
            if (key != lastVisKey) {
                lastVisKey = key
                Log.i(
                    TAG,
                    "vis capture=$capture session=$sid wanted=$visWanted playing=$playing fg=$visForeground screen=$visScreenOn perm=$visPermitted",
                )
            }
            synchronized(visLock) {
                if (!capture) {
                    releaseVisLocked()
                    return
                }
                if (visualizer != null && boundSession == sid) return
                releaseVisLocked()
                attachVisLocked(sid)
                if (visualizer == null) lastVisKey = ""
            }
        }

        private fun attachVisLocked(sid: Int) {
            if (sid == 0) {
                Log.w(TAG, "vis refused session 0")
                return
            }
            try {
                val vis = Visualizer(sid)
                val range = Visualizer.getCaptureSizeRange()
                var size = range[1]
                while (size > 1024 && size / 2 >= range[0]) size /= 2
                vis.captureSize = size
                val rate = Visualizer.getMaxCaptureRate().coerceAtLeast(1000)
                val callback = object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(visualizer: Visualizer, waveform: ByteArray, samplingRate: Int) {
                        synchronized(fftLock) { listenerWave = waveform.copyOf() }
                    }

                    override fun onFftDataCapture(visualizer: Visualizer, fft: ByteArray, samplingRate: Int) {
                        synchronized(fftLock) {
                            listenerFft = fft.copyOf()
                            listenerCallbacks++
                        }
                    }
                }
                try {
                    vis.setDataCaptureListener(callback, rate, true, true)
                } catch (t: Throwable) {
                    Log.w(TAG, "vis rate $rate failed (${t.message}), retrying slower")
                    vis.setDataCaptureListener(callback, (rate / 2).coerceAtLeast(1000), true, true)
                }
                vis.enabled = true
                visualizer = vis
                boundSession = sid
                loggedReadFail = false
                loggedFrame = false
                Log.i(TAG, "vis attached session=$sid size=$size rate=$rate")
            } catch (t: Throwable) {
                visualizer = null
                boundSession = 0
                Log.w(TAG, "vis attach failed session=$sid ${t.javaClass.simpleName}: ${t.message}")
            }
        }

        private fun releaseVisLocked() {
            val vis = visualizer ?: return
            visualizer = null
            boundSession = 0
            synchronized(fftLock) {
                listenerFft = null
                listenerWave = null
            }
            runCatching { vis.enabled = false }
            runCatching { vis.release() }
        }

        private fun logVis(fft: ByteArray, nowMs: Long) {
            if (nowMs - lastVisLogMs < 1000L) return
            val max = spectrum.maxMagnitude(fft)
            val bars = spectrum.barHeights()
            val head = fft.take(8).joinToString(",") { it.toInt().toString() }
            Log.i(
                TAG,
                "vis fft max=${"%.1f".format(max)} session=$boundSession polls=$visPolls callbacks=$listenerCallbacks head=$head bars=${bars.joinToString(",")}",
            )
            if (!loggedFrame && max >= 1f) {
                loggedFrame = true
                Log.i(TAG, "vis frame peaks=${spectrum.peakHeights().joinToString(",")} wave0=${spectrum.waveSamples().firstOrNull()}")
            }
            lastVisLogMs = nowMs
            visPolls = 0
        }

        private fun peakAbs(fft: ByteArray): Int {
            var max = 0
            for (b in fft) max = maxOf(max, abs(b.toInt()))
            return max
        }
    }

    private val autoBrowse = AutoBrowse(
        scope = scope,
        dispatcher = Dispatchers.IO,
        contentKey = { parentId -> browseContentKey(parentId) },
        entries = { parentId -> browseEntries(parentId) },
        toItem = { entry -> entryItem(entry) },
        root = { rootItem() },
        parentOf = { mediaId -> browseParentOf(mediaId) },
    )

    private val libraryCallback = object : MediaLibrarySession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            if (AutoCatalog.isAutomotiveController(controller.packageName) && ::bridge.isInitialized) {
                Log.i(TAG, "android auto connect ${controller.packageName}")
                bridge.carControllerChanged(1)
                bridge.refreshAutoSkin()
            }
            val accepted = super.onConnect(session, controller)
            val playerCommands = accepted.availablePlayerCommands.buildUpon()
                .add(Player.COMMAND_GET_TIMELINE)
                .add(Player.COMMAND_SEEK_TO_MEDIA_ITEM)
                .build()
            val sessionCommands = accepted.availableSessionCommands.buildUpon()
            for (command in AutoButtons.commands()) sessionCommands.add(command)
            return MediaSession.ConnectionResult.accept(sessionCommands.build(), playerCommands)
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            val mediaId = args.getString(MediaConstants.EXTRA_KEY_MEDIA_ID)
                ?: args.getString(MediaConstants.EXTRAS_KEY_MEDIA_ID_COMPAT)
            val future = SettableFuture.create<SessionResult>()
            scope.launch(Dispatchers.IO) {
                try {
                    handleCustom(customCommand.customAction, mediaId)
                    future.set(SessionResult(SessionResult.RESULT_SUCCESS))
                } catch (t: Throwable) {
                    Log.w(TAG, "auto command failed ${t.message}")
                    future.set(SessionResult(SessionResult.RESULT_ERROR_UNKNOWN))
                }
            }
            return future
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> {
            val future = SettableFuture.create<LibraryResult<Void>>()
            scope.launch(Dispatchers.IO) {
                val hits = AutoCatalog.search(loadLibraryTracks(), query)
                searchQuery = query
                searchHits = hits
                session.notifySearchResultChanged(browser, query, hits.size, params)
                future.set(LibraryResult.ofVoid(params))
            }
            return future
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            scope.launch(Dispatchers.IO) {
                val hits = if (query == searchQuery) searchHits else AutoCatalog.search(loadLibraryTracks(), query).also {
                    searchQuery = query
                    searchHits = it
                }
                val entries = hits.mapIndexed { index, track ->
                    AutoCatalog.Entry(
                        id = AutoCatalog.itemId("found", index),
                        title = track.title.ifBlank { "Untitled" },
                        playable = true,
                        artist = AutoCatalog.shownSubtitle(track.artist),
                        album = track.album,
                    )
                }
                future.set(LibraryResult.ofItemList(pageOf(entries, page, pageSize).map { entryItem(it) }, params))
            }
            return future
        }

        override fun onDisconnected(session: MediaSession, controller: MediaSession.ControllerInfo) {
            if (AutoCatalog.isAutomotiveController(controller.packageName) && ::bridge.isInitialized) {
                Log.i(TAG, "android auto disconnect ${controller.packageName} player kept")
                bridge.carControllerChanged(-1)
            }
            super.onDisconnected(session, controller)
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> = autoBrowse.onGetLibraryRoot(params)

        override fun onSubscribe(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> = autoBrowse.onSubscribe(parentId, params)

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            autoBrowse.onGetChildren(parentId, page, pageSize, params)

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = autoBrowse.onGetItem(mediaId)

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            val requested = mediaItems.toList()
            scope.launch(Dispatchers.IO) {
                try {
                    val expanded = expandPlayback(requested, startIndex, startPositionMs)
                    future.set(expanded)
                } catch (t: Throwable) {
                    Log.w(TAG, "auto set media failed ${t.message}")
                    future.setException(t)
                }
            }
            return future
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<List<MediaItem>> {
            val future = SettableFuture.create<List<MediaItem>>()
            scope.launch(Dispatchers.IO) {
                try {
                    val expanded = expandPlayback(mediaItems, 0, 0L)
                    future.set(expanded.mediaItems)
                } catch (t: Throwable) {
                    future.setException(t)
                }
            }
            return future
        }
    }

    private suspend fun handleCustom(action: String, mediaId: String?) {
        if (!::bridge.isInitialized) return
        when (action) {
            AutoCatalog.SAVE -> withContext(Dispatchers.Main) { bridge.saveCarPlaylist() }
            AutoCatalog.REMOVE -> {
                val index = mediaId?.let { queueIndex(it) }
                withContext(Dispatchers.Main) {
                    bridge.removeQueued(index ?: bridge.playlist.currentIndex)
                }
            }
            AutoCatalog.ADD, AutoCatalog.PLAY_NEXT -> {
                val id = mediaId ?: return
                val resolved = resolveId(id) ?: return
                val tracks = when (resolved.edit) {
                    AutoCatalog.Edit.REPLACE -> listOfNotNull(resolved.tracks.getOrNull(resolved.startIndex))
                    else -> resolved.tracks
                }
                withContext(Dispatchers.Main) {
                    bridge.enqueue(tracks, next = action == AutoCatalog.PLAY_NEXT)
                }
            }
        }
    }

    private fun queueIndex(mediaId: String): Int? {
        val prefix = if (mediaId.startsWith("drop:")) "drop:" else if (mediaId.startsWith("queue:")) "queue:" else return null
        return mediaId.removePrefix(prefix).toIntOrNull()
    }

    private suspend fun browseEntries(parentId: String): List<AutoCatalog.Entry> {
        AutoCatalog.optionsFor(parentId)?.let { return it }
        val queueState = withContext(Dispatchers.Main) {
            val queue = if (::bridge.isInitialized) bridge.playlist.tracks() else emptyList()
            val index = if (::bridge.isInitialized) bridge.playlist.currentIndex else 0
            queue to index
        }
        val catalog = if (needsCatalog(parentId)) catalog() else null
        return when {
            parentId == AutoCatalog.ROOT -> AutoCatalog.rootEntries()
            parentId == AutoCatalog.NOW_PLAYING -> AutoCatalog.nowPlayingEntries(queueState.first)
            parentId.startsWith("qpage:") -> AutoCatalog.queuePage(queueState.first, parentId.removePrefix("qpage:").toIntOrNull() ?: 0)
            parentId == AutoCatalog.ALL_SONGS -> AutoCatalog.allSongsEntries(catalog?.tracks.orEmpty())
            parentId.startsWith("spage:") -> letterSongs(catalog?.tracks.orEmpty(), parentId.removePrefix("spage:"))
            parentId == AutoCatalog.ALBUMS -> AutoCatalog.albumsTab(catalog?.albums.orEmpty())
            parentId.startsWith("aletter:") -> albumsInLetter(catalog?.albums.orEmpty(), parentId.removePrefix("aletter:"))
            parentId.startsWith("album:") -> {
                val key = AutoCatalog.decode(parentId.removePrefix("album:"))
                catalog?.albums?.firstOrNull { it.key == key }?.let { AutoCatalog.albumChildren(it) }.orEmpty()
            }
            parentId.startsWith("apage:") -> pagedGroup(catalog?.albums.orEmpty(), parentId.removePrefix("apage:")) { group, start ->
                AutoCatalog.albumPage(group, start)
            }
            parentId == AutoCatalog.ARTISTS -> AutoCatalog.artistsTab(catalog?.artists.orEmpty())
            parentId.startsWith("rletter:") -> artistsInLetter(catalog?.artists.orEmpty(), parentId.removePrefix("rletter:"))
            parentId.startsWith("artist:") -> {
                val key = AutoCatalog.decode(parentId.removePrefix("artist:"))
                catalog?.artists?.firstOrNull { it.key == key }?.let { AutoCatalog.artistChildren(it) }.orEmpty()
            }
            parentId.startsWith("rpage:") -> pagedGroup(catalog?.artists.orEmpty(), parentId.removePrefix("rpage:")) { group, start ->
                AutoCatalog.artistPage(group, start)
            }
            parentId == AutoCatalog.FOLDERS -> AutoCatalog.foldersTab(catalog?.folders.orEmpty())
            parentId.startsWith("fletter:") -> foldersInLetter(catalog?.folders.orEmpty(), parentId.removePrefix("fletter:"))
            parentId.startsWith("fold:") -> {
                val key = AutoCatalog.decode(parentId.removePrefix("fold:"))
                catalog?.folders?.firstOrNull { it.key == key }?.let { AutoCatalog.folderChildren(it) }.orEmpty()
            }
            parentId.startsWith("fpage:") -> pagedGroup(catalog?.folders.orEmpty(), parentId.removePrefix("fpage:")) { group, start ->
                AutoCatalog.folderPage(group, start)
            }
            parentId == AutoCatalog.PLAYLISTS -> {
                val lists = loadPlaylists()
                if (lists.size <= AutoCatalog.PAGE_THRESHOLD) AutoCatalog.groupList(lists, "pl")
                else lists.map { AutoCatalog.Entry("pl:${AutoCatalog.encode(it.key)}", it.title, playable = true, browsable = true) }
            }
            parentId.startsWith("pl:") -> {
                val key = AutoCatalog.decode(parentId.removePrefix("pl:"))
                loadPlaylists().firstOrNull { it.key == key }?.let { AutoCatalog.playlistChildren(it) }.orEmpty()
            }
            else -> emptyList()
        }
    }

    private fun needsCatalog(parentId: String): Boolean {
        return parentId == AutoCatalog.ALL_SONGS || parentId == AutoCatalog.ALBUMS || parentId == AutoCatalog.ARTISTS ||
            parentId == AutoCatalog.FOLDERS || parentId.startsWith("spage:") || parentId.startsWith("aletter:") ||
            parentId.startsWith("album") || parentId.startsWith("apage:") || parentId.startsWith("rletter:") ||
            parentId.startsWith("artist") || parentId.startsWith("rpage:") || parentId.startsWith("fletter:") ||
            parentId.startsWith("fold") || parentId.startsWith("fpage:")
    }

    private fun letterSongs(library: List<Track>, rest: String): List<AutoCatalog.Entry> {
        val cut = rest.lastIndexOf(':')
        return if (cut > 0 && rest.substring(cut + 1).all { it.isDigit() }) {
            AutoCatalog.letterPage(library, rest.substring(0, cut), rest.substring(cut + 1).toInt())
        } else {
            AutoCatalog.letterNode(library, rest)
        }
    }

    private fun albumsInLetter(albums: List<AutoCatalog.TrackGroup>, letter: String): List<AutoCatalog.Entry> {
        return albums.filter { AutoCatalog.letter(it.title) == letter }.map { AutoCatalog.albumEntry(it) }
    }

    private fun artistsInLetter(artists: List<AutoCatalog.TrackGroup>, letter: String): List<AutoCatalog.Entry> {
        return artists.filter { AutoCatalog.letter(it.title) == letter }.map { AutoCatalog.artistEntry(it) }
    }

    private fun foldersInLetter(folders: List<AutoCatalog.TrackGroup>, letter: String): List<AutoCatalog.Entry> {
        return AutoCatalog.groupList(folders.filter { AutoCatalog.letter(it.title) == letter }, "fold")
    }

    private fun pagedGroup(
        groups: List<AutoCatalog.TrackGroup>,
        rest: String,
        page: (AutoCatalog.TrackGroup, Int) -> List<AutoCatalog.Entry>,
    ): List<AutoCatalog.Entry> {
        val cut = rest.lastIndexOf(':')
        if (cut <= 0) return emptyList()
        val key = AutoCatalog.decode(rest.substring(0, cut))
        val start = rest.substring(cut + 1).toIntOrNull() ?: return emptyList()
        val group = groups.firstOrNull { it.key == key } ?: return emptyList()
        return page(group, start)
    }

    private suspend fun resolveId(id: String): AutoCatalog.ResolvedPlayback? {
        val queueState = withContext(Dispatchers.Main) {
            if (!::bridge.isInitialized) emptyList<Track>() to -1
            else bridge.playlist.tracks() to bridge.playlist.currentIndex
        }
        val catalog = if (
            id.startsWith("fold") || id.startsWith("album") || id.startsWith("artist") ||
            id == AutoCatalog.ALL_SONGS || id.startsWith("${AutoCatalog.LIBRARY}:") || id.startsWith("found:")
        ) catalog() else null
        val lists = if (id.startsWith("pl:") || id.startsWith("plplay:")) loadPlaylists() else emptyList()
        val hits = if (id.startsWith("found:")) searchHits else emptyList()
        return AutoCatalog.resolve(
            id,
            queueState.first,
            catalog?.tracks.orEmpty(),
            queueState.second,
            catalog?.folders.orEmpty(),
            lists,
            hits,
            catalog?.albums.orEmpty(),
            catalog?.artists.orEmpty(),
        )
    }

    private suspend fun expandPlayback(
        requested: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): MediaSession.MediaItemsWithStartPosition {
        val id = requested.firstOrNull()?.mediaId.orEmpty()
        val resolved = resolveId(id)
        if (resolved == null || !::bridge.isInitialized) {
            return MediaSession.MediaItemsWithStartPosition(requested, startIndex, startPositionMs)
        }
        return withContext(Dispatchers.Main) {
            val position = playerPositionFor(resolved)
            when (resolved.edit) {
                AutoCatalog.Edit.REPLACE -> {
                    val source = if (id == AutoCatalog.ALL_SONGS || id.startsWith("${AutoCatalog.LIBRARY}:")) {
                        AutoCatalog.LIBRARY
                    } else {
                        AutoCatalog.QUEUE
                    }
                    bridge.playResolved(resolved.tracks, resolved.startIndex, source)
                }
                AutoCatalog.Edit.APPEND -> bridge.enqueue(resolved.tracks, next = false)
                AutoCatalog.Edit.PLAY_NEXT -> bridge.enqueue(resolved.tracks, next = true)
                AutoCatalog.Edit.REMOVE -> bridge.removeQueued(resolved.removeIndex)
            }
            val index = bridge.playlist.currentIndex.coerceAtLeast(0)
            MediaSession.MediaItemsWithStartPosition(bridge.timelineSnapshot(), index, position)
        }
    }

    private fun playerPositionFor(resolved: AutoCatalog.ResolvedPlayback): Long {
        val player = mediaSession?.player ?: return 0L
        return when (resolved.edit) {
            AutoCatalog.Edit.REPLACE -> 0L
            AutoCatalog.Edit.REMOVE -> if (resolved.removeIndex == bridge.playlist.currentIndex) 0L else player.currentPosition.coerceAtLeast(0L)
            else -> player.currentPosition.coerceAtLeast(0L)
        }
    }

    private fun rootItem(): MediaItem = BrowseItems.root()

    private fun entryItem(entry: AutoCatalog.Entry): MediaItem = BrowseItems.mediaItem(entry)

    private fun <T> pageOf(items: List<T>, page: Int, pageSize: Int): List<T> =
        AutoCatalog.page(items, page, pageSize)

    private data class Catalog(
        val tracks: List<Track>,
        val albums: List<AutoCatalog.TrackGroup>,
        val artists: List<AutoCatalog.TrackGroup>,
        val folders: List<AutoCatalog.TrackGroup>,
    )

    private val catalogGate = Any()
    private var catalogCache: Catalog? = null
    private var catalogAt = 0L
    private var stampedCatalog: Catalog? = null
    private var stampedLibrary: String = ""
    private val libraryIo = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "phosphor-library").apply { isDaemon = true }
    }
    private val phoneGate = Any()
    @Volatile private var phoneSnapshot: PhoneLibrary.Snapshot? = null
    @Volatile private var phoneStamp: String = ""
    private var phoneLoading = false
    private var phoneAgain = false
    private var deliveredStamp = ""
    @Volatile private var phoneListener: ((PhoneLibrary.Snapshot, String) -> Unit)? = null
    private var libraryObserver: ContentObserver? = null
    private val reloadLibrary = Runnable { requestPhoneCatalog(force = true) }

    private suspend fun browseContentKey(parentId: String): String {
        if (parentId == AutoCatalog.ROOT) return "root"
        return when (AutoCatalog.browseFamily(parentId)) {
            "queue" -> "queue:" + AutoCatalog.queueStamp(currentQueue())
            "playlists" -> "pl:" + playlistStamp()
            else -> "lib:" + libraryStamp()
        }
    }

    private suspend fun currentQueue(): List<Track> = withContext(Dispatchers.Main) {
        if (::bridge.isInitialized) bridge.playlist.tracks() else emptyList()
    }

    private fun libraryStamp(): String {
        val cat = catalog()
        if (cat === stampedCatalog) return stampedLibrary
        val stamp = AutoCatalog.libraryStamp(cat.tracks, cat.albums, cat.artists, cat.folders)
        stampedCatalog = cat
        stampedLibrary = stamp
        return stamp
    }

    private fun playlistStamp(): String =
        loadPlaylists().joinToString("\n") { group ->
            group.key + "\t" + group.tracks.joinToString(",") { "${it.id}\t${it.title}\t${it.uri}" }
        }

    private suspend fun browseParentOf(mediaId: String): String? {
        val cat = if (needsCatalog(mediaId) || mediaId.startsWith("album") || mediaId.startsWith("artist") ||
            mediaId.startsWith("fold") || mediaId.startsWith("apage:") || mediaId.startsWith("rpage:") ||
            mediaId.startsWith("fpage:") || mediaId.startsWith("pl")
        ) {
            catalog()
        } else {
            null
        }
        return AutoCatalog.browseParent(
            mediaId,
            cat?.albums.orEmpty(),
            cat?.artists.orEmpty(),
            cat?.folders.orEmpty(),
        )
    }

    private fun catalog(): Catalog {
        val now = SystemClock.elapsedRealtime()
        synchronized(catalogGate) {
            val cached = catalogCache
            if (cached != null && now - catalogAt < 30_000L) return cached
        }
        val built = queryCatalog()
        publishCatalog(built)
        return built
    }

    private fun publishCatalog(built: Catalog) {
        synchronized(catalogGate) {
            catalogCache = built
            catalogAt = SystemClock.elapsedRealtime()
            libraryCount = built.tracks.size
            folderCount = built.folders.size
        }
    }

    private fun loadLibraryTracks(): List<Track> = catalog().tracks

    /**
     * Memory only. The phone UI reads [phoneSnapshot]. Calling this from a tap,
     * a tab, or a scroll must not open MediaStore or a song file.
     */
    private fun phoneCatalog(): PhoneLibrary.Snapshot {
        phoneSnapshot?.let { return it }
        requestPhoneCatalog(force = false)
        return phoneSnapshot ?: PhoneLibrary.Snapshot(emptyList(), emptyList(), emptyList(), emptyList())
    }

    private fun setPhoneCatalogListener(listener: ((PhoneLibrary.Snapshot, String) -> Unit)?) {
        val cached = synchronized(phoneGate) {
            phoneListener = listener
            val snap = phoneSnapshot
            if (listener == null || snap == null) null else snap to phoneStamp
        }
        if (cached != null && listener != null) publishPhone(cached.first, cached.second, listener)
    }

    private fun requestPhoneCatalog(force: Boolean) {
        watchLibrary()
        if (!force) {
            val cached = synchronized(phoneGate) {
                val snap = phoneSnapshot
                if (snap == null) null else Triple(snap, phoneStamp, phoneListener)
            }
            if (cached != null) {
                publishPhone(cached.first, cached.second, cached.third)
                return
            }
        }
        synchronized(phoneGate) {
            if (phoneLoading) {
                if (force) phoneAgain = true
                return
            }
            phoneLoading = true
        }
        libraryIo.execute {
            val started = SystemClock.elapsedRealtime()
            val built = try {
                buildPhoneSnapshot()
            } catch (t: Throwable) {
                Log.w(TAG, "phone library failed ${t.message}")
                null
            }
            if (built == null) {
                val rerun = synchronized(phoneGate) {
                    phoneLoading = false
                    val again = phoneAgain
                    phoneAgain = false
                    again
                }
                if (rerun) requestPhoneCatalog(force = true)
                return@execute
            }
            val stamp = phoneStampOf(built)
            Log.i(
                TAG,
                "phone library tracks=${built.tracks.size} albums=${built.albums.size} ${SystemClock.elapsedRealtime() - started}ms",
            )
            val action = synchronized(phoneGate) {
                phoneSnapshot = built
                phoneStamp = stamp
                phoneLoading = false
                val again = phoneAgain
                phoneAgain = false
                val deliver = stamp != deliveredStamp
                if (deliver) deliveredStamp = stamp
                Triple(deliver, again, phoneListener)
            }
            if (action.first) publishPhone(built, stamp, action.third)
            if (action.second) requestPhoneCatalog(force = true)
        }
    }

    private fun publishPhone(snap: PhoneLibrary.Snapshot, stamp: String, listener: ((PhoneLibrary.Snapshot, String) -> Unit)?) {
        if (listener == null) return
        val deliver = Runnable { if (phoneListener === listener) listener(snap, stamp) }
        if (Looper.myLooper() == Looper.getMainLooper()) deliver.run() else handler.post(deliver)
    }

    private fun buildPhoneSnapshot(): PhoneLibrary.Snapshot {
        val cat = queryCatalog()
        publishCatalog(cat)
        return PhoneLibrary.Snapshot(cat.tracks, cat.albums, cat.artists, cat.folders, loadPlaylists())
    }

    private fun phoneStampOf(snap: PhoneLibrary.Snapshot): String {
        val library = AutoCatalog.libraryStamp(snap.tracks, snap.albums, snap.artists, snap.folders)
        val lists = snap.playlists.joinToString("\n") { group ->
            group.key + "\t" + group.title + "\t" + group.tracks.size
        }
        return library + "\nplaylists\n" + lists
    }

    private fun watchLibrary() {
        if (libraryObserver != null) return
        synchronized(phoneGate) {
            if (libraryObserver != null) return
            val observer = object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    handler.removeCallbacks(reloadLibrary)
                    handler.postDelayed(reloadLibrary, 500L)
                }
            }
            val resolver = contentResolver
            runCatching {
                resolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
            }
            runCatching {
                resolver.registerContentObserver(MediaStore.Files.getContentUri("external"), true, observer)
            }
            libraryObserver = observer
        }
    }

    private fun queryCatalog(): Catalog {
        data class Row(val track: Track, val albumId: Long, val trackNo: Int, val folder: String, val albumArtist: String)
        val rows = ArrayList<Row>()
        try {
            for (hit in DeviceLibrary.load(contentResolver)) {
                val uri = android.net.Uri.parse(hit.uri)
                rows += Row(
                    track = Track(
                        id = hit.id,
                        uri = hit.uri,
                        title = TrackText.clean(hit.title, "Untitled"),
                        artist = TrackText.clean(hit.artist, ""),
                        album = TrackText.clean(hit.album, ""),
                        durationMs = TrackDurationSource.resolve(this, uri, hit.durationMs),
                    ),
                    albumId = hit.albumId,
                    trackNo = hit.trackNo,
                    folder = hit.folder.ifBlank { "Music" },
                    albumArtist = hit.albumArtist,
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "auto library failed ${t.message}")
        }
        val tracks = rows.map { it.track }
        val albums = rows.groupBy { it.albumId }.entries
            .map { (albumId, group) ->
                val first = group.first()
                val title = first.track.album.ifBlank { "Unknown album" }
                val albumArtist = group.firstNotNullOfOrNull { AutoCatalog.shownSubtitle(it.albumArtist).ifEmpty { null } }
                val trackArtist = group.firstNotNullOfOrNull { AutoCatalog.shownSubtitle(it.track.artist).ifEmpty { null } }
                AutoCatalog.TrackGroup(
                    key = albumId.toString(),
                    title = title,
                    tracks = group.sortedBy { it.trackNo }.map { it.track },
                    subtitle = albumArtist ?: trackArtist.orEmpty(),
                )
            }
            .sortedBy { it.title.lowercase() }
        val artists = rows.groupBy { AutoCatalog.shownSubtitle(it.track.artist).ifEmpty { "Unknown artist" } }.entries
            .map { (name, group) ->
                AutoCatalog.TrackGroup(
                    key = name,
                    title = name,
                    tracks = group.sortedWith(compareBy({ it.track.album.lowercase() }, { it.trackNo })).map { it.track },
                )
            }
            .sortedBy { it.title.lowercase() }
        val folders = rows.groupBy { it.folder }.entries
            .sortedBy { it.key.lowercase() }
            .map { (folder, group) ->
                AutoCatalog.TrackGroup(folder, folder.substringAfterLast('/').ifBlank { folder }, group.map { it.track })
            }
        Log.i(TAG, "auto library tracks=${tracks.size} albums=${albums.size} artists=${artists.size} folders=${folders.size}")
        return Catalog(tracks, albums, artists, folders)
    }

    private fun loadPlaylists(): List<AutoCatalog.TrackGroup> {
        val library = if (::bridge.isInitialized) bridge.playlists else PlaylistLibrary(File(filesDir, "playlists"))
        val groups = library?.list().orEmpty().map { file ->
            AutoCatalog.TrackGroup(
                key = file.name,
                title = file.name.removeSuffix(".m3u").removeSuffix(".M3U"),
                tracks = library?.read(file).orEmpty(),
            )
        }
        playlistCount = groups.size
        return groups
    }

    companion object {
        private const val TAG = "Phosphor"
        private const val NOTIF_ID = 1001
        private const val CHANNEL_ID = "default_channel_id"
        private const val BROWSER_SERVICE = "android.media.browse.MediaBrowserService"
    }
}

fun readTrack(context: android.content.Context, uri: Uri): Track {
    val retriever = MediaMetadataRetriever()
    var title = uri.lastPathSegment ?: "Untitled"
    var artist = ""
    var album = ""
    var duration = 0L
    try {
        retriever.setDataSource(context, uri)
        title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) ?: displayName(context, uri) ?: title
        artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty()
        album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty()
        duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } catch (_: Throwable) {
        title = displayName(context, uri) ?: title
    } finally {
        runCatching { retriever.release() }
    }
    return Track(
        0,
        uri.toString(),
        TrackText.clean(title, "Untitled"),
        TrackText.clean(artist, ""),
        TrackText.clean(album, ""),
        TrackDurationSource.resolve(context, uri, duration),
    )
}

fun readEmbeddedArt(context: android.content.Context, uri: Uri): ByteArray? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        retriever.embeddedPicture
    } catch (_: Throwable) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

private fun displayName(context: android.content.Context, uri: Uri): String? =
    runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull()
