package com.browntowndev.enclave.feature.chat.service

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ProcessLifecycleOwner
import com.browntowndev.enclave.application.usecase.cac.CacSessionProgressUseCase
import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeCacSessionLifecyclePort
import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacCompletionInfo
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.junit.jupiter.RobolectricExtension
import org.robolectric.shadows.ShadowNotificationManager

/**
 * Exercises [CacSessionProgressService] without Hilt (mirrors
 * ChatInferenceServiceTest): manual field injection, replaced scope on a
 * test dispatcher, channels created reflectively. The real progress use
 * case runs over fakes, so first-check terminal states complete without
 * waiting out a poll interval.
 */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
@DisplayName("CacSessionProgressService")
class CacSessionProgressServiceTest {
    companion object {
        private const val ONGOING_NOTIFICATION_ID = 2001
        private const val COMPLETION_NOTIFICATION_ID = 2002
    }

    private val testDispatcher = StandardTestDispatcher()
    private val bindingStore = FakeCacChatBindingStorePort()
    private val sessionPort = FakeCacSessionPort()
    private lateinit var service: CacSessionProgressService

    @BeforeEach
    fun setUp() {
        service = CacSessionProgressService()
        val baseContext = RuntimeEnvironment.getApplication()
        val attachBaseContextMethod =
            android.content.ContextWrapper::class.java.getDeclaredMethod(
                "attachBaseContext",
                Context::class.java,
            )
        attachBaseContextMethod.isAccessible = true
        attachBaseContextMethod.invoke(service, baseContext)

        service.progressUseCase =
            CacSessionProgressUseCase(bindingStore, sessionPort, FakeCacSessionLifecyclePort(bindingStore), TestClock())
        service.loggingPort = FakeLoggingPort()

        val scopeField = CacSessionProgressService::class.java.getDeclaredField("serviceScope")
        scopeField.isAccessible = true
        scopeField.set(service, CoroutineScope(testDispatcher + SupervisorJob()))

        val channelsMethod = CacSessionProgressService::class.java.getDeclaredMethod("createNotificationChannels")
        channelsMethod.isAccessible = true
        channelsMethod.invoke(service)
    }

    @AfterEach
    fun tearDown() {
        if (!::service.isInitialized) return
        val scopeField = CacSessionProgressService::class.java.getDeclaredField("serviceScope")
        scopeField.isAccessible = true
        val replacedScope = scopeField.get(service) as CoroutineScope
        replacedScope.coroutineContext[Job]?.cancel()
        testDispatcher.scheduler.advanceUntilIdle()
        processLifecycleRegistry().currentState = Lifecycle.State.CREATED
    }

    private fun processLifecycleRegistry(): LifecycleRegistry = ProcessLifecycleOwner.get().lifecycle as LifecycleRegistry

    private fun shadowNotificationManager(): ShadowNotificationManager {
        val notificationManager =
            RuntimeEnvironment.getApplication().getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return shadowOf(notificationManager)
    }

    private fun completionNotification() = shadowNotificationManager().getNotification(COMPLETION_NOTIFICATION_ID)

    private fun completionCount(): Int = if (completionNotification() != null) 1 else 0

    private fun startIntent() =
        Intent(CacSessionProgressService.ACTION_START).apply {
            putExtra(CacSessionProgressService.EXTRA_CHAT_ID, "chat-1")
        }

    private suspend fun seedBinding() {
        bindingStore.upsert(
            CacChatBinding(
                chatId = "chat-1",
                sessionId = "session-1",
                daemonUrl = "https://daemon.example.com/mcp",
                environment = "stratum",
                project = "cac-live-test",
                status = CacSessionStatus.RUNNING,
            ),
        )
    }

    @Test
    fun `session done while backgrounded posts exactly one completion notification`() =
        kotlinx.coroutines.test.runTest(testDispatcher) {
            seedBinding()
            sessionPort.seedState(
                CacSessionState(
                    sessionId = "session-1",
                    status = CacSessionStatus.DONE,
                    completion = CacCompletionInfo(summary = "Build finished green"),
                ),
            )
            processLifecycleRegistry().currentState = Lifecycle.State.CREATED

            service.onStartCommand(startIntent(), 0, 1)
            testDispatcher.scheduler.advanceUntilIdle()

            assertEquals(1, completionCount())
            val posted = completionNotification()!!
            assertEquals("Session complete", posted.extras.getCharSequence("android.title")?.toString())
            assertEquals(
                "Build finished green",
                posted.extras.getCharSequence("android.text")?.toString(),
            )
        }

    @Test
    fun `session done while foregrounded posts no completion notification`() =
        kotlinx.coroutines.test.runTest(testDispatcher) {
            seedBinding()
            sessionPort.seedState(CacSessionState(sessionId = "session-1", status = CacSessionStatus.DONE))
            processLifecycleRegistry().currentState = Lifecycle.State.STARTED

            service.onStartCommand(startIntent(), 0, 1)
            testDispatcher.scheduler.advanceUntilIdle()

            assertEquals(0, completionCount())
        }

    @Test
    fun `running session posts the ongoing foreground notification and stop ends polling`() =
        kotlinx.coroutines.test.runTest(testDispatcher) {
            seedBinding()
            sessionPort.seedState(CacSessionState(sessionId = "session-1", status = CacSessionStatus.RUNNING))

            service.onStartCommand(startIntent(), 0, 1)
            // runCurrent, not advanceUntilIdle: the poll loop is infinite
            // while running, so idle-advancing would spin virtual time forever.
            testDispatcher.scheduler.runCurrent()

            assertEquals(ONGOING_NOTIFICATION_ID, shadowOf(service).lastForegroundNotificationId)
            assertEquals(0, completionCount())

            service.onStartCommand(Intent(CacSessionProgressService.ACTION_STOP), 0, 2)
            testDispatcher.scheduler.runCurrent()
            assertTrue(shadowOf(service).isStoppedBySelf)
        }

    @Test
    fun `unreachable daemon keeps polling without a completion notification`() =
        kotlinx.coroutines.test.runTest(testDispatcher) {
            seedBinding()
            sessionPort.getStateFailure = CacRemoteException.Unreachable()
            processLifecycleRegistry().currentState = Lifecycle.State.CREATED

            service.onStartCommand(startIntent(), 0, 1)
            testDispatcher.scheduler.runCurrent()

            assertEquals(ONGOING_NOTIFICATION_ID, shadowOf(service).lastForegroundNotificationId)
            assertEquals(0, completionCount())

            // Stop the loop so runTest's final advance-until-idle drain terminates.
            service.onStartCommand(Intent(CacSessionProgressService.ACTION_STOP), 0, 2)
            testDispatcher.scheduler.runCurrent()
        }
}
