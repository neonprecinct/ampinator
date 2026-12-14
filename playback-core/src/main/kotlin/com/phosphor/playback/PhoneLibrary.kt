// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

/**
 * The phone library, arranged the same way as the Android Auto browse tree.
 *
 * Tabs are Albums, Artists, and Folders. All songs and Playlists sit at the top
 * of Folders. A letter with more than [AutoCatalog.PAGE_THRESHOLD] songs becomes
 * pages of [AutoCatalog.PAGE_SIZE]. An album opens on Play all, Add all, then its
 * tracks in the order they were given (track number). An artist opens on Play all,
 * Add all, then songs grouped by album title. This does not build Auto's browse
 * nodes and it does not change them.
 */
object PhoneLibrary {
    const val ALBUMS = "ALBUMS"
    const val ARTISTS = "ARTISTS"
    const val FOLDERS = "FOLDERS"
    val TABS = listOf(ALBUMS, ARTISTS, FOLDERS)

    enum class Kind { SECTION, LINK, ACTION, SONG, ALBUM, ARTIST, FOLDER, PAGE, EMPTY }

    data class Row(
        val id: String,
        val title: String,
        val subtitle: String = "",
        val trailing: String = "",
        val kind: Kind,
    )

    data class Page(
        val tab: String,
        val crumb: String,
        val rows: List<Row>,
        /** A to Z, then #, for letters that have a section on this page. */
        val index: List<String>,
    )

    data class Snapshot(
        val tracks: List<Track>,
        val albums: List<AutoCatalog.TrackGroup>,
        val artists: List<AutoCatalog.TrackGroup>,
        val folders: List<AutoCatalog.TrackGroup>,
        val playlists: List<AutoCatalog.TrackGroup> = emptyList(),
    )

    private val LETTERS = ('A'..'Z').map { it.toString() } + "#"

    fun show(tab: String, location: String, query: String, snap: Snapshot): Page {
        val needle = query.trim()
        if (location.startsWith("hitpage:")) return hitPage(location.removePrefix("hitpage:"), needle, snap)
        if (needle.isNotEmpty()) return search(tab, needle, snap)
        return when {
            location.isEmpty() -> root(tab, snap)
            location == "songs" -> songs(snap)
            location == "playlists" -> playlists(snap)
            location.startsWith("album:") -> album(AutoCatalog.decode(location.removePrefix("album:")), snap)
            location.startsWith("apage:") -> albumPage(location.removePrefix("apage:"), snap)
            location.startsWith("artist:") -> artist(AutoCatalog.decode(location.removePrefix("artist:")), snap)
            location.startsWith("rpage:") -> artistPage(location.removePrefix("rpage:"), snap)
            location.startsWith("spage:") -> songPage(location.removePrefix("spage:"), snap)
            location.startsWith("albpage:") -> albumLetter(location.removePrefix("albpage:"), snap)
            location.startsWith("artpage:") -> artistLetter(location.removePrefix("artpage:"), snap)
            location.startsWith("foldpage:") -> folderLetter(location.removePrefix("foldpage:"), snap)
            location.startsWith("folder:") -> folder(AutoCatalog.decode(location.removePrefix("folder:")), snap)
            location.startsWith("fpage:") -> folderPage(location.removePrefix("fpage:"), snap)
            location.startsWith("pl:") -> playlist(AutoCatalog.decode(location.removePrefix("pl:")), snap)
            else -> root(tab, snap)
        }
    }

    /** Location above this one. Null means the library itself should close. */
    fun parent(location: String): String? = when {
        location.isEmpty() -> null
        location == "songs" || location == "playlists" -> ""
        location.startsWith("spage:") -> "songs"
        location.startsWith("albpage:") || location.startsWith("artpage:") || location.startsWith("foldpage:") -> ""
        location.startsWith("apage:") -> "album:" + AutoCatalog.encode(keyOf(location.removePrefix("apage:")))
        location.startsWith("rpage:") -> "artist:" + AutoCatalog.encode(keyOf(location.removePrefix("rpage:")))
        location.startsWith("fpage:") -> "folder:" + AutoCatalog.encode(keyOf(location.removePrefix("fpage:")))
        location.startsWith("pl:") -> "playlists"
        location.startsWith("album:") || location.startsWith("artist:") || location.startsWith("folder:") -> ""
        else -> ""
    }

