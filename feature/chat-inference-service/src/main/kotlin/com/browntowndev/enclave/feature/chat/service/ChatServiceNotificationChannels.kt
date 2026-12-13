package com.browntowndev.enclave.feature.chat.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build

/**
 * Shared ongoing+completion channel creation for chat foreground services
 * (ENC-390 review): both services own different channel ids/names, but the
 * creation mechanics (API gate, importance mapping) live in exactly one
 * place so they cannot drift.
 */
internal fun createChatNotificationChannels(
    manager: NotificationManager,
    ongoingChannelId: String,
    ongoingName: String,
    ongoingDescription: String,
    completionChannelId: String,
    completionName: String,
    completionDescription: String,
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        manager.createNotificationChannel(
            NotificationChannel(ongoingChannelId, ongoingName, NotificationManager.IMPORTANCE_LOW).apply {
                description = ongoingDescription
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(completionChannelId, completionName, NotificationManager.IMPORTANCE_HIGH).apply {
                description = completionDescription
            },
        )
    }
}
