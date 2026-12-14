// SPDX-License-Identifier: GPL-3.0-or-later

package com.phosphor.player.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper

/**
 * Lock-screen and shade controls. The seek bar comes from the session
 * (duration plus ACTION_SEEK_TO), not from a notification action. Previous,
 * play/pause, and next are real notification actions so SystemUI does not
 * replace them with the overflow custom buttons.
 */
internal fun transportSlotExtras(): Bundle = Bundle().apply {
    putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_PREV, true)
    putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_NEXT, true)
}

internal fun transportNotification(
    context: Context,
    channelId: String,
    smallIcon: Int,
    session: MediaSession,
    title: String,
    text: String,
    playing: Boolean,
    largeIcon: Bitmap?,
): Notification {
    if (Build.VERSION.SDK_INT >= 26) {
        val channel = NotificationChannel(channelId, "Playback", NotificationManager.IMPORTANCE_LOW)
        channel.setSound(null, null)
        channel.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }
    val playTitle = if (playing) "Pause" else "Play"
    val playKey = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
    val style = MediaStyleNotificationHelper.MediaStyle(session).setShowActionsInCompactView(0, 1, 2)
    val builder = NotificationCompat.Builder(context, channelId)
        .setSmallIcon(smallIcon)
        .setContentTitle(title)
        .setContentText(text)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setOngoing(playing)
        .setStyle(style)
        .addAction(android.R.drawable.ic_media_previous, "Previous", mediaButton(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS))
        .addAction(
            if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
            playTitle,
            mediaButton(context, playKey),
        )
        .addAction(android.R.drawable.ic_media_next, "Next", mediaButton(context, KeyEvent.KEYCODE_MEDIA_NEXT))
    session.sessionActivity?.let { builder.setContentIntent(it) }
    if (largeIcon != null) builder.setLargeIcon(largeIcon)
    return builder.build()
}

private fun mediaButton(context: Context, keyCode: Int): PendingIntent {
    val intent = Intent(Intent.ACTION_MEDIA_BUTTON)
        .setClass(context, PlaybackService::class.java)
        .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
    val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    return PendingIntent.getService(context, keyCode, intent, flags)
}
