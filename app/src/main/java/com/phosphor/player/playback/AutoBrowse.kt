// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback

import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService.LibraryParams
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.phosphor.playback.AutoCatalog
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.Executor

/**
 * Browse responses for one parent stay on the same [MediaItem] instances until that parent's
 * library, queue, or playlist contents change. A second load (back navigation, a metadata
 * tick, artwork arriving) returns the cached list immediately and does not notify anybody.
 */
internal class AutoBrowse(
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher,
    private val contentKey: suspend (String) -> String,
    private val entries: suspend (String) -> List<AutoCatalog.Entry>,
    private val toItem: (AutoCatalog.Entry) -> MediaItem,
    private val root: () -> MediaItem,
    private val parentOf: suspend (String) -> String?,
) {
    private val cache = BrowseCache()
    private val direct: Executor = Executor { it.run() }
    private var rootItem: MediaItem? = null

    fun onSubscribe(parentId: String, params: LibraryParams?): ListenableFuture<LibraryResult<Void>> {
        // Media3's default calls notifyChildrenChanged(parent, Integer.MAX_VALUE) after onGetItem
        // reports the node browsable. That count tells Auto the node changed. The list is rebuilt
        // and the rotary leaves the back arrow for the first row. Children already arrive via onGetChildren.
        Log.i(TAG, "subscribe parent=$parentId (no children notify)")
        val result = if (params == null) LibraryResult.ofVoid() else LibraryResult.ofVoid(params)
        return Futures.immediateFuture(result)
    }

    fun onGetLibraryRoot(params: LibraryParams?): ListenableFuture<LibraryResult<MediaItem>> {
        return Futures.immediateFuture(LibraryResult.ofItem(cachedRoot(), params))
    }

    fun onGetChildren(
        parentId: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
        val ready = cache.cached(parentId)
        if (ready != null) {
            revalidate(parentId)
            return Futures.immediateFuture(pageResult(ready, page, pageSize, params))
        }
        val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
        val loading = startLoad(parentId)
        loading.addListener(
            {
                try {
                    future.set(pageResult(loading.get(), page, pageSize, params))
                } catch (t: Throwable) {
                    Log.w(TAG, "browse failed parent=$parentId ${t.message}")
                    future.set(LibraryResult.ofError(LibraryResult.RESULT_ERROR_IO))
                }
            },
            direct,
        )
        return future
    }

    fun onGetItem(mediaId: String): ListenableFuture<LibraryResult<MediaItem>> {
        if (mediaId == AutoCatalog.ROOT) {
            return Futures.immediateFuture(LibraryResult.ofItem(cachedRoot(), null))
        }
        cache.item(mediaId)?.let { return Futures.immediateFuture(LibraryResult.ofItem(it, null)) }
        val future = SettableFuture.create<LibraryResult<MediaItem>>()
        scope.launch(dispatcher) {
            try {
                val parent = parentOf(mediaId)
                if (parent == null) {
                    future.set(LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE))
                    return@launch
                }
                val items = loadBlocking(parent)
                val found = items.firstOrNull { it.mediaId == mediaId } ?: cache.item(mediaId)
                future.set(
                    if (found != null) LibraryResult.ofItem(found, null)
                    else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE),
                )
            } catch (t: Throwable) {
                Log.w(TAG, "browse item failed id=$mediaId ${t.message}")
                future.set(LibraryResult.ofError(LibraryResult.RESULT_ERROR_IO))
            }
        }
        return future
    }

    /** Drop published rows after the queue or the saved playlists actually change. */
    fun invalidateFamily(family: String) {
        cache.invalidate { AutoCatalog.browseFamily(it) == family }
    }

    private fun cachedRoot(): MediaItem = rootItem ?: root().also { rootItem = it }

    private fun revalidate(parentId: String) {
        scope.launch(dispatcher) {
            try {
                val key = contentKey(parentId)
                if (cache.key(parentId) == key) return@launch
                cache.list(parentId, key) { build(parentId) }
                Log.i(TAG, "browse refreshed parent=$parentId (contents changed, no notify)")
            } catch (t: Throwable) {
                Log.w(TAG, "browse revalidate failed parent=$parentId ${t.message}")
            }
        }
    }

    private fun startLoad(parentId: String): ListenableFuture<List<MediaItem>> {
        cache.cached(parentId)?.let { return Futures.immediateFuture(it) }
        synchronized(cache) {
            cache.inflight(parentId)?.let { return it }
            val future = SettableFuture.create<List<MediaItem>>()
            cache.setInflight(parentId, future)
            scope.launch(dispatcher) {
                try {
                    future.set(loadBlocking(parentId))
                } catch (t: Throwable) {
                    future.setException(t)
                } finally {
                    cache.clearInflight(parentId, future)
                }
            }
            return future
        }
    }

    private suspend fun loadBlocking(parentId: String): List<MediaItem> {
        cache.cached(parentId)?.let { return it }
        val key = if (parentId == AutoCatalog.ROOT) "root" else contentKey(parentId)
        return cache.list(parentId, key) { build(parentId) }
    }

    private suspend fun build(parentId: String): List<MediaItem> {
        val built = entries(parentId).map(toItem)
        Log.i(TAG, "browse build parent=$parentId children=${built.size}")
        return built
    }

    private fun pageResult(
        items: List<MediaItem>,
        page: Int,
        pageSize: Int,
        params: LibraryParams?,
    ): LibraryResult<ImmutableList<MediaItem>> {
        return LibraryResult.ofItemList(AutoCatalog.page(items, page, pageSize), params)
    }

    private companion object {
        const val TAG = "PhosphorAuto"
    }
}

