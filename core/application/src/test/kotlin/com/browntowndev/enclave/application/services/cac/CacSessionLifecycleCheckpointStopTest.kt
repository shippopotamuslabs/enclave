package com.browntowndev.enclave.application.services.cac

import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeCacEffectiveEndpointPort
import com.browntowndev.enclave.core.testing.FakeCacPendingStopSchedulerPort
import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/** Checkpoint-stop lifecycle tests split from [CacSessionLifecycleServiceTest] (ENC-1492). */
@DisplayName("CacSessionLifecycleService checkpoint stop")
class CacSessionLifecycleCheckpointStopTest {
    private lateinit var store: FakeCacChatBindingStorePort
    private lateinit var sessionPort: FakeCacSessionPort
    private lateinit var endpointPort: FakeCacEffectiveEndpointPort
    private lateinit var scheduler: FakeCacPendingStopSchedulerPort

    @BeforeEach
    fun setup() {
        store = FakeCacChatBindingStorePort()
        sessionPort = FakeCacSessionPort()
        endpointPort = FakeCacEffectiveEndpointPort()
        scheduler = FakeCacPendingStopSchedulerPort()
        endpointPort.endpointUrl = NORMALIZED_DAEMON_URL
        endpointPort.endpointError = null
    }

    private val artifactScheduler = com.browntowndev.enclave.core.testing.FakeCacArtifactIngestSchedulerPort()
    private val messagePort = com.browntowndev.enclave.core.testing.FakeMessagePort()

    private fun newService(
        artifactPort: com.browntowndev.enclave.core.testing.FakeCacArtifactPort =
            com.browntowndev.enclave.core.testing.FakeCacArtifactPort(),
        itemPort: com.browntowndev.enclave.core.testing.FakeLibraryItemPort =
            com.browntowndev.enclave.core.testing.FakeLibraryItemPort(),
        telemetry: com.browntowndev.enclave.core.testing.FakeTelemetry =
            com.browntowndev.enclave.core.testing.FakeTelemetry(),
    ): CacSessionLifecycleService =
        CacSessionLifecycleService(
            sessionPort,
            store,
            endpointPort,
            scheduler,
            com.browntowndev.enclave.application.services.cac.CacSessionArtifactPull(
                scheduler = artifactScheduler,
                ingestArtifacts = testIngestArtifactsUseCase(messagePort, artifactPort, itemPort),
                messagePort = messagePort,
            ),
            LivingContractWriter(
                sessionPort,
                telemetry,
                object : com.browntowndev.enclave.domain.util.Clock {
                    override fun currentTimeMillis(): Long = TEST_NOW
                },
            ),
            10L,
            50L,
        ) { TEST_NOW }

