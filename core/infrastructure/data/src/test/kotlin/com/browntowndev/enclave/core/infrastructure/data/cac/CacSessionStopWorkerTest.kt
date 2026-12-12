package com.browntowndev.enclave.core.infrastructure.data.cac

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.infrastructure.data.local.CacChatBindingDao
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.settings.CacConfig
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
@DisplayName("CacSessionStopWorker")
class CacSessionStopWorkerTest {
    private lateinit var context: Context
    private lateinit var database: EnclaveDatabase
    private lateinit var dao: CacChatBindingDao
    private lateinit var sessionPort: FakeCacSessionPort
    private lateinit var settingsPort: FakeSettingsPort
    private lateinit var manager: CacSessionLifecycleManager

    private class RecordingScheduler : CacPendingStopScheduler {
        override fun enqueue(chatId: String) = Unit
    }

    private class ManagerWorkerFactory(
        private val manager: CacSessionLifecycleManager,
    ) : WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker = CacSessionStopWorker(appContext, workerParameters, manager)
    }

    @BeforeEach
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database =
            Room
                .inMemoryDatabaseBuilder(context, EnclaveDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        dao = database.cacChatBindingDao()
        sessionPort = FakeCacSessionPort()
        settingsPort = FakeSettingsPort()
        settingsPort.seed(SettingsData(cacConfig = CacConfig(daemonUrl = DAEMON_URL)))
        manager = CacSessionLifecycleManager(sessionPort, dao, settingsPort, RecordingScheduler(), FakeLoggingPort())
    }

    @AfterEach
    fun tearDown() {
        database.close()
    }

    private suspend fun seedPendingBinding(daemonUrl: String = NORMALIZED_DAEMON_URL) {
        val binding =
            CacChatBinding(
                chatId = "chat-1",
                sessionId = "session-1",
                daemonUrl = daemonUrl,
                environment = "stratum",
                project = "enclave",
                status = CacSessionStatus.RUNNING,
                createdAtEpochMs = TEST_NOW,
                updatedAtEpochMs = TEST_NOW,
            )
        dao.upsert(binding.toEntity(pendingStop = true, stopRequestedAt = TEST_NOW))
        sessionPort.seedState(
            CacSessionState(
                sessionId = "session-1",
                status = CacSessionStatus.RUNNING,
                environment = "stratum",
                project = "enclave",
            ),
        )
    }

    private fun buildWorker(chatId: String?): CacSessionStopWorker {
        val input = if (chatId == null) workDataOf() else workDataOf(CacSessionStopWorker.KEY_CHAT_ID to chatId)
        return TestListenableWorkerBuilder<CacSessionStopWorker>(context)
            .setInputData(input)
            .setWorkerFactory(ManagerWorkerFactory(manager))
            .build()
    }

    @Test
    fun `doWork stops the session and clears the tombstone`() =
        runTest {
            seedPendingBinding()

            val result = buildWorker("chat-1").doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            assertEquals(listOf("stop:session-1"), sessionPort.calls)
            assertNull(dao.getByChatId("chat-1"))
        }

    @Test
    fun `doWork retries while the daemon is unreachable and keeps the tombstone`() =
        runTest {
            seedPendingBinding()
            sessionPort.stopFailure = CacRemoteException.Unreachable()

            val result = buildWorker("chat-1").doWork()

            assertEquals(ListenableWorker.Result.retry(), result)
            assertNotNull(dao.getByChatId("chat-1"))
            assertTrue(dao.getByChatId("chat-1")!!.pendingStop)
        }

    @Test
    fun `doWork fails without stopping when the daemon changed and keeps the tombstone`() =
        runTest {
            seedPendingBinding()
            settingsPort.seed(SettingsData(cacConfig = CacConfig(daemonUrl = "https://other.example.com")))

            val result = buildWorker("chat-1").doWork()

            assertEquals(ListenableWorker.Result.failure(), result)
            assertTrue(sessionPort.calls.isEmpty())
            assertTrue(dao.getByChatId("chat-1")!!.pendingStop)
        }

    @Test
    fun `doWork without a chat id fails`() =
        runTest {
            seedPendingBinding()

            val result = buildWorker(null).doWork()

            assertEquals(ListenableWorker.Result.failure(), result)
            assertNotNull(dao.getByChatId("chat-1"))
        }

    private companion object {
        const val TEST_NOW = 1_000L
        const val DAEMON_URL = "https://daemon.example.com"
        const val NORMALIZED_DAEMON_URL = "https://daemon.example.com/mcp"
    }
}