/** Parent id to the exact MediaItem list last given to Auto for that id. */
internal class BrowseCache {
    private val lists = HashMap<String, Pair<String, List<MediaItem>>>()
    private val byId = HashMap<String, MediaItem>()
    private val inflight = HashMap<String, ListenableFuture<List<MediaItem>>>()

    fun cached(parentId: String): List<MediaItem>? = synchronized(this) { lists[parentId]?.second }

    fun key(parentId: String): String? = synchronized(this) { lists[parentId]?.first }

    fun item(mediaId: String): MediaItem? = synchronized(this) { byId[mediaId] }

    fun inflight(parentId: String): ListenableFuture<List<MediaItem>>? = synchronized(this) { inflight[parentId] }

    fun setInflight(parentId: String, future: ListenableFuture<List<MediaItem>>) {
        synchronized(this) { inflight[parentId] = future }
    }

    fun clearInflight(parentId: String, future: ListenableFuture<List<MediaItem>>) {
        synchronized(this) {
            if (inflight[parentId] === future) inflight.remove(parentId)
        }
    }

    suspend fun list(parentId: String, key: String, build: suspend () -> List<MediaItem>): List<MediaItem> {
        synchronized(this) {
            val hit = lists[parentId]
            if (hit != null && hit.first == key) return hit.second
        }
        val built = build()
        return store(parentId, key, built)
    }

    private fun store(parentId: String, key: String, built: List<MediaItem>): List<MediaItem> {
        synchronized(this) {
            val hit = lists[parentId]
            if (hit != null && hit.first == key) return hit.second
            val previous = lists.remove(parentId)
            if (previous != null) {
                for (item in previous.second) {
                    if (byId[item.mediaId] === item) byId.remove(item.mediaId)
                }
            }
            lists[parentId] = key to built
            for (item in built) byId[item.mediaId] = item
            return built
        }
    }

    fun invalidate(drop: (String) -> Boolean) {
        synchronized(this) {
            val ids = lists.keys.filter(drop).toList()
            for (parentId in ids) {
                val previous = lists.remove(parentId) ?: continue
                for (item in previous.second) {
                    if (byId[item.mediaId] === item) byId.remove(item.mediaId)
                }
            }
        }
    }
}
