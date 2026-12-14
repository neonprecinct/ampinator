// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Android Auto's browse tree. Playback, the library, folders, and saved playlists.
 * No equalizer and no playlist editing controls.
 */
object AutoCatalog {
    const val ROOT = "root"
    const val NOW_PLAYING = "now_playing"
    const val ALL_SONGS = "all_songs"
    const val ALBUMS = "albums"
    const val ARTISTS = "artists"
    const val FOLDERS = "folders"
    const val PLAYLISTS = "playlists"
    const val QUEUE = "queue"
    const val LIBRARY = "library"
    const val PAGE_SIZE = 25
    const val PAGE_THRESHOLD = 30

    const val ADD = "com.phosphor.player.ADD_TO_QUEUE"
    const val PLAY_NEXT = "com.phosphor.player.PLAY_NEXT"
    const val REMOVE = "com.phosphor.player.REMOVE_FROM_QUEUE"
    const val SAVE = "com.phosphor.player.SAVE_PLAYLIST"

    data class Entry(
        val id: String,
        val title: String,
        val playable: Boolean,
        val browsable: Boolean = false,
        val artist: String = "",
        val album: String = "",
        val group: String = "",
        val artUri: String = "",
        val durationMs: Long = 0L,
    )

    enum class Edit { REPLACE, APPEND, PLAY_NEXT, REMOVE }

    data class ResolvedPlayback(
        val tracks: List<Track>,
        val startIndex: Int,
        val edit: Edit = Edit.REPLACE,
        val removeIndex: Int = -1,
    )

    /** A folder, album, artist, or saved playlist. [key] is the stable id, not the label. */
    data class TrackGroup(
        val key: String,
        val title: String,
        val tracks: List<Track>,
        val subtitle: String = "",
        val artUri: String = "",
    )

    /**
     * Four tabs. Auto only shows four root tabs, so All songs and Playlists
     * live at the top of Folders. Search is the session search command.
     */
    fun rootEntries(): List<Entry> = listOf(
        Entry(NOW_PLAYING, "Now Playing Queue", playable = false, browsable = true),
        Entry(ALBUMS, "Albums", playable = false, browsable = true),
        Entry(ARTISTS, "Artists", playable = false, browsable = true),
        Entry(FOLDERS, "Folders", playable = false, browsable = true),
    )

    fun children(parentId: String, queue: List<Track>, library: List<Track>, currentIndex: Int = 0): List<Entry> {
        return when (parentId) {
            NOW_PLAYING -> nowPlayingEntries(queue)
            ALL_SONGS -> allSongsEntries(library)
            else -> emptyList()
        }
    }

    /**
     * One playable row per queued song, always in queue order. The current index does not
     * reorder the list. Protocol paging is [page]; these rows are not nested into folders,
     * because a folder of folders is what the rotary cannot scroll as a song list.
     */
    fun nowPlayingEntries(queue: List<Track>): List<Entry> {
        if (queue.isEmpty()) return emptyList()
        return queue.indices.map { index -> songEntry(itemId(QUEUE, index), queue[index]) }
    }

    /** Honor MediaBrowser EXTRA_PAGE and EXTRA_PAGE_SIZE. A non-positive page size means the whole list. */
    fun <T> page(items: List<T>, page: Int, pageSize: Int): List<T> {
        if (items.isEmpty()) return emptyList()
        if (pageSize <= 0) return if (page <= 0) items else emptyList()
        val from = page.coerceAtLeast(0) * pageSize
        if (from >= items.size) return emptyList()
        return items.subList(from, minOf(from + pageSize, items.size)).toList()
    }

    fun queuePage(queue: List<Track>, start: Int): List<Entry> = slice(queue, start).map { index ->
        songEntry(itemId(QUEUE, index), queue[index])
    }

    fun allSongsEntries(library: List<Track>): List<Entry> {
        if (library.size <= PAGE_THRESHOLD) return tracks(LIBRARY, library)
        return letterFolders(library.indices.groupBy { letter(library[it].title) }, "spage")
    }

