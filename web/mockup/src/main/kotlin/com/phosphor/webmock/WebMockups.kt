// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.webmock

import com.phosphor.layout.LayoutEngine
import com.phosphor.layout.LayoutRequest
import com.phosphor.layout.RightPanelContent
import com.phosphor.skin.ArgbBuffer
import com.phosphor.skin.FrameComposer
import com.phosphor.skin.DecodedImage
import com.phosphor.skin.Glyphs
import com.phosphor.skin.LoadedSkin
import com.phosphor.skin.PlGeom
import com.phosphor.skin.PlRow
import com.phosphor.skin.RectI
import com.phosphor.skin.RenderState
import com.phosphor.skin.SkinImages
import com.phosphor.skin.SkinLoader
import com.phosphor.skin.SkinWindow
import com.phosphor.skin.TransportStatus
import com.phosphor.skin.VisFrame
import com.phosphor.skin.VisMode
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Phase-1 web mockups. Paints the real bundled skins with [FrameComposer] and
 * [LayoutEngine], then draws browser chrome around those pixels.
 *
 * From the repository root:
 *   ./gradlew -p web/mockup run
 *
 * Writes PNGs to /opt/cursor/artifacts/. This is not the web app.
 */
private val BG = Color(0x0A, 0x0A, 0x0C)
private val FIELD = Color(0x14, 0x16, 0x1A)
private val LINE = Color(0x2A, 0x2E, 0x36)
private val INK = Color(0xE4, 0xE6, 0xEA)
private val DIM = Color(0x8E, 0x93, 0x9C)
private val AMBER = Color(0xFF, 0xB0, 0x30)
private val CHROME = Color(0x1A, 0x1C, 0x20)
private val PAGE = Color(0x12, 0x14, 0x18)

private const val AMBER_ARGB = 0xFFFFB030.toInt()
private const val INK_ARGB = 0xFFE4E6EA.toInt()
private const val DIM_ARGB = 0xFF8E939C.toInt()

private val BARS = intArrayOf(5, 8, 11, 14, 12, 9, 15, 16, 13, 10, 7, 12, 15, 11, 8, 6, 10, 13, 9)

/** The large pane is a pledit frame from the composer. Its picture is not a preset render. */
private enum class BigVis { BARS, STAND_IN }

private val BUNDLED = listOf(
    "phosphor.wsz" to "AMPINATOR",
    "bayside.wsz" to "BAYSIDE",
    "brass-bedside-receiver.wsz" to "BRASS BEDSIDE RECEIVER",
    "candy-colored-pocket.wsz" to "CANDY COLORED POCKET",
    "cyberpunk-terminal.wsz" to "CYBERPUNK TERMINAL",
    "ember.wsz" to "EMBER",
    "kitchen-table-radio.wsz" to "KITCHEN TABLE RADIO",
    "modular-synth-rack.wsz" to "MODULAR SYNTH RACK",
    "neon-bubblegum.wsz" to "NEON BUBBLEGUM",
    "phosphor-mine.wsz" to "AMPINATOR MINE",
    "phosphor-night-bus.wsz" to "AMPINATOR NIGHT BUS",
    "pixel-pet-dreams.wsz" to "PIXEL PET DREAMS",
    "pocket-cassette-deck.wsz" to "POCKET CASSETTE DECK",
    "shortwave.wsz" to "SHORTWAVE",
    "smoked-glass.wsz" to "SMOKED GLASS",
    "vaporwave-mall-kiosk.wsz" to "VAPORWAVE MALL KIOSK",
    "xt-5160.wsz" to "XT 5160",
)

fun main() {
    val root = repoRoot()
    val skinsDir = File(root, "app/src/main/assets/skins")
    val phosphor = loadSkin(skinsDir, "phosphor.wsz", "Ampinator")
    val state = playerState("AMPINATOR - NIGHT SIGNAL")
    val desktop = renderLayout(
        phosphor,
        state,
        LayoutRequest(1200, 722, landscape = true, rightPanel = RightPanelContent.VISUALIZER),
        BigVis.STAND_IN,
    )
    val phone = renderLayout(
        phosphor,
        state,
        LayoutRequest(550, 1072, landscape = false),
    )
    val library = renderLibrary(skinsDir, phosphor)
    val out = File("/opt/cursor/artifacts").apply { mkdirs() }
    save(out, "phosphor-web-desktop.png", desktopFrame(desktop))
    save(out, "phosphor-web-phone.png", phoneFrame(phone))
    save(out, "phosphor-web-library.png", libraryFrame(library))
    println("wrote ${out.absolutePath}")
}