    private fun root(tab: String, snap: Snapshot): Page = when (tab) {
        ARTISTS -> page(ARTISTS, "", lettered(snap.artists, { it.title }, "artpage") { group ->
            Row("artist:${AutoCatalog.encode(group.key)}", group.title.uppercase(), kind = Kind.ARTIST)
        }, "NO ARTISTS")
        FOLDERS -> {
            val rows = ArrayList<Row>()
            rows += Row("songs", "ALL SONGS", kind = Kind.LINK)
            rows += Row("playlists", "PLAYLISTS", kind = Kind.LINK)
            rows += lettered(snap.folders, { it.title }, "foldpage") { group ->
                Row("folder:${AutoCatalog.encode(group.key)}", group.title.uppercase(), kind = Kind.FOLDER)
            }
            if (snap.folders.isEmpty()) rows += Row("empty", "NO FOLDERS", kind = Kind.EMPTY)
            page(FOLDERS, "", rows, "")
        }
        else -> page(ALBUMS, "", lettered(snap.albums, { it.title }, "albpage") { group -> albumRow(group) }, "NO ALBUMS")
    }

    private fun songs(snap: Snapshot): Page {
        val rows = ArrayList<Row>()
        rows += Row("songs", "ALL SONGS", kind = Kind.LINK)
        rows += Row("playlists", "PLAYLISTS", kind = Kind.LINK)
        if (snap.tracks.isEmpty()) rows += Row("empty", "NO SONGS", kind = Kind.EMPTY)
        else rows += letteredTracks(snap.tracks) { index -> "library:$index" }
        return page(FOLDERS, "FOLDERS  /  ALL SONGS", rows, "")
    }

    private fun songPage(rest: String, snap: Snapshot): Page {
        val (letter, start) = splitLetter(rest)
        val indexes = snap.tracks.indices.filter { AutoCatalog.letter(snap.tracks[it].title) == letter }
            .drop(start).take(AutoCatalog.PAGE_SIZE)
        val rows = ArrayList<Row>()
        rows += Row("section:$letter", letter, kind = Kind.SECTION)
        for (index in indexes) rows += songRow(snap.tracks[index], "library:$index")
        val label = "$letter ${start + 1}-${start + indexes.size}"
        return page(FOLDERS, "FOLDERS  /  ALL SONGS  /  $label", rows, "")
    }

    private fun album(key: String, snap: Snapshot): Page {
        val group = snap.albums.firstOrNull { it.key == key }
            ?: return page(ALBUMS, "ALBUMS", listOf(Row("empty", "NO ALBUM", kind = Kind.EMPTY)), "")
        val enc = AutoCatalog.encode(key)
        val rows = ArrayList<Row>()
        rows += Row("albumplay:$enc", "PLAY ALL", kind = Kind.ACTION)
        rows += Row("albumadd:$enc", "ADD ALL", kind = Kind.ACTION)
        rows += headed(group.tracks, "apage:$enc") { index, track ->
            songRow(track, "albumtrack:$enc:$index", number = index + 1)
        }
        return page(ALBUMS, "ALBUMS  /  ${group.title.uppercase()}", rows, "")
    }

    private fun albumPage(rest: String, snap: Snapshot): Page {
        val (enc, start) = splitEncoded(rest)
        val key = AutoCatalog.decode(enc)
        val group = snap.albums.firstOrNull { it.key == key }
            ?: return page(ALBUMS, "ALBUMS", emptyList(), "")
        val slice = group.tracks.drop(start).take(AutoCatalog.PAGE_SIZE)
        val rows = slice.mapIndexed { offset, track ->
            val index = start + offset
            songRow(track, "albumtrack:$enc:$index", number = index + 1)
        }
        return page(ALBUMS, "ALBUMS  /  ${group.title.uppercase()}", rows, "")
    }

