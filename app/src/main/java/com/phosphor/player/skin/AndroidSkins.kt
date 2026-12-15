// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.skin

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.phosphor.playback.SkinIds
import com.phosphor.skin.BmpDecoder
import java.io.FileOutputStream
import com.phosphor.skin.DecodedImage
import com.phosphor.skin.ImageDecoder
import com.phosphor.skin.LoadedSkin
import com.phosphor.skin.SkinLoader
import java.io.File

object AndroidImages : ImageDecoder {
    override fun decode(name: String, bytes: ByteArray): DecodedImage? {
        BmpDecoder.decode(bytes)?.let { return it }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        bitmap.recycle()
        return DecodedImage(width, height, pixels)
    }
}

class SkinLibrary(private val context: Context) {
    val fallback: LoadedSkin = loadAsset("skins/phosphor.wsz", "Ampinator")
    private val catalog: List<Triple<String, String, String>> = listOf(
        Triple(SkinIds.PHOSPHOR, "skins/phosphor.wsz", "Ampinator"),
        Triple(SkinIds.PHOSPHOR_MINE, "skins/phosphor-mine.wsz", "Ampinator Mine"),
        Triple(SkinIds.NEON_BUBBLEGUM, "skins/neon-bubblegum.wsz", "Neon Bubblegum"),
        Triple(SkinIds.EMBER, "skins/ember.wsz", "Ember"),
        Triple(SkinIds.BRASS_BEDSIDE, "skins/brass-bedside-receiver.wsz", "Brass Bedside Receiver"),
        Triple(SkinIds.CANDY_POCKET, "skins/candy-colored-pocket.wsz", "Candy Colored Pocket"),
        Triple(SkinIds.CYBERPUNK, "skins/cyberpunk-terminal.wsz", "Cyberpunk Terminal"),
        Triple(SkinIds.KITCHEN_TABLE, "skins/kitchen-table-radio.wsz", "Kitchen Table Radio"),
        Triple(SkinIds.MODULAR_SYNTH, "skins/modular-synth-rack.wsz", "Modular Synth Rack"),
        Triple(SkinIds.NIGHT_BUS, "skins/phosphor-night-bus.wsz", "Ampinator Night Bus"),
        Triple(SkinIds.BAYSIDE, "skins/bayside.wsz", "Bayside"),
        Triple(SkinIds.POCKET_CASSETTE, "skins/pocket-cassette-deck.wsz", "Pocket Cassette Deck"),
        Triple(SkinIds.SHORTWAVE, "skins/shortwave.wsz", "Shortwave"),
        Triple(SkinIds.SMOKED_GLASS, "skins/smoked-glass.wsz", "Smoked Glass"),
        Triple(SkinIds.PIXEL_PET, "skins/pixel-pet-dreams.wsz", "Pixel Pet Dreams"),
        Triple(SkinIds.VAPORWAVE, "skins/vaporwave-mall-kiosk.wsz", "Vaporwave Mall Kiosk"),
        Triple(SkinIds.XT, "skins/xt-5160.wsz", "XT 5160"),
    )
    val bundled: Map<String, LoadedSkin> = catalog.associate { (id, asset, name) ->
        id to if (id == SkinIds.PHOSPHOR) fallback else loadAsset(asset, name)
    }

    private val dir = File(context.filesDir, "skins").apply { mkdirs() }

    fun ids(): List<String> = catalog.map { it.first } + importedIds()

    fun nameOf(id: String): String = catalog.firstOrNull { it.first == id }?.third ?: id.removePrefix("file:")

    fun load(id: String): LoadedSkin {
        if (!isAvailable(id)) return fallback
        if (id in bundled) return bundled.getValue(id)
        val file = importedFile(id) ?: return fallback
        return runCatching { SkinLoader.load(file.readBytes(), file.nameWithoutExtension, AndroidImages) }
            .getOrElse { fallback }
    }

    fun isAvailable(id: String): Boolean {
        if (id in SkinIds.BUNDLED) return true
        val file = importedFile(id) ?: return false
        if (!file.isFile || file.length() <= 0L) return false
        return runCatching { SkinLoader.load(file.readBytes(), file.nameWithoutExtension, AndroidImages) }.isSuccess
    }

    fun import(uri: Uri, displayName: String): String? {
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull() ?: return null
        return importBytes(bytes, displayName)
    }

    fun importBytes(bytes: ByteArray, displayName: String): String? {
        if (bytes.isEmpty()) return null
        val destName = SkinIds.importedFileName(displayName)
        val dest = File(dir, destName)
        val copied = runCatching {
            FileOutputStream(dest).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
        }.isSuccess
        if (!copied || !dest.isFile || dest.length() <= 0L) {
            dest.delete()
            return null
        }
        val id = SkinIds.idForImportedFile(destName)
        if (!isAvailable(id)) {
            dest.delete()
            return null
        }
        return id
    }

    fun delete(id: String): Boolean {
        if (id in SkinIds.BUNDLED) return false
        return importedFile(id)?.delete() == true
    }

    private fun importedFile(id: String): File? {
        if (!id.startsWith("file:")) return null
        val name = id.removePrefix("file:")
        if (name.isBlank() || name.contains('/') || name.contains('\\')) return null
        return File(dir, name)
    }

    private fun importedIds(): List<String> =
        dir.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".wsz", true) }
            .sortedBy { it.name }
            .map { "file:${it.name}" }

    private fun loadAsset(path: String, name: String): LoadedSkin {
        val bytes = context.assets.open(path).use { it.readBytes() }
        return SkinLoader.load(bytes, name, AndroidImages)
    }
}