private fun repoRoot(): File {
    var dir = File(System.getProperty("user.dir")).absoluteFile
    repeat(8) {
        if (File(dir, "app/src/main/assets/skins/phosphor.wsz").isFile) return dir
        dir = dir.parentFile ?: error("repo root not found from ${System.getProperty("user.dir")}")
    }
    error("repo root not found from ${System.getProperty("user.dir")}")
}

private fun loadSkin(dir: File, file: String, name: String): LoadedSkin {
    val bytes = File(dir, file).readBytes()
    val skin = SkinLoader.load(bytes, name)
    check(skin.sheet("main") != null) { "$file has no main window: ${skin.warnings}" }
    return skin
}

private fun playerState(title: String): RenderState {
    val rows = listOf(
        PlRow("Night Signal", "3:12", false, true),
        PlRow("Glass Harbor", "4:01", true, false),
        PlRow("Copper Line", "2:44", false, false),
        PlRow("Low Orbit", "5:18", false, false),
        PlRow("Paper Kite", "3:55", false, false),
        PlRow("North Stair", "4:12", false, false),
        PlRow("Soft Alarm", "3:03", false, false),
        PlRow("Yard Light", "6:40", false, false),
    )
    val peaks = IntArray(BARS.size) { (BARS[it] + 2).coerceAtMost(16) }
    return RenderState(
        status = TransportStatus.PLAYING,
        positionMs = 2 * 60_000L + 43_000L,
        durationMs = 3 * 60_000L + 12_000L,
        title = title,
        kbps = "320",
        khz = "44",
        channels = 2,
        volume = 78,
        balance = -20,
        shuffle = true,
        repeatOn = true,
        eqOn = true,
        bands = intArrayOf(50, 62, 58, 54, 50, 48, 52, 60, 64, 58, 50),
        rows = rows,
        totalLabel = "33:05",
        vis = VisFrame(VisMode.BARS, BARS, IntArray(76), peaks),
    )
}

private fun renderLayout(
    skin: LoadedSkin,
    state: RenderState,
    request: LayoutRequest,
    bigVis: BigVis = BigVis.BARS,
): BufferedImage {
    val layout = LayoutEngine.layout(request.copy(trackCount = state.rows.size))
    val image = BufferedImage(request.viewportWidth, request.viewportHeight, BufferedImage.TYPE_INT_RGB)
    val g = image.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
    g.color = Color.BLACK
    g.fillRect(0, 0, image.width, image.height)
    val images = SkinImages(skin, skin)
    val graph = IntArray(19) { y -> images.sheet("eqmain")?.pixel(115, 294 + y) ?: AMBER_ARGB }
    for (window in layout.windows) {
        val ops = when (window.id) {
            SkinWindow.MAIN -> FrameComposer.main(state, skin.visColors, skin.sheet("nums_ex") != null)
            SkinWindow.EQUALIZER -> FrameComposer.equalizer(state, graph)
            SkinWindow.PLAYLIST -> FrameComposer.composePlaylist(
                state, skin.playlist, window.skinW, window.skinH, window.id, 0, true,
            )
            SkinWindow.LIBRARY -> when (bigVis) {
                BigVis.BARS -> FrameComposer.visualizerPane(
                    state, skin.visColors, window.skinW, window.skinH, window.id,
                )
                BigVis.STAND_IN -> FrameComposer.pluginFrame(window.skinW, window.skinH, state.focused == window.id)
            }
        }
        val buffer = ArgbBuffer(window.skinW, window.skinH)
        buffer.draw(ops) { images.sheet(it) }
        if (window.id == SkinWindow.LIBRARY && bigVis == BigVis.STAND_IN) {
            val face = images.sheet("text")
            if (face != null) paintStandIn(buffer, face)
        }
        blitNearest(
            g,
            buffer.pixels,
            window.skinW,
            window.skinH,
            window.screenX.roundToInt(),
            window.screenY.roundToInt(),
            window.screenW.roundToInt(),
            window.screenH.roundToInt(),
        )
    }
    g.dispose()
    checkInk(image, "layout ${request.viewportWidth}x${request.viewportHeight}")
    return image
}

