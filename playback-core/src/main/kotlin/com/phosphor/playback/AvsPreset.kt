// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import kotlin.math.sin

/**
 * Reads a Winamp ".avs" preset (header "Nullsoft AVS Preset 0.1/0.2") and runs the
 * effects this player implements: Effect List, Clear, Fade Out, Blur, Movement,
 * and Superscope. Other components are skipped by their stored size so a real
 * preset still walks. The expression language is [Eel].
 */
class AvsEngine {
    var preset: AvsPreset = AvsPreset("empty", emptyList())
        private set
    private val eel = Eel()
    private var scopeInited = false
    private var frame = 0
    private var energy = 0.0

    fun load(bytes: ByteArray, name: String) {
        preset = AvsPreset.parse(bytes, name)
        scopeInited = false
        frame = 0
        eel.reset()
    }

    fun render(width: Int, height: Int, wave: FloatArray, beat: Boolean): IntArray {
        val pixels = IntArray(width * height)
        frame++
        var sum = 0.0
        for (s in wave) sum += s * s
        val rms = if (wave.isEmpty()) 0.0 else kotlin.math.sqrt(sum / wave.size)
        val beatNow = beat || rms > energy * 1.4 + 0.08
        energy = energy * 0.9 + rms * 0.1
        draw(preset.components, pixels, width, height, wave, beatNow)
        return pixels
    }

    private fun draw(
        components: List<AvsComponent>,
        pixels: IntArray,
        width: Int,
        height: Int,
        wave: FloatArray,
        beat: Boolean,
    ) {
        for (component in components) {
            if (!component.enabled) continue
            when (component) {
                is AvsComponent.List -> {
                    if (component.clearFrame) pixels.fill(0xFF000000.toInt())
                    draw(component.children, pixels, width, height, wave, beat)
                }
                is AvsComponent.Clear -> if (component.onlyFirst.not() || frame == 1) pixels.fill(component.color)
                is AvsComponent.Fade -> fade(pixels, component.color, component.speed)
                is AvsComponent.Blur -> blur(pixels, width, height, component.amount)
                is AvsComponent.Movement -> movement(pixels, width, height)
                is AvsComponent.Scope -> scope(component, pixels, width, height, wave, beat)
                is AvsComponent.Unknown -> Unit
            }
        }
    }

    private fun fade(pixels: IntArray, color: Int, speed: Int) {
        val step = speed.coerceIn(0, 255)
        if (step == 0) return
        val tr = (color shr 16) and 255
        val tg = (color shr 8) and 255
        val tb = color and 255
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 255
            val g = (p shr 8) and 255
            val b = p and 255
            pixels[i] = 0xFF000000.toInt() or
                (approach(r, tr, step) shl 16) or
                (approach(g, tg, step) shl 8) or
                approach(b, tb, step)
        }
    }

    private fun approach(from: Int, to: Int, step: Int): Int = when {
        from < to -> (from + step).coerceAtMost(to)
        from > to -> (from - step).coerceAtLeast(to)
        else -> from
    }

    private fun blur(pixels: IntArray, width: Int, height: Int, amount: Int) {
        if (amount <= 0 || width < 3 || height < 3) return
        val copy = pixels.copyOf()
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                var r = 0
                var g = 0
                var b = 0
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        val p = copy[(y + dy) * width + x + dx]
                        r += (p shr 16) and 255
                        g += (p shr 8) and 255
                        b += p and 255
                    }
                }
                pixels[y * width + x] = 0xFF000000.toInt() or ((r / 9) shl 16) or ((g / 9) shl 8) or (b / 9)
            }
        }
    }

    private fun movement(pixels: IntArray, width: Int, height: Int) {
        val copy = pixels.copyOf()
        val zoom = 0.97
        val cx = width / 2.0
        val cy = height / 2.0
        for (y in 0 until height) {
            for (x in 0 until width) {
                val sx = ((x - cx) / zoom + cx).toInt()
                val sy = ((y - cy) / zoom + cy).toInt()
                pixels[y * width + x] = if (sx in 0 until width && sy in 0 until height) copy[sy * width + sx] else 0xFF000000.toInt()
            }
        }
    }

    private fun scope(
        scope: AvsComponent.Scope,
        pixels: IntArray,
        width: Int,
        height: Int,
        wave: FloatArray,
        beat: Boolean,
    ) {
        if (!scopeInited) {
            eel.run(scope.init)
            scopeInited = true
        }
        eel.vars["w"] = width.toDouble()
        eel.vars["h"] = height.toDouble()
        eel.vars["b"] = if (beat) 1.0 else 0.0
        eel.run(scope.frame)
        if (beat) eel.run(scope.beat)
        val n = (eel.vars["n"] ?: 128.0).toInt().coerceIn(8, 512)
        eel.vars["n"] = n.toDouble()
        for (point in 0 until n) {
            val i = point / (n - 1).toDouble()
            val sample = if (wave.isEmpty()) 0.0 else wave[(i * (wave.size - 1)).toInt().coerceIn(0, wave.lastIndex)].toDouble()
            eel.vars["i"] = i
            eel.vars["v"] = sample
            eel.run(scope.point)
            val x = (((eel.vars["x"] ?: 0.0) + 1.0) * 0.5 * (width - 1)).toInt()
            val y = ((1.0 - ((eel.vars["y"] ?: 0.0) + 1.0) * 0.5) * (height - 1)).toInt()
            val red = ((eel.vars["red"] ?: 1.0) * 255).toInt().coerceIn(0, 255)
            val green = ((eel.vars["green"] ?: 1.0) * 255).toInt().coerceIn(0, 255)
            val blue = ((eel.vars["blue"] ?: 1.0) * 255).toInt().coerceIn(0, 255)
            if (x in 0 until width && y in 0 until height) {
                pixels[y * width + x] = 0xFF000000.toInt() or (red shl 16) or (green shl 8) or blue
            }
        }
    }
}

