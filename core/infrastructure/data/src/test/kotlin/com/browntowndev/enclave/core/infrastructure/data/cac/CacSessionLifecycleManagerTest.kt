package com.browntowndev.enclave.core.infrastructure.data.cac

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.infrastructure.data.local.CacChatBindingDao
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacReattachOutcome
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.settings.CacConfig
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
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
@DisplayName("CacSessionLifecycleManager")
class CacSessionLifecycleManagerTest {
    private lateinit var database: EnclaveDatabase
    private lateinit var dao: CacChatBindingDao
    private lateinit var sessionPort: FakeCacSessionPort
    private lateinit var settingsPort: FakeSettingsPort
    private lateinit var scheduler: RecordingScheduler

    private class RecordingScheduler : CacPendingStopScheduler {
        val enqueued = mutableListOf<String>()

        override fun enqueue(chatId: String) {
            enqueued += chatId
        }
    }

    @BeforeEach
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        database =
            Room
                .inMemoryDatabaseBuilder(context, EnclaveDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        dao = database.cacChatBindingDao()
        sessionPort = FakeCacSessionPort()
        settingsPort = FakeSettingsPort()
        scheduler = RecordingScheduler()
        seedSettings(DAEMON_URL)
    }

    @AfterEach
    fun tearDown() {
        database.close()
    }

    private fun newManager(
        pollIntervalMs: Long = 10L,
        pollTimeoutMs: Long = 50L,
    ): CacSessionLifecycleManager =
        CacSessionLifecycleManager(
            sessionPort,
            dao,
            settingsPort,
            scheduler,
            FakeLoggingPort(),
            pollIntervalMs,
            pollTimeoutMs,
        ) { TEST_NOW }

    private fun seedSettings(url: String) {
        settingsPort.seed(SettingsData(cacConfig = CacConfig(daemonUrl = url)))
    }

    private suspend fun seedBinding(
        chatId: String = "chat-1",
        sessionId: String = "session-1",
        status: CacSessionStatus = CacSessionStatus.RUNNING,
        environment: String = "stratum",
        pendingStop: Boolean = false,
    ) {
        val binding =
            CacChatBinding(
                chatId = chatId,
                sessionId = sessionId,
                daemonUrl = NORMALIZED_DAEMON_URL,
                environment = environment,
                project = "enclave",
                status = status,
                createdAtEpochMs = TEST_NOW,
                updatedAtEpochMs = TEST_NOW,
            )
        dao.upsert(binding.toEntity(pendingStop = pendingStop, stopRequestedAt = if (pendingStop) TEST_NOW else null))
    }

    private fun seedDaemonState(
        sessionId: String = "session-1",
        status: CacSessionStatus = CacSessionStatus.RUNNING,
        environment: String = "stratum",
    ) {
        sessionPort.seedState(
            CacSessionState(
                sessionId = sessionId,
                status = status,
                environment = environment,
                project = "enclave",
            ),
        )
    }

    @Test
    fun `createAndBind persists the binding and polls provisioning to running`() =
        runTest {
            sessionPort.createStatus = CacSessionStatus.PROVISIONING
            sessionPort.provisioningGetStateResponses = 2

            val binding = newManager().createAndBind("chat-1", environment = "stratum", project = "enclave")

            assertEquals(CacSessionStatus.RUNNING, binding.status)
            assertEquals(NORMALIZED_DAEMON_URL, binding.daemonUrl)
            val stored = dao.getByChatId("chat-1")!!
            assertEquals(binding.sessionId, stored.sessionId)
            assertEquals("RUNNING", stored.status)
            assertEquals(
                listOf("createSession", "getState:fake-session-1", "getState:fake-session-1", "getState:fake-session-1"),
                sessionPort.calls,
            )
        }

    @Test
    fun `createAndBind leaves the binding provisioning when the poll budget runs out`() =
        runTest {
            sessionPort.createStatus = CacSessionStatus.PROVISIONING
            sessionPort.provisioningGetStateResponses = 100

            val binding = newManager().createAndBind("chat-1", environment = null, project = null)

            assertEquals(CacSessionStatus.PROVISIONING, binding.status)
            assertEquals("PROVISIONING", dao.getByChatId("chat-1")!!.status)
        }

