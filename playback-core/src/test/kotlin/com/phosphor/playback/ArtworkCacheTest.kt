// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkCacheTest {
    @Test
    fun keyChangesWhenTrackSkinOrRendererChanges() {
        val base = ArtworkCacheKey(4L, "phosphor", ARTWORK_RENDERER_VERSION)
        assertEquals(base.fileName(), ArtworkCacheKey(4L, "phosphor", ARTWORK_RENDERER_VERSION).fileName())
        assertNotEquals(base.fileName(), base.copy(trackId = 5L).fileName())
        assertNotEquals(base.fileName(), base.copy(skinId = "ember").fileName())
        assertNotEquals(base.fileName(), base.copy(rendererVersion = ARTWORK_RENDERER_VERSION + 1).fileName())
        assertTrue(base.fileName().endsWith(".png"))
        assertFalse(base.fileName().contains("phosphor"))
    }

    @Test
    fun sameKeyHitsAndADifferentSkinOrVersionMisses() {
        val cache = ArtworkCache(maxEntries = 4, maxBytes = 10_000)
        val first = ArtworkCacheKey(1L, "phosphor", 1)
        cache.remember(first, 100)
        assertTrue(cache.touch(first))
        assertTrue(cache.contains(first))
        assertFalse(cache.contains(first.copy(skinId = "file:other.wsz")))
        assertFalse(cache.contains(first.copy(rendererVersion = 2)))
        assertFalse(cache.contains(first.copy(trackId = 2L)))
        assertFalse(cache.touch(first.copy(skinId = "ember")))
    }

    @Test
    fun leastRecentlyUsedEntryIsEvictedAtTheCountCap() {
        val cache = ArtworkCache(maxEntries = 2, maxBytes = 10_000)
        val a = ArtworkCacheKey(1L, "phosphor", 1)
        val b = ArtworkCacheKey(2L, "phosphor", 1)
        val c = ArtworkCacheKey(3L, "phosphor", 1)
        assertTrue(cache.remember(a, 10).isEmpty())
        assertTrue(cache.remember(b, 10).isEmpty())
        cache.touch(a)
        val evicted = cache.remember(c, 10)
        assertEquals(listOf(b), evicted)
        assertEquals(listOf(a, c), cache.oldestFirst())
    }

    @Test
    fun byteCapDropsTheOldestUntilTheNewPictureFits() {
        val cache = ArtworkCache(maxEntries = 8, maxBytes = 100)
        val a = ArtworkCacheKey(1L, "phosphor", 1)
        val b = ArtworkCacheKey(2L, "phosphor", 1)
        val c = ArtworkCacheKey(3L, "ember", 1)
        cache.remember(a, 60)
        cache.remember(b, 30)
        cache.touch(b)
        val evicted = cache.remember(c, 50)
        assertEquals(listOf(a), evicted)
        assertFalse(cache.contains(a))
        assertTrue(cache.contains(b))
        assertTrue(cache.contains(c))
        assertTrue(cache.export().sumOf { it.bytes } <= 100)
    }

    @Test
    fun replacingAKeyRefreshesItAndDoesNotCountTwice() {
        val cache = ArtworkCache(maxEntries = 1, maxBytes = 100)
        val key = ArtworkCacheKey(9L, "phosphor", 1)
        val other = ArtworkCacheKey(8L, "phosphor", 1)
        cache.remember(other, 10)
        cache.remember(key, 40)
        val evicted = cache.remember(key, 40)
        assertTrue(evicted.isEmpty())
        assertEquals(listOf(key), cache.oldestFirst())
        assertEquals(40L, cache.export().single().bytes)
    }
}