data class AvsPreset(val name: String, val components: List<AvsComponent>, val clearFrame: Boolean = false) {
    companion object {
        private val HEADER_02 = "Nullsoft AVS Preset 0.2\u001a".encodeToByteArray()
        private val HEADER_01 = "Nullsoft AVS Preset 0.1\u001a".encodeToByteArray()

        fun parse(bytes: ByteArray, name: String): AvsPreset {
            if (bytes.size < 25) return AvsPreset(name, emptyList())
            val header = when {
                bytes.startsWith(HEADER_02) -> HEADER_02.size
                bytes.startsWith(HEADER_01) -> HEADER_01.size
                else -> return AvsPreset(name, emptyList())
            }
            val clear = bytes.getOrNull(header)?.toInt() == 1
            val (components, _) = readComponents(bytes, header + 1, bytes.size)
            return AvsPreset(name, components, clear)
        }

        private fun readComponents(bytes: ByteArray, start: Int, end: Int): Pair<List<AvsComponent>, Int> {
            val out = ArrayList<AvsComponent>()
            var fp = start
            while (fp + 8 <= end) {
                val code = u32(bytes, fp)
                val size = u32(bytes, fp + 4)
                val payload = fp + 8
                if (size < 0 || payload + size > end) break
                out += decode(code, bytes, payload, size)
                fp = payload + size
            }
            return out to fp
        }

        private fun decode(code: Int, bytes: ByteArray, offset: Int, size: Int): AvsComponent {
            return when (code) {
                0xfffffffe.toInt() -> effectList(bytes, offset, size)
                0x03 -> AvsComponent.Fade(
                    speed = u32(bytes, offset).coerceIn(0, 255),
                    color = color(bytes, offset + 4),
                )
                0x06 -> AvsComponent.Blur(amount = bytes.getOrElse(offset) { 0 }.toInt() and 3)
                0x0f -> AvsComponent.Movement
                0x19 -> AvsComponent.Clear(
                    color = color(bytes, offset + 4),
                    onlyFirst = u32(bytes, offset + 12) != 0,
                )
                0x24 -> scope(bytes, offset, size)
                else -> AvsComponent.Unknown(code)
            }
        }

        private fun effectList(bytes: ByteArray, offset: Int, size: Int): AvsComponent.List {
            if (size < 5) return AvsComponent.List(emptyList(), clearFrame = false)
            val flags = bytes[offset].toInt() and 0xFF
            val modeBit = flags and 0x80 != 0
            val configSize = ((if (modeBit) bytes[offset + 4].toInt() and 0xFF else flags) + 1).coerceAtLeast(1)
            var content = offset + configSize
            val marker = "AVS 2.8+ Effect List Config".encodeToByteArray()
            if (content + marker.size + 8 <= offset + size && bytes.regionMatches(content + 4, marker)) {
                val codeSize = u32(bytes, content + 4 + marker.size)
                content += 4 + marker.size + 4 + codeSize
            }
            val (children, _) = readComponents(bytes, content, offset + size)
            return AvsComponent.List(children, clearFrame = flags and 1 != 0, enabled = flags and 2 == 0)
        }

        private fun scope(bytes: ByteArray, offset: Int, size: Int): AvsComponent.Scope {
            if (size < 2 || bytes[offset].toInt() == 0) return AvsComponent.Scope("", "", "", defaultPoint())
            var p = offset + 1
            val point = sizeString(bytes, p).also { p += it.second }.first
            val frame = sizeString(bytes, p).also { p += it.second }.first
            val beat = sizeString(bytes, p).also { p += it.second }.first
            val init = sizeString(bytes, p).first
            return AvsComponent.Scope(init, frame, beat, point.ifBlank { defaultPoint() })
        }

        private fun defaultPoint() = "x=cos(i*\$PI*2);y=sin(i*\$PI*2)*v;red=1;green=0.4;blue=1;"

        private fun sizeString(bytes: ByteArray, offset: Int): Pair<String, Int> {
            if (offset + 4 > bytes.size) return "" to 0
            val n = u32(bytes, offset).coerceAtLeast(0)
            val end = (offset + 4 + n).coerceAtMost(bytes.size)
            val text = bytes.decodeToString(offset + 4, end).substringBefore('\u0000')
            return text to (4 + n)
        }

        private fun color(bytes: ByteArray, offset: Int): Int {
            val b = bytes.getOrElse(offset) { 0 }.toInt() and 255
            val g = bytes.getOrElse(offset + 1) { 0 }.toInt() and 255
            val r = bytes.getOrElse(offset + 2) { 0 }.toInt() and 255
            return 0xFF000000.toInt() or (r shl 16) or (g shl 8) or b
        }

        private fun u32(bytes: ByteArray, offset: Int): Int {
            if (offset + 4 > bytes.size) return 0
            return (bytes[offset].toInt() and 255) or
                ((bytes[offset + 1].toInt() and 255) shl 8) or
                ((bytes[offset + 2].toInt() and 255) shl 16) or
                ((bytes[offset + 3].toInt() and 255) shl 24)
        }

        private fun ByteArray.startsWith(prefix: ByteArray): Boolean {
            if (size < prefix.size) return false
            for (i in prefix.indices) if (this[i] != prefix[i]) return false
            return true
        }

        private fun ByteArray.regionMatches(offset: Int, other: ByteArray): Boolean {
            if (offset < 0 || offset + other.size > size) return false
            for (i in other.indices) if (this[offset + i] != other[i]) return false
            return true
        }
    }
}

