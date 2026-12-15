package com.browntowndev.enclave.feature.studio.service

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.browntowndev.enclave.application.usecase.media.CancelLocalImageGenerationUseCase
import com.browntowndev.enclave.application.usecase.media.GenerateMediaUseCase
import com.browntowndev.enclave.application.usecase.media.MediaGenerationRequestMapper
import com.browntowndev.enclave.application.usecase.studio.ClearOwnedStudioGenerationUseCase
import com.browntowndev.enclave.application.usecase.studio.ReportStudioGenerationErrorUseCase
import com.browntowndev.enclave.application.usecase.studio.ReportStudioGenerationProgressUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.media.ImageGenerationProgress
import com.browntowndev.enclave.domain.model.media.ImageGenerationSettings
import com.browntowndev.enclave.domain.model.media.MusicGenerationSettings
import com.browntowndev.enclave.domain.model.media.VideoGenerationSettings
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.browntowndev.enclave.core.ui.R as CoreUiR

@AndroidEntryPoint
class MultimediaGenerationService : Service() {
    companion object {
        const val TAG = "MultimediaGenerationService"
        const val ACTION_START = "com.browntowndev.enclave.studio.ACTION_START"
        const val ACTION_STOP = "com.browntowndev.enclave.studio.ACTION_STOP"

        const val EXTRA_PROMPT = "PROMPT"
        const val EXTRA_MEDIA_TYPE = "MEDIA_TYPE"
        const val EXTRA_GENERATION_ID = "GENERATION_ID"

        private const val ONGOING_NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "generation_channel"
    }

    @Inject lateinit var generateMediaUseCase: GenerateMediaUseCase

    @Inject lateinit var reportStudioGenerationProgressUseCase: ReportStudioGenerationProgressUseCase

    @Inject lateinit var reportStudioGenerationErrorUseCase: ReportStudioGenerationErrorUseCase

    @Inject lateinit var clearOwnedStudioGenerationUseCase: ClearOwnedStudioGenerationUseCase

    @Inject lateinit var cancelLocalImageGenerationUseCase: CancelLocalImageGenerationUseCase

    @Inject lateinit var logger: LoggingPort

