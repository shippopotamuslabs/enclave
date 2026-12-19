package com.browntowndev.enclave.feature.moa.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-792 characterization: pin Council notification channel ids, names,
 * importance, descriptions, and badge flags, plus the pre-API-36 progress
 * notification shape, before the channel helpers are aligned onto the shared
 * foreground-channel helper and the API 36 ProgressStyle guard is added.
 */
@ExtendWith(RobolectricExtension::class)
@Config(manifest = Config.NONE, sdk = [34])
@Tag("characterization")
class CouncilPipelineNotificationsCharacterizationTest {
    private lateinit var service: InferenceService
    private lateinit var notificationManager: NotificationManager

    @BeforeEach
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        notificationManager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        service = InferenceService()
        val attach =
            ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", Context::class.java)
        attach.isAccessible = true
        attach.invoke(service, app)
    }

    @Test
    fun channels_pinIdsNamesImportanceDescriptionsAndBadges() {
        CouncilPipelineNotifications.createNotificationChannels(notificationManager)

        val progress = notificationManager.getNotificationChannel(CouncilPipelineNotifications.PROGRESS_CHANNEL_ID)
        assertEquals("crew_inference_channel", progress.id)
        assertEquals("Crew Progress", progress.name.toString())
        assertEquals(NotificationManager.IMPORTANCE_LOW, progress.importance)
        assertEquals("Shows progress when Crew is thinking", progress.description)
        assertFalse(progress.canShowBadge())

        val completion = notificationManager.getNotificationChannel(CouncilPipelineNotifications.COMPLETION_CHANNEL_ID)
        assertEquals("crew_completion_channel", completion.id)
        assertEquals("Crew Complete", completion.name.toString())
        assertEquals(NotificationManager.IMPORTANCE_HIGH, completion.importance)
        assertEquals("Shows when Crew finishes thinking", completion.description)
        assertTrue(completion.canShowBadge())
    }

    @Test
    fun progressNotification_belowApi36_pinsCompatProgressShape() {
        val cancelIntent =
            PendingIntent.getService(
                service,
                0,
                Intent(service, InferenceService::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            CouncilPipelineNotifications.createProgressNotification(
                service = service,
                chatId = "chat-1",
                currentStep = PipelineStep.DRAFT_TWO,
                hasMoreSteps = true,
                cancelPendingIntent = cancelIntent,
            )

        assertEquals("Crew is thinking", notification.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(100, notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        assertEquals(50, notification.extras.getInt(Notification.EXTRA_PROGRESS))
        assertFalse(notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
    }

    @Test
    fun progressMapping_pinsStepPercentages() {
        val cancelIntent =
            PendingIntent.getService(
                service,
                0,
                Intent(service, InferenceService::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val expected =
            mapOf(
                PipelineStep.DRAFT_ONE to 25,
                PipelineStep.DRAFT_TWO to 50,
                PipelineStep.SYNTHESIS to 75,
                PipelineStep.FINAL to 100,
            )
        expected.forEach { (step, progress) ->
            val notification =
                CouncilPipelineNotifications.createProgressNotification(service, "chat-1", step, false, cancelIntent)
            assertEquals(progress, notification.extras.getInt(Notification.EXTRA_PROGRESS), "step $step")
        }
    }
}