    private suspend fun seedBinding(
        chatId: String = "chat-1",
        sessionId: String = "session-1",
        status: CacSessionStatus = CacSessionStatus.RUNNING,
        environment: String = "stratum",
        pendingStop: Boolean = false,
        daemonUrl: String = NORMALIZED_DAEMON_URL,
        livingDocumentEditContext: LivingDocumentEditContext? = null,
    ) {
        store.upsert(
            CacChatBinding(
                chatId = chatId,
                sessionId = sessionId,
                daemonUrl = daemonUrl,
                environment = environment,
                project = "enclave",
                status = status,
                createdAtEpochMs = TEST_NOW,
                updatedAtEpochMs = TEST_NOW,
                pendingStop = pendingStop,
                livingDocumentEditContext = livingDocumentEditContext,
            ),
        )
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
    fun `stop returns checkpoint metadata and records STOPPED on success`() =
        runTest {
            seedBinding()
            seedDaemonState()
            sessionPort.stopResult =
                com.browntowndev.enclave.domain.model.cac.CacCheckpointStopResult(
                    checkpointId = "chk-99",
                    expiresAt = "2027-02-01T00:00:00Z",
                )

            val result = newService().stop("chat-1")

            assertEquals("chk-99", result.checkpointId)
            assertEquals("2027-02-01T00:00:00Z", result.expiresAt)
            assertEquals(CacSessionStatus.STOPPED, store.stored("chat-1")!!.status)
        }

    @Test
    fun `stop leaves binding RUNNING and rethrows on DaemonError or Unreachable`() =
        runTest {
            seedBinding()
            seedDaemonState()
            sessionPort.stopFailure = CacRemoteException.DaemonError("checkpoint_capture_failed")

            var daemonThrown: CacRemoteException? = null
            try {
                newService().stop("chat-1")
            } catch (error: CacRemoteException) {
                daemonThrown = error
            }

            assertTrue(daemonThrown is CacRemoteException.DaemonError)
            assertEquals(CacSessionStatus.RUNNING, store.stored("chat-1")!!.status)
            assertEquals(false, store.stored("chat-1")!!.pendingStop)
            assertTrue(scheduler.enqueued.isEmpty())

            sessionPort.stopFailure = CacRemoteException.Unreachable()
            var unreachableThrown: CacRemoteException? = null
            try {
                newService().stop("chat-1")
            } catch (error: CacRemoteException) {
                unreachableThrown = error
            }

            assertTrue(unreachableThrown is CacRemoteException.Unreachable)
            assertEquals(CacSessionStatus.RUNNING, store.stored("chat-1")!!.status)
            assertEquals(false, store.stored("chat-1")!!.pendingStop)
            assertTrue(scheduler.enqueued.isEmpty())
        }

    @Test
    fun `completeAndStop returns checkpoint metadata and tombstones then rethrows DaemonError`() =
        runTest {
            seedBinding()
            seedDaemonState()
            sessionPort.stopResult =
                com.browntowndev.enclave.domain.model.cac.CacCheckpointStopResult(
                    checkpointId = "chk-complete",
                    expiresAt = "2027-02-01T00:00:00Z",
                )

            val result = newService().completeAndStop("chat-1", summary = "done")
            assertEquals("chk-complete", result.checkpointId)

            seedBinding(chatId = "chat-2", sessionId = "session-2")
            seedDaemonState(sessionId = "session-2")
            sessionPort.stopFailure = CacRemoteException.DaemonError("checkpoint_verification_failed")
            var thrown: CacRemoteException? = null
            try {
                newService().completeAndStop("chat-2", summary = "done")
            } catch (error: CacRemoteException) {
                thrown = error
            }

            // ENC-1492: the DaemonError still propagates, but the binding is
            // tombstoned first so CacSessionStopWorker retries the stop (and
            // its processPendingStop pulls artifacts + deletes the binding).
            assertTrue(thrown is CacRemoteException.DaemonError)
            val stored = store.stored("chat-2")!!
            assertEquals(CacSessionStatus.DONE, stored.status)
            assertTrue(stored.pendingStop)
            assertEquals(listOf("chat-2"), scheduler.enqueued)
        }

    @Test
    fun `failAndStop tombstones then rethrows DaemonError and keeps FAILED`() =
        runTest {
            seedBinding()
            seedDaemonState()
            sessionPort.stopFailure = CacRemoteException.DaemonError("checkpoint_capture_failed")

            var thrown: CacRemoteException? = null
            try {
                newService().failAndStop("chat-1", error = "boom")
            } catch (error: CacRemoteException) {
                thrown = error
            }

            assertTrue(thrown is CacRemoteException.DaemonError)
            val stored = store.stored("chat-1")!!
            assertEquals(CacSessionStatus.FAILED, stored.status)
            assertTrue(stored.pendingStop)
            assertEquals(listOf("chat-1"), scheduler.enqueued)
            assertFalse(artifactScheduler.enqueued.contains(Triple("session-1", "chat-1", null)))
        }

    private companion object {
        const val TEST_NOW = 1_000L
        const val NORMALIZED_DAEMON_URL = "https://daemon.example.com/mcp"
    }
}
