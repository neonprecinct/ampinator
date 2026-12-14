// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionGateTest {
    @Test
    fun notAskedGrantedDeniedAndPermanentlyDenied() {
        assertEquals(PermissionGate.Phase.NOT_ASKED, PermissionGate.phase(granted = false, requested = false, rationale = false))
        assertEquals(PermissionGate.Phase.GRANTED, PermissionGate.phase(granted = true, requested = true, rationale = false))
        assertEquals(PermissionGate.Phase.GRANTED, PermissionGate.phase(granted = true, requested = false, rationale = true))
        assertEquals(PermissionGate.Phase.DENIED, PermissionGate.phase(granted = false, requested = true, rationale = true))
        assertEquals(PermissionGate.Phase.DENIED, PermissionGate.phase(granted = false, requested = false, rationale = true))
        assertEquals(
            PermissionGate.Phase.PERMANENTLY_DENIED,
            PermissionGate.phase(granted = false, requested = true, rationale = false),
        )
    }

    @Test
    fun grantAsksAgainAndPermanentDenialOpensSettings() {
        assertEquals(PermissionGate.GRANT, PermissionGate.action(PermissionGate.Phase.NOT_ASKED))
        assertEquals(PermissionGate.GRANT, PermissionGate.action(PermissionGate.Phase.DENIED))
        assertEquals(PermissionGate.OPEN_SETTINGS, PermissionGate.action(PermissionGate.Phase.PERMANENTLY_DENIED))
        assertNull(PermissionGate.action(PermissionGate.Phase.GRANTED))
        assertEquals("NOT ASKED", PermissionGate.label(PermissionGate.Phase.NOT_ASKED))
        assertEquals("ALLOWED", PermissionGate.label(PermissionGate.Phase.GRANTED))
        assertEquals("DENIED", PermissionGate.label(PermissionGate.Phase.DENIED))
        assertEquals("DENIED", PermissionGate.label(PermissionGate.Phase.PERMANENTLY_DENIED))
    }

    @Test
    fun audioBannerTracksTheLiveGrant() {
        assertEquals(PermissionGate.AUDIO_BANNER, PermissionGate.audioBanner(granted = false))
        assertNull(PermissionGate.audioBanner(granted = true))
    }

    @Test
    fun statusRowsFollowEachPermission() {
        val lines = PermissionGate.statusLines(
            audio = PermissionGate.Phase.GRANTED,
            notifications = PermissionGate.Phase.DENIED,
            mic = PermissionGate.Phase.NOT_ASKED,
        )
        assertEquals("MUSIC FILES", lines.first().second)
        assertTrue(lines.any { it.second == "ALLOWED" })
        assertTrue(lines.any { it.first == "grant:notify" && it.second == "GRANT" })
        assertTrue(lines.any { it.first == "grant:mic" && it.second == "GRANT" })
        assertFalse(lines.any { it.first == "grant:audio" })
        val locked = PermissionGate.statusLines(
            audio = PermissionGate.Phase.PERMANENTLY_DENIED,
            notifications = null,
            mic = PermissionGate.Phase.GRANTED,
        )
        assertTrue(locked.any { it.first == "settings:audio" && it.second == "OPEN SETTINGS" })
        assertFalse(locked.any { it.second == "NOTIFICATIONS" })
        assertEquals("JUST DENIED", PermissionGate.deniedTitle(PermissionGate.Phase.DENIED))
        assertEquals("DON'T ASK AGAIN", PermissionGate.deniedTitle(PermissionGate.Phase.PERMANENTLY_DENIED))
        assertTrue(PermissionGate.deniedLines(PermissionGate.Phase.DENIED).any { it.second == "AUDIO ACCESS IS OFF." })
        assertTrue(PermissionGate.deniedLines(PermissionGate.Phase.DENIED, "NOTIFICATIONS").any { it.second == "NOTIFICATIONS ARE OFF." })
        assertTrue(PermissionGate.deniedLines(PermissionGate.Phase.DENIED).any { it.second == "GRANT" })
        assertTrue(PermissionGate.deniedLines(PermissionGate.Phase.PERMANENTLY_DENIED).any { it.second == "OPEN SETTINGS" })
        assertTrue(PermissionGate.introLines().any { it.first == "perm-continue" && it.second == "CONTINUE" })
        assertEquals(PermissionGate.ROLE_BUTTON, PermissionGate.menuRole("perm-continue"))
        assertEquals(PermissionGate.ROLE_BUTTON, PermissionGate.menuRole("perm-grant"))
        assertEquals(PermissionGate.ROLE_BUTTON, PermissionGate.menuRole("grant:audio"))
        assertEquals(PermissionGate.ROLE_BUTTON, PermissionGate.menuRole("settings:audio"))
        assertEquals(PermissionGate.ROLE_STATUS, PermissionGate.menuRole("s-audio"))
        assertEquals(PermissionGate.ROLE_TEXT, PermissionGate.menuRole("h-audio"))
        assertEquals(PermissionGate.ROLE_TEXT, PermissionGate.menuRole("close"))
    }
}