    private fun artist(key: String, snap: Snapshot): Page {
        val group = snap.artists.firstOrNull { it.key == key }
            ?: return page(ARTISTS, "ARTISTS", listOf(Row("empty", "NO ARTIST", kind = Kind.EMPTY)), "")
        val enc = AutoCatalog.encode(key)
        val rows = ArrayList<Row>()
        rows += Row("artistplay:$enc", "PLAY ALL", kind = Kind.ACTION)
        rows += Row("artistadd:$enc", "ADD ALL", kind = Kind.ACTION)
        rows += artistSongs(group.tracks, enc, 0, group.tracks.size)
        return page(ARTISTS, "ARTISTS  /  ${group.title.uppercase()}", rows, "")
    }

    private fun artistPage(rest: String, snap: Snapshot): Page {
        val (enc, start) = splitEncoded(rest)
        val key = AutoCatalog.decode(enc)
        val group = snap.artists.firstOrNull { it.key == key }
            ?: return page(ARTISTS, "ARTISTS", emptyList(), "")
        val rows = artistSongs(group.tracks, enc, start, AutoCatalog.PAGE_SIZE)
        return page(ARTISTS, "ARTISTS  /  ${group.title.uppercase()}", rows, "")
    }

    private fun artistSongs(tracks: List<Track>, enc: String, start: Int, count: Int): List<Row> {
        if (start == 0 && count >= tracks.size && tracks.size > AutoCatalog.PAGE_THRESHOLD) {
            return AutoCatalog.pageRanges(tracks.size).map { range ->
                Row("rpage:$enc:${range.first}", "${range.first + 1}-${range.last + 1}", kind = Kind.PAGE)
            }
        }
        val slice = tracks.drop(start).take(count)
        val rows = ArrayList<Row>()
        var last = "\u0000"
        slice.forEachIndexed { offset, track ->
            val album = track.album.ifBlank { "Unknown album" }
            if (album != last) {
                rows += Row("section:${AutoCatalog.encode(album)}", album.uppercase(), kind = Kind.SECTION)
                last = album
            }
            val index = start + offset
            rows += songRow(track, "artisttrack:$enc:$index")
        }
        return rows
    }

    private fun folder(key: String, snap: Snapshot): Page {
        val group = snap.folders.firstOrNull { it.key == key }
            ?: return page(FOLDERS, "FOLDERS", listOf(Row("empty", "NO FOLDER", kind = Kind.EMPTY)), "")
        val enc = AutoCatalog.encode(key)
        val rows = ArrayList<Row>()
        rows += Row("foldplayall:$enc", "PLAY ALL", kind = Kind.ACTION)
        rows += Row("foldadd:$enc", "ADD ALL", kind = Kind.ACTION)
        rows += headed(group.tracks, "fpage:$enc") { index, track ->
            songRow(track, "foldplay:$enc:$index")
        }
        return page(FOLDERS, "FOLDERS  /  ${group.title.uppercase()}", rows, "")
    }

    private fun folderPage(rest: String, snap: Snapshot): Page {
        val (enc, start) = splitEncoded(rest)
        val key = AutoCatalog.decode(enc)
        val group = snap.folders.firstOrNull { it.key == key } ?: return page(FOLDERS, "FOLDERS", emptyList(), "")
        val rows = group.tracks.drop(start).take(AutoCatalog.PAGE_SIZE).mapIndexed { offset, track ->
            songRow(track, "foldplay:$enc:${start + offset}")
        }
        return page(FOLDERS, "FOLDERS  /  ${group.title.uppercase()}", rows, "")
    }

    private fun playlists(snap: Snapshot): Page {
        val rows = if (snap.playlists.isEmpty()) {
            listOf(Row("empty", "NO PLAYLISTS", kind = Kind.EMPTY))
        } else {
            snap.playlists.map { group ->
                Row("pl:${AutoCatalog.encode(group.key)}", group.title.uppercase(), kind = Kind.LINK)
            }
        }
        return page(FOLDERS, "FOLDERS  /  PLAYLISTS", rows, "")
    }