    fun letterNode(library: List<Track>, letter: String): List<Entry> {
        val indexes = library.indices.filter { letter(library[it].title) == letter }
        if (indexes.size <= PAGE_THRESHOLD) return indexes.map { songEntry(itemId(LIBRARY, it), library[it]) }
        return pageRanges(indexes.size).map { range ->
            Entry("spage:$letter:${range.first}", "$letter ${pageLabel(range)}", playable = false, browsable = true)
        }
    }

    fun letterPage(library: List<Track>, letter: String, start: Int): List<Entry> {
        val indexes = library.indices.filter { letter(library[it].title) == letter }.drop(start).take(PAGE_SIZE)
        return indexes.map { songEntry(itemId(LIBRARY, it), library[it]) }
    }

    fun groupList(groups: List<TrackGroup>, prefix: String): List<Entry> {
        return groups.map { group ->
            Entry(
                id = "$prefix:${encode(group.key)}",
                title = group.title.ifBlank { "Untitled" },
                playable = prefix == "pl",
                browsable = true,
            )
        }
    }

    /**
     * Play all and Add all, then one browsable row per song.
     * Tapping the song opens Play now / Play next / Add to queue.
     */
    fun folderChildren(group: TrackGroup): List<Entry> {
        val key = encode(group.key)
        return headedSongs(
            playAllId = "foldplayall:$key",
            addAllId = "foldadd:$key",
            pagePrefix = "fpage:$key",
            songs = group.tracks.mapIndexed { index, track -> songNode("foldsong:$key:$index", track) },
        )
    }

    fun folderPage(group: TrackGroup, start: Int): List<Entry> {
        val key = encode(group.key)
        return slice(group.tracks, start).map { index -> songNode("foldsong:$key:$index", group.tracks[index]) }
    }

    fun albumPage(album: TrackGroup, start: Int): List<Entry> {
        val key = encode(album.key)
        return slice(album.tracks, start).map { index ->
            songNode("albumsong:$key:$index", album.tracks[index], group = album.title, artUri = album.artUri)
        }
    }

    fun artistPage(artist: TrackGroup, start: Int): List<Entry> {
        val key = encode(artist.key)
        return slice(artist.tracks, start).map { index ->
            songNode("artistsong:$key:$index", artist.tracks[index], group = artist.tracks[index].album.ifBlank { "Unknown album" })
        }
    }

    fun optionsFor(mediaId: String): List<Entry>? {
        split(mediaId, "foldsong")?.let { (key, index) ->
            val enc = encode(key)
            return songOptions("foldplay:$enc:$index", "foldnext:$enc:$index", "foldput:$enc:$index")
        }
        split(mediaId, "albumsong")?.let { (key, index) ->
            val enc = encode(key)
            return songOptions("albumtrack:$enc:$index", "albumnext:$enc:$index", "albumput:$enc:$index")
        }
        split(mediaId, "artistsong")?.let { (key, index) ->
            val enc = encode(key)
            return songOptions("artisttrack:$enc:$index", "artistnext:$enc:$index", "artistput:$enc:$index")
        }
        return null
    }

    fun split(mediaId: String, prefix: String): Pair<String, Int>? = indexedAction(mediaId, prefix)

    fun songOptions(playId: String, nextId: String, addId: String): List<Entry> = listOf(
        Entry(playId, "Play now", playable = true, browsable = false),
        Entry(nextId, "Play next", playable = true, browsable = false),
        Entry(addId, "Add to queue", playable = true, browsable = false),
    )

    fun foldersTab(folderGroups: List<TrackGroup>): List<Entry> {
        val head = listOf(
            Entry(ALL_SONGS, "All songs", playable = false, browsable = true),
            Entry(PLAYLISTS, "Playlists", playable = false, browsable = true),
        )
        if (folderGroups.size == 1) return head + folderChildren(folderGroups[0])
        val folders = if (folderGroups.size <= PAGE_THRESHOLD) {
            groupList(folderGroups, "fold")
        } else {
            letterFolders(folderGroups.indices.groupBy { letter(folderGroups[it].title) }, "fletter")
        }
        return head + folders
    }

    fun albumsTab(albums: List<TrackGroup>): List<Entry> {
        if (albums.size <= PAGE_THRESHOLD) return albums.map { albumEntry(it) }
        return letterFolders(albums.indices.groupBy { letter(albums[it].title) }, "aletter")
    }