private fun paintStandIn(buffer: ArgbBuffer, sheet: DecodedImage) {
    val scale = 2
    val lines = listOf(
        "MILKDROP" to AMBER_ARGB,
        "PRESET PLAYS HERE" to INK_ARGB,
        "COMPOSED STAND-IN" to AMBER_ARGB,
    )
    val lineH = Glyphs.HEIGHT * scale
    val gap = 8
    val block = lines.size * lineH + (lines.size - 1) * gap
    val innerX = PlGeom.LEFT
    val innerY = PlGeom.TOP
    val innerW = (buffer.width - PlGeom.LEFT - PlGeom.RIGHT).coerceAtLeast(1)
    val innerH = (buffer.height - PlGeom.TOP - PlGeom.BOTTOM).coerceAtLeast(1)
    val clip = RectI(innerX, innerY, innerW, innerH)
    var y = innerY + (innerH - block) / 2
    for ((text, color) in lines) {
        val tw = text.length * Glyphs.WIDTH * scale
        val x = innerX + (innerW - tw) / 2
        buffer.glyphs(sheet, text, x, y, color, clip, scale)
        y += lineH + gap
    }
}

private fun renderMain(skin: LoadedSkin, state: RenderState): BufferedImage {
    val images = SkinImages(skin, skin)
    val ops = FrameComposer.main(state, skin.visColors, skin.sheet("nums_ex") != null)
    val buffer = ArgbBuffer(275, 116)
    buffer.draw(ops) { images.sheet(it) }
    return raster(buffer.pixels, 275, 116)
}

private fun renderLibrary(dir: File, phosphor: LoadedSkin): BufferedImage {
    val text = phosphor.sheet("text") ?: error("phosphor text.bmp missing")
    val thumbs = BUNDLED.map { (file, name) ->
        name to renderMain(loadSkin(dir, file, name), playerState(name))
    }
    val cols = 3
    val gap = 20
    val pad = 28
    val cardPad = 10
    val nameScale = 2
    val nameH = Glyphs.HEIGHT * nameScale
    val cardW = cardPad * 2 + 275
    val cardH = cardPad * 2 + 116 + 8 + nameH
    val gridW = cols * cardW + (cols - 1) * gap
    val pageW = pad * 2 + gridW
    val rows = ceil(thumbs.size / cols.toDouble()).toInt()
    val headerH = 36
    val tabH = 22
    val dropH = 44
    val footerH = nameH
    val gridH = rows * cardH + (rows - 1) * gap
    val pageH = pad + headerH + 18 + tabH + 16 + dropH + 20 + gridH + 18 + footerH + pad
    val page = BufferedImage(pageW, pageH, BufferedImage.TYPE_INT_RGB)
    val g = page.createGraphics()
    nearest(g)
    g.color = BG
    g.fillRect(0, 0, pageW, pageH)

    var y = pad
    val title = glyphs(text, "LIBRARY", AMBER_ARGB, 3)
    g.drawImage(title, pad, y + (headerH - title.height) / 2, null)
    val importLabel = glyphs(text, "IMPORT WSZ", AMBER_ARGB, 2)
    val openLabel = glyphs(text, "OPEN FOLDER", AMBER_ARGB, 2)
    val importW = importLabel.width + 28
    val openW = openLabel.width + 28
    var bx = pageW - pad - importW
    button(g, bx, y, importW, headerH, importLabel)
    bx -= 12 + openW
    button(g, bx, y, openW, headerH, openLabel)
    y += headerH + 18

    val tabNames = listOf("SKINS", "ALBUMS", "ARTISTS", "FOLDERS")
    var tx = pad
    for ((index, tab) in tabNames.withIndex()) {
        val on = index == 0
        val strip = glyphs(text, tab, if (on) AMBER_ARGB else DIM_ARGB, 2)
        g.drawImage(strip, tx, y, null)
        if (on) {
            g.color = AMBER
            g.fillRect(tx, y + strip.height + 4, strip.width, 2)
        }
        tx += strip.width + 28
    }
    y += tabH + 16

    g.color = FIELD
    g.fillRect(pad, y, pageW - pad * 2, dropH)
    g.color = AMBER
    g.stroke = BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, floatArrayOf(4f, 4f), 0f)
    g.drawRect(pad, y, pageW - pad * 2 - 1, dropH - 1)
    val drop = glyphs(text, "DROP AUDIO, A FOLDER, OR A .WSZ", INK_ARGB, 2)
    g.drawImage(drop, pad + 16, y + (dropH - drop.height) / 2, null)
    y += dropH + 20

    thumbs.forEachIndexed { index, (name, thumb) ->
        val col = index % cols
        val row = index / cols
        val x = pad + col * (cardW + gap)
        val cy = y + row * (cardH + gap)
        val selected = index == 0
        g.color = FIELD
        g.fillRect(x, cy, cardW, cardH)
        g.color = if (selected) AMBER else LINE
        g.stroke = BasicStroke(if (selected) 2f else 1f)
        g.drawRect(x, cy, cardW - 1, cardH - 1)
        g.drawImage(thumb, x + cardPad, cy + cardPad, null)
        val label = glyphs(text, name, if (selected) AMBER_ARGB else INK_ARGB, nameScale)
        g.drawImage(label, x + cardPad, cy + cardPad + 116 + 8, null)
    }
    y += gridH + 18
    val footer = glyphs(text, "PLAYBACK KEEPS GOING WHILE YOU CHANGE SKINS", DIM_ARGB, 2)
    g.drawImage(footer, pad, y, null)
    g.dispose()
    checkInk(page, "library")
    return page
}

