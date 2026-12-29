package com.browntowndev.enclave.feature.chat.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.core.notifications.R as NotificationsR

internal fun Context.createOngoingNotification(
    chatId: String,
    detail: String?,
): Notification {
    val stopIntent =
        Intent(this, CacSessionProgressService::class.java).apply {
            action = CacSessionProgressService.ACTION_STOP
        }
    val stopPendingIntent =
        PendingIntent.getService(
            this,
            0,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE,
        )
    return NotificationCompat
        .Builder(this, CacSessionProgressService.CHANNEL_ID)
        .setContentTitle("Remote session")
        .setContentText(detail ?: "Running in the background")
        .setSmallIcon(NotificationsR.drawable.ic_notification)
        .setOngoing(true)
        .setSilent(true)
        .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPendingIntent)
        .setContentIntent(ChatNotificationDeepLink.pendingIntent(this, ChatId(chatId)))
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .build()
}

internal fun Context.notificationManager(): NotificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