    fun albumEntry(album: TrackGroup): Entry = Entry(
        id = "album:${encode(album.key)}",
        title = album.title.ifBlank { "Unknown album" },
        playable = false,
        browsable = true,
        artist = shownSubtitle(album.subtitle),
        artUri = browseArt(album.artUri),
    )

    fun albumChildren(album: TrackGroup): List<Entry> {
        val key = encode(album.key)
        return headedSongs(
            playAllId = "albumplay:$key",
            addAllId = "albumadd:$key",
            pagePrefix = "apage:$key",
            songs = album.tracks.mapIndexed { index, track ->
                songNode("albumsong:$key:$index", track, group = album.title, artUri = album.artUri)
            },
        )
    }

    fun artistsTab(artists: List<TrackGroup>): List<Entry> {
        if (artists.size <= PAGE_THRESHOLD) return artists.map { artistEntry(it) }
        return letterFolders(artists.indices.groupBy { letter(artists[it].title) }, "rletter")
    }

    fun artistEntry(artist: TrackGroup): Entry = Entry(
        id = "artist:${encode(artist.key)}",
        title = artist.title.ifBlank { "Unknown artist" },
        playable = false,
        browsable = true,
    )

    /** Tracks grouped by album title, so the tree does not add another album level. */
    fun artistChildren(artist: TrackGroup): List<Entry> {
        val key = encode(artist.key)
        return headedSongs(
            playAllId = "artistplay:$key",
            addAllId = "artistadd:$key",
            pagePrefix = "rpage:$key",
            songs = artist.tracks.mapIndexed { index, track ->
                songNode(
                    "artistsong:$key:$index",
                    track,
                    group = track.album.ifBlank { "Unknown album" },
                )
            },
        )
    }

    fun playlistChildren(group: TrackGroup): List<Entry> {
        val key = encode(group.key)
        return group.tracks.mapIndexed { index, track ->
            Entry(
                id = "plplay:$key:$index",
                title = track.title.ifBlank { "Untitled" },
                playable = true,
                artist = shownSubtitle(track.artist),
                album = track.album,
            )
        }
    }

    fun search(tracks: List<Track>, query: String): List<Track> {
        val needle = query.trim()
        if (needle.isEmpty()) return emptyList()
        return tracks.filter { track ->
            track.title.contains(needle, ignoreCase = true) ||
                track.artist.contains(needle, ignoreCase = true) ||
                track.album.contains(needle, ignoreCase = true)
        }
    }

    fun itemId(source: String, index: Int): String = "$source:$index"