private fun button(g: Graphics2D, x: Int, y: Int, w: Int, h: Int, label: BufferedImage) {
    g.color = FIELD
    g.fillRect(x, y, w, h)
    g.color = AMBER
    g.stroke = BasicStroke(1f)
    g.drawRect(x, y, w - 1, h - 1)
    g.drawImage(label, x + (w - label.width) / 2, y + (h - label.height) / 2, null)
}

private fun glyphs(sheet: com.phosphor.skin.DecodedImage, text: String, color: Int, scale: Int): BufferedImage {
    val step = max(1, scale)
    val w = max(1, text.length * Glyphs.WIDTH * step)
    val h = Glyphs.HEIGHT * step
    val buffer = ArgbBuffer(w, h)
    if (text.isNotEmpty()) {
        buffer.glyphs(sheet, text, 0, 0, color, RectI(0, 0, w, h), step)
    }
    val image = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
    image.setRGB(0, 0, w, h, buffer.pixels, 0, w)
    return image
}

private fun desktopFrame(content: BufferedImage): BufferedImage =
    browserFrame(
        content = content,
        url = "phosphor.app",
        tab = "Ampinator",
        title = "Ampinator on the web — desktop browser",
        lines = listOf(
            "Real render: phosphor.wsz decoded by SkinLoader. Main, equalizer, and playlist are painted by FrameComposer and placed by LayoutEngine (landscape, scale 2). The small bars are VisualizerPixels. The right-hand frame is the skin's pledit tiles from pluginFrame.",
            "Composed: the browser chrome, the page background, this caption, and the stand-in wording in the right-hand pane. Those letters are still the skin bitmap font. That pane is where a MilkDrop preset would play. No preset was rendered.",
        ),
    )

private fun libraryFrame(content: BufferedImage): BufferedImage =
    browserFrame(
        content = content,
        url = "phosphor.app/library",
        tab = "Library",
        title = "Ampinator on the web — skin library",
        lines = listOf(
            "Real render: each card is that skin's main window, decoded from the bundled .wsz and painted by FrameComposer. The page's own words are Ampinator's bitmap font, recolored amber, off-white, or gray.",
            "Composed: the browser chrome, the charcoal page, the tabs, the drop target, the buttons, and this caption. The albums, artists, and folders tabs are not open in this picture.",
        ),
    )

