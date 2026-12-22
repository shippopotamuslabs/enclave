package com.browntowndev.enclave.core.infrastructure.data.sync

import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import com.browntowndev.enclave.core.infrastructure.data.R
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.notifications.ForegroundNotificationChannels
import com.browntowndev.enclave.core.notifications.ProgressNotifications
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
            ForegroundNotificationChannels.create(
                manager,
                ForegroundNotificationChannels.Spec(
                    id = CHANNEL_ID,
                    name = CHANNEL_NAME,
                    importance = NotificationManager.IMPORTANCE_LOW,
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
        val percent =
            progressFraction?.let { (it.coerceIn(0f, 1f) * PROGRESS_PERCENT_SCALE).toInt() }
        val notification =
            ProgressNotifications.create(
                context,
                ProgressNotifications.Spec(
                    channelId = CHANNEL_ID,
                    title = title,
                    text = text,
                    smallIconRes = R.drawable.ic_notification,
                    progress = percent,
                    onlyAlertOnce = true,
                    silentOnCompat = true,
                ),
            )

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
