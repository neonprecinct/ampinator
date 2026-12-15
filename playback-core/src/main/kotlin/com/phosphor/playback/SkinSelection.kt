// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import java.io.File
import java.io.FileOutputStream

/**
 * The selected skin id, stored as a tiny file next to imported .wsz bytes.
 * DataStore also keeps a copy, but that write is easy to lose: Apply used to
 * schedule it and return, and a slower save from startup could commit "phosphor"
 * afterwards. This file is renamed into place and fsynced before Apply returns,
 * so swipe-away, process death, reboot, and reinstall (`adb install -r`, which
 * keeps the app's files directory) all see the same id.
 */
class SkinSelection(private val file: File) {
    fun read(): String? {
        if (!file.isFile) return null
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()?.trim().orEmpty()
        return text.ifBlank { null }
    }

    fun write(id: String) {
        val directory = file.parentFile ?: return
        directory.mkdirs()
        val tmp = File(directory, "${file.name}.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(id.toByteArray(Charsets.UTF_8))
            out.flush()
            out.fd.sync()
        }
        if (!tmp.renameTo(file)) {
            file.writeBytes(tmp.readBytes())
            tmp.delete()
        }
    }
}

object SkinIds {
    const val PHOSPHOR = "phosphor"
    const val PHOSPHOR_MINE = "phosphor-mine"
    const val NEON_BUBBLEGUM = "neon-bubblegum"
    const val EMBER = "ember"
    const val XT = "xt-5160"
    /**
     * 1.1.1 wrote this. From here on, a saved "phosphor" is the current default
     * art (the silver face in 1.1.1, the rack face in 1.1.2), not the green skin.
     */
    const val AFTER_GREEN = 2
    /** Written by 1.1.2. The id does not change; the number only records this pass. */
    const val GENERATION = 3
    const val SHORTWAVE = "shortwave"
    const val CYBERPUNK = "cyberpunk-terminal"
    const val POCKET_CASSETTE = "pocket-cassette-deck"
    const val PIXEL_PET = "pixel-pet-dreams"
    const val MODULAR_SYNTH = "modular-synth-rack"
    const val VAPORWAVE = "vaporwave-mall-kiosk"
    const val BRASS_BEDSIDE = "brass-bedside-receiver"
    const val SMOKED_GLASS = "smoked-glass"
    const val KITCHEN_TABLE = "kitchen-table-radio"
    const val CANDY_POCKET = "candy-colored-pocket"
    const val NIGHT_BUS = "phosphor-night-bus"
    const val BAYSIDE = "bayside"

    /** Shipped inside the apk. These stay selected across relaunch even before the library scans assets. */
    val BUNDLED = setOf(
        PHOSPHOR, PHOSPHOR_MINE, NEON_BUBBLEGUM, EMBER, XT,
        SHORTWAVE, CYBERPUNK, POCKET_CASSETTE, PIXEL_PET, MODULAR_SYNTH, VAPORWAVE,
        BRASS_BEDSIDE, SMOKED_GLASS, KITCHEN_TABLE, CANDY_POCKET, NIGHT_BUS, BAYSIDE,
    )

    fun importedFileName(displayName: String): String {
        val base = displayName.substringAfterLast('/').substringAfterLast('\\').lowercase()
        val safe = base.replace(Regex("[^a-z0-9._-]"), "_").trim(' ', '_', '.').ifBlank { "skin" }
        return if (safe.endsWith(".wsz")) safe else "$safe.wsz"
    }

    fun idForImportedFile(fileName: String) = "file:$fileName"

    /**
     * A fresh install gets Ampinator.
     * An install from 1.1.0 or earlier that still has the green skin saved as
     * "phosphor" (generation below [AFTER_GREEN]) becomes Ampinator Mine.
     * 1.1.1 already stored generation 2, so its "phosphor" selection stays and
     * picks up the rack art that now ships under that id.
     * Any other saved id is left unchanged. [resolve] uses Ampinator when that id
     * is not bundled and not available.
     */
    fun migrate(saved: String?, generation: Int, existingInstall: Boolean): String {
        val id = canonical(saved)?.trim().orEmpty()
        if (generation >= AFTER_GREEN) return id.ifBlank { PHOSPHOR }
        if (!existingInstall) return PHOSPHOR
        if (id.isBlank() || id == PHOSPHOR) return PHOSPHOR_MINE
        return id
    }

    fun canonical(saved: String?): String? = saved?.trim()

    /** Missing, blank, or unavailable ids become Ampinator. Bundled ids are always available. */
    fun resolve(saved: String?, available: (String) -> Boolean): String {
        val id = canonical(saved)?.trim().orEmpty().ifBlank { return PHOSPHOR }
        if (id in BUNDLED) return id
        return if (available(id)) id else PHOSPHOR
    }
}

/**
 * Orders preference writes so a snapshot taken before Apply cannot land after it.
 */
class SaveGate {
    private var next = 0L
    private var finished = 0L

    fun issue(): Long = synchronized(this) { ++next }

    /** True when a newer snapshot has already been committed. */
    fun shouldSkip(generation: Long): Boolean = synchronized(this) { generation < finished }

    fun markFinished(generation: Long) = synchronized(this) {
        if (generation > finished) finished = generation
    }
}
