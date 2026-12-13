package com.browntowndev.enclave.core.infrastructure.data.cac

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.cac.StopIdleCacSessionsUseCase
import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeCacSessionLifecyclePort
import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.settings.CacConfig
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.time.Instant
import java.time.temporal.ChronoUnit

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
@DisplayName("CacIdleSessionWorker")
class CacIdleSessionWorkerTest {
    private lateinit var context: Context
    private val lifecyclePort = FakeCacSessionLifecyclePort()
    private val sessionPort = FakeCacSessionPort()
    private val bindingStore = FakeCacChatBindingStorePort()
    private val settingsPort = FakeSettingsPort()

    private class IdleWorkerFactory(
        private val useCase: StopIdleCacSessionsUseCase,
    ) : WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker = CacIdleSessionWorker(appContext, workerParameters, useCase, FakeLoggingPort())
    }

    @BeforeEach
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun useCase() = StopIdleCacSessionsUseCase(lifecyclePort, sessionPort, bindingStore, settingsPort, SystemClock())

    private fun buildWorker(): CacIdleSessionWorker =
        TestListenableWorkerBuilder<CacIdleSessionWorker>(context)
            .setWorkerFactory(IdleWorkerFactory(useCase()))
            .build()

    private suspend fun seedIdleBinding() {
        settingsPort.seed(
            SettingsData(
                cacConfig = CacConfig(daemonUrl = "https://daemon.example.com", idleStopThresholdMinutes = 30),
            ),
        )
        bindingStore.upsert(
            CacChatBinding(
                chatId = "chat-1",
                sessionId = "session-1",
                daemonUrl = "https://daemon.example.com/mcp",
                environment = "stratum",
                project = "cac-live-test",
                status = CacSessionStatus.IDLE,
            ),
        )
        sessionPort.seedState(
            CacSessionState(
                sessionId = "session-1",
                status = CacSessionStatus.IDLE,
                lastActivityAt = Instant.now().minus(2, ChronoUnit.HOURS).toString(),
            ),
        )
    }

    @Test
    fun `doWork stops an idle bound session and succeeds`() =
        runTest {
            seedIdleBinding()

            val result = buildWorker().doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            assertTrue(lifecyclePort.calls.contains("stop:chat-1"))
        }

    @Test
    fun `doWork is a no-op success while the daemon is unreachable`() =
        runTest {
            seedIdleBinding()
            sessionPort.getStateFailure = CacRemoteException.Unreachable()

            val result = buildWorker().doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            assertTrue(lifecyclePort.calls.none { it.startsWith("stop:") })
        }
}
