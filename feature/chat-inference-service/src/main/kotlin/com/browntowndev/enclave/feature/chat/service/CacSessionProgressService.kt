package com.browntowndev.enclave.feature.chat.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.browntowndev.enclave.application.usecase.cac.CacProgressOutcome
import com.browntowndev.enclave.application.usecase.cac.CacSessionProgressUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.notifications.ForegroundNotificationChannels
import com.browntowndev.enclave.domain.model.chat.ChatId
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.browntowndev.enclave.core.ui.R as CoreUiR

/**
 * Foreground service reporting background progress for a bound CAC session
 * (ENC-390), following the ChatInferenceService pattern in this module.
 * The application use case owns polling policy; this service owns only the
 * Android lifecycle: ongoing notification while polling, exactly one
 * completion notification when the session reaches done/failed while the
 * app is backgrounded, and stopSelf at terminal outcome or when polling
 * ends. Started/stopped via CacSessionProgressServiceStarter from binding
 * transitions in chat. There is no push channel in v1.
 */
@AndroidEntryPoint
class CacSessionProgressService : Service() {
    companion object {
        const val TAG = "CacSessionProgressService"
        const val ACTION_START = "com.browntowndev.enclave.cac.ACTION_START"
        const val ACTION_STOP = "com.browntowndev.enclave.cac.ACTION_STOP"
        const val EXTRA_CHAT_ID = "extra_chat_id"

        private const val ONGOING_NOTIFICATION_ID = 2001
        private const val COMPLETION_NOTIFICATION_ID = 2002
        private const val CHANNEL_ID = "cac_session_progress_channel"
        private const val COMPLETION_CHANNEL_ID = "cac_session_completion_channel"
    }

    @Inject
    lateinit var progressUseCase: CacSessionProgressUseCase

    @Inject
    lateinit var loggingPort: LoggingPort

    private val job = SupervisorJob()
    // ENC-780: sanctioned per the rule's contract record - Android Service owns its scope, cancelled with the service job.
    private val serviceScope = CoroutineScope(Dispatchers.Default + job)

    @Volatile
    private var currentJob: Job? = null

    @Volatile
    private var lastDetail: String? = null

    private var latestStartId: Int = -1

    override fun onCreate() {
        super.onCreate()
        loggingPort.info(TAG, "onCreate")
        createNotificationChannels()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        latestStartId = startId
        when (intent?.action) {
            ACTION_START -> {
                val chatId = intent.getStringExtra(EXTRA_CHAT_ID)
                if (chatId.isNullOrBlank()) {
                    loggingPort.warning(TAG, "start requested without a chat id; stopping")
                    stopSelf(startId)
                } else {
                    startPolling(chatId, startId)
                }
            }
            ACTION_STOP -> {
                loggingPort.info(TAG, "stop requested")
                currentJob?.cancel()
                currentJob = null
                stopSelf(startId)
            }
            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun startPolling(
        chatId: String,
        startId: Int,
    ) {
        currentJob?.cancel()
        lastDetail = null
        startForeground(ONGOING_NOTIFICATION_ID, createOngoingNotification(chatId, detail = null))
        loggingPort.info(TAG, "polling started for chat $chatId")
        currentJob =
            serviceScope.launch {
                progressUseCase.poll(chatId) { outcome -> handleOutcome(chatId, outcome, startId) }
            }
    }

    private fun handleOutcome(
        chatId: String,
        outcome: CacProgressOutcome,
        startId: Int,
    ) {
        // Drop outcomes from a poll job a newer start already superseded:
        // cancellation is only observed at the next delay, so an in-flight
        // checkOnce can still land here after restart.
        if (startId != latestStartId) return
        when (outcome) {
            is CacProgressOutcome.Ongoing -> {
                if (outcome.detail != lastDetail) {
                    lastDetail = outcome.detail
                    notificationManager().notify(ONGOING_NOTIFICATION_ID, createOngoingNotification(chatId, outcome.detail))
                }
            }
            is CacProgressOutcome.Completed -> {
                maybeShowCompletionNotification(
                    chatId,
                    title = "Session complete",
                    text = outcome.summary?.takeIf { it.isNotBlank() } ?: "Your remote session finished.",
                )
                finish(startId)
            }
            is CacProgressOutcome.Failed -> {
                maybeShowCompletionNotification(
                    chatId,
                    title = "Session failed",
                    text = outcome.error?.takeIf { it.isNotBlank() } ?: "Your remote session failed.",
                )
                finish(startId)
            }
            CacProgressOutcome.Ended -> finish(startId)
        }
    }

    private fun finish(startId: Int) {
        if (startId != latestStartId) return
        currentJob = null
        stopSelf(startId)
    }

    private fun createOngoingNotification(
        chatId: String,
        detail: String?,
    ): Notification {
        val stopIntent =
            Intent(this, CacSessionProgressService::class.java).apply {
                action = ACTION_STOP
            }
        val stopPendingIntent =
            PendingIntent.getService(
                this,
                0,
                stopIntent,
                PendingIntent.FLAG_IMMUTABLE,
            )
        return NotificationCompat
            .Builder(this, CHANNEL_ID)
            .setContentTitle("Remote session")
            .setContentText(detail ?: "Running in the background")
            .setSmallIcon(CoreUiR.drawable.ic_notification)
            .setOngoing(true)
            .setSilent(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPendingIntent)
            .setContentIntent(ChatNotificationDeepLink.pendingIntent(this, ChatId(chatId)))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun maybeShowCompletionNotification(
        chatId: String,
        title: String,
        text: String,
    ) {
        val isForeground =
            ProcessLifecycleOwner
                .get()
                .lifecycle.currentState
                .isAtLeast(Lifecycle.State.STARTED)
        if (ChatInferenceNotificationPolicy.shouldShowCompletionNotification(isForeground)) {
            showCompletionNotification(chatId, title, text)
        } else {
            loggingPort.debug(TAG, "App is foregrounded; skipping completion notification")
        }
    }

    private fun showCompletionNotification(
        chatId: String,
        title: String,
        text: String,
    ) {
        val notification =
            NotificationCompat
                .Builder(this, COMPLETION_CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(text)
                .setSmallIcon(CoreUiR.drawable.ic_notification)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(ChatNotificationDeepLink.pendingIntent(this, ChatId(chatId)))
                .build()
        notificationManager().notify(COMPLETION_NOTIFICATION_ID, notification)
        loggingPort.info(TAG, "completion notification posted for chat $chatId")
    }

    private fun notificationManager(): NotificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun createNotificationChannels() {
        ForegroundNotificationChannels.create(
            notificationManager(),
            ForegroundNotificationChannels.Spec(
                id = CHANNEL_ID,
                name = "Remote Session Progress",
                importance = NotificationManager.IMPORTANCE_LOW,
                description = "Shows ongoing remote coding session status",
            ),
            ForegroundNotificationChannels.Spec(
                id = COMPLETION_CHANNEL_ID,
                name = "Remote Session Completion",
                importance = NotificationManager.IMPORTANCE_HIGH,
                description = "Notifies when a remote coding session finishes",
            ),
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        job.cancel()
    }
}