    fun resolve(
        mediaId: String,
        queue: List<Track>,
        library: List<Track>,
        currentIndex: Int,
        folders: List<TrackGroup> = emptyList(),
        playlists: List<TrackGroup> = emptyList(),
        searchHits: List<Track> = emptyList(),
        albums: List<TrackGroup> = emptyList(),
        artists: List<TrackGroup> = emptyList(),
    ): ResolvedPlayback? {
        when (mediaId) {
            NOW_PLAYING -> {
                if (queue.isEmpty()) return null
                return ResolvedPlayback(queue, currentIndex.coerceIn(0, queue.lastIndex))
            }
            ALL_SONGS -> {
                if (library.isEmpty()) return null
                return ResolvedPlayback(library, 0)
            }
        }
        dropIndex(mediaId)?.let { index ->
            if (index !in queue.indices) return null
            return ResolvedPlayback(emptyList(), index, Edit.REMOVE, removeIndex = index)
        }
        val queueIndex = indexIn(mediaId, QUEUE)
        if (queueIndex != null) {
            if (queueIndex !in queue.indices) return null
            return ResolvedPlayback(queue, queueIndex)
        }
        val libraryIndex = indexIn(mediaId, LIBRARY)
        if (libraryIndex != null) {
            if (libraryIndex !in library.indices) return null
            return ResolvedPlayback(library, libraryIndex)
        }
        val found = indexIn(mediaId, "found")
        if (found != null) {
            if (found !in searchHits.indices) return null
            return ResolvedPlayback(searchHits, found)
        }
        encodedAction(mediaId, "foldplayall")?.let { key ->
            val group = folders.firstOrNull { it.key == key } ?: return null
            if (group.tracks.isEmpty()) return null
            return ResolvedPlayback(group.tracks, 0, Edit.REPLACE)
        }
        encodedAction(mediaId, "foldadd")?.let { key ->
            val group = folders.firstOrNull { it.key == key } ?: return null
            if (group.tracks.isEmpty()) return null
            return ResolvedPlayback(group.tracks, 0, Edit.APPEND)
        }
        indexedAction(mediaId, "foldplay")?.let { (key, index) ->
            val group = folders.firstOrNull { it.key == key } ?: return null
            if (index !in group.tracks.indices) return null
            return ResolvedPlayback(group.tracks, index, Edit.REPLACE)
        }
        indexedAction(mediaId, "foldsong")?.let { (key, index) ->
            val group = folders.firstOrNull { it.key == key } ?: return null
            if (index !in group.tracks.indices) return null
            return ResolvedPlayback(group.tracks, index, Edit.REPLACE)
        }
        indexedAction(mediaId, "foldput")?.let { (key, index) ->
            val track = folders.firstOrNull { it.key == key }?.tracks?.getOrNull(index) ?: return null
            return ResolvedPlayback(listOf(track), 0, Edit.APPEND)
        }
        indexedAction(mediaId, "foldnext")?.let { (key, index) ->
            val track = folders.firstOrNull { it.key == key }?.tracks?.getOrNull(index) ?: return null
            return ResolvedPlayback(listOf(track), 0, Edit.PLAY_NEXT)
        }
        encodedAction(mediaId, "pl")?.let { key ->
            val group = playlists.firstOrNull { it.key == key } ?: return null
            if (group.tracks.isEmpty()) return null
            return ResolvedPlayback(group.tracks, 0, Edit.REPLACE)
        }
        indexedAction(mediaId, "plplay")?.let { (key, index) ->
            val group = playlists.firstOrNull { it.key == key } ?: return null
            if (index !in group.tracks.indices) return null
            return ResolvedPlayback(group.tracks, index, Edit.REPLACE)
        }
        encodedAction(mediaId, "albumplay")?.let { key ->
            val group = albums.firstOrNull { it.key == key } ?: return null
            if (group.tracks.isEmpty()) return null
            return ResolvedPlayback(group.tracks, 0)
        }
        encodedAction(mediaId, "albumadd")?.let { key ->
            val group = albums.firstOrNull { it.key == key } ?: return null
            if (group.tracks.isEmpty()) return null
            return ResolvedPlayback(group.tracks, 0, Edit.APPEND)
        }
        indexedAction(mediaId, "albumnext")?.let { (key, index) ->
            val track = albums.firstOrNull { it.key == key }?.tracks?.getOrNull(index) ?: return null
            return ResolvedPlayback(listOf(track), 0, Edit.PLAY_NEXT)
        }
        indexedAction(mediaId, "albumput")?.let { (key, index) ->
            val track = albums.firstOrNull { it.key == key }?.tracks?.getOrNull(index) ?: return null
            return ResolvedPlayback(listOf(track), 0, Edit.APPEND)
        }
        indexedAction(mediaId, "albumtrack")?.let { (key, index) ->
            val group = albums.firstOrNull { it.key == key } ?: return null
            if (index !in group.tracks.indices) return null
            return ResolvedPlayback(group.tracks, index)
        }
        indexedAction(mediaId, "albumsong")?.let { (key, index) ->
            val group = albums.firstOrNull { it.key == key } ?: return null
            if (index !in group.tracks.indices) return null
            return ResolvedPlayback(group.tracks, index)
        }
        encodedAction(mediaId, "artistplay")?.let { key ->
            val group = artists.firstOrNull { it.key == key } ?: return null
            if (group.tracks.isEmpty()) return null
            return ResolvedPlayback(group.tracks, 0)
        }
        encodedAction(mediaId, "artistadd")?.let { key ->
            val group = artists.firstOrNull { it.key == key } ?: return null
            if (group.tracks.isEmpty()) return null
            return ResolvedPlayback(group.tracks, 0, Edit.APPEND)
        }
        indexedAction(mediaId, "artistnext")?.let { (key, index) ->
            val track = artists.firstOrNull { it.key == key }?.tracks?.getOrNull(index) ?: return null
            return ResolvedPlayback(listOf(track), 0, Edit.PLAY_NEXT)
        }
        indexedAction(mediaId, "artistput")?.let { (key, index) ->
            val track = artists.firstOrNull { it.key == key }?.tracks?.getOrNull(index) ?: return null
            return ResolvedPlayback(listOf(track), 0, Edit.APPEND)
        }
        indexedAction(mediaId, "artisttrack")?.let { (key, index) ->
            val group = artists.firstOrNull { it.key == key } ?: return null
            if (index !in group.tracks.indices) return null
            return ResolvedPlayback(group.tracks, index)
        }
        indexedAction(mediaId, "artistsong")?.let { (key, index) ->
            val group = artists.firstOrNull { it.key == key } ?: return null
            if (index !in group.tracks.indices) return null
            return ResolvedPlayback(group.tracks, index)
        }
        return null
    }

