package com.browntowndev.enclave.feature.studio.service

import android.app.PendingIntent
import android.content.Context
import android.app.Service
import com.browntowndev.enclave.core.logging.LoggingPort
import android.content.Intent
import android.net.Uri
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.media.ImageGenerationSettings
import com.browntowndev.enclave.domain.model.media.MusicGenerationSettings
import com.browntowndev.enclave.domain.model.media.VideoGenerationSettings

internal fun readMediaSettings(
    intent: Intent,
    mediaType: MediaCapability,
): com.browntowndev.enclave.domain.model.media.GenerationSettings =
    StudioGenerationIntentCodec.readSettings(intent)
        ?: when (mediaType) {
            MediaCapability.IMAGE -> ImageGenerationSettings()
            MediaCapability.VIDEO -> VideoGenerationSettings()
            MediaCapability.MUSIC -> MusicGenerationSettings()
        }

internal fun readGenerationIdOrStop(
    service: Service,
    logger: LoggingPort,
    intent: Intent,
    startId: Int,
): String? {
    val generationId = intent.getStringExtra(MultimediaGenerationService.EXTRA_GENERATION_ID)
    if (generationId == null) {
        logger.error(MultimediaGenerationService.TAG, "No generation id provided, stopping")
        service.stopForeground(Service.STOP_FOREGROUND_REMOVE)
        service.stopSelf(startId)
    }
    return generationId
}

internal fun createStudioContentIntent(context: Context): PendingIntent {
    val intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(StudioNotificationDeepLink.URI_PATTERN))
            .setPackage(context.packageName)
    return PendingIntent.getActivity(
        context,
        0,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
