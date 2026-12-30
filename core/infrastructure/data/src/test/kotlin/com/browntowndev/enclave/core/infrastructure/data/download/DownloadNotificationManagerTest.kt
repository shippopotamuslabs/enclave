package com.browntowndev.enclave.core.infrastructure.data.download

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.notifications.R
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Config(manifest = Config.NONE)
@Tag("slow")
class DownloadNotificationManagerTest {
    private lateinit var context: Context
    private lateinit var notificationManager: DownloadNotificationManager
    private lateinit var systemNotificationManager: NotificationManager

    @BeforeEach
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        systemNotificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager = DownloadNotificationManager(context, systemNotificationManager)
    }

    @Test
    fun createNotificationChannel_createsChannelWithCorrectSettings() {
        notificationManager.createNotificationChannel()

        val channels = systemNotificationManager.notificationChannels
        assertEquals(1, channels.size)
        assertEquals("model_download_channel", channels[0].id)
    }

    @Test
    fun createForegroundInfo_returnsValidForegroundInfo() {
        val pendingIntent = PendingIntent.getActivity(context, 0, android.content.Intent(), PendingIntent.FLAG_IMMUTABLE)

        val foregroundInfo = notificationManager.createForegroundInfo(pendingIntent)

        assertEquals(DownloadNotificationManager.NOTIFICATION_ID, foregroundInfo.notificationId)
        assertNotNull(foregroundInfo.notification)
    }

    @Test
    fun createForegroundInfo_usesHippoNotificationIcon() {
        val pendingIntent = PendingIntent.getActivity(context, 0, android.content.Intent(), PendingIntent.FLAG_IMMUTABLE)

        val foregroundInfo = notificationManager.createForegroundInfo(pendingIntent)

        assertEquals(R.drawable.ic_notification, foregroundInfo.notification.smallIcon.resId)
    }

    @Test
    fun createForegroundInfoForProgress_returnsValidForegroundInfo() {
        val pendingIntent = PendingIntent.getActivity(context, 0, android.content.Intent(), PendingIntent.FLAG_IMMUTABLE)

        val foregroundInfo =
            notificationManager.createForegroundInfoForProgress(
                progress = 0.5f,
                currentFile = "test.litertlm",
                subText = "50%",
                cancelPendingIntent = pendingIntent,
            )

        assertEquals(DownloadNotificationManager.NOTIFICATION_ID, foregroundInfo.notificationId)
        assertNotNull(foregroundInfo.notification)
    }

    @Test
    fun createForegroundInfoForProgress_calculatesProgressPercentage() {
        val pendingIntent = PendingIntent.getActivity(context, 0, android.content.Intent(), PendingIntent.FLAG_IMMUTABLE)

        val foregroundInfo =
            notificationManager.createForegroundInfoForProgress(
                progress = 0.75f,
                currentFile = "test.litertlm",
                subText = "75%",
                cancelPendingIntent = pendingIntent,
            )

        assertEquals(DownloadNotificationManager.NOTIFICATION_ID, foregroundInfo.notificationId)
        val notification = foregroundInfo.notification
        val progress = notification.extras.getInt(Notification.EXTRA_PROGRESS)
        val progressMax = notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX)

        assertEquals(75, progress)
        assertEquals(100, progressMax)
    }

    @Test
    fun updateNotification_doesNothing_whenPermissionDenied() {
        shadowOf(context as android.app.Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        notificationManager.updateNotification(
            notificationId = 1001,
            progress = 0.5f,
            currentFile = "test.litertlm",
            subText = "50%",
            cancelPendingIntent = null,
        )

        val notifications = shadowOf(systemNotificationManager).allNotifications
        assertEquals(0, notifications.size)
    }

    @Test
    fun updateNotification_callsNotify_whenPermissionGranted() {
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        notificationManager.updateNotification(
            notificationId = 1001,
            progress = 0.5f,
            currentFile = "test.litertlm",
            subText = "50%",
            cancelPendingIntent = null,
        )

        val notifications = shadowOf(systemNotificationManager).allNotifications
        assertEquals(1, notifications.size)
    }

    @Test
    fun updateNotification_calculatesProgressPercentage() {
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        notificationManager.updateNotification(
            notificationId = 1001,
            progress = 0.75f,
            currentFile = "test.litertlm",
            subText = "75%",
            cancelPendingIntent = null,
        )

        val notifications = shadowOf(systemNotificationManager).allNotifications
        assertEquals(1, notifications.size)
    }

    @Test
    fun createNotification_buildsCorrectNotification() {
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        notificationManager.updateNotification(
            notificationId = 1001,
            progress = 0.5f,
            currentFile = "main.litertlm",
            subText = "50%",
            cancelPendingIntent = null,
        )

        val notifications = shadowOf(systemNotificationManager).allNotifications
        assertEquals(1, notifications.size)
    }

    @Test
    fun createNotification_handlesCancelAction() {
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val pendingIntent = PendingIntent.getActivity(context, 0, android.content.Intent(), PendingIntent.FLAG_IMMUTABLE)

        notificationManager.updateNotification(
            notificationId = 1001,
            progress = 0.5f,
            currentFile = "test.litertlm",
            subText = "50%",
            cancelPendingIntent = pendingIntent,
        )

        val notifications = shadowOf(systemNotificationManager).allNotifications
        assertEquals(1, notifications.size)
    }

    @Test
    fun createForegroundInfoForSnapshot_buildsCorrectSubText_withSpeedAndEta() {
        val pendingIntent = PendingIntent.getActivity(context, 0, android.content.Intent(), PendingIntent.FLAG_IMMUTABLE)
        val snapshot =
            ProgressSnapshot(
                overallProgress = 0.5f,
                totalBytesDownloaded = 5242880L, // 5 MB
                totalSize = 10485760L, // 10 MB
                completedFiles = 0,
                totalFiles = 1,
                currentFile = "test.litertlm",
                currentSpeedMBps = 1.5,
                etaSeconds = 60L,
                filesProgress = emptyList(),
            )

        val foregroundInfo =
            notificationManager.createForegroundInfoForSnapshot(
                snapshot = snapshot,
                cancelPendingIntent = pendingIntent,
            )

        assertEquals(DownloadNotificationManager.NOTIFICATION_ID, foregroundInfo.notificationId)
        val notification = foregroundInfo.notification
        val subText = notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        assertEquals("5.2 MB / 10.5 MB • 1.5 MB/s • ETA: 1 min", subText)
    }

    @Test
    fun createForegroundInfoForSnapshot_buildsCorrectSubText_withoutSpeed() {
        val pendingIntent = PendingIntent.getActivity(context, 0, android.content.Intent(), PendingIntent.FLAG_IMMUTABLE)
        val snapshot =
            ProgressSnapshot(
                overallProgress = 0.5f,
                totalBytesDownloaded = 5242880L, // 5 MB
                totalSize = 10485760L, // 10 MB
                completedFiles = 0,
                totalFiles = 1,
                currentFile = "test.litertlm",
                currentSpeedMBps = 0.0, // No speed
                etaSeconds = 60L,
                filesProgress = emptyList(),
            )

        val foregroundInfo =
            notificationManager.createForegroundInfoForSnapshot(
                snapshot = snapshot,
                cancelPendingIntent = pendingIntent,
            )

        assertEquals(DownloadNotificationManager.NOTIFICATION_ID, foregroundInfo.notificationId)
        val notification = foregroundInfo.notification
        val subText = notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        assertEquals("5.2 MB / 10.5 MB • ETA: 1 min", subText)
    }

    @Test
    @Tag("characterization")
    fun createForegroundInfoForSnapshot_buildsCorrectSubText_withoutSpeedAndEta() {
        val pendingIntent = PendingIntent.getActivity(context, 0, android.content.Intent(), PendingIntent.FLAG_IMMUTABLE)
        val snapshot =
            ProgressSnapshot(
                overallProgress = 0.5f,
                totalBytesDownloaded = 5242880L,
                totalSize = 10485760L,
                completedFiles = 0,
                totalFiles = 1,
                currentFile = "test.litertlm",
                currentSpeedMBps = 0.0,
                etaSeconds = -1L,
                filesProgress = emptyList(),
            )

        val foregroundInfo =
            notificationManager.createForegroundInfoForSnapshot(
                snapshot = snapshot,
                cancelPendingIntent = pendingIntent,
            )

        assertEquals(DownloadNotificationManager.NOTIFICATION_ID, foregroundInfo.notificationId)
        val notification = foregroundInfo.notification
        val subText = notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        assertEquals("5.2 MB / 10.5 MB", subText)
    }

    @Test
    fun createForegroundInfoForSnapshot_buildsCorrectSubText_withoutEta() {
        val pendingIntent = PendingIntent.getActivity(context, 0, android.content.Intent(), PendingIntent.FLAG_IMMUTABLE)
        val snapshot =
            ProgressSnapshot(
                overallProgress = 0.5f,
                totalBytesDownloaded = 5242880L, // 5 MB
                totalSize = 10485760L, // 10 MB
                completedFiles = 0,
                totalFiles = 1,
                currentFile = "test.litertlm",
                currentSpeedMBps = 1.5,
                etaSeconds = -1L, // No ETA
                filesProgress = emptyList(),
            )

        val foregroundInfo =
            notificationManager.createForegroundInfoForSnapshot(
                snapshot = snapshot,
                cancelPendingIntent = pendingIntent,
            )

        assertEquals(DownloadNotificationManager.NOTIFICATION_ID, foregroundInfo.notificationId)
        val notification = foregroundInfo.notification
        val subText = notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        assertEquals("5.2 MB / 10.5 MB • 1.5 MB/s", subText)
    }
}
