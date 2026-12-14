// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback

import androidx.media3.session.MediaLibraryService.MediaLibrarySession

/**
 * Gearhead rebuilds the queue list on every legacy playback-state update and jumps
 * the scroll position back to the top. Media3 publishes that state on a timer while
 * audio is playing (about every three seconds). The timer is not a queue change.
 */
internal fun MediaLibrarySession.Builder.stableAutoQueue(): MediaLibrarySession.Builder =
    setPeriodicPositionUpdateEnabled(false)
