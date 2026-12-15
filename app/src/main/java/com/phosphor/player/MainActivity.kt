// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.FrameLayout
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.StrictMode
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.widget.Toast
import java.io.File
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.documentfile.provider.DocumentFile
import com.phosphor.layout.RightPanelContent
import com.phosphor.layout.ScaleMode
import com.phosphor.playback.EqPresets
import com.phosphor.playback.PlayStatus
import com.phosphor.playback.RepeatMode
import com.phosphor.playback.SkinIds
import com.phosphor.playback.SkinSelection
import com.phosphor.playback.PermissionGate
import com.phosphor.playback.PhoneLibrary
import com.phosphor.playback.PlayableAudio
import com.phosphor.playback.TrackText
import com.phosphor.player.data.PlayerStore
import com.phosphor.player.playback.DeviceLibrary
import kotlinx.coroutines.runBlocking
import com.phosphor.playback.AutoCatalog
import com.phosphor.player.playback.PlaybackService
import com.phosphor.player.vis.PluginPaneView
import com.phosphor.player.playback.PlaylistLibrary
import com.phosphor.player.playback.readEmbeddedArt
import com.phosphor.player.playback.readTrack
import com.phosphor.player.skin.SkinLibrary
import com.phosphor.player.ui.LibraryPane
import com.phosphor.player.ui.OverlayModel
import com.phosphor.player.ui.SkinView
import com.phosphor.player.ui.UiEvent
import com.phosphor.skin.Marquee
import com.phosphor.skin.PlRow
import com.phosphor.skin.RenderState
import com.phosphor.skin.SkinControl
import com.phosphor.skin.PlGeom
import com.phosphor.skin.SkinMenu
import com.phosphor.skin.SkinWindow
import com.phosphor.skin.TransportStatus
import com.phosphor.skin.VisFrame
import com.phosphor.skin.VisMode

