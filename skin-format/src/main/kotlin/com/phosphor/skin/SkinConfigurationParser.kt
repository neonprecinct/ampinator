// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

object SkinConfigurationParser {
    fun playlist(text: String?): PlaylistStyle {
        if (text.isNullOrBlank()) return SkinDefaults.playlist
        val ini = parseIni(text)
        val section = ini.sections["text"] ?: ini.sections.values.firstOrNull() ?: return SkinDefaults.playlist
        val base = SkinDefaults.playlist
        return PlaylistStyle(
            normal = color(section["normal"], base.normal),
            current = color(section["current"], base.current),
            normalBg = color(section["normalbg"], base.normalBg),
            selectedBg = color(section["selectedbg"], base.selectedBg),
            font = section["font"]?.trim()?.ifEmpty { base.font } ?: base.font,
            menuFg = color(section["mbfg"], base.menuFg),
            menuBg = color(section["mbbg"], base.menuBg),
        )
    }

    fun visColors(text: String?): List<Rgb> {
        if (text.isNullOrBlank()) return SkinDefaults.visColors
        val parsed = mutableListOf<Rgb>()
        for (raw in text.split('\n', '\r')) {
            if (parsed.size >= 24) break
            val line = stripComment(raw).trim()
            if (line.isEmpty()) continue
            val color = Rgb.parse(line) ?: continue
            parsed += color
        }
        if (parsed.isEmpty()) return SkinDefaults.visColors
        if (parsed.size >= 24) return parsed.take(24)
        return parsed + SkinDefaults.visColors.drop(parsed.size)
    }

    fun regions(text: String?): RegionSet {
        if (text.isNullOrBlank()) return RegionSet()
        val ini = parseIni(text)
        val out = linkedMapOf<String, List<List<Pair<Int, Int>>>>()
        for ((name, keys) in ini.sections) {
            val polygons = if (keys.containsKey("numpoints") || keys.containsKey("pointlist")) {
                polygonsFromKeys(keys["numpoints"], keys["pointlist"])
            } else {
                polygonsFromRaw(ini.raw[name].orEmpty())
            }
            if (polygons.isNotEmpty()) out[name] = polygons
        }
        return RegionSet(out)
    }

    private fun polygonsFromKeys(numPoints: String?, pointList: String?): List<List<Pair<Int, Int>>> {
        if (numPoints.isNullOrBlank() || pointList.isNullOrBlank()) return emptyList()
        val counts = numPoints.split(',').mapNotNull { it.trim().toIntOrNull() }
        val nums = pointList.split(',', ' ', '\t').mapNotNull { it.trim().toIntOrNull() }
        val points = nums.chunked(2).filter { it.size == 2 }.map { it[0] to it[1] }
        var index = 0
        val polygons = mutableListOf<List<Pair<Int, Int>>>()
        for (count in counts) {
            if (count < 3) {
                index += count.coerceAtLeast(0)
                continue
            }
            if (index >= points.size) break
            val end = (index + count).coerceAtMost(points.size)
            val poly = points.subList(index, end)
            if (poly.size >= 3) polygons += poly
            index += count
        }
        return polygons
    }

    private fun polygonsFromRaw(lines: List<String>): List<List<Pair<Int, Int>>> {
        val cleaned = lines.map { stripComment(it).trim() }.filter { it.isNotEmpty() && !it.contains('=') }
        if (cleaned.isEmpty()) return emptyList()
        val polygons = mutableListOf<List<Pair<Int, Int>>>()
        var i = 0
        while (i < cleaned.size) {
            val count = cleaned[i].toIntOrNull()
            if (count == null) {
                i++
                continue
            }
            i++
            val pts = mutableListOf<Pair<Int, Int>>()
            while (pts.size < count && i < cleaned.size) {
                val parts = cleaned[i].split(',', ' ').mapNotNull { it.trim().toIntOrNull() }
                if (parts.size >= 2) pts += parts[0] to parts[1]
                i++
            }
            if (pts.size >= 3) polygons += pts
        }
        return polygons
    }

    private fun color(raw: String?, fallback: Int): Int {
        if (raw.isNullOrBlank()) return fallback
        var text = raw.trim()
        if (!text.startsWith("#")) text = "#$text"
        val hex = text.drop(1).take(6)
        if (hex.length < 6 || hex.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) return fallback
        val rgb = hex.toInt(16)
        return (0xFF shl 24) or rgb
    }

    internal fun parseIni(text: String): Ini {
        val sections = linkedMapOf<String, MutableMap<String, String>>()
        val raw = linkedMapOf<String, MutableList<String>>()
        var current = "text"
        sections[current] = linkedMapOf()
        raw[current] = mutableListOf()
        for (line0 in text.removePrefix("\uFEFF").split('\n', '\r')) {
            val line = line0.trim()
            if (line.isEmpty()) continue
            if (line.startsWith(";") || line.startsWith("//") || line.startsWith("#") && !line.startsWith("#") ) {
                // '#' starts a color, not a comment, unless the whole line is a comment marker we don't use.
            }
            if (line.startsWith(";") || line.startsWith("//")) continue
            if (line.startsWith("[") && line.endsWith("]")) {
                current = line.substring(1, line.length - 1).trim().lowercase()
                sections.getOrPut(current) { linkedMapOf() }
                raw.getOrPut(current) { mutableListOf() }
                continue
            }
            raw.getOrPut(current) { mutableListOf() }.add(line)
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val key = line.substring(0, eq).trim().lowercase()
            val value = line.substring(eq + 1).trim()
            sections.getOrPut(current) { linkedMapOf() }[key] = value
        }
        return Ini(sections, raw)
    }

    private fun stripComment(line: String): String {
        val semi = line.indexOf(';')
        val slashes = line.indexOf("//")
        var end = line.length
        if (semi in 0 until end) end = semi
        if (slashes in 0 until end) end = slashes
        return line.substring(0, end)
    }

    class Ini(
        val sections: Map<String, Map<String, String>>,
        val raw: Map<String, List<String>>,
    )
}
