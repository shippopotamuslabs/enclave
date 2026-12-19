package com.browntowndev.enclave.feature.chat.service

import android.app.NotificationManager
import com.browntowndev.enclave.core.ui.util.ForegroundNotificationChannels

/**
 * Shared ongoing+completion channel creation for chat foreground services
 * (ENC-390 review): both services own different channel ids/names, but the
 * creation mechanics (importance mapping) live in exactly one place so they
 * cannot drift. The mechanics are the shared foreground-channel helper in
 * `:core:presentation:ui` (ENC-792), also used by the Council and multimedia
 * generation services.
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
    ForegroundNotificationChannels.create(
        manager,
        ForegroundNotificationChannels.Spec(
            id = ongoingChannelId,
            name = ongoingName,
            importance = NotificationManager.IMPORTANCE_LOW,
            description = ongoingDescription,
        ),
        ForegroundNotificationChannels.Spec(
            id = completionChannelId,
            name = completionName,
            importance = NotificationManager.IMPORTANCE_HIGH,
            description = completionDescription,
        ),
    )
}
