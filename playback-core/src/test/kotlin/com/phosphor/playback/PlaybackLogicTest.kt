// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PlaybackLogicTest {
    @Test
    fun nextStopsAtTheEndUnlessRepeatWraps() {
        val playlist = seeded()
        playlist.playAt(3)
        playlist.next()
        assertEquals(PlayStatus.STOPPED, playlist.status)
        assertEquals(3, playlist.currentIndex)
        playlist.setRepeat(RepeatMode.ALL)
        playlist.playAt(3)
        playlist.next()
        assertEquals(0, playlist.currentIndex)
        assertEquals(PlayStatus.PLAYING, playlist.status)
    }

    @Test
    fun repeatOneRestartsOnlyWhenTheTrackEnds() {
        val playlist = seeded()
        playlist.setRepeat(RepeatMode.ONE)
        playlist.playAt(1)
        playlist.next()
        assertEquals(2, playlist.currentIndex)
        playlist.playAt(1)
        playlist.onEnded()
        assertEquals(1, playlist.currentIndex)
        assertEquals(0L, playlist.positionMs)
        assertEquals(PlayStatus.PLAYING, playlist.status)
    }

    @Test
    fun previousRestartsAfterThreeSeconds() {
        val playlist = seeded()
        playlist.playAt(1)
        playlist.seekTo(5_000)
        playlist.previous()
        assertEquals(1, playlist.currentIndex)
        assertEquals(0L, playlist.positionMs)
        playlist.playAt(1)
        playlist.seekTo(1_000)
        playlist.previous()
        assertEquals(0, playlist.currentIndex)
    }

    @Test
    fun movingTheSelectionPublishesANewAutoQueueAndLeavingItDoesNot() {
        val playlist = PlaylistController()
        playlist.add(List(6) { track("t$it", "u$it") })
        var queueEvents = 0
        playlist.onQueueChanged = { queueEvents++ }
        playlist.clickSelect(2)
        val before = playlist.tracks().map { it.uri }
        val autoBefore = AutoCatalog.nowPlayingEntries(playlist.tracks()).map { it.id to it.title }
        assertEquals(0, queueEvents)
        assertEquals(before, playlist.tracks().map { it.uri })
        assertEquals(autoBefore, AutoCatalog.nowPlayingEntries(playlist.tracks()).map { it.id to it.title })

        playlist.moveSelected(1)
        assertEquals(1, queueEvents)
        assertEquals(listOf("t0", "t1", "t3", "t2", "t4", "t5"), playlist.tracks().map { it.title })
        val auto = AutoCatalog.nowPlayingEntries(playlist.tracks())
        assertEquals(playlist.tracks().map { it.title }, auto.map { it.title })
        assertEquals(listOf("queue:0", "queue:1", "queue:2", "queue:3", "queue:4", "queue:5"), auto.map { it.id })

        val settled = playlist.tracks().map { it.uri }
        val autoSettled = auto.map { it.id to it.title }
        assertEquals(settled, playlist.tracks().map { it.uri })
        assertEquals(autoSettled, AutoCatalog.nowPlayingEntries(playlist.tracks()).map { it.id to it.title })
        assertEquals(1, queueEvents)
    }

    @Test
    fun selectionCropReorderAndDuplicates() {
        val playlist = seeded()
        playlist.clickSelect(1)
        playlist.shiftSelect(2)
        assertEquals(setOf(playlist.tracks()[1].id, playlist.tracks()[2].id), playlist.selectedIds())
        playlist.moveSelected(1)
        assertEquals(listOf("a", "d", "b", "c"), playlist.tracks().map { it.title })
        playlist.selectNone()
        playlist.toggleSelect(0)
        playlist.toggleSelect(1)
        playlist.crop()
        assertEquals(listOf("a", "d"), playlist.tracks().map { it.title })
        playlist.add(listOf(track("a-copy", "a")))
        playlist.add(listOf(track("a-again", "a")))
        playlist.removeDuplicates()
        assertEquals(1, playlist.tracks().count { it.uri == "a" })
    }

    @Test
    fun shuffleIsDeterministicForASeedAndDoesNotReorderTheVisibleList() {
        val playlist = PlaylistController(Random(4))
        playlist.add(List(5) { track("t$it", "u$it") })
        val before = playlist.tracks().map { it.uri }
        playlist.playAt(0)
        playlist.toggleShuffle()
        playlist.next()
        val first = playlist.current()!!.uri
        val again = PlaylistController(Random(4))
        again.add(List(5) { track("t$it", "u$it") })
        again.playAt(0)
        again.toggleShuffle()
        again.next()
        assertEquals(first, again.current()!!.uri)
        assertEquals(before, playlist.tracks().map { it.uri })
        assertTrue(first != "u0" || playlist.repeat == RepeatMode.ONE)
    }

    @Test
    fun flatSlidersStayAtZeroDbAndABoostClamps() {
        val flat = IntArray(10) { 50 }
        val device = intArrayOf(60, 230, 910, 3600, 14000)
        val quiet = EqBandMapper.mapMillibels(flat, device, -1500, 1500)
        assertTrue(quiet.all { it == 0 })
        val maxed = IntArray(10) { 100 }
        val hot = EqBandMapper.mapMillibels(maxed, device, -1500, 1500)
        assertTrue(hot.all { it == 1200 })
        val limited = EqBandMapper.mapMillibels(maxed, device, -300, 300)
        assertTrue(limited.all { it == 300 })
        val bass = IntArray(10) { 50 }
        bass[0] = 100
        val mapped = EqBandMapper.mapMillibels(bass, intArrayOf(60, 14000), -1500, 1500)
        assertEquals(1200, mapped[0])
        assertEquals(0, mapped[1])
        assertEquals(0, EqBandMapper.preampMillibels(50, -1000, 1000))
        assertEquals(1200.coerceAtMost(800), EqBandMapper.preampMillibels(100, -800, 800))
    }

    private fun seeded(): PlaylistController {
        val playlist = PlaylistController()
        playlist.add(listOf(track("a", "a"), track("b", "b"), track("c", "c"), track("d", "d")))
        return playlist
    }

    private fun track(title: String, uri: String) = Track(0, uri, title, "artist", "album", 180_000)
}