sealed class AvsComponent {
    open val enabled: Boolean = true

    data class List(
        val children: kotlin.collections.List<AvsComponent>,
        val clearFrame: Boolean,
        override val enabled: Boolean = true,
    ) : AvsComponent()

    data class Clear(val color: Int, val onlyFirst: Boolean = false) : AvsComponent()
    data class Fade(val speed: Int, val color: Int) : AvsComponent()
    data class Blur(val amount: Int) : AvsComponent()
    data object Movement : AvsComponent()
    data class Scope(val init: String, val frame: String, val beat: String, val point: String) : AvsComponent()
    data class Unknown(val code: Int) : AvsComponent()
}

/** Builds the small binary presets shipped with the player. */
object AvsPresetWriter {
    fun pulse(): ByteArray {
        val point = "n=120;x=i*2-1;y=sin(i*\$PI*6)*v;red=1;green=0.35+v;blue=0.15;"
        return file(
            listOf(
                component(0x19, intBytes(1) + colorBytes(0, 0, 0) + intBytes(0) + intBytes(0)),
                component(0x03, intBytes(10) + colorBytes(0, 0, 0)),
                component(0x24, scopePayload(point, "n=120;")),
                component(0x06, byteArrayOf(2, 0, 0, 0)),
            ),
            "Pulse",
        )
    }

    fun drift(): ByteArray {
        val point = "n=180;x=cos(i*\$PI*2+b)*0.6;y=sin(i*\$PI*2+b)*0.6+v*0.2;red=0.2;green=0.8;blue=1;"
        return file(
            listOf(
                component(0x03, intBytes(4) + colorBytes(0, 0, 8)),
                component(0x0f, byteArrayOf(0, 0, 0, 0)),
                component(0x24, scopePayload(point, "")),
            ),
            "Drift",
        )
    }

    fun scopeRing(name: String = "Scope Ring"): ByteArray {
        val point = "n=160;x=cos(i*\$PI*2)*(0.3+v);y=sin(i*\$PI*2)*(0.3+v);red=0.4+v;green=0.2;blue=1;"
        val scope = component(0x24, scopePayload(point, "n=160;"))
        val fade = component(0x03, intBytes(6) + colorBytes(0, 0, 0))
        val clear = component(0x19, intBytes(1) + colorBytes(8, 0, 16) + intBytes(0) + intBytes(0) + intBytes(0))
        return file(listOf(clear, fade, scope), name)
    }