class MainActivity : ComponentActivity() {
    private lateinit var skins: SkinLibrary
    private lateinit var view: SkinView
    private lateinit var libraryPane: LibraryPane
    private var catalogSource: PlaybackService.LocalBinder? = null
    private var libraryOpen = false
    private var libraryTab = PhoneLibrary.ALBUMS
    private var libraryLocation = ""
    private var libraryQuery = ""
    private var librarySnapshot: PhoneLibrary.Snapshot? = null
    private var libraryStamp: String = ""
    private var denialKey: String? = null
    private var pendingRuntime: String? = null
    private var runtimeInFlight = false
    private val requestQueue = ArrayDeque<String>()
    private val playlistLibrary by lazy { PlaylistLibrary(File(filesDir, "playlists")) }
    private var bridge: PlaybackService.Bridge? = null
    private var skinId = "phosphor"
    private var banner: String? = null
    private var bannerUntil = 0L
    private var marqueeStep = 0
    private var blinkOff = false
    private var focused = SkinWindow.MAIN
    private var shadeMain = false
    private var shadeEq = false
    private var visMode = VisMode.BARS
    private var visPrompt = false
    private var pendingVisMode: VisMode? = null
    private var pendingPlay: String? = null
    private lateinit var plugins: PluginPaneView
    private var pluginPlaceKey = ""
    private val pendingAdds = ArrayDeque<Pair<List<Uri>, Boolean>>()
    private var resumed = false
    private var screenOn = true
    private var visLoop = false
    private val menus = ArrayList<OverlayModel>()
    private var reorderMode = false
    private var menuHeldVis = false
    private var menuHeldFullscreen = false
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            marqueeStep++
            blinkOff = (System.currentTimeMillis() / 500) % 2L == 0L
            bridge?.notePosition()
            bridge?.pollMetadata()
            if (banner != null && System.currentTimeMillis() > bannerUntil) banner = null
            push()
            handler.postDelayed(this, 200)
        }
    }
    private val visFrame = object : Runnable {
        override fun run() {
            if (!visLoop || !resumed) {
                visLoop = false
                return
            }
            val connected = bridge
            if (connected == null || visMode == VisMode.OFF || !hasMic()) {
                visLoop = false
                return
            }
            val keep = connected.advanceVis(SystemClock.uptimeMillis())
            paintVisFrame()
            if (keep) handler.postDelayed(this, 16L) else visLoop = false
        }
    }
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            screenOn = intent?.action != Intent.ACTION_SCREEN_OFF
            Log.i(TAG, "vis screenOn=$screenOn")
            bridge?.setVisHost(resumed, screenOn)
            plugins.screenOn = screenOn
            plugins.setHostRunning(plugins.visibility == android.view.View.VISIBLE)
            if (screenOn && resumed && visMode != VisMode.OFF) startVisLoop()
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val local = binder as PlaybackService.LocalBinder
            catalogSource = local
            val connected = local.bridge()
            bridge = connected
            connected.listener = { push() }
            connected.onSkipMessage = { text ->
                runOnUiThread {
                    if (!isFinishing) Toast.makeText(applicationContext, text, Toast.LENGTH_LONG).show()
                }
            }
            val fromFile = SkinSelection(selectionFile()).read()
            val resolved = SkinIds.resolve(fromFile ?: connected.skinId) { skins.isAvailable(it) }
            if (resolved != connected.skinId) connected.updateSkin(resolved)
            skinId = resolved
            visMode = visModeFrom(connected.visModeName)
            Log.i(TAG, "service connected, skin=$skinId file=$fromFile vis=$visMode")
            maybeExplainVis(fromTap = false)
            plugins.preparePresets(getExternalFilesDir(null) ?: filesDir) { dest ->
                copyAssetDir("presets/milk", dest)
            }
            plugins.drainPcm = { dest -> connected.drainPluginPcm(dest) }
            applyVisCapture()
            playPending()
            flushPendingAdds()
            flushPendingEq()
            local.setPhoneCatalogListener { snap, stamp ->
                if (!isFinishing) applyPhoneCatalog(snap, stamp)
            }
            if (librarySnapshot != null || libraryOpen) {
                local.requestPhoneCatalog(force = librarySnapshot != null)
            }
            if (libraryOpen) bindLibrary(reset = false)
            push()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            bridge?.onSkipMessage = null
            bridge = null
            catalogSource = null
        }
    }

    private val openAudio = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        Log.i(TAG, "picker result count=${uris.size} bridge=${bridge != null}")
        takeReads(uris)
        addUris(uris, playNow = true)
    }
    private val openTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.onFailure { Log.w(TAG, "tree permission not persisted: ${it.message}") }
        val found = ArrayList<Uri>()
        fun walk(doc: DocumentFile) {
            if (doc.isDirectory) doc.listFiles().forEach { walk(it) }
            else if (isPlayable(doc)) found += doc.uri
        }
        DocumentFile.fromTreeUri(this, uri)?.let { walk(it) }
        addUris(found, playNow = bridge?.playlist?.tracks()?.isEmpty() != false)
        banner("ADDED ${found.size}")
    }
    private val openSkin = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        val name = queryName(uri) ?: "imported.wsz"
        val id = skins.import(uri, name)
        if (id == null) banner("SKIN UNREADABLE") else activateSkin(id)
        setRoot(skinOverlay())
        push()
    }
    private val openMilk = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        val name = queryName(uri) ?: "preset.milk"
        val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
        if (bytes == null || !plugins.importMilk(name, bytes)) banner("PRESET UNREADABLE") else banner("PRESET ADDED")
    }
    private val openList = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        val text = contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
        val uris = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }.toList()
        addUris(uris, playNow = false)
        banner("LOADED LIST")
    }
    private val saveList = registerForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri ->
        if (uri == null) return@registerForActivityResult
        val body = buildString {
            append("#EXTM3U\n")
            for (track in bridge?.playlist?.tracks().orEmpty()) {
                append("#EXTINF:${track.durationMs / 1000},${track.artist} - ${track.title}\n")
                append(track.uri).append('\n')
            }
        }
        contentResolver.openOutputStream(uri)?.use { it.write(body.toByteArray()) }
        val name = queryName(uri)?.removeSuffix(".m3u")?.removeSuffix(".M3U") ?: "playlist"
        playlistLibrary.saveText(name, body)
        banner("SAVED LIST")
    }
    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val connected = bridge
        connected?.visPrompted = true
        visPrompt = false
        closeMenus()
        if (granted) {
            visMode = pendingVisMode ?: visMode.takeIf { it != VisMode.OFF } ?: VisMode.BARS
            Log.i(TAG, "vis permission granted mode=$visMode")
            banner(if (visMode == VisMode.BARS) "SPECTRUM" else "SCOPE")
        } else {
            visMode = VisMode.OFF
            Log.i(TAG, "vis permission denied")
            banner("VIS OFF")
        }
        pendingVisMode = null
        connected?.visModeName = visModeName(visMode)
        connected?.saveSoon()
        applyVisCapture()
        markAsked(PERM_MIC)
        refreshPermissions()
        push()
    }

    private val askRuntime = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        val which = pendingRuntime
        pendingRuntime = null
        runtimeInFlight = false
        if (which != null) markAsked(which)
        if (which != null && !granted(permissionFor(which))) showDenied(which)
        else {
            dismissDenial()
            launchNextRequest()
        }
        refreshPermissions()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .detectNetwork()
                    .detectCustomSlowCalls()
                    .penaltyLog()
                    .build(),
            )
        }
        skins = SkinLibrary(this)
        view = SkinView(this)
        view.setBackgroundColor(0xFF000000.toInt())
        view.fallback = skins.fallback
        maybeImportFromIntent(intent)
        maybePlayFromIntent(intent)
        maybeEqFromIntent(intent)
        val selection = SkinSelection(selectionFile())
        val savedPrefs = runBlocking { PlayerStore(this@MainActivity).load() }
        val savedSkin = selection.read()
        val existing = savedPrefs.skinWasSet || savedSkin != null || savedPrefs.tracks.isNotEmpty() || savedPrefs.skinGeneration > 0
        val remembered = savedSkin ?: if (savedPrefs.skinWasSet) savedPrefs.skinId else null
        val migrated = SkinIds.migrate(remembered, savedPrefs.skinGeneration, existing)
        skinId = SkinIds.resolve(migrated) { skins.isAvailable(it) }
        if (savedSkin != skinId) selection.write(skinId)
        if (savedPrefs.skinGeneration < SkinIds.GENERATION || savedPrefs.skinId != skinId || !savedPrefs.skinWasSet) {
            runBlocking { PlayerStore(this@MainActivity).commitSkin(skinId, SkinIds.GENERATION) }
        }
        Log.i(TAG, "skin loaded at startup id=$skinId file=$savedSkin")
        view.skin = skins.load(skinId)
        view.onEvent = { handle(it) }
        plugins = PluginPaneView(this)
        plugins.onClose = {
            plugins.fullscreen = false
            view.closeVisPane()
            applyPluginChrome()
        }
        plugins.onFullscreenChanged = {
            applyPluginChrome()
            applyKeepScreen()
        }
        plugins.onKeepScreenChanged = { setKeepScreen(it) }
        plugins.onImportMilk = {
            openMilk.launch(arrayOf("*/*", "application/octet-stream", "text/plain"))
        }
        plugins.keepAwake = keepScreenPref()
        view.keepAwake = keepScreenPref()
        view.onPluginPlace = { rect, progress, landscape -> placePlugins(rect, progress, landscape) }
        libraryPane = LibraryPane(this)
        libraryPane.visibility = android.view.View.GONE
        libraryPane.onTab = { tab ->
            libraryTab = tab
            libraryLocation = ""
            libraryQuery = ""
            libraryPane.clearQuery()
            bindLibrary(reset = true)
        }
        libraryPane.onQuery = { text ->
            if (text != libraryQuery) {
                libraryQuery = text
                libraryLocation = ""
                bindLibrary(reset = true)
            }
        }
        libraryPane.onRow = { row -> onLibraryRow(row) }
        val root = FrameLayout(this)
        root.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        root.addView(libraryPane, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        root.addView(plugins, FrameLayout.LayoutParams(1, 1))
        setContentView(root)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                onNavigateBack()
            }
        })
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        view.post { maybeShowIntro() }
    }

    /**
     * Back and Escape close one layer, then leave the player on screen.
     * The activity is not finished, so playback and the media notification keep going.
     */
    private fun onNavigateBack() {
        val connected = bridge
        if (visPrompt && connected != null) {
            declineVis(connected)
            return
        }
        if (libraryOpen) {
            stepLibraryBack()
            return
        }
        if (menus.isNotEmpty()) {
            popMenu()
            return
        }
        if (::plugins.isInitialized && plugins.fullscreen) {
            plugins.fullscreen = false
            applyPluginChrome()
            return
        }
        if (::view.isInitialized && view.closeVisPane()) return
        moveTaskToBack(true)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_ESCAPE) {
            onNavigateBack()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val imported = maybeImportFromIntent(intent)
        val queued = maybePlayFromIntent(intent)
        val eq = maybeEqFromIntent(intent)
        if (imported || queued || eq) push()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenReceiver, filter)
        }
        val intent = Intent(this, PlaybackService::class.java)
        try {
            startService(intent)
            Log.i(TAG, "service started")
        } catch (t: Throwable) {
            Log.w(TAG, "service start rejected ${t.javaClass.simpleName}: ${t.message}")
        }
        bindService(intent, connection, BIND_AUTO_CREATE)
        handler.post(tick)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        screenOn = screenInteractive()
        bridge?.setVisHost(true, screenOn)
        if (visMode != VisMode.OFF && hasMic()) startVisLoop()
        plugins.screenOn = screenOn
        plugins.onHostResume()
        applyKeepScreen()
        refreshPermissions()
        if (librarySnapshot != null || libraryOpen) catalogSource?.requestPhoneCatalog(force = true)
    }

    override fun onPause() {
        resumed = false
        screenOn = screenInteractive()
        stopVisLoop()
        plugins.onHostPause()
        bridge?.setVisHost(false, screenOn)
        applyKeepScreen()
        super.onPause()
    }

    override fun onStop() {
        handler.removeCallbacks(tick)
        stopVisLoop()
        bridge?.onSkipMessage = null
        bridge?.setVisHost(false, screenOn)
        bridge?.saveNow()
        Log.i(TAG, "activity stopped, playback left running")
        runCatching { unregisterReceiver(screenReceiver) }
        catalogSource?.setPhoneCatalogListener(null)
        if (bridge != null) unbindService(connection)
        // Keep the bridge. The picker result is delivered after onStart's bind and before
        // onServiceConnected, so clearing it here drops every chosen file.
        super.onStop()
    }

    private fun handle(event: UiEvent) {
        if (event is UiEvent.Overlay && consumePermission(event.id)) return
        val bridge = bridge ?: return
        when (event) {
            is UiEvent.Control -> onControl(bridge, event.control, event.window)
            is UiEvent.Seek -> if (event.commit) bridge.seekFraction(event.fraction) else {
                val duration = bridge.playlist.current()?.durationMs ?: 0L
                bridge.playlist.seekTo((duration * event.fraction).toLong())
                push()
            }
            is UiEvent.Volume -> bridge.updateVolume(event.value)
            is UiEvent.Balance -> bridge.updateBalance(event.value)
            is UiEvent.Band -> bridge.setBand(event.index, event.value)
            is UiEvent.Track -> {
                focused = SkinWindow.PLAYLIST
                when (event.kind) {
                    "double" -> playRow(bridge, event.index)
                    else -> {
                        // A plain tap on a SKIP row retries. Every other tap only selects.
                        val track = bridge.playlist.tracks().getOrNull(event.index)
                        if (track != null && !track.playable) playRow(bridge, event.index)
                        else bridge.playlist.clickSelect(event.index)
                    }
                }
                push()
            }
            is UiEvent.MoveTracks -> if (reorderMode) {
                if (event.index >= 0) bridge.playlist.clickSelect(event.index)
                bridge.playlist.moveSelected(event.delta)
                push()
            }
            is UiEvent.ReorderDone -> setReorder(false)
            is UiEvent.MenuItem -> onMenuItem(bridge, event.index)
            is UiEvent.ScrollFraction -> Unit
            is UiEvent.Overlay -> onOverlay(bridge, event.id)
        }
    }

    private fun onControl(bridge: PlaybackService.Bridge, control: SkinControl, window: SkinWindow) {
        focused = when (control) {
            SkinControl.EQ_ON, SkinControl.EQ_AUTO, SkinControl.EQ_PRESETS, SkinControl.EQ_CLOSE, SkinControl.EQ_SHADE -> SkinWindow.EQUALIZER
            SkinControl.PL_ADD, SkinControl.PL_REM, SkinControl.PL_SEL, SkinControl.PL_MISC, SkinControl.PL_LIST -> window
            else -> if (window == SkinWindow.LIBRARY || window == SkinWindow.PLAYLIST) window else focused
        }
        when (control) {
            SkinControl.PLAY -> bridge.play()
            SkinControl.PAUSE -> bridge.pause()
            SkinControl.STOP -> bridge.stop()
            SkinControl.NEXT -> bridge.next()
            SkinControl.PREV -> bridge.previous()
            SkinControl.EJECT, SkinControl.CLUTTER_O, SkinControl.MENU -> showOptions(control)
            SkinControl.SEEK -> Unit
            SkinControl.VOLUME, SkinControl.BALANCE -> Unit
            SkinControl.SHUFFLE -> {
                bridge.toggleShuffle()
                banner(if (bridge.playlist.shuffle) "SHUFFLE ON" else "SHUFFLE OFF")
            }
            SkinControl.REPEAT -> banner(when (bridge.cycleRepeat()) {
                RepeatMode.OFF -> "REPEAT OFF"
                RepeatMode.ALL -> "REPEAT ALL"
                RepeatMode.ONE -> "REPEAT ONE"
            })
            SkinControl.EQ_TOGGLE -> {
                bridge.showEq = !bridge.showEq
                bridge.saveSoon()
            }
            SkinControl.PL_TOGGLE -> {
                bridge.showPlaylist = !bridge.showPlaylist
                bridge.saveSoon()
            }
            SkinControl.TIME -> {
                bridge.remaining = !bridge.remaining
                bridge.saveSoon()
            }
            SkinControl.VISUALIZER, SkinControl.CLUTTER_V -> cycleVis(bridge)
            SkinControl.SHADE, SkinControl.CLUTTER_A -> shadeMain = !shadeMain
            SkinControl.MINIMIZE, SkinControl.CLOSE -> moveTaskToBack(true)
            SkinControl.CLUTTER_I -> showInfo(bridge, child = false, anchor = SkinControl.CLUTTER_I, window = SkinWindow.MAIN)
            SkinControl.CLUTTER_D -> {
                bridge.scaleFit = !bridge.scaleFit
                bridge.saveSoon()
                banner(if (bridge.scaleFit) "SCALE FIT" else "SCALE PIXELS")
            }
            SkinControl.EQ_ON -> bridge.toggleEqPower()
            SkinControl.EQ_AUTO -> {
                bridge.toggleAuto()
                banner(if (bridge.eqAuto) "AUTO ON" else "AUTO OFF")
            }
            SkinControl.EQ_PRESETS -> showPresets()
            SkinControl.EQ_CLOSE -> {
                bridge.showEq = false
                bridge.saveSoon()
            }
            SkinControl.EQ_SHADE -> shadeEq = !shadeEq
            SkinControl.EQ_PREAMP, SkinControl.EQ_BAND -> Unit
            SkinControl.PL_ADD -> toggleSpriteMenu(SkinMenu.ADD, window)
            SkinControl.PL_REM -> toggleSpriteMenu(SkinMenu.REMOVE, window)
            SkinControl.PL_SEL -> toggleSpriteMenu(SkinMenu.SELECT, window)
            SkinControl.PL_MISC -> toggleSpriteMenu(SkinMenu.MISC, window)
            SkinControl.PL_LIST -> toggleSpriteMenu(SkinMenu.LIST, window)
            SkinControl.PL_SCROLL, SkinControl.PL_SCROLL_UP, SkinControl.PL_SCROLL_DOWN, SkinControl.PL_TRACK, SkinControl.PL_MENU_ITEM -> Unit
            SkinControl.TITLE -> if (reorderMode) setReorder(false) else closeMenus()
        }
        push()
    }

    private fun onMenuItem(bridge: PlaybackService.Bridge, index: Int) {
        val menu = menus.lastOrNull { it.playlistMenu != null }?.playlistMenu
        when (menu) {
            SkinMenu.ADD -> when (index) {
                0 -> {
                    closeMenus()
                    banner("URL ADD IS NOT IN THIS BUILD")
                }
                1 -> {
                    closeMenus()
                    openTreePicker()
                }
                2 -> {
                    closeMenus()
                    openAudioPicker()
                }
            }
            SkinMenu.REMOVE -> {
                closeMenus()
                when (index) {
                    0 -> bridge.playlist.clear()
                    1 -> bridge.playlist.crop()
                    2 -> bridge.playlist.removeSelected()
                    3 -> bridge.playlist.removeDuplicates()
                }
            }
            SkinMenu.SELECT -> {
                closeMenus()
                when (index) {
                    0 -> bridge.playlist.invertSelection()
                    1 -> bridge.playlist.selectNone()
                    2 -> bridge.playlist.selectAll()
                }
            }
            SkinMenu.MISC -> when (index) {
                0 -> {
                    closeMenus()
                    bridge.playlist.sortBy { it.title }
                }
                1 -> showInfo(bridge, child = true, anchor = null, window = null)
                2 -> pushMenu(optionsModel(null, null, child = true))
            }
            SkinMenu.LIST -> when (index) {
                0 -> {
                    closeMenus()
                    bridge.playlist.clear()
                }
                1 -> {
                    closeMenus()
                    saveList.launch("playlist.m3u")
                }
                2 -> {
                    closeMenus()
                    openSavedOrPicker()
                }
            }
            null -> Unit
        }
        bridge.saveSoon()
        push()
    }

    private fun onOverlay(bridge: PlaybackService.Bridge, id: String) {
        if (id.startsWith("mi:")) {
            onMenuItem(bridge, id.removePrefix("mi:").toInt())
            return
        }
        if (visPrompt) {
            when (id) {
                "allow" -> {
                    visPrompt = false
                    closeMenus()
                    push()
                    askMic.launch(Manifest.permission.RECORD_AUDIO)
                }
                "deny", "" -> declineVis(bridge)
                else -> Unit
            }
            return
        }
        if (id == "licenses") {
            closeMenus()
            startActivity(android.content.Intent(this, LicensesActivity::class.java))
            return
        }
        if (id == "privacy") {
            closeMenus()
            startActivity(android.content.Intent(this, PrivacyActivity::class.java))
            return
        }
        if (id == SkinView.REORDER_MENU) {
            setReorder(!reorderMode)
            return
        }
        if (id.isEmpty() || id == "close") {
            popMenu()
            return
        }
        when {
            id == "browse-m3u" -> {
                closeMenus()
                openList.launch(arrayOf("audio/x-mpegurl", "audio/*", "*/*"))
            }
            id.startsWith("saved:") -> {
                val fileName = id.removePrefix("saved:")
                val file = playlistLibrary.list().firstOrNull { it.name == fileName }
                val tracks = if (file != null) playlistLibrary.read(file) else emptyList()
                closeMenus()
                if (tracks.isEmpty()) banner("EMPTY LIST")
                else bridge.playResolved(tracks, 0, AutoCatalog.QUEUE)
            }
            id == "open" -> {
                closeMenus()
                openAudioPicker()
            }
            id == "folder" -> {
                closeMenus()
                openTreePicker()
            }
            id == "library" -> showLibrary()
            id == "skins" -> pushMenu(skinOverlay().copy(child = true))
            id == "eq" -> pushMenu(
                OverlayModel(
                    "EQUALIZER",
                    EqPresets.names.map { "preset:$it" to it } + ("close" to "CLOSE"),
                    child = true,
                ),
            )
            id == "vispane" -> {
                closeMenus()
                view.openVisPane()
                push()
            }
            id == "keepscreen" -> setKeepScreen(!keepScreenPref())
            id == "settings" -> pushMenu(settingsModel(child = true))
            id == "scale" -> {
                bridge.scaleFit = !bridge.scaleFit
                bridge.saveSoon()
                refreshNamed("SETTINGS")
            }
            id == "vis" -> cycleVis(bridge)
            id == "import" -> {
                closeMenus()
                openSkin.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
            }
            id == "default" -> {
                activateSkin(SkinIds.PHOSPHOR)
                closeMenus()
            }
            id == "apply" -> {
                activateSkin(skinId)
                closeMenus()
            }
            id == "delete" -> {
                if (skinId != SkinIds.PHOSPHOR && skinId != SkinIds.EMBER && skins.delete(skinId)) {
                    activateSkin(SkinIds.PHOSPHOR)
                    refreshNamed("SKINS")
                } else banner("CANNOT DELETE")
            }
            id.startsWith("skin:") -> {
                activateSkin(id.removePrefix("skin:"))
                refreshNamed("SKINS")
            }
            id.startsWith("preset:") -> {
                EqPresets.sliders(id.removePrefix("preset:"))?.let {
                    bridge.setEqEnabled(true)
                    bridge.applyPreset(it)
                }
                closeMenus()
            }
            id == "about" -> pushMenu(aboutModel())
            id == "diag" -> {
                closeMenus()
                startActivity(Intent(this, WmaDiagnosticsActivity::class.java))
            }
            id == "lockart" -> {
                bridge.setLockArtEmbedded(!bridge.useEmbeddedArt)
                banner(if (bridge.useEmbeddedArt) "LOCK ART: ALBUM" else "LOCK ART: SKIN FONT")
                refreshNamed("SETTINGS")
            }
            id == "add-all" -> {
                addUris(libraryUris(), playNow = false)
                closeMenus()
            }
            id.startsWith("audio:") -> {
                addUris(listOf(Uri.parse(id.removePrefix("audio:"))), playNow = true)
                closeMenus()
            }
        }
        push()
    }

    /** Import, a row in the list, and Keep this skin all go through here. The file is fsynced before return. */
    private fun activateSkin(id: String) {
        if (!skins.isAvailable(id)) {
            banner("SKIN UNREADABLE")
            return
        }
        skinId = id
        val connected = bridge
        if (connected != null) {
            connected.updateSkin(id)
        } else {
            SkinSelection(selectionFile()).write(id)
        }
        Log.i(TAG, "skin activated id=$id")
        banner("SKIN APPLIED")
    }

    private fun maybeImportFromIntent(intent: Intent?): Boolean {
        val path = intent?.getStringExtra(EXTRA_IMPORT_SKIN) ?: return false
        val file = File(path)
        if (!file.isFile) {
            Log.w(TAG, "import intent missing $path")
            return false
        }
        val id = skins.importBytes(file.readBytes(), file.name)
        if (id == null) {
            Log.w(TAG, "import intent failed $path")
            banner("SKIN UNREADABLE")
            return false
        }
        activateSkin(id)
        Log.i(TAG, "import intent applied id=$id")
        return true
    }

    private fun selectionFile() = File(filesDir, "skins/selected.txt")

    private fun showOptions(anchor: SkinControl) {
        setRoot(optionsModel(anchor, SkinWindow.MAIN, child = false))
    }

    private fun optionsModel(anchor: SkinControl?, window: SkinWindow?, child: Boolean) = OverlayModel(
        "AMPINATOR",
        listOf(
            "skins" to "SKINS",
            "eq" to "EQUALIZER",
            "vispane" to "VISUALIZER",
            "keepscreen" to "KEEP SCREEN ON",
            "licenses" to "OPEN SOURCE LICENSES",
            "privacy" to "PRIVACY",
            "settings" to "SETTINGS",
        ),
        anchor = anchor,
        anchorWindow = window,
        child = child,
    )

    private fun settingsModel(child: Boolean) = OverlayModel(
        "SETTINGS",
        listOf(
            "permissions" to "PERMISSIONS",
            "open" to "OPEN FILES",
            "folder" to "ADD FOLDER",
            "library" to "MUSIC LIBRARY",
            "scale" to if (bridge?.scaleFit != false) "SCALE: FIT WIDTH" else "SCALE: PIXEL MULTIPLE",
            "vis" to "ANALYZER: ${visMode.name}",
            "lockart" to if (bridge?.useEmbeddedArt == true) "LOCK SCREEN: ALBUM ART" else "LOCK SCREEN: SKIN FONT",
            "about" to "ABOUT",
            "close" to "CLOSE",
        ),
        child = child,
    )

    private fun keepScreenPref(): Boolean =
        getSharedPreferences("phosphor", MODE_PRIVATE).getBoolean("keep_screen_on", false)

    private fun setKeepScreen(on: Boolean) {
        getSharedPreferences("phosphor", MODE_PRIVATE).edit().putBoolean("keep_screen_on", on).apply()
        plugins.keepAwake = on
        view.keepAwake = on
        view.invalidate()
        applyKeepScreen()
    }

    private fun applyKeepScreen() {
        val playing = bridge?.playlist?.status == PlayStatus.PLAYING
        val hold = resumed && (playing || plugins.fullscreen || keepScreenPref())
        if (hold) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun showPresets() {
        setRoot(
            OverlayModel(
                "PRESETS",
                EqPresets.names.map { "preset:$it" to it },
                anchor = SkinControl.EQ_PRESETS,
                anchorWindow = SkinWindow.EQUALIZER,
            ),
        )
    }

    private fun showInfo(bridge: PlaybackService.Bridge, child: Boolean, anchor: SkinControl?, window: SkinWindow?) {
        val track = bridge.playlist.current()
        val lines = mutableListOf<Pair<String, String>>()
        lines += "t" to (track?.title ?: "NOTHING PLAYING")
        if (!bridge.artist.isBlank()) lines += "a" to bridge.artist
        if (!bridge.album.isBlank()) lines += "b" to bridge.album
        if (bridge.kbps.isNotBlank()) lines += "k" to "${bridge.kbps} KBPS"
        if (bridge.khz.isNotBlank()) lines += "z" to "${bridge.khz} KHZ"
        lines += "c" to "${bridge.channels} CH"
        lines += "art" to if (bridge.useEmbeddedArt) "LOCK SCREEN USES ALBUM ART" else "LOCK SCREEN USES SKIN FONT"
        lines += "close" to "CLOSE"
        val model = OverlayModel("FILE INFO", lines, anchor = anchor, anchorWindow = window, child = child)
        if (child) pushMenu(model) else setRoot(model)
    }

    private fun showLibrary() {
        if (!granted(audioPermission())) {
            when {
                !introSeen() -> setRoot(OverlayModel("PERMISSIONS", PermissionGate.introLines()))
                phaseOf(PERM_AUDIO) == PermissionGate.Phase.NOT_ASKED -> {
                    requestQueue.clear()
                    requestQueue.add(PERM_AUDIO)
                    launchNextRequest()
                }
                else -> showDenied(PERM_AUDIO)
            }
            return
        }
        closeMenus()
        openLibrary()
    }

    /**
     * Permission cards and the playlist banner have to work before the playback
     * service is bound. Every other overlay still waits for that bridge.
     */
    private fun consumePermission(id: String): Boolean {
        when (id) {
            "perm-continue" -> {
                markIntro()
                popMenu()
                beginRequests()
                return true
            }
            "perm-grant" -> {
                val key = denialKey ?: PERM_AUDIO
                popMenu()
                requestQueue.clear()
                requestQueue.add(key)
                launchNextRequest()
                return true
            }
            "permissions", "audio-access" -> {
                showPermissions()
                return true
            }
        }
        if (id == "perm-settings" || id.startsWith("settings:")) {
            openAppSettings()
            return true
        }
        if (id.startsWith("grant:")) {
            requestQueue.clear()
            requestQueue.add(id.removePrefix("grant:"))
            launchNextRequest()
            return true
        }
        return false
    }

    private fun skinOverlay(): OverlayModel {
        val lines = skins.ids().map { id ->
            val mark = if (id == skinId) "> " else "  "
            "skin:$id" to (mark + skins.nameOf(id).uppercase())
        } + listOf(
            "import" to "IMPORT WSZ",
            "apply" to "KEEP THIS SKIN",
            "default" to "USE AMPINATOR",
            "delete" to "DELETE THIS SKIN",
            "close" to "CLOSE",
        )
        return OverlayModel("SKINS", lines)
    }

    private fun cycleVis(bridge: PlaybackService.Bridge) {
        val next = when (visMode) {
            VisMode.OFF -> VisMode.BARS
            VisMode.BARS -> VisMode.SCOPE
            VisMode.SCOPE -> VisMode.OFF
        }
        if (next == VisMode.OFF) {
            visMode = VisMode.OFF
            visPrompt = false
            menus.removeAll { it.title == "SPECTRUM" }
            noteMenus()
            bridge.visModeName = "off"
            bridge.setVisDesired(false, hasMic())
            bridge.saveSoon()
            stopVisLoop()
            banner("VIS OFF")
            refreshNamed("SETTINGS")
            return
        }
        if (!hasMic()) {
            pendingVisMode = next
            showVisPrompt()
            return
        }
        visMode = next
        bridge.visModeName = visModeName(next)
        bridge.visPrompted = true
        bridge.setVisDesired(true, true)
        bridge.rebindVisualizer(if (next == VisMode.BARS) "spectrum" else "scope")
        bridge.saveSoon()
            banner(if (next == VisMode.BARS) "SPECTRUM" else "SCOPE")
        startVisLoop()
        refreshNamed("SETTINGS")
    }

    private fun maybeExplainVis(fromTap: Boolean) {
        if (hasMic()) return
        if (visMode == VisMode.OFF && !fromTap) return
        val connected = bridge
        if (connected?.visPrompted == true && !fromTap) return
        pendingVisMode = if (visMode == VisMode.OFF) VisMode.BARS else visMode
        showVisPrompt()
    }

    private fun showVisPrompt() {
        visPrompt = true
        setRoot(
            OverlayModel(
                "SPECTRUM",
                listOf(
                    "info1" to "THE ANALYZER READS THIS",
                    "info2" to "PLAYER'S OWN PLAYBACK.",
                    "info3" to "IT STAYS ON THE DEVICE.",
                    "info4" to "ANDROID CALLS THAT",
                    "info5" to "PERMISSION MICROPHONE.",
                    "info6" to "NOTHING IS RECORDED",
                    "info7" to "OR SENT ANYWHERE.",
                    "allow" to "ALLOW",
                    "deny" to "NOT NOW",
                ),
            ),
        )
    }

    private fun declineVis(bridge: PlaybackService.Bridge) {
        visPrompt = false
        closeMenus()
        visMode = VisMode.OFF
        pendingVisMode = null
        bridge.visPrompted = true
        bridge.visModeName = "off"
        bridge.setVisDesired(false, false)
        bridge.saveSoon()
        stopVisLoop()
        banner("VIS OFF")
        Log.i(TAG, "vis not now")
        push()
    }

    private fun applyVisCapture() {
        val connected = bridge ?: return
        val permitted = hasMic()
        connected.visModeName = visModeName(visMode)
        connected.setVisDesired(visMode != VisMode.OFF && permitted && !visPrompt, permitted)
        connected.setVisHost(resumed, screenOn)
        if (resumed && visMode != VisMode.OFF && permitted) startVisLoop() else if (visMode == VisMode.OFF) stopVisLoop()
    }

    private fun hasMic(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun syncMenuVis() {
        val menuOpen = menus.isNotEmpty()
        val showing = plugins.fullscreen || view.isVisualizerOpen() ||
            resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        if (menuOpen && !menuHeldVis && showing) {
            menuHeldVis = true
            menuHeldFullscreen = plugins.fullscreen
            if (plugins.fullscreen) {
                plugins.fullscreen = false
                applyPluginChrome()
            }
            view.menuHidesVis = true
        } else if (!menuOpen && menuHeldVis) {
            view.menuHidesVis = false
            val restoreFull = menuHeldFullscreen
            menuHeldVis = false
            menuHeldFullscreen = false
            if (restoreFull) {
                plugins.fullscreen = true
                applyPluginChrome()
            }
        }
    }

    private fun placePlugins(rect: android.graphics.RectF?, progress: Float, landscape: Boolean) {
        val key = "${rect?.left}:${rect?.top}:${rect?.width()}:${rect?.height()}:$progress:$landscape:${plugins.fullscreen}:$screenOn:$libraryOpen"
        if (key == pluginPlaceKey) return
        pluginPlaceKey = key
        if (libraryOpen) {
            plugins.visibility = android.view.View.GONE
            plugins.setHostRunning(false)
            return
        }
        plugins.screenOn = screenOn
        if (rect == null && !plugins.fullscreen || !plugins.fullscreen && progress < 0.02f) {
            plugins.visibility = android.view.View.GONE
            plugins.setHostRunning(false)
            return
        }
        plugins.visibility = android.view.View.VISIBLE
        val lp = plugins.layoutParams as? FrameLayout.LayoutParams ?: FrameLayout.LayoutParams(1, 1)
        if (plugins.fullscreen) {
            lp.width = FrameLayout.LayoutParams.MATCH_PARENT
            lp.height = FrameLayout.LayoutParams.MATCH_PARENT
            lp.leftMargin = 0
            lp.topMargin = 0
        } else if (rect != null) {
            lp.width = rect.width().toInt().coerceAtLeast(1)
            lp.height = rect.height().toInt().coerceAtLeast(1)
            val travel = if (landscape) {
                ((plugins.parent as? android.view.View)?.width ?: 0) - rect.left
            } else {
                rect.width()
            }.coerceAtLeast(rect.width())
            lp.leftMargin = if (landscape) {
                (rect.left + (1f - progress) * travel).toInt()
            } else {
                (rect.left - (1f - progress) * rect.width()).toInt()
            }
            lp.topMargin = rect.top.toInt()
        }
        plugins.layoutParams = lp
        plugins.setHostRunning(true)
    }

    private fun applyPluginChrome() {
        pluginPlaceKey = ""
        val controller = androidx.core.view.WindowInsetsControllerCompat(window, plugins)
        val landscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        if (plugins.fullscreen && landscape) {
            controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
        view.invalidate()
    }

    private fun copyAssetDir(assetPath: String, dest: File) {
        dest.mkdirs()
        for (name in assets.list(assetPath).orEmpty()) {
            assets.open("$assetPath/$name").use { input ->
                java.io.File(dest, name).outputStream().use { output -> input.copyTo(output) }
            }
        }
    }

    private fun screenInteractive(): Boolean =
        (getSystemService(POWER_SERVICE) as PowerManager).isInteractive

    private fun startVisLoop() {
        if (visLoop || !resumed) return
        visLoop = true
        handler.post(visFrame)
    }

    private fun stopVisLoop() {
        visLoop = false
        handler.removeCallbacks(visFrame)
    }

    private fun paintVisFrame() {
        val connected = bridge ?: return
        if (visMode == VisMode.OFF || !hasMic()) return
        val frame = view.renderState.vis
        if (frame == null || frame.mode != visMode || frame.bars.size != 19 || frame.wave.size != 76) {
            push()
            return
        }
        connected.copyVis(frame.bars, frame.wave, frame.peaks)
        view.invalidate()
    }

    private fun maybePlayFromIntent(intent: Intent?): Boolean {
        val path = intent?.getStringExtra(EXTRA_PLAY_FILE) ?: return false
        pendingPlay = path
        if (bridge != null) playPending()
        return true
    }

    private var pendingEq: String? = null

    private fun maybeEqFromIntent(intent: Intent?): Boolean {
        val spec = intent?.getStringExtra(EXTRA_EQ) ?: return false
        pendingEq = spec
        if (bridge != null) flushPendingEq()
        return true
    }

    private fun flushPendingEq() {
        val spec = pendingEq ?: return
        val connected = bridge ?: return
        pendingEq = null
        Log.i(TAG, "eq intent $spec")
        connected.applyEqSpec(spec)
    }

    private fun playPending() {
        val path = pendingPlay ?: return
        pendingPlay = null
        val file = File(path)
        if (!file.isFile) {
            Log.w(TAG, "play intent missing $path")
            banner("FILE MISSING")
            return
        }
        val uri = Uri.fromFile(file)
        Log.i(TAG, "play intent $uri")
        addUris(listOf(uri), playNow = true)
    }

    private fun openSavedOrPicker() {
        val saved = playlistLibrary.list()
        if (saved.isEmpty()) {
            openList.launch(arrayOf("audio/x-mpegurl", "audio/*", "*/*"))
            return
        }
        setRoot(
            OverlayModel(
                title = "PLAYLISTS",
                lines = saved.map { "saved:${it.name}" to it.name.removeSuffix(".m3u").removeSuffix(".M3U") } +
                    ("browse-m3u" to "BROWSE FILES"),
            ),
        )
        push()
    }

    private fun openAudioPicker() {
        try {
            openAudio.launch(arrayOf("audio/*"))
        } catch (t: android.content.ActivityNotFoundException) {
            Log.w(TAG, "picker missing ${t.message}")
            banner("NO FILE PICKER")
        }
    }

    private fun openTreePicker() {
        try {
            openTree.launch(null)
        } catch (t: android.content.ActivityNotFoundException) {
            Log.w(TAG, "folder picker missing ${t.message}")
            banner("NO FILE PICKER")
        }
    }

    private fun addUris(uris: List<Uri>, playNow: Boolean) {
        if (uris.isEmpty()) {
            Log.i(TAG, "add skipped, picker returned no files")
            return
        }
        val connected = bridge
        if (connected == null) {
            pendingAdds.addLast(uris to playNow)
            Log.w(TAG, "add deferred count=${uris.size} playNow=$playNow")
            return
        }
        addUrisNow(connected, uris, playNow)
    }

    private fun addUrisNow(connected: PlaybackService.Bridge, uris: List<Uri>, playNow: Boolean) {
        try {
            val tracks = uris.map { readTrack(this, it) }
            connected.addTracks(tracks, playNow)
            uris.firstOrNull()?.let { connected.art = readEmbeddedArt(this, it) }
            Log.i(TAG, "added count=${tracks.size} queue=${connected.playlist.tracks().size} playNow=$playNow titles=${tracks.joinToString(",") { it.title }}")
        } catch (t: Throwable) {
            Log.e(TAG, "add failed ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun flushPendingAdds() {
        val connected = bridge ?: return
        if (pendingAdds.isEmpty()) return
        Log.i(TAG, "flushing deferred adds ${pendingAdds.size}")
        while (pendingAdds.isNotEmpty()) {
            val (uris, playNow) = pendingAdds.removeFirst()
            addUrisNow(connected, uris, playNow)
        }
    }

    private fun takeReads(uris: List<Uri>) {
        for (uri in uris) {
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    private fun libraryUris(): List<Uri> =
        DeviceLibrary.load(contentResolver).mapNotNull { hit -> runCatching { Uri.parse(hit.uri) }.getOrNull() }

    private fun maybeShowIntro() {
        if (introSeen()) return
        val needsNotify = Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)
        val needsAudio = !granted(audioPermission())
        if (!needsNotify && !needsAudio) return
        setRoot(OverlayModel("PERMISSIONS", PermissionGate.introLines()))
    }

    private fun beginRequests() {
        requestQueue.clear()
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) requestQueue.add(PERM_NOTIFY)
        if (!granted(audioPermission())) requestQueue.add(PERM_AUDIO)
        launchNextRequest()
    }

    private fun launchNextRequest() {
        if (runtimeInFlight) return
        while (requestQueue.isNotEmpty()) {
            val key = requestQueue.removeFirst()
            if (granted(permissionFor(key))) continue
            if (phaseOf(key) == PermissionGate.Phase.PERMANENTLY_DENIED) {
                showDenied(key)
                return
            }
            pendingRuntime = key
            runtimeInFlight = true
            askRuntime.launch(permissionFor(key))
            return
        }
    }

    private fun showDenied(key: String) {
        denialKey = key
        setRoot(deniedModel(key))
    }

    private fun dismissDenial() {
        denialKey = null
        val index = menus.indexOfLast { it.title == "JUST DENIED" || it.title == "DON'T ASK AGAIN" }
        if (index >= 0) {
            menus.removeAt(index)
            noteMenus()
            applyMenus()
        }
    }

    private fun showPermissions() {
        pushMenu(permissionsModel())
    }

    private fun permissionsModel() = OverlayModel(
        "PERMISSIONS",
        PermissionGate.statusLines(phaseOf(PERM_AUDIO), if (Build.VERSION.SDK_INT >= 33) phaseOf(PERM_NOTIFY) else null, phaseOf(PERM_MIC)),
        child = true,
    )

    private fun deniedModel(key: String): OverlayModel {
        val phase = phaseOf(key)
        return OverlayModel(PermissionGate.deniedTitle(phase), PermissionGate.deniedLines(phase, subject(key)))
    }

    private fun subject(key: String): String = when (key) {
        PERM_NOTIFY -> "NOTIFICATIONS"
        PERM_MIC -> "MICROPHONE"
        else -> "AUDIO ACCESS"
    }

    private fun refreshPermissions() {
        if (!::view.isInitialized) return
        view.audioBanner = PermissionGate.audioBanner(granted(audioPermission()))
        if (runtimeInFlight) {
            view.invalidate()
            return
        }
        if (libraryOpen && !granted(audioPermission())) closeLibrary()
        val denial = menus.indexOfLast { it.title == "JUST DENIED" || it.title == "DON'T ASK AGAIN" }
        if (denial >= 0) {
            val key = denialKey ?: PERM_AUDIO
            if (phaseOf(key) == PermissionGate.Phase.GRANTED) {
                menus.removeAt(denial)
                noteMenus()
                launchNextRequest()
            } else {
                val old = menus[denial]
                menus[denial] = deniedModel(key).copy(child = old.child, anchor = old.anchor, anchorWindow = old.anchorWindow)
            }
        }
        val perms = menus.indexOfLast { menu -> menu.title == "PERMISSIONS" && menu.lines.any { it.first == "h-audio" } }
        if (perms >= 0) {
            val old = menus[perms]
            menus[perms] = permissionsModel().copy(child = old.child, anchor = old.anchor, anchorWindow = old.anchorWindow)
        }
        applyMenus()
    }

    private fun openAppSettings() {
        val intent = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        intent.data = Uri.fromParts("package", packageName, null)
        startActivity(intent)
    }

    private fun openLibrary() {
        libraryOpen = true
        libraryTab = PhoneLibrary.ALBUMS
        libraryLocation = ""
        libraryQuery = ""
        libraryPane.clearQuery()
        libraryPane.visibility = android.view.View.VISIBLE
        bindLibrary(reset = true)
        libraryPane.post { positionLibrary() }
    }

    private fun closeLibrary() {
        if (!libraryOpen && libraryPane.visibility != android.view.View.VISIBLE) return
        libraryOpen = false
        libraryQuery = ""
        libraryLocation = ""
        libraryPane.clearQuery()
        libraryPane.visibility = android.view.View.GONE
    }

    private fun stepLibraryBack() {
        if (libraryQuery.isNotEmpty()) {
            if (libraryLocation.isNotEmpty()) libraryLocation = ""
            else {
                libraryQuery = ""
                libraryPane.clearQuery()
            }
            bindLibrary(reset = true)
            return
        }
        val parent = PhoneLibrary.parent(libraryLocation)
        if (parent == null) closeLibrary()
        else {
            libraryLocation = parent
            bindLibrary(reset = true)
        }
    }

    private fun onLibraryRow(row: PhoneLibrary.Row) {
        when (row.kind) {
            PhoneLibrary.Kind.SECTION, PhoneLibrary.Kind.EMPTY -> Unit
            PhoneLibrary.Kind.ACTION, PhoneLibrary.Kind.SONG -> playLibrary(row.id)
            else -> {
                libraryLocation = row.id
                bindLibrary(reset = true)
            }
        }
    }

    private fun playLibrary(id: String) {
        val connected = bridge ?: return
        val snap = librarySnapshot ?: return
        val hits = if (id.startsWith("found:")) AutoCatalog.search(snap.tracks, libraryQuery) else emptyList()
        val resolved = AutoCatalog.resolve(
            id,
            connected.playlist.tracks(),
            snap.tracks,
            connected.playlist.currentIndex.coerceAtLeast(0),
            snap.folders,
            snap.playlists,
            hits,
            snap.albums,
            snap.artists,
        ) ?: return
        when (resolved.edit) {
            AutoCatalog.Edit.APPEND -> connected.addTracks(resolved.tracks, playNow = false)
            AutoCatalog.Edit.PLAY_NEXT -> connected.enqueue(resolved.tracks, next = true)
            else -> connected.playResolved(resolved.tracks, resolved.startIndex, AutoCatalog.LIBRARY)
        }
        banner(if (resolved.edit == AutoCatalog.Edit.APPEND) "ADDED" else "PLAYING")
    }

    private fun loadingPage(): PhoneLibrary.Page = PhoneLibrary.Page(
        libraryTab,
        "",
        listOf(PhoneLibrary.Row("loading", "LOADING", kind = PhoneLibrary.Kind.EMPTY)),
        emptyList(),
    )

    private fun applyPhoneCatalog(snap: PhoneLibrary.Snapshot, stamp: String) {
        if (librarySnapshot != null && stamp == libraryStamp) return
        librarySnapshot = snap
        libraryStamp = stamp
        if (libraryOpen) bindLibrary(reset = false)
    }

    private fun bindLibrary(reset: Boolean) {
        if (!libraryOpen) return
        val snap = librarySnapshot
        if (snap == null) {
            libraryPane.show(loadingPage(), reset)
            catalogSource?.requestPhoneCatalog(force = false)
            positionLibrary()
            return
        }
        libraryPane.show(PhoneLibrary.show(libraryTab, libraryLocation, libraryQuery, snap), reset)
        positionLibrary()
    }

    private fun positionLibrary() {
        if (!::libraryPane.isInitialized || !::view.isInitialized) return
        val params = libraryPane.layoutParams as? FrameLayout.LayoutParams ?: return
        val top = view.mainWindowBottom()
        if (params.topMargin != top) {
            params.topMargin = top
            libraryPane.layoutParams = params
        }
    }

    private fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun rationale(permission: String): Boolean =
        androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(this, permission)

    private fun phaseOf(key: String): PermissionGate.Phase {
        if (key == PERM_NOTIFY && Build.VERSION.SDK_INT < 33) return PermissionGate.Phase.GRANTED
        return PermissionGate.phase(granted(permissionFor(key)), asked(key), rationale(permissionFor(key)))
    }

    private fun permissionFor(key: String): String = when (key) {
        PERM_NOTIFY -> Manifest.permission.POST_NOTIFICATIONS
        PERM_MIC -> Manifest.permission.RECORD_AUDIO
        else -> audioPermission()
    }

    private fun asked(key: String): Boolean = getSharedPreferences("phosphor", MODE_PRIVATE).getBoolean("asked_$key", false)

    private fun markAsked(key: String) {
        getSharedPreferences("phosphor", MODE_PRIVATE).edit().putBoolean("asked_$key", true).apply()
    }

    private fun introSeen(): Boolean = getSharedPreferences("phosphor", MODE_PRIVATE).getBoolean("perm_intro", false)

    private fun markIntro() {
        getSharedPreferences("phosphor", MODE_PRIVATE).edit().putBoolean("perm_intro", true).apply()
    }

    private fun audioPermission(): String = when {
        Build.VERSION.SDK_INT >= 33 -> Manifest.permission.READ_MEDIA_AUDIO
        else -> Manifest.permission.READ_EXTERNAL_STORAGE
    }

    private fun push() {
        val bridge = bridge ?: return
        val activeId = skinId
        view.skin = skins.load(activeId)
        view.fallback = skins.fallback
        view.scaleMode = if (bridge.scaleFit) ScaleMode.FIT else ScaleMode.INTEGER
        syncMenuVis()
        val landscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        view.rightPanel = if (menuHeldVis && landscape) RightPanelContent.FULL_PLAYLIST else RightPanelContent.VISUALIZER
        view.keepAwake = keepScreenPref()
        plugins.keepAwake = keepScreenPref()
        view.showEq = bridge.showEq
        view.showPlaylist = bridge.showPlaylist
        view.shadeMain = shadeMain
        view.shadeEq = shadeEq
        view.menus = menus.toList()
        view.reorderRows = reorderMode
        view.audioBanner = PermissionGate.audioBanner(granted(audioPermission()))
        view.renderState = snapshot(bridge)
        view.invalidate()
        applyKeepScreen()
        if (libraryOpen) positionLibrary()
        if (resumed && visMode != VisMode.OFF && hasMic()) startVisLoop()
        plugins.screenOn = screenOn
    }

    private fun snapshot(bridge: PlaybackService.Bridge): RenderState {
        val tracks = bridge.playlist.tracks()
        val selected = bridge.playlist.selectedIds()
        val current = bridge.playlist.currentIndex
        val rows = tracks.mapIndexed { index, track ->
            PlRow(
                title = track.title.uppercase(),
                duration = TrackText.rowLabel(track.playable, track.durationMs),
                selected = track.id in selected,
                current = index == current,
            )
        }
        val playing = tracks.getOrNull(current)
        val headline = when {
            reorderMode -> SkinView.REORDER_BANNER
            banner != null -> banner!!
            bridge.skipBanner() != null -> bridge.skipBanner()!!
            playing == null -> "AMPINATOR  -  OPEN FILES TO PLAY"
            else -> listOf(playing.artist, playing.title, playing.album).filter { it.isNotBlank() }.joinToString(" - ").uppercase()
        }
        val status = when (bridge.playlist.status) {
            PlayStatus.PLAYING -> TransportStatus.PLAYING
            PlayStatus.PAUSED -> TransportStatus.PAUSED
            PlayStatus.STOPPED -> TransportStatus.STOPPED
        }
        val vis = if (visMode == VisMode.OFF || !hasMic()) {
            null
        } else {
            VisFrame(visMode, bridge.visBars.copyOf(), bridge.visWave.copyOf(), bridge.visPeaks.copyOf())
        }
        return RenderState(
            status = status,
            positionMs = bridge.playlist.positionMs,
            durationMs = playing?.durationMs ?: 0L,
            remaining = bridge.remaining,
            blinkOff = status == TransportStatus.PAUSED && blinkOff,
            title = headline,
            marqueePx = Marquee.offsetPx(headline, marqueeStep, 0),
            kbps = bridge.kbps,
            khz = bridge.khz,
            channels = bridge.channels,
            volume = bridge.volume,
            balance = bridge.balance,
            shuffle = bridge.playlist.shuffle,
            repeatOn = bridge.playlist.repeat != RepeatMode.OFF,
            eqOn = bridge.eqOn,
            eqAuto = bridge.eqAuto,
            bands = bridge.bands,
            focused = focused,
            shadeMain = shadeMain,
            shadeEq = shadeEq,
            eqVisible = bridge.showEq,
            plVisible = bridge.showPlaylist,
            vis = vis,
            rows = rows,
            totalLabel = clock(tracks.sumOf { TrackText.duration(it.durationMs) }),
            banner = if (reorderMode) SkinView.REORDER_BANNER else banner,
        )
    }

    private fun toggleSpriteMenu(menu: SkinMenu, window: SkinWindow) {
        val top = menus.lastOrNull()
        if (top?.playlistMenu == menu && top.anchorWindow == window && !top.child) {
            popMenu()
            return
        }
        val sprites = PlGeom.menuSprites(menu)
        val extra = if (menu == SkinMenu.MISC) {
            listOf(SkinView.REORDER_MENU to if (reorderMode) "DONE" else "REORDER")
        } else {
            emptyList()
        }
        val anchor = when (menu) {
            SkinMenu.ADD -> SkinControl.PL_ADD
            SkinMenu.REMOVE -> SkinControl.PL_REM
            SkinMenu.SELECT -> SkinControl.PL_SEL
            SkinMenu.MISC -> SkinControl.PL_MISC
            SkinMenu.LIST -> SkinControl.PL_LIST
        }
        setRoot(
            OverlayModel(
                title = "",
                lines = sprites.indices.map { "mi:$it" to "" } + extra,
                anchor = anchor,
                anchorWindow = window,
                preferAbove = true,
                playlistMenu = menu,
                sprites = sprites.map { it.first },
                spriteOn = sprites.map { it.second },
            ),
        )
        focused = window
    }

    private fun setRoot(model: OverlayModel) {
        menus.clear()
        menus.add(model)
        noteMenus()
        applyMenus()
    }

    private fun pushMenu(model: OverlayModel) {
        menus.add(model)
        noteMenus()
        applyMenus()
    }

    private fun popMenu() {
        if (menus.isNotEmpty()) menus.removeAt(menus.lastIndex)
        noteMenus()
        applyMenus()
        push()
    }

    private fun closeMenus() {
        if (menus.isEmpty()) return
        menus.clear()
        noteMenus()
        applyMenus()
    }

    private fun applyMenus() {
        if (!::view.isInitialized) return
        view.menus = menus.toList()
        view.invalidate()
    }

    private fun refreshNamed(title: String) {
        val index = menus.indexOfLast { it.title == title }
        if (index < 0) return
        val old = menus[index]
        menus[index] = when (title) {
            "AMPINATOR" -> optionsModel(old.anchor, old.anchorWindow, old.child)
            "SETTINGS" -> settingsModel(old.child).copy(anchor = old.anchor, anchorWindow = old.anchorWindow)
            "SKINS" -> skinOverlay().copy(child = old.child, anchor = old.anchor, anchorWindow = old.anchorWindow)
            else -> return
        }
        noteMenus()
        if (::view.isInitialized) {
            view.menus = menus.toList()
            view.keepAwake = keepScreenPref()
            view.invalidate()
        }
    }

    private fun noteMenus() {
        Log.i(TAG, "menus ${menus.joinToString(">") { it.title.ifBlank { it.playlistMenu?.name ?: "menu" } }.ifBlank { "none" }}")
    }

    private fun aboutModel() = OverlayModel(
        "ABOUT",
        listOf(
            "diag" to "WMA DIAGNOSTICS",
            "close" to "CLOSE",
        ),
        child = true,
    )

    private fun playRow(bridge: PlaybackService.Bridge, index: Int) {
        val track = bridge.playlist.tracks().getOrNull(index)
        if (track != null && !track.playable) {
            val reason = track.failure?.takeIf { it.isNotBlank() } ?: "No error was recorded for this skip."
            Toast.makeText(this, "Retrying. $reason", Toast.LENGTH_LONG).show()
        }
        bridge.playAt(index)
    }

    private fun banner(text: String) {
        banner = text
        bannerUntil = System.currentTimeMillis() + 1600
    }

    private fun setReorder(on: Boolean) {
        reorderMode = on
        closeMenus()
        if (::view.isInitialized) view.reorderRows = on
        push()
    }

    private fun queryName(uri: Uri): String? =
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    private fun isPlayable(doc: DocumentFile): Boolean {
        if (PlayableAudio.acceptsName(doc.name)) return true
        return PlayableAudio.acceptsMime(doc.type)
    }

    private fun clock(ms: Long): String = TrackText.clock(ms)

    companion object {
        private const val TAG = "Phosphor"
        private const val PERM_AUDIO = "audio"
        private const val PERM_NOTIFY = "notify"
        private const val PERM_MIC = "mic"
        const val EXTRA_IMPORT_SKIN = "com.phosphor.player.IMPORT_SKIN"
        const val EXTRA_PLAY_FILE = "com.phosphor.player.PLAY_FILE"
        const val EXTRA_EQ = "com.phosphor.player.EQ"

        private fun visModeName(mode: VisMode): String = when (mode) {
            VisMode.BARS -> "bars"
            VisMode.SCOPE -> "scope"
            VisMode.OFF -> "off"
        }

        private fun visModeFrom(name: String): VisMode = when (name) {
            "scope" -> VisMode.SCOPE
            "off" -> VisMode.OFF
            else -> VisMode.BARS
        }
    }
}