    fun pageRanges(count: Int): List<IntRange> {
        if (count <= 0) return emptyList()
        if (count <= PAGE_THRESHOLD) return listOf(0 until count)
        val ranges = ArrayList<IntRange>()
        var start = 0
        while (start < count) {
            ranges += start until minOf(start + PAGE_SIZE, count)
            start += PAGE_SIZE
        }
        return ranges
    }

    fun pageLabel(range: IntRange): String = "${range.first + 1}–${range.last + 1}"

    fun letter(title: String): String {
        val ch = title.trim().firstOrNull()?.uppercaseChar() ?: return "#"
        return if (ch in 'A'..'Z') ch.toString() else "#"
    }

    private fun pageBody(pagePrefix: String, songs: List<Entry>): List<Entry> {
        if (songs.size <= PAGE_THRESHOLD) return songs
        return pageRanges(songs.size).map { range ->
            Entry("$pagePrefix:${range.first}", pageLabel(range), playable = false, browsable = true)
        }
    }

    private fun slice(items: List<*>, start: Int): IntRange {
        val from = start.coerceIn(0, items.size)
        return from until minOf(from + PAGE_SIZE, items.size)
    }

    private fun letterFolders(byLetter: Map<String, List<Int>>, prefix: String): List<Entry> {
        val order = ('A'..'Z').map { it.toString() } + "#"
        return order.mapNotNull { letter ->
            if (byLetter[letter].isNullOrEmpty()) null
            else Entry("$prefix:$letter", letter, playable = false, browsable = true)
        }
    }

    private fun headedSongs(playAllId: String, addAllId: String, pagePrefix: String, songs: List<Entry>): List<Entry> {
        return listOf(
            Entry(playAllId, "Play all", playable = true, browsable = false),
            Entry(addAllId, "Add all", playable = true, browsable = false),
        ) + pageBody(pagePrefix, songs)
    }

    private fun songNode(id: String, track: Track, group: String = "", artUri: String = ""): Entry {
        return Entry(
            id = id,
            title = track.title.ifBlank { "Untitled" },
            playable = false,
            browsable = true,
            artist = shownSubtitle(track.artist),
            album = track.album,
            group = group,
            artUri = browseArt(artUri),
        )
    }

    private fun songEntry(id: String, track: Track, group: String = "", artUri: String = ""): Entry {
        return Entry(
            id = id,
            title = track.title.ifBlank { "Untitled" },
            playable = true,
            browsable = false,
            artist = shownSubtitle(track.artist),
            album = track.album,
            group = group,
            artUri = browseArt(artUri),
            durationMs = TrackText.duration(track.durationMs),
        )
    }

    fun isKnown(id: String): Boolean {
        if (id == ROOT || id == NOW_PLAYING || id == ALL_SONGS || id == FOLDERS || id == PLAYLISTS) return true
        if (indexIn(id, QUEUE) != null || indexIn(id, LIBRARY) != null || indexIn(id, "found") != null) return true
        if (dropIndex(id) != null) return true
        return id.startsWith("fold") || id.startsWith("pl:") || id.startsWith("plplay:")
    }

    /** Gearhead is the phone-side Android Auto process, including the Desktop Head Unit. */
    fun isAutomotiveController(packageName: String): Boolean {
        return packageName == "com.google.android.projection.gearhead" ||
            packageName == "com.google.android.autosimulator" ||
            packageName == "com.google.android.carassistant"
    }

    fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

    fun decode(value: String): String = URLDecoder.decode(value, Charsets.UTF_8.name())

    private fun tracks(source: String, items: List<Track>): List<Entry> {
        return items.mapIndexed { index, track ->
            Entry(
                id = itemId(source, index),
                title = track.title.ifBlank { "Untitled" },
                playable = true,
                browsable = false,
                artist = shownSubtitle(track.artist),
                album = track.album,
            )
        }
    }

    /** Queue, saved playlists, or the on-disk library. Playback position is not a family. */
    fun browseFamily(parentId: String): String = when {
        parentId == NOW_PLAYING || parentId.startsWith("qpage:") -> "queue"
        parentId == PLAYLISTS || parentId.startsWith("pl:") -> "playlists"
        else -> "library"
    }

    /** Subtitle Auto can show. MediaStore writes the literal `<unknown>` when a tag is missing. */
    fun shownSubtitle(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return ""
        return when (text.lowercase()) {
            "<unknown>", "unknown", "<unknown artist>", "unknown artist" -> ""
            else -> text
        }
    }

    /** Identity of the library. Artwork bytes and the playhead are not part of it. */
    fun libraryStamp(
        tracks: List<Track>,
        albums: List<TrackGroup>,
        artists: List<TrackGroup>,
        folders: List<TrackGroup>,
    ): String = buildString {
        append("tracks\n")
        for (track in tracks) {
            append(track.id).append('\t').append(track.uri).append('\t').append(track.title).append('\t')
            append(track.album).append('\t').append(track.artist).append('\t').append(track.durationMs).append('\n')
        }
        append("albums\n")
        for (album in albums) {
            append(album.key).append('\t').append(album.title).append('\t').append(album.subtitle).append('\t')
            append(album.tracks.size).append('\n')
        }
        append("artists\n")
        for (artist in artists) {
            append(artist.key).append('\t').append(artist.title).append('\t').append(artist.tracks.size).append('\n')
        }
        append("folders\n")
        for (folder in folders) {
            append(folder.key).append('\t').append(folder.title).append('\t').append(folder.tracks.size).append('\n')
        }
    }

    /** Identity of the queue list. The current index and position are not part of it. */
    fun queueStamp(queue: List<Track>): String = buildString {
        for (track in queue) {
            append(track.id).append('\t').append(track.uri).append('\t').append(track.title).append('\n')
        }
    }

    /**
     * Parent of a browse id, so a later item lookup returns the row already published for that parent.
     * Null when [mediaId] is not a node in the tree.
     */
    fun browseParent(
        mediaId: String,
        albums: List<TrackGroup> = emptyList(),
        artists: List<TrackGroup> = emptyList(),
        folders: List<TrackGroup> = emptyList(),
    ): String? {
        if (mediaId == ROOT) return null
        if (mediaId == NOW_PLAYING || mediaId == ALBUMS || mediaId == ARTISTS || mediaId == FOLDERS) return ROOT
        if (mediaId == ALL_SONGS || mediaId == PLAYLISTS) return FOLDERS
        if (mediaId.startsWith("queue:") || mediaId.startsWith("qpage:") || mediaId.startsWith("drop:")) return NOW_PLAYING
        if (mediaId.startsWith("spage:") || mediaId.startsWith("$LIBRARY:")) return ALL_SONGS
        if (mediaId.startsWith("aletter:")) return ALBUMS
        if (mediaId.startsWith("album:")) {
            return containerParent(decodeSafe(mediaId.removePrefix("album:")), albums, "aletter", ALBUMS)
        }
        if (isGroupAction(mediaId, "apage", "albumplay", "albumadd", "albumsong", "albumtrack", "albumnext", "albumput")) {
            val key = keyOf(mediaId) ?: return null
            return "album:${encode(key)}"
        }
        if (mediaId.startsWith("rletter:")) return ARTISTS
        if (mediaId.startsWith("artist:")) {
            return containerParent(decodeSafe(mediaId.removePrefix("artist:")), artists, "rletter", ARTISTS)
        }
        if (isGroupAction(mediaId, "rpage", "artistplay", "artistadd", "artistsong", "artisttrack", "artistnext", "artistput")) {
            val key = keyOf(mediaId) ?: return null
            return "artist:${encode(key)}"
        }
        if (mediaId.startsWith("fletter:")) return FOLDERS
        if (mediaId.startsWith("fold:")) {
            return containerParent(decodeSafe(mediaId.removePrefix("fold:")), folders, "fletter", FOLDERS)
        }
        if (isGroupAction(mediaId, "fpage", "foldplay", "foldnext", "foldput", "foldsong")) {
            val key = keyOf(mediaId) ?: return null
            return "fold:${encode(key)}"
        }
        if (mediaId.startsWith("pl:")) return PLAYLISTS
        if (mediaId.startsWith("plplay:")) {
            val key = keyOf(mediaId) ?: return null
            return "pl:${encode(key)}"
        }
        return null
    }

