// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.phosphor.playback.PlayStatus
import com.phosphor.playback.QueueMigration
import com.phosphor.playback.RepeatMode
import com.phosphor.playback.SkinIds
import com.phosphor.playback.Track
import kotlinx.coroutines.flow.first

private val Context.store by preferencesDataStore("phosphor")

/** Queue and player knobs. DataStore is enough for one queue and does not need a database. */
class PlayerStore(private val context: Context) {
    data class Saved(
        val volume: Int,
        val balance: Int,
        val eqOn: Boolean,
        val eqAuto: Boolean,
        val bands: IntArray,
        val shuffle: Boolean,
        val repeat: RepeatMode,
        val remaining: Boolean,
        val skinId: String,
        val skinWasSet: Boolean = false,
        val skinGeneration: Int = 0,
        val scaleFit: Boolean,
        val showEq: Boolean,
        val showPlaylist: Boolean,
        val rightPlaylist: Boolean,
        val visMode: String,
        val visPrompted: Boolean,
        val useEmbeddedArt: Boolean,
        val positionMs: Long,
        val currentIndex: Int,
        val status: PlayStatus,
        val tracks: List<Track>,
    )

    suspend fun load(): Saved {
        val prefs = context.store.data.first()
        val bands = (prefs[BANDS] ?: "50,50,50,50,50,50,50,50,50,50,50")
            .split(',').mapNotNull { it.toIntOrNull() }
        val padded = IntArray(11) { bands.getOrElse(it) { 50 }.coerceIn(0, 100) }
        val repeat = when (prefs[REPEAT]) {
            "all" -> RepeatMode.ALL
            "one" -> RepeatMode.ONE
            else -> RepeatMode.OFF
        }
        val status = when (prefs[STATUS]) {
            "playing" -> PlayStatus.PLAYING
            "paused" -> PlayStatus.PAUSED
            else -> PlayStatus.STOPPED
        }
        return Saved(
            volume = prefs[VOLUME] ?: 75,
            balance = prefs[BALANCE] ?: 0,
            eqOn = prefs[EQ_ON] == "1",
            eqAuto = prefs[EQ_AUTO] == "1",
            bands = padded,
            shuffle = prefs[SHUFFLE] == "1",
            repeat = repeat,
            remaining = prefs[REMAINING] == "1",
            skinId = SkinIds.canonical(prefs[SKIN] ?: "phosphor") ?: "phosphor",
            skinWasSet = prefs[SKIN] != null,
            skinGeneration = prefs[SKIN_GEN] ?: 0,
            scaleFit = prefs[SCALE] != "integer",
            showEq = prefs[SHOW_EQ] != "0",
            showPlaylist = prefs[SHOW_PL] != "0",
            rightPlaylist = prefs[RIGHT_PANEL] != "empty",
            visMode = when (prefs[VIS_MODE]) {
                "scope" -> "scope"
                "off" -> "off"
                else -> "bars"
            },
            visPrompted = prefs[VIS_PROMPTED] == "1",
            useEmbeddedArt = prefs[LOCK_ART] == "embedded",
            positionMs = prefs[POSITION] ?: 0L,
            currentIndex = prefs[INDEX] ?: -1,
            status = status,
            tracks = migratedTracks(prefs[APP_VERSION] ?: 0, prefs[QUEUE].orEmpty()),
        )
    }

    private suspend fun migratedTracks(storedVersion: Int, raw: String): List<Track> {
        val decoded = decodeTracks(raw)
        if (storedVersion >= QueueMigration.CLEAR_SKIPS) return decoded
        val cleared = QueueMigration.clearSkips(storedVersion, decoded)
        context.store.edit { prefs ->
            prefs[APP_VERSION] = QueueMigration.CLEAR_SKIPS
            prefs[QUEUE] = encodeTracks(cleared)
        }
        return cleared
    }

