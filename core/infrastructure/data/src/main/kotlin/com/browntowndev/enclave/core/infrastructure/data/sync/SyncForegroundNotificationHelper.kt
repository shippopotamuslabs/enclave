package com.browntowndev.enclave.core.infrastructure.data.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import com.browntowndev.enclave.core.infrastructure.data.R
import com.browntowndev.enclave.core.logging.LoggingPort
import kotlinx.coroutines.CancellationException

internal object SyncForegroundNotificationHelper {
    const val CHANNEL_ID = "cloud_sync_channel"
    private const val CHANNEL_NAME = "Sync & Indexing"
    const val INITIAL_SYNC_NOTIFICATION_ID = 3001
    const val EMBEDDING_INDEXING_NOTIFICATION_ID = 3002
    private const val PROGRESS_PERCENT_SCALE = 100

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
    }

    fun buildForegroundInfo(
        context: Context,
        notificationId: Int,
        title: String,
        text: String,
        progressFraction: Float? = null,
    ): ForegroundInfo {
        val notification =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                val progressStyle =
                    if (progressFraction != null) {
                        val percent = (progressFraction.coerceIn(0f, 1f) * PROGRESS_PERCENT_SCALE).toInt()
                        Notification
                            .ProgressStyle()
                            .setProgress(percent)
                            .setStyledByProgress(true)
                    } else {
                        Notification
                            .ProgressStyle()
                            .setProgressIndeterminate(true)
                    }
                Notification
                    .Builder(context, CHANNEL_ID)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setStyle(progressStyle)
                    .build()
            } else {
                val builder =
                    NotificationCompat
                        .Builder(context, CHANNEL_ID)
                        .setContentTitle(title)
                        .setContentText(text)
                        .setSmallIcon(R.drawable.ic_notification)
                        .setOngoing(true)
                        .setSilent(true)
                        .setOnlyAlertOnce(true)
                if (progressFraction != null) {
                    val percent = (progressFraction.coerceIn(0f, 1f) * PROGRESS_PERCENT_SCALE).toInt()
                    builder.setProgress(PROGRESS_PERCENT_SCALE, percent, false)
                } else {
                    builder.setProgress(0, 0, true)
                }
                builder.build()
            }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }
}

internal suspend fun CoroutineWorker.trySetSyncForeground(
    info: ForegroundInfo,
    loggingPort: LoggingPort,
    tag: String,
) {
    try {
        setForeground(info)
    } catch (e: CancellationException) {
        throw e
    } catch (e: IllegalStateException) {
        loggingPort.warning(tag, "Unable to promote worker to foreground service: ${e.message}")
    }
}