    @Test
    fun `createAndBind without a configured daemon throws NotConfigured and persists nothing`() =
        runTest {
            seedSettings("")

            var thrown: CacRemoteException? = null
            try {
                newManager().createAndBind("chat-1", environment = null, project = null)
            } catch (error: CacRemoteException) {
                thrown = error
            }

            assertEquals(CacRemoteException.NotConfigured, thrown)
            assertNull(dao.getByChatId("chat-1"))
            assertTrue(sessionPort.calls.isEmpty())
        }

    @Test
    fun `createAndBind with an http daemon URL throws InvalidUrl`() =
        runTest {
            seedSettings("http://daemon.example.com:8734")

            var thrown: CacRemoteException? = null
            try {
                newManager().createAndBind("chat-1", environment = null, project = null)
            } catch (error: CacRemoteException) {
                thrown = error
            }

            assertEquals(CacRemoteException.InvalidUrl, thrown)
            assertNull(dao.getByChatId("chat-1"))
        }

    @Test
    fun `reattach without a binding returns NoBinding`() =
        runTest {
            assertEquals(CacReattachOutcome.NoBinding, newManager().reattach("chat-unknown"))
        }

    @Test
    fun `reattach active restores folded state and refreshes the binding`() =
        runTest {
            seedBinding(environment = "default")
            seedDaemonState(environment = "stratum")

            val outcome = newManager().reattach("chat-1")

            val active = outcome as CacReattachOutcome.Active
            assertEquals("stratum", active.state.environment)
            assertEquals("stratum", active.binding.environment)
            assertEquals("stratum", dao.getByChatId("chat-1")!!.environment)
        }

    @Test
    fun `reattach provisioning returns Provisioning`() =
        runTest {
            seedBinding()
            seedDaemonState(status = CacSessionStatus.PROVISIONING)

            val outcome = newManager().reattach("chat-1")

            assertTrue(outcome is CacReattachOutcome.Provisioning)
        }

    @Test
    fun `reattach terminal session returns Ended with state`() =
        runTest {
            seedBinding()
            seedDaemonState(status = CacSessionStatus.DONE)

            val outcome = newManager().reattach("chat-1")

            val ended = outcome as CacReattachOutcome.Ended
            assertEquals(CacSessionStatus.DONE, ended.state!!.status)
            assertEquals("DONE", dao.getByChatId("chat-1")!!.status)
        }

    @Test
    fun `reattach gone session returns Ended without state and marks stopped`() =
        runTest {
            seedBinding()

            val outcome = newManager().reattach("chat-1")

            val ended = outcome as CacReattachOutcome.Ended
            assertNull(ended.state)
            assertEquals(CacSessionStatus.STOPPED, ended.binding.status)
            assertEquals("STOPPED", dao.getByChatId("chat-1")!!.status)
        }

    @Test
    fun `reattach against a different daemon returns DaemonMismatch and makes no calls`() =
        runTest {
            seedBinding()
            seedDaemonState()
            seedSettings("https://other.example.com")

            val outcome = newManager().reattach("chat-1")

            assertTrue(outcome is CacReattachOutcome.DaemonMismatch)
            assertTrue(sessionPort.calls.isEmpty())
        }

    @Test
    fun `completeAndStop records complete before stop`() =
        runTest {
            seedBinding()
            seedDaemonState()

            newManager().completeAndStop("chat-1", summary = "done")

            assertEquals(listOf("complete:session-1", "stop:session-1"), sessionPort.calls)
            assertEquals("STOPPED", dao.getByChatId("chat-1")!!.status)
        }

    @Test
    fun `completeAndStop rethrows when complete is unreachable and tombstones`() =
        runTest {
            seedBinding()
            seedDaemonState()
            sessionPort.completeFailure = CacRemoteException.Unreachable()

            var thrown: CacRemoteException? = null
            try {
                newManager().completeAndStop("chat-1", summary = null)
            } catch (error: CacRemoteException) {
                thrown = error
            }

            assertTrue(thrown is CacRemoteException.Unreachable)
            val stored = dao.getByChatId("chat-1")!!
            assertTrue(stored.pendingStop)
            assertEquals("RUNNING", stored.status)
            assertEquals(listOf("chat-1"), scheduler.enqueued)
        }

