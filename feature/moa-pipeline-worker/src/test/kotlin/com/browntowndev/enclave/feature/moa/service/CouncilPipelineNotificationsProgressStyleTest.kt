package com.browntowndev.enclave.feature.moa.service

import android.app.Notification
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
 * ENC-792: API 36 guard for Council progress notifications. On API 36 the
 * progress notification must be built with `Notification.ProgressStyle`
 * (CODE_STYLE_RULES, Notifications); below 36 it keeps the compat
 * `setProgress` shape pinned by
 * [CouncilPipelineNotificationsCharacterizationTest].
 */
@ExtendWith(RobolectricExtension::class)
@Config(manifest = Config.NONE, sdk = [36])
@Tag("characterization")
class CouncilPipelineNotificationsProgressStyleTest {
    private lateinit var service: InferenceService

    @BeforeEach
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        service = InferenceService()
        val attach =
            ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", Context::class.java)
        attach.isAccessible = true
        attach.invoke(service, app)
    }

    @Test
    fun usesProgressStyle_thresholdIsApi36() {
        assertFalse(CouncilPipelineNotifications.usesProgressStyle(34))
        assertFalse(CouncilPipelineNotifications.usesProgressStyle(35))
        assertTrue(CouncilPipelineNotifications.usesProgressStyle(36))
        assertTrue(CouncilPipelineNotifications.usesProgressStyle(37))
    }

    @Test
    fun progressNotification_onApi36_buildsWithTitleAndText() {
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
                currentStep = PipelineStep.SYNTHESIS,
                hasMoreSteps = false,
                cancelPendingIntent = cancelIntent,
            )

        assertEquals("Crew is thinking", notification.extras.getString(Notification.EXTRA_TITLE))
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
    }
}