private fun phoneFrame(content: BufferedImage): BufferedImage {
    val bezel = 18
    val statusH = 28
    val urlH = 44
    val bottomH = 48
    val screenW = content.width
    val screenH = statusH + urlH + content.height + bottomH
    val caption = captionBlock(
        screenW + bezel * 2,
        "Ampinator on the web — phone browser, portrait",
        listOf(
            "Real render: the same phosphor.wsz player, placed by LayoutEngine in portrait at integer scale 2. Main, equalizer, and playlist stack to the width.",
            "Composed: the phone bezel, the mobile browser chrome, and this caption.",
        ),
    )
    val margin = 28
    val width = screenW + bezel * 2 + margin * 2
    val height = margin + caption.height + 16 + screenH + bezel * 2 + margin
    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    val g = image.createGraphics()
    nearest(g)
    g.color = PAGE
    g.fillRect(0, 0, width, height)
    g.drawImage(caption, margin, margin, null)
    val left = margin + bezel
    val top = margin + caption.height + 16 + bezel
    g.color = LINE
    g.fillRoundRect(margin, top - bezel, screenW + bezel * 2, screenH + bezel * 2, 36, 36)
    g.color = Color.BLACK
    g.fillRect(left, top, screenW, screenH)
    drawStatus(g, left, top, screenW, statusH)
    drawUrlBar(g, left, top + statusH, screenW, urlH, "phosphor.app")
    g.drawImage(content, left, top + statusH + urlH, null)
    drawPhoneBottom(g, left, top + statusH + urlH + content.height, screenW, bottomH)
    g.dispose()
    return image
}

private fun browserFrame(content: BufferedImage, url: String, tab: String, title: String, lines: List<String>): BufferedImage {
    val tabH = 40
    val toolH = 48
    val margin = 28
    val caption = captionBlock(content.width, title, lines)
    val width = content.width + margin * 2
    val height = margin + caption.height + 16 + tabH + toolH + content.height + margin
    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    val g = image.createGraphics()
    nearest(g)
    g.color = PAGE
    g.fillRect(0, 0, width, height)
    g.drawImage(caption, margin, margin, null)
    val left = margin
    val top = margin + caption.height + 16
    g.color = Color(0x2A, 0x2D, 0x33)
    g.fillRect(left, top, content.width, tabH)
    g.color = CHROME
    val tabLabel = systemLabel(tab, 15, INK)
    val tabW = tabLabel.width + 36
    g.fillRect(left + 12, top + 8, tabW, tabH - 8)
    g.drawImage(tabLabel, left + 24, top + 8 + (tabH - 8 - tabLabel.height) / 2, null)
    g.color = CHROME
    g.fillRect(left, top + tabH, content.width, toolH)
    drawUrlBar(g, left + 16, top + tabH + 8, content.width - 32, toolH - 16, url)
    g.drawImage(content, left, top + tabH + toolH, null)
    g.dispose()
    return image
}

private fun captionBlock(width: Int, title: String, lines: List<String>): BufferedImage {
    val titleFont = Font(Font.SANS_SERIF, Font.BOLD, 16)
    val bodyFont = Font(Font.SANS_SERIF, Font.PLAIN, 14)
    val probe = BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics()
    probe.font = titleFont
    val titleH = probe.fontMetrics.height
    probe.font = bodyFont
    val bodyMetrics = probe.fontMetrics
    val wrapped = lines.flatMap { wrap(it, bodyMetrics, width) }
    probe.dispose()
    val lineH = bodyMetrics.height
    val height = 8 + titleH + 6 + wrapped.size * lineH + 8
    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    val g = image.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    g.color = PAGE
    g.fillRect(0, 0, width, height)
    g.color = AMBER
    g.fillRect(0, 0, 4, height)
    g.font = titleFont
    g.color = INK
    g.drawString(title, 16, 8 + g.fontMetrics.ascent)
    g.font = bodyFont
    g.color = Color(0xC4, 0xC8, 0xD0)
    var y = 8 + titleH + 6
    for (line in wrapped) {
        drawCaptionLine(g, line, 16, y + g.fontMetrics.ascent)
        y += lineH
    }
    g.dispose()
    return image
}