    private fun playlist(key: String, snap: Snapshot): Page {
        val group = snap.playlists.firstOrNull { it.key == key }
            ?: return page(FOLDERS, "FOLDERS  /  PLAYLISTS", listOf(Row("empty", "NO PLAYLIST", kind = Kind.EMPTY)), "")
        val enc = AutoCatalog.encode(key)
        val rows = ArrayList<Row>()
        rows += Row("pl:$enc", "PLAY ALL", kind = Kind.ACTION)
        group.tracks.forEachIndexed { index, track ->
            rows += songRow(track, "plplay:$enc:$index")
        }
        return page(FOLDERS, "FOLDERS  /  PLAYLISTS  /  ${group.title.uppercase()}", rows, "")
    }

    private fun search(tab: String, query: String, snap: Snapshot): Page {
        val hits = AutoCatalog.search(snap.tracks, query)
        val rows = ArrayList<Row>()
        if (hits.isEmpty()) rows += Row("empty", "NO MATCHES", kind = Kind.EMPTY)
        else rows += letteredHits(hits)
        return page(tab, "SEARCH", rows, "")
    }

    private fun hitPage(rest: String, query: String, snap: Snapshot): Page {
        val (letter, start) = splitLetter(rest)
        val hits = AutoCatalog.search(snap.tracks, query)
        val indexes = hits.indices.filter { AutoCatalog.letter(hits[it].title) == letter }
            .drop(start).take(AutoCatalog.PAGE_SIZE)
        val rows = ArrayList<Row>()
        rows += Row("section:$letter", letter, kind = Kind.SECTION)
        for (index in indexes) rows += songRow(hits[index], "found:$index")
        return page(FOLDERS, "SEARCH", rows, "")
    }

    private fun albumLetter(rest: String, snap: Snapshot): Page =
        letterPage(ALBUMS, rest, snap.albums, { it.title }) { group -> albumRow(group) }

    private fun artistLetter(rest: String, snap: Snapshot): Page =
        letterPage(ARTISTS, rest, snap.artists, { it.title }) { group ->
            Row("artist:${AutoCatalog.encode(group.key)}", group.title.uppercase(), kind = Kind.ARTIST)
        }

    private fun folderLetter(rest: String, snap: Snapshot): Page =
        letterPage(FOLDERS, rest, snap.folders, { it.title }) { group ->
            Row("folder:${AutoCatalog.encode(group.key)}", group.title.uppercase(), kind = Kind.FOLDER)
        }

    private fun <T> letterPage(
        tab: String,
        rest: String,
        items: List<T>,
        titleOf: (T) -> String,
        rowOf: (T) -> Row,
    ): Page {
        val (letter, start) = splitLetter(rest)
        val group = items.filter { AutoCatalog.letter(titleOf(it)) == letter }.drop(start).take(AutoCatalog.PAGE_SIZE)
        val rows = ArrayList<Row>()
        rows += Row("section:$letter", letter, kind = Kind.SECTION)
        group.forEach { rows += rowOf(it) }
        return page(tab, "", rows, "")
    }

    private fun <T> lettered(items: List<T>, titleOf: (T) -> String, pagePrefix: String, rowOf: (T) -> Row): List<Row> =
        letteredGroups(items, titleOf, pagePrefix, rowOf)

    private fun <T> letteredGroups(
        items: List<T>,
        titleOf: (T) -> String,
        pagePrefix: String,
        rowOf: (T) -> Row,
    ): List<Row> {
        if (items.isEmpty()) return emptyList()
        val by = items.indices.groupBy { AutoCatalog.letter(titleOf(items[it])) }
        val rows = ArrayList<Row>()
        for (letter in LETTERS) {
            val indexes = by[letter] ?: continue
            rows += Row("section:$letter", letter, kind = Kind.SECTION)
            if (indexes.size <= AutoCatalog.PAGE_THRESHOLD) {
                for (index in indexes) rows += rowOf(items[index])
            } else {
                for (range in AutoCatalog.pageRanges(indexes.size)) {
                    rows += Row(
                        "$pagePrefix:$letter:${range.first}",
                        "$letter ${range.first + 1}-${range.last + 1}",
                        kind = Kind.PAGE,
                    )
                }
            }
        }
        return rows
    }