    private val serviceJob = SupervisorJob()
    // ENC-780: Android Service owns its scope, cancelled with the service job.
    @Suppress("ForbiddenProductionRunBlockingAndRawScope")
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)
    private var generationJob: Job? = null
    private var activeGenerationId: String? = null
    private var activeStartId: Int = 0

    override fun onCreate() {
        super.onCreate()
        logger.info(TAG, "onCreate")
        createNotificationChannel()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        logger.info(TAG, "onStartCommand: action=${intent?.action}")

        when (intent?.action) {
            ACTION_START -> {
                // Android requires startForeground() for every startForegroundService() call.
                // The coordinator records active generation before dispatching here, so
                // hasActiveGeneration() must not gate foreground promotion.
                if (!startForegroundSafely(startId, createNotification("Preparing..."))) {
                    return START_NOT_STICKY
                }
                if (generationJob?.isActive == true) {
                    logger.warning(TAG, "Ignoring duplicate generation request while one is active")
                    stopForeground(Service.STOP_FOREGROUND_REMOVE)
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                val prompt = intent.getStringExtra(EXTRA_PROMPT)
                if (prompt == null) {
                    logger.error(TAG, "No prompt provided, stopping")
                    stopForeground(Service.STOP_FOREGROUND_REMOVE)
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                val generationId =
                    intent.getStringExtra(EXTRA_GENERATION_ID)
                        ?: run {
                            logger.error(TAG, "No generation id provided, stopping")
                            stopForeground(Service.STOP_FOREGROUND_REMOVE)
                            stopSelf(startId)
                            return START_NOT_STICKY
                        }
                val mediaType =
                    MediaCapability.valueOf(
                        intent.getStringExtra(EXTRA_MEDIA_TYPE) ?: MediaCapability.IMAGE.name,
                    )
                val settings =
                    StudioGenerationIntentCodec.readSettings(intent)
                        ?: when (mediaType) {
                            MediaCapability.IMAGE -> ImageGenerationSettings()
                            MediaCapability.VIDEO -> VideoGenerationSettings()
                            MediaCapability.MUSIC -> MusicGenerationSettings()
                        }

                activeGenerationId = generationId
                activeStartId = startId
                updateNotification("Generating...")

                generationJob =
                    serviceScope.launch {
                        try {
                            val mediaRequest =
                                MediaGenerationRequestMapper.fromStudio(
                                    prompt = prompt,
                                    capability = mediaType,
                                    settings = settings,
                                    override = StudioGenerationIntentCodec.readOverride(intent),
                                )
                            generateMediaUseCase(
                                request = mediaRequest,
                                onImageProgress = { progress ->
                                    reportStudioGenerationProgressUseCase(progress)
                                    updateNotification(progress.notificationLabel())
                                },
                            ).onFailure { error ->
                                logger.error(TAG, "Generation failed", error)
                                reportStudioGenerationErrorUseCase(error.message ?: "Generation failed")
                            }
                        } catch (e: CancellationException) {
                            logger.info(TAG, "Generation cancelled")
                            throw e
                        } catch (e: Exception) {
                            logger.error(TAG, "Unexpected error in service", e)
                            reportStudioGenerationErrorUseCase(e.message ?: "Unexpected error during generation")
                        } finally {
                            val ownedGenerationId = generationId
                            clearOwnedStudioGenerationUseCase(ownedGenerationId)
                            if (activeGenerationId == ownedGenerationId) {
                                activeGenerationId = null
                            }
                            stopForeground(Service.STOP_FOREGROUND_REMOVE)
                            stopSelf(activeStartId)
                        }
                    }
            }
            ACTION_STOP -> {
                logger.info(TAG, "ACTION_STOP received")
                cancelLocalImageGenerationUseCase()
                generationJob?.cancel()
            }
        }

        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundSafely(
        startId: Int,
        notification: Notification,
    ): Boolean =
        try {
            startForeground(ONGOING_NOTIFICATION_ID, notification)
            true
        } catch (error: ForegroundServiceStartNotAllowedException) {
            logger.error(TAG, "Foreground service start not allowed", error)
            serviceScope.launch {
                reportStudioGenerationErrorUseCase("Generation could not start in the background.")
            }
            stopSelf(startId)
            false
        } catch (error: SecurityException) {
            logger.error(TAG, "Foreground service start denied", error)
            serviceScope.launch {
                reportStudioGenerationErrorUseCase("Generation could not start due to system restrictions.")
            }
            stopSelf(startId)
            false
        }

    private fun createNotificationChannel() {
        val channel =
            NotificationChannel(
                CHANNEL_ID,
                "Multimedia Generation",
                NotificationManager.IMPORTANCE_LOW,
            )
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }

    private fun createNotification(content: String): Notification =
        NotificationCompat
            .Builder(this, CHANNEL_ID)
            .setContentTitle("Enclave")
            .setContentText(content)
            .setSmallIcon(CoreUiR.drawable.ic_notification)
            .setContentIntent(createStudioContentIntent())
            .setOngoing(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()

    private fun createStudioContentIntent(): PendingIntent {
        val intent =
            Intent(Intent.ACTION_VIEW, Uri.parse(StudioNotificationDeepLink.URI_PATTERN))
                .setPackage(packageName)
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun updateNotification(content: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(ONGOING_NOTIFICATION_ID, createNotification(content))
    }

    override fun onDestroy() {
        logger.info(TAG, "onDestroy")
        serviceJob.cancel()
        super.onDestroy()
    }

    private fun ImageGenerationProgress.notificationLabel(): String =
        when (this) {
            ImageGenerationProgress.PreparingModel -> "Preparing model..."
            ImageGenerationProgress.LoadingModel -> "Loading model..."
            is ImageGenerationProgress.Generating -> "Generating image..."
            ImageGenerationProgress.SavingOutput -> "Saving output..."
        }
}
