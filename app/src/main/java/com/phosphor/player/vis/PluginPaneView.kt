// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.vis

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import androidx.core.content.pm.PackageInfoCompat
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.os.SystemClock
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import com.phosphor.player.ui.SymmetricScroller
import android.util.Log
import com.phosphor.playback.AvsEngine
import com.phosphor.playback.AvsPresetWriter
import com.phosphor.playback.LegacyNames
import com.phosphor.playback.PaperRoute
import com.phosphor.playback.PlasmaDrift
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs

/**
 * Presets (projectM), scopes, Plasma Drift, and Morning Route. The skin's small analyzer is a
 * separate Android Visualizer and is not drawn here. Rendering pauses when the pane is hidden
 * or the screen is off. Android Auto does not stop it: the car flag used to stick
 * until the process was force-stopped.
 */
class PluginPaneView(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {
    enum class Mode { MILK, AVS, PLASMA, PAPER }

    var mode: Mode = Mode.MILK
        set(value) {
            field = value
            prefs.edit().putString(KEY_MODE, modeToken(value)).apply()
            paintModes()
            refreshPresetList()
            if (menuReady) showName(currentName())
        }
    var locked = false
        set(value) {
            field = value
            paintModes()
            gl.queueEvent { renderer.lock(value) }
        }
    var fullscreen = false
    var screenOn = true
    var onClose: (() -> Unit)? = null
    var onFullscreenChanged: ((Boolean) -> Unit)? = null
    var onKeepScreenChanged: ((Boolean) -> Unit)? = null
    var drainPcm: ((FloatArray) -> Int)? = null
    var onImportMilk: (() -> Unit)? = null
    var keepAwake: Boolean = false
        set(value) {
            field = value
            if (keepSwitch.isChecked != value) {
                keepSwitchSilent = true
                keepSwitch.isChecked = value
                keepSwitchSilent = false
            }
        }

    private val gl = GLSurfaceView(context)
    private val renderer = Renderer()
    private val card = LinearLayout(context)
    private val titleView = TextView(context)
    private val lockButton = TextView(context)
    private val modeMilk = TextView(context)
    private val modeAvs = TextView(context)
    private val modePlasma = TextView(context)
    private val modePaper = TextView(context)
    private val paper = PaperRoute()
    private val paperUniforms = PaperRoute.Uniforms()
    private val paperMono = FloatArray(2048)
    private var paperClock = 0L
    private val paperSource: String = runCatching {
        context.assets.open("vis/morning_route.frag").bufferedReader().use { it.readText() }
    }.getOrDefault("")
    private val prefs = context.getSharedPreferences("phosphor", Context.MODE_PRIVATE)
    private var milkDir: File? = null
    private var userMilkDir: File? = null
    private val presetList = LinearLayout(context)
    private val presetScroll = SymmetricScroller(context)
    private val importMilk = TextView(context)
    private var menuReady = false
    private lateinit var menuScroll: ScrollView
    private val keepSwitch = Switch(context)
    private var keepSwitchSilent = false
    private val gestures = GestureDetector(context, Gestures())
    private var presetAt = SystemClock.elapsedRealtime()
    private val pcm = FloatArray(4096)
    private var running = false

    init {
        setBackgroundColor(Color.BLACK)
        gl.setEGLContextClientVersion(3)
        gl.setRenderer(renderer)
        gl.renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
        addView(gl, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        card.orientation = LinearLayout.VERTICAL
        card.setPadding(dp(16), dp(14), dp(16), dp(14))
        card.background = GradientDrawable().apply {
            setColor(0xF0101408.toInt())
            cornerRadius = dp(8).toFloat()
            setStroke(dp(2), 0xFF3D8F45.toInt())
        }
        titleView.setTextColor(0xFFB6FF4A.toInt())
        titleView.textSize = 16f
        titleView.setPadding(0, 0, 0, dp(10))
        card.addView(titleView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        lockButton.text = "Lock"
        styleRow(lockButton)
        lockButton.setOnClickListener { locked = !locked }
        card.addView(lockButton, rowParams())
        val modes = LinearLayout(context)
        modes.orientation = LinearLayout.HORIZONTAL
        modes.gravity = Gravity.CENTER
        styleRow(modes)
        modeMilk.text = "Presets"
        modeAvs.text = "Scopes"
        modePlasma.text = "Plasma Drift"
        for (label in listOf(modeMilk, modeAvs, modePlasma)) {
            label.setPadding(dp(6), dp(8), dp(6), dp(8))
            label.textSize = 14f
            modes.addView(label)
        }
        modeMilk.setOnClickListener { mode = Mode.MILK }
        modeAvs.setOnClickListener { mode = Mode.AVS }
        modePlasma.setOnClickListener { mode = Mode.PLASMA }
        val chevron = TextView(context)
        chevron.text = "▾"
        chevron.setTextColor(0xFFB6FF4A.toInt())
        chevron.setPadding(dp(8), dp(8), dp(4), dp(8))
        chevron.setOnClickListener {
            mode = when (mode) {
                Mode.MILK -> Mode.AVS
                Mode.AVS -> Mode.PLASMA
                Mode.PLASMA -> Mode.PAPER
                Mode.PAPER -> Mode.MILK
            }
        }
        modes.addView(chevron)
        val modeBlock = LinearLayout(context)
        modeBlock.orientation = LinearLayout.VERTICAL
        modeBlock.addView(modes)
        modePaper.text = "Morning Route"
        modePaper.setPadding(dp(6), dp(8), dp(6), dp(8))
        modePaper.textSize = 14f
        modePaper.gravity = Gravity.CENTER
        modePaper.setOnClickListener { mode = Mode.PAPER }
        val paperParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        paperParams.topMargin = dp(4)
        modeBlock.addView(modePaper, paperParams)
        card.addView(modeBlock, rowParams())
        presetList.orientation = LinearLayout.VERTICAL
        presetScroll.addView(presetList)
        val presetParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(168))
        presetParams.topMargin = dp(8)
        card.addView(presetScroll, presetParams)
        importMilk.text = "Import .milk"
        styleRow(importMilk)
        importMilk.setOnClickListener { onImportMilk?.invoke() }
        card.addView(importMilk, rowParams())
        val full = TextView(context)
        full.text = "Full screen"
        styleRow(full)
        full.setOnClickListener {
            fullscreen = !fullscreen
            hideMenu()
            onFullscreenChanged?.invoke(fullscreen)
        }
        card.addView(full, rowParams())
        val keepRow = LinearLayout(context)
        keepRow.orientation = LinearLayout.HORIZONTAL
        keepRow.gravity = Gravity.CENTER_VERTICAL
        styleRow(keepRow)
        val keepLabel = TextView(context)
        keepLabel.text = "Keep screen on"
        keepLabel.setTextColor(0xFFB6FF4A.toInt())
        keepLabel.textSize = 15f
        keepRow.addView(keepLabel, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        keepSwitch.setOnCheckedChangeListener { _, checked ->
            if (!keepSwitchSilent) onKeepScreenChanged?.invoke(checked)
        }
        keepSwitch.thumbTintList = ColorStateList.valueOf(0xFFB6FF4A.toInt())
        keepSwitch.trackTintList = ColorStateList.valueOf(0xFF1E4D24.toInt())
        keepRow.addView(keepSwitch)
        card.addView(keepRow, rowParams())
        val cardParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        cardParams.gravity = Gravity.CENTER
        cardParams.leftMargin = dp(28)
        cardParams.rightMargin = dp(28)
        card.visibility = GONE
        card.isClickable = true
        val menuScroll = CardScroll(context)
        menuScroll.addView(card)
        menuScroll.visibility = GONE
        menuScroll.isFillViewport = false
        addView(menuScroll, cardParams)
        this.menuScroll = menuScroll
        mode = savedMode()
        menuReady = true
        paintModes()
    }

    private fun savedMode(): Mode = when (LegacyNames.pluginMode(prefs.getString(KEY_MODE, null))) {
        "scopes" -> Mode.AVS
        "plasma" -> Mode.PLASMA
        "morning" -> Mode.PAPER
        else -> Mode.MILK
    }

    private fun modeToken(value: Mode): String = when (value) {
        Mode.MILK -> "presets"
        Mode.AVS -> "scopes"
        Mode.PLASMA -> "plasma"
        Mode.PAPER -> "morning"
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)

    private fun rowParams(): LinearLayout.LayoutParams {
        val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        params.topMargin = dp(8)
        return params
    }

    private fun styleRow(view: View) {
        view.background = GradientDrawable().apply {
            setColor(0xFF102010.toInt())
            setStroke(dp(1), 0xFF3D8F45.toInt())
        }
        view.setPadding(dp(12), dp(10), dp(12), dp(10))
        if (view is TextView) {
            view.gravity = Gravity.CENTER
            view.setTextColor(0xFFB6FF4A.toInt())
            view.textSize = 16f
        }
    }

    fun setHostRunning(active: Boolean) {
        running = active && screenOn
        gl.renderMode = if (running) GLSurfaceView.RENDERMODE_CONTINUOUSLY else GLSurfaceView.RENDERMODE_WHEN_DIRTY
        if (!running) gl.queueEvent { /* leave the context; the next resume recreates if needed */ }
    }

    fun onHostPause() {
        gl.onPause()
        running = false
    }

    fun onHostResume() {
        gl.onResume()
        setHostRunning(running || visibility == VISIBLE)
    }

    fun preparePresets(filesDir: File, assetsMilk: (File) -> Unit) {
        val milk = File(filesDir, "presets/milk")
        val user = File(filesDir, "presets/user-milk")
        val textures = File(filesDir, "presets/textures")
        val avsDir = File(filesDir, "presets/avs")
        milk.mkdirs()
        user.mkdirs()
        avsDir.mkdirs()
        // Bundled presets live in this directory. Refresh them when the app version
        // changes so an upgrade drops files this version no longer ships. The
        // user folder is separate and is not wiped.
        val expected = PackageInfoCompat.getLongVersionCode(
            context.packageManager.getPackageInfo(context.packageName, 0)
        ).toString()
        val stamp = File(milk, ".bundle")
        if (!stamp.isFile || stamp.readText() != expected) {
            milk.listFiles()?.forEach { file ->
                if (file.isFile && file.extension.equals("milk", ignoreCase = true)) file.delete()
            }
            assetsMilk(milk)
            stamp.writeText(expected)
        }
        // Older installs copied an unlicensed texture pack here. Delete it.
        textures.listFiles()?.forEach { it.deleteRecursively() }
        textures.delete()
        if (avsDir.list().isNullOrEmpty()) {
            File(avsDir, "Scope Ring.avs").writeBytes(AvsPresetWriter.scopeRing())
            File(avsDir, "Pulse.avs").writeBytes(AvsPresetWriter.pulse())
            File(avsDir, "Drift.avs").writeBytes(AvsPresetWriter.drift())
        }
        milkDir = milk
        userMilkDir = user
        val remembered = prefs.getString(KEY_MILK, null)
        val saved = LegacyNames.resolveMilk(remembered) { name ->
            File(milk, name).isFile || File(user, name).isFile
        }
        if (!remembered.isNullOrBlank() && remembered != saved) {
            prefs.edit().putString(KEY_MILK, saved).apply()
        }
        gl.queueEvent {
            renderer.milkDirs = listOf(milk, user)
            renderer.textureDir = null
            renderer.selectFile = saved
            renderer.avsFiles = avsDir.listFiles { file -> file.extension.equals("avs", true) }?.sortedBy { it.name }.orEmpty()
            renderer.reload = true
        }
        refreshPresetList()
    }

    fun importMilk(displayName: String, bytes: ByteArray): Boolean {
        val dir = userMilkDir ?: return false
        if (bytes.isEmpty() || !String(bytes, Charsets.ISO_8859_1).contains("[preset00]")) return false
        dir.mkdirs()
        val safe = LegacyNames.safeMilkName(displayName)
        var dest = File(dir, safe)
        var n = 2
        while (dest.exists()) {
            dest = File(dir, safe.removeSuffix(".milk") + "-$n.milk")
            n++
        }
        val wrote = runCatching {
            FileOutputStream(dest).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
        }.isSuccess
        if (!wrote || !dest.isFile) {
            dest.delete()
            return false
        }
        prefs.edit().putString(KEY_MILK, dest.name).apply()
        gl.queueEvent {
            renderer.selectFile = dest.name
            renderer.reload = true
        }
        refreshPresetList()
        showName(prettyMilk(dest.name))
        return true
    }

    fun deleteUserMilk(fileName: String): Boolean {
        val dir = userMilkDir ?: return false
        if (fileName.contains('/') || fileName.contains('\\')) return false
        val file = File(dir, fileName)
        if (file.parentFile != dir || !file.isFile || !file.delete()) return false
        if (prefs.getString(KEY_MILK, null) == fileName) prefs.edit().remove(KEY_MILK).apply()
        gl.queueEvent {
            renderer.selectFile = prefs.getString(KEY_MILK, null)
            renderer.reload = true
        }
        refreshPresetList()
        return true
    }

    private fun menuOpen(): Boolean = ::menuScroll.isInitialized && menuScroll.visibility == VISIBLE

    private fun refreshPresetList() {
        val show = mode == Mode.MILK
        presetScroll.visibility = if (show) VISIBLE else GONE
        importMilk.visibility = if (show) VISIBLE else GONE
        if (!show) return
        val kept = presetScroll.scrollOffset()
        presetList.removeAllViews()
        val rows = milkFiles()
        if (rows.isEmpty()) {
            val empty = TextView(context)
            empty.text = "No presets yet"
            empty.setTextColor(0xFF6A8F55.toInt())
            empty.textSize = 14f
            empty.setPadding(dp(8), dp(6), dp(8), dp(6))
            presetList.addView(empty)
            return
        }
        val selected = prefs.getString(KEY_MILK, null)
        for (file in rows) {
            val row = LinearLayout(context)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(8), dp(6), dp(4), dp(6))
            row.isLongClickable = false
            val label = TextView(context)
            label.isLongClickable = false
            val mark = if (file.name == selected) "> " else ""
            label.text = mark + prettyMilk(file.name)
            label.setTextColor(0xFFB6FF4A.toInt())
            label.textSize = 14f
            label.setOnClickListener {
                prefs.edit().putString(KEY_MILK, file.name).apply()
                gl.queueEvent {
                    renderer.selectFile = file.name
                    if (renderer.handleLive()) renderer.applySelect() else renderer.reload = true
                }
                refreshPresetList()
                showName(prettyMilk(file.name))
            }
            row.addView(label, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (file.parentFile == userMilkDir) {
                val delete = TextView(context)
                delete.isLongClickable = false
                delete.text = "Delete"
                delete.setTextColor(0xFFFFB4A2.toInt())
                delete.textSize = 13f
                delete.setPadding(dp(8), dp(4), dp(8), dp(4))
                delete.setOnClickListener { deleteUserMilk(file.name) }
                row.addView(delete)
            }
            presetList.addView(row)
        }
        presetScroll.post { presetScroll.restoreScroll(kept) }
    }

    /**
     * The card itself can scroll when it is taller than the pane. A drag that
     * starts on the preset list belongs to that list. [ScrollView] would take it
     * anyway, including when the card already fits and there is nothing to scroll.
     */
    private inner class CardScroll(context: Context) : ScrollView(context) {
        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            if (presetScroll.visibility == VISIBLE && pointInPreset(ev)) return false
            return super.onInterceptTouchEvent(ev)
        }

        private fun pointInPreset(ev: MotionEvent): Boolean {
            if (presetScroll.width <= 0 || presetScroll.height <= 0) return false
            val loc = IntArray(2)
            presetScroll.getLocationOnScreen(loc)
            val x = ev.rawX
            val y = ev.rawY
            return x >= loc[0] && y >= loc[1] && x < loc[0] + presetScroll.width && y < loc[1] + presetScroll.height
        }
    }

    private fun milkFiles(): List<File> {
        fun list(dir: File?): List<File> {
            if (dir == null || !dir.isDirectory) return emptyList()
            return dir.listFiles().orEmpty().filter { it.isFile && it.extension.equals("milk", ignoreCase = true) }
        }
        return (list(milkDir) + list(userMilkDir)).sortedBy { it.name.lowercase() }
    }

    private fun prettyMilk(fileName: String): String {
        val stem = fileName.removeSuffix(".milk")
        return if (stem.length > 3 && stem[0].isDigit() && stem[1].isDigit() && stem[2] == '-') stem.substring(3) else stem
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        gestures.onTouchEvent(event)
        return true
    }

    private fun paintModes() {
        fun tone(label: TextView, selected: Boolean) {
            label.setTextColor(if (selected) 0xFFB6FF4A.toInt() else 0xFF6A8F55.toInt())
        }
        tone(modeMilk, mode == Mode.MILK)
        tone(modeAvs, mode == Mode.AVS)
        tone(modePlasma, mode == Mode.PLASMA)
        tone(modePaper, mode == Mode.PAPER)
        lockButton.setTextColor(if (locked) Color.WHITE else 0xFFB6FF4A.toInt())
        lockButton.text = if (locked) "Locked" else "Lock"
    }

    private fun showName(text: String) {
        titleView.text = text
        refreshPresetList()
        card.visibility = VISIBLE
        if (::menuScroll.isInitialized) menuScroll.visibility = VISIBLE
    }

    private fun hideMenu() {
        card.visibility = GONE
        if (::menuScroll.isInitialized) menuScroll.visibility = GONE
    }

    private fun currentName(): String = when (mode) {
        Mode.MILK -> renderer.milkName
        Mode.AVS -> "${renderer.avsIndex}  ${renderer.avsFiles.getOrNull(renderer.avsIndex)?.nameWithoutExtension ?: "Scopes"}"
        Mode.PLASMA -> "Plasma Drift"
        Mode.PAPER -> "Morning Route"
    }

    private fun step(direction: Int) {
        presetAt = SystemClock.elapsedRealtime()
        gl.queueEvent {
            renderer.step(direction)
            val label = currentName()
            post { showName(label) }
        }
    }

    private inner class Gestures : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            if (menuOpen()) hideMenu() else showName(currentName())
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            fullscreen = !fullscreen
            hideMenu()
            onFullscreenChanged?.invoke(fullscreen)
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            val dx = e2.x - (e1?.x ?: e2.x)
            val dy = e2.y - (e1?.y ?: e2.y)
            if (abs(dx) > abs(dy) && dx < -120f) {
                onClose?.invoke()
                return true
            }
            if (abs(dy) > abs(dx) && abs(dy) > 80f) {
                step(if (dy < 0) 1 else -1)
                return true
            }
            return false
        }
    }

    private inner class Renderer : GLSurfaceView.Renderer {
        var milkDirs: List<File> = emptyList()
        var textureDir: File? = null
        var avsFiles: List<File> = emptyList()
        var avsIndex = 0
        var reload = false
        @Volatile var milkName = "Presets"
        @Volatile var milkFile = ""
        private var handle = 0L
        private var program = 0
        private var paperProgram = 0
        private var texture = 0
        private val quad: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
            position(0)
        }
        private val avs = AvsEngine()
        private var avsLoaded = ""
        private var plasmaPrevious: IntArray? = null
        private var plasmaFrame = 0
        private var width = 1
        private var height = 1
        private val rgba = ByteBuffer.allocateDirect(192 * 192 * 4).order(ByteOrder.nativeOrder())
        private var lastCount = 0

        fun lock(value: Boolean) {
            if (handle != 0L) ProjectM.nativeLock(handle, value)
        }

        fun step(direction: Int) {
            when (mode) {
                Mode.MILK -> if (handle != 0L) ProjectM.nativeStep(handle, direction, false)
                Mode.AVS -> if (avsFiles.isNotEmpty()) {
                    avsIndex = (avsIndex + direction).floorMod(avsFiles.size)
                    avsLoaded = ""
                }
                Mode.PLASMA -> plasmaFrame += if (direction < 0) -30 else 30
                Mode.PAPER -> Unit
            }
            if (handle != 0L && mode == Mode.MILK) {
                milkName = ProjectM.nativePresetName(handle)
                milkFile = ProjectM.nativeCurrentFile(handle)
                val file = milkFile
                if (file.isNotBlank()) post { prefs.edit().putString(KEY_MILK, File(file).name).apply() }
            }
        }

        var selectFile: String? = null

        fun handleLive(): Boolean = handle != 0L

        fun applySelect() {
            val name = selectFile
            if (handle == 0L || name.isNullOrBlank()) return
            ProjectM.nativeSelect(handle, name)
            milkName = ProjectM.nativePresetName(handle)
            milkFile = ProjectM.nativeCurrentFile(handle)
        }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            if (handle != 0L) {
                ProjectM.nativeDestroy(handle)
                handle = 0L
            }
            runCatching { ProjectM.load() }
            handle = runCatching { ProjectM.nativeCreate() }.getOrDefault(0L)
            reload = true
            program = link(VERT, FRAG)
            paperProgram = if (paperSource.isEmpty()) 0 else link(PAPER_VERT, paperSource)
            val textures = IntArray(1)
            GLES30.glGenTextures(1, textures, 0)
            texture = textures[0]
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        }

        override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
            width = w.coerceAtLeast(1)
            height = h.coerceAtLeast(1)
            GLES30.glViewport(0, 0, width, height)
            if (handle != 0L) ProjectM.nativeResize(handle, width, height)
        }

        override fun onDrawFrame(gl: GL10?) {
            if (!running || !screenOn) return
            val now = SystemClock.elapsedRealtime()
            if (!locked && now - presetAt > 20_000L) {
                presetAt = now
                step(1)
            }
            if (reload && handle != 0L) {
                reload = false
                ProjectM.nativeClear(handle)
                textureDir?.let { ProjectM.nativeSetTexturePath(handle, it.absolutePath) }
                for (dir in milkDirs) ProjectM.nativeAddPath(handle, dir.absolutePath)
                ProjectM.nativeShowFirst(handle)
                applySelect()
                ProjectM.nativeLock(handle, locked)
                milkName = ProjectM.nativePresetName(handle)
                milkFile = ProjectM.nativeCurrentFile(handle)
            }
            lastCount = drainPcm?.invoke(pcm) ?: 0
            val count = lastCount
            if (mode == Mode.MILK && handle != 0L) milkName = ProjectM.nativePresetName(handle)
            if (card.visibility == VISIBLE) {
                val label = currentName()
                if (titleView.text != label) post { titleView.text = label }
            }
            when (mode) {
                Mode.MILK -> {
                    if (handle == 0L) {
                        GLES30.glClearColor(0f, 0f, 0f, 1f)
                        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
                    } else {
                        if (count > 0) ProjectM.nativePcm(handle, pcm, count)
                        ProjectM.nativeRender(handle)
                    }
                }
                Mode.AVS -> drawCpu(renderAvs())
                Mode.PLASMA -> drawCpu(renderPlasma())
                Mode.PAPER -> drawPaper()
            }
        }

        private fun drawPaper() {
            val now = SystemClock.elapsedRealtime()
            val dt = if (paperClock == 0L) 0.016f else ((now - paperClock) / 1000f).coerceIn(0f, 0.05f)
            paperClock = now
            val frames = lastCount.coerceIn(0, paperMono.size)
            for (i in 0 until frames) paperMono[i] = monoAt(i)
            paper.step(dt, paperMono, frames)
            paper.write(paperUniforms)
            GLES30.glDisable(GLES30.GL_BLEND)
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            if (paperProgram == 0) {
                GLES30.glClearColor(0.02f, 0f, 0.04f, 1f)
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
                return
            }
            GLES30.glUseProgram(paperProgram)
            fun loc(name: String) = GLES30.glGetUniformLocation(paperProgram, name)
            val u = paperUniforms
            GLES30.glUniform2f(loc("uRes"), width.toFloat(), height.toFloat())
            GLES30.glUniform1f(loc("uTime"), u.time)
            GLES30.glUniform1f(loc("uScroll"), u.scroll)
            GLES30.glUniform1f(loc("uLevel"), u.level)
            GLES30.glUniform1f(loc("uBass"), u.bass)
            GLES30.glUniform1fv(loc("uWave"), PaperRoute.WAVE, u.wave, 0)
            GLES30.glUniform1fv(loc("uSpec"), PaperRoute.SPEC, u.spec, 0)
            GLES30.glUniform4fv(loc("uFlight"), PaperRoute.FLIGHTS, u.flight, 0)
            GLES30.glUniform4fv(loc("uSpark"), PaperRoute.BURSTS, u.spark, 0)
            GLES30.glUniform1fv(loc("uKind"), PaperRoute.BURSTS, u.kind, 0)
            GLES30.glUniform2fv(loc("uCrack"), PaperRoute.CRACKS, u.crack, 0)
            GLES30.glUniform4f(loc("uBike"), u.bike[0], u.bike[1], u.bike[2], u.bike[3])
            GLES30.glUniform4fv(loc("uObs"), PaperRoute.OBSTACLES, u.obs, 0)
            GLES30.glUniform4fv(loc("uObsExt"), PaperRoute.OBSTACLES, u.obsExt, 0)
            val pos = GLES30.glGetAttribLocation(paperProgram, "aPos")
            GLES30.glEnableVertexAttribArray(pos)
            quad.position(0)
            GLES30.glVertexAttribPointer(pos, 2, GLES30.GL_FLOAT, false, 0, quad)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            GLES30.glDisableVertexAttribArray(pos)
        }

        private fun renderAvs(): IntArray {
            val file = avsFiles.getOrNull(avsIndex)
            if (file != null && file.name != avsLoaded) {
                avs.load(file.readBytes(), file.nameWithoutExtension)
                avsLoaded = file.name
            }
            val wave = FloatArray(64)
            for (i in wave.indices) wave[i] = if (i < lastCount) monoAt(i) else 0f
            return avs.render(192, 192, wave, beat = false)
        }

        private fun renderPlasma(): IntArray {
            plasmaFrame++
            val wave = FloatArray(64) { i -> monoAt(i) }
            val frame = PlasmaDrift.render(192, 192, wave, plasmaFrame, plasmaPrevious)
            plasmaPrevious = frame
            return frame
        }

        private fun monoAt(frame: Int): Float = (pcm[2 * frame] + pcm[2 * frame + 1]) * 0.5f

        private fun drawCpu(argb: IntArray) {
            rgba.clear()
            for (pixel in argb) {
                rgba.put(((pixel shr 16) and 255).toByte())
                rgba.put(((pixel shr 8) and 255).toByte())
                rgba.put((pixel and 255).toByte())
                rgba.put(255.toByte())
            }
            rgba.position(0)
            GLES30.glClearColor(0f, 0f, 0f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, 192, 192, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, rgba)
            GLES30.glUseProgram(program)
            val pos = GLES30.glGetAttribLocation(program, "aPos")
            GLES30.glEnableVertexAttribArray(pos)
            quad.position(0)
            GLES30.glVertexAttribPointer(pos, 2, GLES30.GL_FLOAT, false, 0, quad)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            GLES30.glDisableVertexAttribArray(pos)
        }

        private fun link(vertex: String, fragment: String): Int {
            fun shader(type: Int, source: String): Int {
                val id = GLES30.glCreateShader(type)
                GLES30.glShaderSource(id, source)
                GLES30.glCompileShader(id)
                val ok = IntArray(1)
                GLES30.glGetShaderiv(id, GLES30.GL_COMPILE_STATUS, ok, 0)
                if (ok[0] == 0) Log.e("PhosphorVis", GLES30.glGetShaderInfoLog(id))
                return id
            }
            val program = GLES30.glCreateProgram()
            GLES30.glAttachShader(program, shader(GLES30.GL_VERTEX_SHADER, vertex))
            GLES30.glAttachShader(program, shader(GLES30.GL_FRAGMENT_SHADER, fragment))
            GLES30.glLinkProgram(program)
            val linked = IntArray(1)
            GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, linked, 0)
            if (linked[0] == 0) Log.e("PhosphorVis", GLES30.glGetProgramInfoLog(program))
            return program
        }
    }

    private fun Int.floorMod(size: Int): Int = ((this % size) + size) % size

    companion object {
        private const val VERT = """#version 300 es
in vec2 aPos;
out vec2 vUv;
void main() {
  vUv = aPos * 0.5 + 0.5;
  gl_Position = vec4(aPos, 0.0, 1.0);
}
"""
        private const val FRAG = """#version 300 es
precision mediump float;
in vec2 vUv;
uniform sampler2D uTex;
out vec4 fragColor;
void main() {
  fragColor = texture(uTex, vec2(vUv.x, 1.0 - vUv.y));
}
"""
        private const val KEY_MODE = "plugin_mode"
        private const val KEY_MILK = "milk_file"
        private const val PAPER_VERT = """#version 300 es
in vec2 aPos;
void main() {
  gl_Position = vec4(aPos, 0.0, 1.0);
}
"""
    }
}
