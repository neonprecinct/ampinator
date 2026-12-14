// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.skin

fun interface ImageDecoder {
    fun decode(name: String, bytes: ByteArray): DecodedImage?
}

object BmpImages : ImageDecoder {
    override fun decode(name: String, bytes: ByteArray): DecodedImage? {
        if (bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'N'.code.toByte() && bytes[3] == 'G'.code.toByte()
        ) {
            return null
        }
        return BmpDecoder.decode(bytes)
    }
}

object SkinLoader {
    val sheetNames = listOf(
        "main", "titlebar", "cbuttons", "posbar", "numbers", "nums_ex", "playpaus",
        "monoster", "text", "volume", "balance", "shufrep", "eqmain", "eq_ex", "pledit",
        "gen", "genex", "head",
    )

    fun load(bytes: ByteArray, name: String, images: ImageDecoder = BmpImages): LoadedSkin {
        val read = SkinArchiveReader.read(bytes)
        return fromArchive(read.archive, name, read.warnings, images)
    }

    fun fromArchive(
        archive: SkinArchive,
        name: String,
        warnings: List<String> = emptyList(),
        images: ImageDecoder = BmpImages,
    ): LoadedSkin {
        val notes = warnings.toMutableList()
        val sheets = linkedMapOf<String, DecodedImage>()
        for (sheet in sheetNames) {
            val found = archive.findFirst("$sheet.bmp", "$sheet.png")
            if (found == null) {
                if (sheet == "main") notes += "Skin has no main.bmp."
                continue
            }
            val decoded = images.decode(found.first, found.second)
            if (decoded == null) {
                notes += "Could not decode ${found.first}."
            } else {
                sheets[sheet] = decoded
            }
        }
        val playlist = SkinConfigurationParser.playlist(archive.find("pledit.txt")?.latin1())
        val vis = SkinConfigurationParser.visColors(archive.find("viscolor.txt")?.latin1())
        val regions = SkinConfigurationParser.regions(archive.find("region.txt")?.latin1())
        return LoadedSkin(name, sheets, playlist, vis, regions, notes)
    }
}

/** ISO-8859-1, which is what classic skin text files use. Same mapping on every target. */
private fun ByteArray.latin1(): String = buildString(size) {
    for (byte in this@latin1) append((byte.toInt() and 0xFF).toChar())
}

/** Resolves a sheet from the active skin, then the default skin. */
class SkinImages(val skin: LoadedSkin, val fallback: LoadedSkin) {
    fun sheet(name: String): DecodedImage? = skin.sheet(name) ?: fallback.sheet(name)
}