private fun drawCaptionLine(g: Graphics2D, line: String, x: Int, baseline: Int) {
    val real = "Real render:"
    val composed = "Composed:"
    val lead = when {
        line.startsWith(real) -> real
        line.startsWith(composed) -> composed
        else -> null
    }
    if (lead == null) {
        g.color = Color(0xC4, 0xC8, 0xD0)
        g.drawString(line, x, baseline)
        return
    }
    g.color = if (lead == real) AMBER else DIM
    g.drawString(lead, x, baseline)
    g.color = Color(0xC4, 0xC8, 0xD0)
    g.drawString(line.removePrefix(lead), x + g.fontMetrics.stringWidth(lead), baseline)
}

private fun drawStatus(g: Graphics2D, x: Int, y: Int, w: Int, h: Int) {
    g.color = Color.BLACK
    g.fillRect(x, y, w, h)
    val time = systemLabel("9:41", 13, INK)
    g.drawImage(time, x + 16, y + (h - time.height) / 2, null)
    g.color = DIM
    g.fillRect(x + w - 46, y + h / 2 - 4, 18, 8)
    g.drawRect(x + w - 26, y + h / 2 - 3, 3, 6)
}

private fun drawUrlBar(g: Graphics2D, x: Int, y: Int, w: Int, h: Int, url: String) {
    g.color = Color(0x0E, 0x10, 0x14)
    g.fillRoundRect(x, y, w, h, h, h)
    val label = systemLabel(url, 14, INK)
    g.drawImage(label, x + 16, y + (h - label.height) / 2, null)
}

private fun drawPhoneBottom(g: Graphics2D, x: Int, y: Int, w: Int, h: Int) {
    g.color = Color.BLACK
    g.fillRect(x, y, w, h)
    g.color = DIM
    val slots = 4
    for (i in 0 until slots) {
        val cx = x + (w * (i + 1)) / (slots + 1)
        g.drawRect(cx - 7, y + 14, 14, 14)
    }
    g.color = INK
    g.fillRoundRect(x + w / 2 - 48, y + h - 14, 96, 4, 4, 4)
}

private fun systemLabel(text: String, size: Int, color: Color): BufferedImage {
    val font = Font(Font.SANS_SERIF, Font.PLAIN, size)
    val probe = BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics()
    probe.font = font
    val metrics = probe.fontMetrics
    probe.dispose()
    val image = BufferedImage(max(1, metrics.stringWidth(text) + 2), max(1, metrics.height), BufferedImage.TYPE_INT_ARGB)
    val g = image.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
    g.font = font
    g.color = color
    g.drawString(text, 0, metrics.ascent)
    g.dispose()
    return image
}

private fun wrap(text: String, metrics: java.awt.FontMetrics, width: Int): List<String> {
    val words = text.split(' ')
    val lines = mutableListOf<String>()
    var current = ""
    for (word in words) {
        val next = if (current.isEmpty()) word else "$current $word"
        if (metrics.stringWidth(next) <= width - 20 && current.isNotEmpty() || current.isEmpty()) {
            if (metrics.stringWidth(next) <= width - 20) {
                current = next
                continue
            }
        }
        if (current.isNotEmpty()) lines += current
        current = word
    }
    if (current.isNotEmpty()) lines += current
    return lines
}

private fun blitNearest(g: Graphics2D, pixels: IntArray, sw: Int, sh: Int, dx: Int, dy: Int, dw: Int, dh: Int) {
    nearest(g)
    g.drawImage(raster(pixels, sw, sh), dx, dy, dw, dh, null)
}

private fun raster(pixels: IntArray, w: Int, h: Int): BufferedImage {
    val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
    image.setRGB(0, 0, w, h, pixels, 0, w)
    return image
}

private fun nearest(g: Graphics2D) {
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF)
}

private fun checkInk(image: BufferedImage, name: String) {
    val colors = HashSet<Int>()
    val stepX = max(1, image.width / 40)
    val stepY = max(1, image.height / 40)
    var y = 0
    while (y < image.height) {
        var x = 0
        while (x < image.width) {
            colors += image.getRGB(x, y) and 0xFFFFFF
            x += stepX
        }
        y += stepY
    }
    check(colors.size > 8) { "$name looks blank (${colors.size} colors)" }
}

private fun save(dir: File, name: String, image: BufferedImage) {
    val file = File(dir, name)
    ImageIO.write(image, "png", file)
    check(file.length() > 10_000) { "$name is too small (${file.length()} bytes)" }
    println("${file.absolutePath} ${image.width}x${image.height}")
}