    private fun isGroupAction(mediaId: String, vararg prefixes: String): Boolean {
        return prefixes.any { mediaId.startsWith("$it:") }
    }

    private fun containerParent(key: String?, groups: List<TrackGroup>, letterPrefix: String, direct: String): String {
        if (key == null) return direct
        val group = groups.firstOrNull { it.key == key } ?: return direct
        val letterId = "$letterPrefix:${letter(group.title)}"
        val listed = when (letterPrefix) {
            "aletter" -> albumsTab(groups)
            "rletter" -> artistsTab(groups)
            else -> foldersTab(groups)
        }
        return if (listed.any { it.id == letterId }) letterId else direct
    }

    private fun keyOf(mediaId: String): String? {
        val rest = mediaId.substringAfter(':', "")
        if (rest.isEmpty()) return null
        val encoded = rest.substringBefore(':')
        if (encoded.isEmpty()) return null
        return decodeSafe(encoded)
    }

    private fun decodeSafe(value: String): String? = try {
        decode(value)
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun browseArt(uri: String): String =
        if (uri.startsWith("content://media/external/audio/albumart")) "" else uri

    private fun indexIn(mediaId: String, source: String): Int? {
        val prefix = "$source:"
        if (!mediaId.startsWith(prefix)) return null
        val index = mediaId.removePrefix(prefix).toIntOrNull() ?: return null
        return index.takeIf { it >= 0 }
    }

    private fun dropIndex(mediaId: String): Int? = indexIn(mediaId, "drop")

    private fun encodedAction(mediaId: String, prefix: String): String? {
        val head = "$prefix:"
        if (!mediaId.startsWith(head)) return null
        val rest = mediaId.removePrefix(head)
        if (rest.isEmpty() || rest.contains(':')) return null
        return decode(rest)
    }

    private fun indexedAction(mediaId: String, prefix: String): Pair<String, Int>? {
        val head = "$prefix:"
        if (!mediaId.startsWith(head)) return null
        val rest = mediaId.removePrefix(head)
        val cut = rest.lastIndexOf(':')
        if (cut <= 0) return null
        val index = rest.substring(cut + 1).toIntOrNull() ?: return null
        if (index < 0) return null
        return decode(rest.substring(0, cut)) to index
    }
}

/** Album art when the file has it. The car browse icons use the skin; the lock screen uses the track picture. */
object AutoArtwork {
    fun choose(embedded: ByteArray?, lockArt: ByteArray?): ByteArray? {
        if (embedded != null && embedded.isNotEmpty()) return embedded
        if (lockArt != null && lockArt.isNotEmpty()) return lockArt
        return null
    }

    /** Prefer the file's embedded picture, then the lock-screen card, then a skin bitmap. */
    fun forSession(embedded: ByteArray?, lockArt: ByteArray?, skinFace: ByteArray?): ByteArray? {
        if (embedded != null && embedded.isNotEmpty()) return embedded
        if (lockArt != null && lockArt.isNotEmpty()) return lockArt
        if (skinFace != null && skinFace.isNotEmpty()) return skinFace
        return null
    }

    /** Android Auto browse fallback when a track has no embedded picture. */
    fun forCar(embedded: ByteArray?, skinFace: ByteArray?): ByteArray? {
        if (embedded != null && embedded.isNotEmpty()) return embedded
        if (skinFace != null && skinFace.isNotEmpty()) return skinFace
        return null
    }
}