    fun file(components: kotlin.collections.List<ByteArray>, name: String): ByteArray {
        val body = components.fold(ByteArray(0)) { acc, c -> acc + c }
        val listPayload = byteArrayOf(0x81.toByte(), 0, 1, 0, 4) + body
        val root = component(0xfffffffe.toInt(), listPayload)
        val header = "Nullsoft AVS Preset 0.2\u001a".encodeToByteArray() + byteArrayOf(0)
        return header + root
    }

    private fun scopePayload(point: String, init: String): ByteArray {
        val empty = sizeString("")
        return byteArrayOf(1) + sizeString(point) + empty + empty + sizeString(init)
    }

    private fun component(code: Int, payload: ByteArray): ByteArray = intBytes(code) + intBytes(payload.size) + payload

    private fun sizeString(text: String): ByteArray {
        val raw = text.encodeToByteArray()
        return intBytes(raw.size + 1) + raw + byteArrayOf(0)
    }

    private fun colorBytes(r: Int, g: Int, b: Int) = byteArrayOf(b.toByte(), g.toByte(), r.toByte(), 0)

    private fun intBytes(value: Int) = byteArrayOf(
        value.toByte(),
        (value shr 8).toByte(),
        (value shr 16).toByte(),
        (value shr 24).toByte(),
    )
}

/** Original feedback visual, in the family of the old closed-source warp presets. Not Geiss. */
object PlasmaDrift {
    fun render(width: Int, height: Int, wave: FloatArray, frame: Int, previous: IntArray?): IntArray {
        val out = IntArray(width * height)
        val src = previous ?: IntArray(width * height)
        val t = frame * 0.035
        var energy = 0.0
        for (s in wave) energy += s * s
        energy = if (wave.isEmpty()) 0.0 else kotlin.math.sqrt(energy / wave.size)
        val zoom = 0.96 - energy * 0.04
        val rot = 0.02 + energy * 0.05
        val cosR = kotlin.math.cos(rot)
        val sinR = kotlin.math.sin(rot)
        val cx = width / 2.0
        val cy = height / 2.0
        for (y in 0 until height) {
            for (x in 0 until width) {
                val nx = (x - cx) / cx
                val ny = (y - cy) / cy
                val warpX = nx + 0.08 * kotlin.math.sin(ny * 3.0 + t)
                val warpY = ny + 0.08 * kotlin.math.cos(nx * 3.0 - t)
                val sx = ((warpX * cosR - warpY * sinR) / zoom * cx + cx).toInt()
                val sy = ((warpX * sinR + warpY * cosR) / zoom * cy + cy).toInt()
                val sample = if (sx in 0 until width && sy in 0 until height) src[sy * width + sx] else 0
                val plasma = (0.5 + 0.5 * kotlin.math.sin(nx * 4 + t) * kotlin.math.cos(ny * 3 - t * 0.7))
                val hue = (t * 40 + plasma * 180 + energy * 80).toInt()
                val pr = palette(hue)
                val pg = palette(hue + 80)
                val pb = palette(hue + 160)
                val sr = (sample shr 16) and 255
                val sg = (sample shr 8) and 255
                val sb = sample and 255
                val mix = (0.82 + energy * 0.1).coerceIn(0.0, 0.95)
                val r = (sr * mix + pr * (1 - mix)).toInt().coerceIn(0, 255)
                val g = (sg * mix + pg * (1 - mix)).toInt().coerceIn(0, 255)
                val b = (sb * mix + pb * (1 - mix)).toInt().coerceIn(0, 255)
                out[y * width + x] = 0xFF000000.toInt() or (r shl 16) or (g shl 8) or b
            }
        }
        if (wave.isNotEmpty()) {
            for (i in wave.indices) {
                val x = i * (width - 1) / (wave.size - 1).coerceAtLeast(1)
                val y = ((0.5 - wave[i] * 0.45) * (height - 1)).toInt().coerceIn(0, height - 1)
                out[y * width + x] = 0xFFFFFFFF.toInt()
                if (y + 1 < height) out[(y + 1) * width + x] = 0xFFB0F0FF.toInt()
            }
        }
        return out
    }

    private fun palette(hue: Int): Int {
        val h = ((hue % 360) + 360) % 360
        val section = h / 60
        val rise = (h % 60) * 255 / 60
        val fall = 255 - rise
        return when (section) {
            0 -> rise
            1 -> fall
            2 -> 0
            3 -> 0
            4 -> rise
            else -> 255
        }.coerceIn(0, 255)
    }
}