    suspend fun save(saved: Saved) {
        context.store.edit { prefs ->
            prefs[VOLUME] = saved.volume
            prefs[BALANCE] = saved.balance
            prefs[EQ_ON] = if (saved.eqOn) "1" else "0"
            prefs[EQ_AUTO] = if (saved.eqAuto) "1" else "0"
            prefs[BANDS] = saved.bands.take(11).joinToString(",")
            prefs[SHUFFLE] = if (saved.shuffle) "1" else "0"
            prefs[REPEAT] = when (saved.repeat) {
                RepeatMode.ALL -> "all"
                RepeatMode.ONE -> "one"
                RepeatMode.OFF -> "off"
            }
            prefs[REMAINING] = if (saved.remaining) "1" else "0"
            prefs[SKIN] = saved.skinId
            prefs[SKIN_GEN] = saved.skinGeneration.takeIf { it > 0 } ?: SkinIds.GENERATION
            prefs[SCALE] = if (saved.scaleFit) "fit" else "integer"
            prefs[SHOW_EQ] = if (saved.showEq) "1" else "0"
            prefs[SHOW_PL] = if (saved.showPlaylist) "1" else "0"
            prefs[RIGHT_PANEL] = if (saved.rightPlaylist) "playlist" else "empty"
            prefs[VIS_MODE] = saved.visMode
            prefs[VIS_PROMPTED] = if (saved.visPrompted) "1" else "0"
            prefs[LOCK_ART] = if (saved.useEmbeddedArt) "embedded" else "skin"
            prefs[POSITION] = saved.positionMs
            prefs[INDEX] = saved.currentIndex
            prefs[STATUS] = when (saved.status) {
                PlayStatus.PLAYING -> "playing"
                PlayStatus.PAUSED -> "paused"
                PlayStatus.STOPPED -> "stopped"
            }
            prefs[QUEUE] = encodeTracks(saved.tracks)
            prefs[APP_VERSION] = QueueMigration.CLEAR_SKIPS
        }
    }

    private fun encodeTracks(tracks: List<Track>): String =
        tracks.joinToString("\n") { track ->
            listOf(
                track.id.toString(),
                esc(track.uri),
                esc(track.title),
                esc(track.artist),
                esc(track.album),
                com.phosphor.playback.TrackText.duration(track.durationMs).toString(),
                if (track.playable) "1" else "0",
                esc(track.failure.orEmpty()),
            ).joinToString("\t")
        }

    suspend fun commitSkin(id: String, generation: Int) {
        context.store.edit { prefs ->
            prefs[SKIN] = id
            prefs[SKIN_GEN] = generation
        }
    }

    private fun decodeTracks(raw: String): List<Track> =
        raw.lineSequence().mapNotNull { line ->
            if (line.isBlank()) return@mapNotNull null
            val parts = line.split('\t')
            if (parts.size < 6) return@mapNotNull null
            Track(
                id = parts[0].toLongOrNull() ?: return@mapNotNull null,
                uri = unesc(parts[1]),
                title = com.phosphor.playback.TrackText.clean(unesc(parts[2]), "Untitled"),
                artist = com.phosphor.playback.TrackText.clean(unesc(parts[3]), ""),
                album = com.phosphor.playback.TrackText.clean(unesc(parts[4]), ""),
                durationMs = com.phosphor.playback.TrackText.duration(parts[5].toLongOrNull() ?: 0L),
                playable = parts.getOrNull(6) != "0",
                failure = unesc(parts.getOrNull(7).orEmpty()).ifBlank { null },
            )
        }.toList()

    private fun esc(value: String) = value.replace("\\", "\\\\").replace("\t", " ").replace("\n", " ")
    private fun unesc(value: String) = value.replace("\\\\", "\\")

    private companion object {
        val VOLUME = intPreferencesKey("volume")
        val BALANCE = intPreferencesKey("balance")
        val INDEX = intPreferencesKey("index")
        val POSITION = longPreferencesKey("position")
        val EQ_ON = stringPreferencesKey("eq_on")
        val EQ_AUTO = stringPreferencesKey("eq_auto")
        val BANDS = stringPreferencesKey("bands")
        val SHUFFLE = stringPreferencesKey("shuffle")
        val REPEAT = stringPreferencesKey("repeat")
        val REMAINING = stringPreferencesKey("remaining")
        val SKIN = stringPreferencesKey("skin")
        val SKIN_GEN = intPreferencesKey("skin_gen")
        val SCALE = stringPreferencesKey("scale")
        val SHOW_EQ = stringPreferencesKey("show_eq")
        val SHOW_PL = stringPreferencesKey("show_pl")
        val RIGHT_PANEL = stringPreferencesKey("right_panel")
        val VIS_MODE = stringPreferencesKey("vis_mode")
        val VIS_PROMPTED = stringPreferencesKey("vis_prompted")
        val LOCK_ART = stringPreferencesKey("lock_art")
        val STATUS = stringPreferencesKey("status")
        val QUEUE = stringPreferencesKey("queue")
        val APP_VERSION = intPreferencesKey("app_version")
    }
}
