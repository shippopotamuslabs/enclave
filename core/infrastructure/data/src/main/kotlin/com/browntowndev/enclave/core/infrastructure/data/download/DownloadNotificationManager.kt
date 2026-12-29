package com.browntowndev.enclave.core.infrastructure.data.download
import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.core.content.ContextCompat
import androidx.work.ForegroundInfo
import com.browntowndev.enclave.core.notifications.ForegroundNotificationChannels
import com.browntowndev.enclave.core.notifications.ProgressNotifications
import com.browntowndev.enclave.core.notifications.R
import com.browntowndev.enclave.domain.util.formatBytesPair
import com.browntowndev.enclave.domain.util.formatDownloadSpeed
import com.browntowndev.enclave.domain.util.formatEta

class DownloadNotificationManager(
    private val context: Context,
    private val notificationManager: NotificationManager,
) {
    companion object {
        const val NOTIFICATION_ID = 1001
        const val CHANNEL_ID = "model_download_channel"
        const val DEFAULT_TITLE = "Downloading Models"
    }

    fun createNotificationChannel() {
        ForegroundNotificationChannels.create(
            notificationManager,
            ForegroundNotificationChannels.Spec(
                id = CHANNEL_ID,
                name = "Model Downloads",
                importance = NotificationManager.IMPORTANCE_LOW,
                description = "Shows progress when downloading AI models",
                showBadge = false,
            ),
        )
    }

    fun createForegroundInfo(
        cancelPendingIntent: PendingIntent,
        title: String = DEFAULT_TITLE,
    ): ForegroundInfo {
        val notification =
            createNotification(
                progress = 0,
                currentFile = "Preparing...",
                subText = "Calculating...",
                cancelPendingIntent = cancelPendingIntent,
                title = title,
            )

        return ForegroundInfo(
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
    }

    /**
     * Creates a ForegroundInfo with progress updates for ongoing foreground service.
     * Use this instead of updateNotification() when calling from within a WorkManager
     * worker after setForeground() has been initially called.
     */
    fun createForegroundInfoForProgress(
        progress: Float,
        currentFile: String,
        subText: String,
        cancelPendingIntent: PendingIntent,
        title: String = DEFAULT_TITLE,
    ): ForegroundInfo {
        val progressInt = (progress * 100).toInt()

        val notification =
            createNotification(
                progress = progressInt,
                currentFile = currentFile,
                subText = subText,
                cancelPendingIntent = cancelPendingIntent,
                title = title,
            )

        return ForegroundInfo(
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
    }

    /**
     * Creates a ForegroundInfo for progress updates during download.
     * This method encapsulates the notification update logic, computing progress from
     * the snapshot and building the subText internally.
     */
    fun createForegroundInfoForSnapshot(
        snapshot: ProgressSnapshot,
        cancelPendingIntent: PendingIntent,
    ): ForegroundInfo {
        val speedString =
            if (snapshot.currentSpeedMBps > 0) {
                formatDownloadSpeed(snapshot.currentSpeedMBps)
            } else {
                ""
            }

        val etaString = formatEta(snapshot.etaSeconds)

        val subText =
            buildString {
                append(formatBytesPair(snapshot.totalBytesDownloaded, snapshot.totalSize))
                if (speedString.isNotEmpty()) {
                    append(" • ")
                    append(speedString)
                }
                if (snapshot.etaSeconds >= 0) {
                    append(" • ETA: ")
                    append(etaString)
                }
            }

        return createForegroundInfoForProgress(
            progress = snapshot.overallProgress,
            currentFile = snapshot.currentFile,
            subText = subText,
            cancelPendingIntent = cancelPendingIntent,
        )
    }

    @Suppress("NotificationPermission")
    fun updateNotification(
        notificationId: Int,
        progress: Float,
        currentFile: String,
        subText: String,
        cancelPendingIntent: PendingIntent?,
    ) {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val progressInt = (progress * 100).toInt()

        val notification =
            createNotification(
                progress = progressInt,
                currentFile = currentFile,
                subText = subText,
                cancelPendingIntent = cancelPendingIntent,
            )

        notificationManager.notify(notificationId, notification)
    }

    private fun createNotification(
        progress: Int,
        currentFile: String,
        subText: String,
        cancelPendingIntent: PendingIntent?,
        title: String = DEFAULT_TITLE,
    ): Notification =
        ProgressNotifications.create(
            context,
            ProgressNotifications.Spec(
                channelId = CHANNEL_ID,
                title = title,
                text = currentFile,
                smallIconRes = R.drawable.ic_notification,
                progress = progress,
                subText = subText,
                action =
                    ProgressNotifications.Action(
                        iconRes = android.R.drawable.ic_menu_close_clear_cancel,
                        title = "Cancel",
                        intent = cancelPendingIntent,
                    ),
            ),
        )
}