    private fun letteredTracks(tracks: List<Track>, idOf: (Int) -> String): List<Row> {
        val by = tracks.indices.groupBy { AutoCatalog.letter(tracks[it].title) }
        val rows = ArrayList<Row>()
        for (letter in LETTERS) {
            val indexes = by[letter] ?: continue
            rows += Row("section:$letter", letter, kind = Kind.SECTION)
            if (indexes.size <= AutoCatalog.PAGE_THRESHOLD) {
                for (index in indexes) rows += songRow(tracks[index], idOf(index))
            } else {
                for (range in AutoCatalog.pageRanges(indexes.size)) {
                    rows += Row(
                        "spage:$letter:${range.first}",
                        "$letter ${range.first + 1}-${range.last + 1}",
                        kind = Kind.PAGE,
                    )
                }
            }
        }
        return rows
    }

    private fun letteredHits(hits: List<Track>): List<Row> {
        val by = hits.indices.groupBy { AutoCatalog.letter(hits[it].title) }
        val rows = ArrayList<Row>()
        for (letter in LETTERS) {
            val indexes = by[letter] ?: continue
            rows += Row("section:$letter", letter, kind = Kind.SECTION)
            if (indexes.size <= AutoCatalog.PAGE_THRESHOLD) {
                for (index in indexes) rows += songRow(hits[index], "found:$index")
            } else {
                for (range in AutoCatalog.pageRanges(indexes.size)) {
                    rows += Row(
                        "hitpage:$letter:${range.first}",
                        "$letter ${range.first + 1}-${range.last + 1}",
                        kind = Kind.PAGE,
                    )
                }
            }
        }
        return rows
    }

    private fun headed(tracks: List<Track>, pagePrefix: String, rowOf: (Int, Track) -> Row): List<Row> {
        if (tracks.size <= AutoCatalog.PAGE_THRESHOLD) {
            return tracks.mapIndexed { index, track -> rowOf(index, track) }
        }
        return AutoCatalog.pageRanges(tracks.size).map { range ->
            Row("$pagePrefix:${range.first}", "${range.first + 1}-${range.last + 1}", kind = Kind.PAGE)
        }
    }

    private fun albumRow(group: AutoCatalog.TrackGroup): Row {
        val count = group.tracks.size
        val songs = if (count == 1) "1 SONG" else "$count SONGS"
        val ms = group.tracks.sumOf { TrackText.duration(it.durationMs) }
        val clock = TrackText.clock(ms)
        val trailing = if (clock == "--:--") songs else "$songs  $clock"
        val artist = AutoCatalog.shownSubtitle(group.subtitle).ifBlank {
            group.tracks.firstNotNullOfOrNull { AutoCatalog.shownSubtitle(it.artist).ifBlank { null } }.orEmpty()
        }
        return Row(
            id = "album:${AutoCatalog.encode(group.key)}",
            title = group.title.ifBlank { "Unknown album" }.uppercase(),
            subtitle = artist.uppercase(),
            trailing = trailing,
            kind = Kind.ALBUM,
        )
    }

    private fun songRow(track: Track, id: String, number: Int? = null): Row {
        val title = track.title.ifBlank { "Untitled" }.uppercase()
        return Row(
            id = id,
            title = if (number == null) title else "$number  $title",
            subtitle = AutoCatalog.shownSubtitle(track.artist).uppercase(),
            trailing = TrackText.clock(track.durationMs),
            kind = Kind.SONG,
        )
    }

    private fun page(tab: String, crumb: String, rows: List<Row>, emptyTitle: String): Page {
        val shown = if (rows.isEmpty() && emptyTitle.isNotEmpty()) {
            listOf(Row("empty", emptyTitle, kind = Kind.EMPTY))
        } else {
            rows
        }
        return Page(tab, crumb, shown, indexOf(shown))
    }

    private fun indexOf(rows: List<Row>): List<String> {
        val present = rows.filter { it.kind == Kind.SECTION }.map { it.title }
        return LETTERS.filter { it in present }
    }

    private fun splitLetter(rest: String): Pair<String, Int> {
        val colon = rest.lastIndexOf(':')
        if (colon <= 0) return rest to 0
        val start = rest.substring(colon + 1).toIntOrNull() ?: return rest to 0
        return rest.substring(0, colon) to start
    }

    private fun splitEncoded(rest: String): Pair<String, Int> = splitLetter(rest)

    private fun keyOf(rest: String): String = AutoCatalog.decode(splitEncoded(rest).first)
}