    @Test
    fun `completeAndStop tombstones when stop is unreachable but keeps DONE`() =
        runTest {
            seedBinding()
            seedDaemonState()
            sessionPort.stopFailure = CacRemoteException.Unreachable()

            newManager().completeAndStop("chat-1", summary = null)

            val stored = dao.getByChatId("chat-1")!!
            assertEquals("DONE", stored.status)
            assertTrue(stored.pendingStop)
            assertEquals(listOf("chat-1"), scheduler.enqueued)
        }

    @Test
    fun `stop against a different daemon tombstones without calling stop`() =
        runTest {
            seedBinding()
            seedDaemonState()
            seedSettings("https://other.example.com")

            newManager().stop("chat-1")

            assertTrue(sessionPort.calls.isEmpty())
            assertTrue(dao.getByChatId("chat-1")!!.pendingStop)
            assertEquals(listOf("chat-1"), scheduler.enqueued)
        }

    @Test
    fun `onChatDeleted stops the session and removes the binding`() =
        runTest {
            seedBinding()
            seedDaemonState()

            newManager().onChatDeleted("chat-1")

            assertEquals(listOf("stop:session-1"), sessionPort.calls)
            assertNull(dao.getByChatId("chat-1"))
        }

    @Test
    fun `onChatDeleted with unreachable daemon leaves a tombstone and enqueues retry`() =
        runTest {
            seedBinding()
            seedDaemonState()
            sessionPort.stopFailure = CacRemoteException.Unreachable()

            newManager().onChatDeleted("chat-1")

            val stored = dao.getByChatId("chat-1")!!
            assertTrue(stored.pendingStop)
            assertEquals(TEST_NOW, stored.stopRequestedAt)
            assertEquals(listOf("chat-1"), scheduler.enqueued)
        }

    @Test
    fun `onChatDeleted with gone session removes the binding`() =
        runTest {
            seedBinding()

            newManager().onChatDeleted("chat-1")

            assertNull(dao.getByChatId("chat-1"))
        }

    @Test
    fun `stopAllBoundSessions tombstones every binding`() =
        runTest {
            seedBinding(chatId = "chat-1", sessionId = "session-1")
            seedBinding(chatId = "chat-2", sessionId = "session-2")

            newManager().stopAllBoundSessions()

            assertEquals(setOf("chat-1", "chat-2"), dao.getPendingStops().map { it.chatId }.toSet())
            assertEquals(setOf("chat-1", "chat-2"), scheduler.enqueued.toSet())
        }

    @Test
    fun `processPendingStop clears the binding after a successful stop`() =
        runTest {
            seedBinding(pendingStop = true)
            seedDaemonState()

            val outcome = newManager().processPendingStop("chat-1")

            assertEquals(CacPendingStopOutcome.Cleared, outcome)
            assertNull(dao.getByChatId("chat-1"))
        }

    @Test
    fun `processPendingStop retries while the daemon is unreachable`() =
        runTest {
            seedBinding(pendingStop = true)
            seedDaemonState()
            sessionPort.stopFailure = CacRemoteException.Unreachable()

            val outcome = newManager().processPendingStop("chat-1")

            assertEquals(CacPendingStopOutcome.Retry, outcome)
            assertTrue(dao.getByChatId("chat-1")!!.pendingStop)
        }

    @Test
    fun `processPendingStop reports Mismatch against a different daemon`() =
        runTest {
            seedBinding(pendingStop = true)
            seedDaemonState()
            seedSettings("https://other.example.com")

            val outcome = newManager().processPendingStop("chat-1")

            assertEquals(CacPendingStopOutcome.Mismatch, outcome)
            assertTrue(sessionPort.calls.isEmpty())
            assertTrue(dao.getByChatId("chat-1")!!.pendingStop)
        }

    private companion object {
        const val TEST_NOW = 1_000L
        const val DAEMON_URL = "https://daemon.example.com"
        const val NORMALIZED_DAEMON_URL = "https://daemon.example.com/mcp"
    }
}
