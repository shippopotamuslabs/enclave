package com.browntowndev.enclave.application.services.cac

import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeCacEffectiveEndpointPort
import com.browntowndev.enclave.core.testing.FakeCacPendingStopSchedulerPort
import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.core.testing.FakeLibraryItemPort
import com.browntowndev.enclave.core.testing.seed
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacPendingStopOutcome
import com.browntowndev.enclave.domain.model.cac.CacReattachOutcome
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryProvenance
import com.browntowndev.enclave.domain.model.library.LibrarySegment
import com.browntowndev.enclave.domain.model.library.LibrarySourceKind
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("CacSessionLifecycleService")
class CacSessionLifecycleServiceTest {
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
        seedEndpointUrl(NORMALIZED_DAEMON_URL)
    }

    private val artifactScheduler = com.browntowndev.enclave.core.testing.FakeCacArtifactIngestSchedulerPort()
    private val messagePort = com.browntowndev.enclave.core.testing.FakeMessagePort()

    private fun newService(
        pollIntervalMs: Long = 10L,
        pollTimeoutMs: Long = 50L,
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
            pollIntervalMs,
            pollTimeoutMs,
        ) { TEST_NOW }

    private fun attachedDocument(
        id: String,
        chatId: String,
    ): LibraryItem =
        LibraryItem(
            id = id,
            title = "Living Budget",
            mimeType = "text/html",
            segment = LibrarySegment.DOCUMENTS,
            createdAt = 100L,
            modifiedAt = 100L,
            lastOpenedAt = 9L,
            provenance = LibraryProvenance(sourceKind = LibrarySourceKind.CAC, chatId = ChatId(chatId)),
            stateSchemaJson = """{"version":1,"keys":{}}""",
        )

    /** Points the effective-endpoint fake at [url] (already in pinned, normalized form). */
    private fun seedEndpointUrl(url: String?) {
        endpointPort.endpointUrl = url
        endpointPort.endpointError = null
    }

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
    fun `createAndBind persists the binding and polls provisioning to running`() =
        runTest {
            sessionPort.createStatus = CacSessionStatus.PROVISIONING
            sessionPort.provisioningGetStateResponses = 2

            val binding = newService().createAndBind("chat-1", environment = "stratum", project = "enclave")

            assertEquals(CacSessionStatus.RUNNING, binding.status)
            assertEquals(NORMALIZED_DAEMON_URL, binding.daemonUrl)
            assertEquals("/workspace", binding.workdir)
            val stored = store.stored("chat-1")!!
            assertEquals(binding.sessionId, stored.sessionId)
            assertEquals(CacSessionStatus.RUNNING, stored.status)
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

            val binding = newService().createAndBind("chat-1", environment = null, project = null)

            assertEquals(CacSessionStatus.PROVISIONING, binding.status)
            assertEquals(CacSessionStatus.PROVISIONING, store.stored("chat-1")!!.status)
        }

    @Test
    fun `createAndBind without a configured daemon throws NotConfigured and persists nothing`() =
        runTest {
            seedEndpointUrl(null)

            var thrown: CacRemoteException? = null
            try {
                newService().createAndBind("chat-1", environment = null, project = null)
            } catch (error: CacRemoteException) {
                thrown = error
            }

            assertEquals(CacRemoteException.NotConfigured, thrown)
            assertNull(store.stored("chat-1"))
            assertTrue(sessionPort.calls.isEmpty())
        }

    @Test
    fun `createAndBind with an http daemon URL throws InvalidUrl`() =
        runTest {
            endpointPort.endpointError = CacRemoteException.InvalidUrl

            var thrown: CacRemoteException? = null
            try {
                newService().createAndBind("chat-1", environment = null, project = null)
            } catch (error: CacRemoteException) {
                thrown = error
            }

            assertEquals(CacRemoteException.InvalidUrl, thrown)
            assertNull(store.stored("chat-1"))
        }

    @Test
    fun `reattach without a binding returns NoBinding`() =
        runTest {
            assertEquals(CacReattachOutcome.NoBinding, newService().reattach("chat-unknown"))
        }

    @Test
    fun `reattach active restores folded state and refreshes the binding`() =
        runTest {
            seedBinding(environment = "default")
            seedDaemonState(environment = "stratum")

            val outcome = newService().reattach("chat-1")

            val active = outcome as CacReattachOutcome.Active
            assertEquals("stratum", active.state.environment)
            assertEquals("stratum", active.binding.environment)
            assertEquals("stratum", store.stored("chat-1")!!.environment)
        }

    @Test
    fun `reattach provisioning returns Provisioning`() =
        runTest {
            seedBinding()
            seedDaemonState(status = CacSessionStatus.PROVISIONING)

            val outcome = newService().reattach("chat-1")

            assertTrue(outcome is CacReattachOutcome.Provisioning)
        }

    @Test
    fun `reattach terminal session returns Ended with state`() =
        runTest {
            seedBinding()
            seedDaemonState(status = CacSessionStatus.DONE)

            val outcome = newService().reattach("chat-1")

            val ended = outcome as CacReattachOutcome.Ended
            assertEquals(CacSessionStatus.DONE, ended.state!!.status)
            assertEquals(CacSessionStatus.DONE, store.stored("chat-1")!!.status)
        }

    @Test
    fun `reattach gone session returns Ended without state and marks stopped`() =
        runTest {
            seedBinding()

            val outcome = newService().reattach("chat-1")

            val ended = outcome as CacReattachOutcome.Ended
            assertNull(ended.state)
            assertEquals(CacSessionStatus.STOPPED, ended.binding.status)
            assertEquals(CacSessionStatus.STOPPED, store.stored("chat-1")!!.status)
        }

    @Test
    fun `reattach against a different endpoint clears the stale binding and makes no calls`() =
        runTest {
            seedBinding()
            seedDaemonState()
            seedEndpointUrl("https://other.example.com/mcp")

            val outcome = newService().reattach("chat-1")

            assertEquals(CacReattachOutcome.NoBinding, outcome)
            assertTrue(sessionPort.calls.isEmpty())
            assertNull(store.stored("chat-1"))
        }

    @Test
    fun `completeAndStop records complete before stop and enqueues artifact ingest`() =
        runTest {
            seedBinding()
            seedDaemonState()

            newService().completeAndStop("chat-1", summary = "done")

            assertEquals(listOf("complete:session-1", "stop:session-1"), sessionPort.calls)
            assertEquals(listOf(Triple("session-1", "chat-1", null)), artifactScheduler.enqueued)
            assertEquals(CacSessionStatus.STOPPED, store.stored("chat-1")!!.status)
        }

    @Test
    fun `completeAndStop rethrows when complete is unreachable and tombstones`() =
        runTest {
            seedBinding()
            seedDaemonState()
            sessionPort.completeFailure = CacRemoteException.Unreachable()

            var thrown: CacRemoteException? = null
            try {
                newService().completeAndStop("chat-1", summary = null)
            } catch (error: CacRemoteException) {
                thrown = error
            }

            assertTrue(thrown is CacRemoteException.Unreachable)
            val stored = store.stored("chat-1")!!
            assertTrue(stored.pendingStop)
            assertEquals(CacSessionStatus.RUNNING, stored.status)
            assertEquals(listOf("chat-1"), scheduler.enqueued)
        }

    @Test
    fun `completeAndStop tombstones when stop is unreachable but keeps DONE`() =
        runTest {
            seedBinding()
            seedDaemonState()
            sessionPort.stopFailure = CacRemoteException.Unreachable()

            newService().completeAndStop("chat-1", summary = null)

            val stored = store.stored("chat-1")!!
            assertEquals(CacSessionStatus.DONE, stored.status)
            assertTrue(stored.pendingStop)
            assertEquals(listOf("chat-1"), scheduler.enqueued)
        }

    @Test
    fun `stop against a different endpoint clears the stale binding without calling stop`() =
        runTest {
            seedBinding()
            seedDaemonState()
            seedEndpointUrl("https://other.example.com/mcp")

            newService().stop("chat-1")

            assertTrue(sessionPort.calls.isEmpty())
            assertNull(store.stored("chat-1"))
            assertTrue(scheduler.enqueued.isEmpty())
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
    fun `completeAndStop returns checkpoint metadata and rethrows DaemonError without tombstoning`() =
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

            assertTrue(thrown is CacRemoteException.DaemonError)
            assertEquals(false, store.stored("chat-2")!!.pendingStop)
            assertTrue(scheduler.enqueued.isEmpty())
        }

    @Test
    fun `onChatDeleted stops the session and removes the binding`() =
        runTest {
            seedBinding()
            seedDaemonState()

            newService().onChatDeleted("chat-1")

            assertEquals(listOf("stop:session-1"), sessionPort.calls)
            assertNull(store.stored("chat-1"))
        }

    @Test
    fun `onChatDeleted with unreachable daemon leaves a tombstone and enqueues retry`() =
        runTest {
            seedBinding()
            seedDaemonState()
            sessionPort.stopFailure = CacRemoteException.Unreachable()

            newService().onChatDeleted("chat-1")

            val stored = store.stored("chat-1")!!
            assertTrue(stored.pendingStop)
            assertEquals(listOf("chat-1"), scheduler.enqueued)
        }

    @Test
    fun `onChatDeleted with gone session removes the binding`() =
        runTest {
            seedBinding()

            newService().onChatDeleted("chat-1")

            assertNull(store.stored("chat-1"))
        }

    @Test
    fun `stopAllBoundSessions tombstones every binding`() =
        runTest {
            seedBinding(chatId = "chat-1", sessionId = "session-1")
            seedBinding(chatId = "chat-2", sessionId = "session-2")

            newService().stopAllBoundSessions()

            assertEquals(setOf("chat-1", "chat-2"), store.pendingStopChatIds.toSet())
            assertEquals(setOf("chat-1", "chat-2"), scheduler.enqueued.toSet())
        }

    @Test
    fun `processPendingStop clears the binding after a successful stop`() =
        runTest {
            seedBinding(pendingStop = true)
            seedDaemonState()

            val outcome = newService().processPendingStop("chat-1")

            assertEquals(CacPendingStopOutcome.Cleared, outcome)
            assertNull(store.stored("chat-1"))
        }

    @Test
    fun `processPendingStop retries while the daemon is unreachable`() =
        runTest {
            seedBinding(pendingStop = true)
            seedDaemonState()
            sessionPort.stopFailure = CacRemoteException.Unreachable()

            val outcome = newService().processPendingStop("chat-1")

            assertEquals(CacPendingStopOutcome.Retry, outcome)
            assertTrue(store.stored("chat-1")!!.pendingStop)
        }

    @Test
    fun `processPendingStop clears a binding pinned to a previous endpoint`() =
        runTest {
            seedBinding(pendingStop = true)
            seedDaemonState()
            seedEndpointUrl("https://other.example.com/mcp")

            val outcome = newService().processPendingStop("chat-1")

            assertEquals(CacPendingStopOutcome.Cleared, outcome)
            assertTrue(sessionPort.calls.isEmpty())
            assertNull(store.stored("chat-1"))
        }

    @Test
    fun `upgrade from a legacy daemon url clears the pinned binding locally`() =
        runTest {
            seedEndpointUrl(GATEWAY_URL)
            seedBinding(daemonUrl = NORMALIZED_DAEMON_URL)
            seedDaemonState()

            val outcome = newService().reattach("chat-1")

            assertEquals(CacReattachOutcome.NoBinding, outcome)
            assertTrue(sessionPort.calls.isEmpty())
            assertNull(store.stored("chat-1"))
        }

    @Test
    fun `createAndBind via the gateway pins the gateway url and polls to running`() =
        runTest {
            seedEndpointUrl(GATEWAY_URL)
            sessionPort.createStatus = CacSessionStatus.PROVISIONING
            sessionPort.provisioningGetStateResponses = 1

            val binding = newService().createAndBind("chat-1", environment = "stratum", project = "enclave")

            assertEquals(CacSessionStatus.RUNNING, binding.status)
            assertEquals(GATEWAY_URL, binding.daemonUrl)
            assertEquals(GATEWAY_URL, store.stored("chat-1")!!.daemonUrl)
        }

    @Test
    fun `reattach via the gateway restores folded state`() =
        runTest {
            seedEndpointUrl(GATEWAY_URL)
            seedBinding(daemonUrl = GATEWAY_URL)
            seedDaemonState()

            val outcome = newService().reattach("chat-1")

            assertTrue(outcome is CacReattachOutcome.Active)
            assertEquals(GATEWAY_URL, store.stored("chat-1")!!.daemonUrl)
        }

    @Test
    fun `stop via the gateway stops the session without tombstoning`() =
        runTest {
            seedEndpointUrl(GATEWAY_URL)
            seedBinding(daemonUrl = GATEWAY_URL)
            seedDaemonState()

            newService().stop("chat-1")

            assertEquals(listOf("stop:session-1"), sessionPort.calls)
            assertEquals(CacSessionStatus.STOPPED, store.stored("chat-1")!!.status)
            assertTrue(scheduler.enqueued.isEmpty())
        }

    @Test
    fun `onChatDeleted via the gateway stops the session and removes the binding`() =
        runTest {
            seedEndpointUrl(GATEWAY_URL)
            seedBinding(daemonUrl = GATEWAY_URL)
            seedDaemonState()

            newService().onChatDeleted("chat-1")

            assertEquals(listOf("stop:session-1"), sessionPort.calls)
            assertNull(store.stored("chat-1"))
        }

    @Test
    fun `processPendingStop via the gateway clears the binding`() =
        runTest {
            seedEndpointUrl(GATEWAY_URL)
            seedBinding(pendingStop = true, daemonUrl = GATEWAY_URL)
            seedDaemonState()

            val outcome = newService().processPendingStop("chat-1")

            assertEquals(CacPendingStopOutcome.Cleared, outcome)
            assertNull(store.stored("chat-1"))
        }

    @Test
    fun `provisioning poll does not resurrect a binding stopped mid-poll`() =
        runTest {
            sessionPort.createStatus = CacSessionStatus.PROVISIONING
            sessionPort.provisioningGetStateResponses = 100

            val deferred = async { newService().createAndBind("chat-1", environment = null, project = null) }
            runCurrent()
            val provisioning = store.stored("chat-1")!!
            assertEquals(CacSessionStatus.PROVISIONING, provisioning.status)

            store.upsert(provisioning.copy(status = CacSessionStatus.STOPPED))
            advanceTimeBy(10L)
            runCurrent()

            assertEquals(CacSessionStatus.STOPPED, deferred.await().status)
            assertEquals(CacSessionStatus.STOPPED, store.stored("chat-1")!!.status)
        }

    @Test
    fun `refreshBindingFromDaemonState writes and returns the refreshed binding`() =
        runTest {
            seedBinding(status = CacSessionStatus.PROVISIONING)
            val state =
                CacSessionState(
                    sessionId = "session-1",
                    status = CacSessionStatus.RUNNING,
                    environment = "other-env",
                    project = "enclave",
                )

            val refreshed = newService().refreshBindingFromDaemonState("chat-1", state)

            assertEquals(CacSessionStatus.RUNNING, refreshed!!.status)
            assertEquals("other-env", refreshed.environment)
            assertEquals(TEST_NOW, refreshed.updatedAtEpochMs)
            assertEquals(refreshed, store.stored("chat-1"))
        }

    @Test
    fun `recordBindingStatusIfWritable writes the recorded status`() =
        runTest {
            seedBinding()

            val recorded = newService().recordBindingStatusIfWritable("chat-1", CacSessionStatus.FAILED)

            assertEquals(CacSessionStatus.FAILED, recorded!!.status)
            assertEquals(TEST_NOW, recorded.updatedAtEpochMs)
            assertEquals(CacSessionStatus.FAILED, store.stored("chat-1")!!.status)
        }

    @Test
    fun `binding write-back returns null and writes nothing for a pendingStop binding`() =
        runTest {
            seedBinding(pendingStop = true)
            val service = newService()
            val state =
                CacSessionState(
                    sessionId = "session-1",
                    status = CacSessionStatus.RUNNING,
                    environment = "stratum",
                    project = "enclave",
                )

            assertNull(service.refreshBindingFromDaemonState("chat-1", state))
            assertNull(service.recordBindingStatusIfWritable("chat-1", CacSessionStatus.FAILED))

            val stored = store.stored("chat-1")!!
            assertEquals(CacSessionStatus.RUNNING, stored.status)
            assertTrue(stored.pendingStop)
            assertEquals(TEST_NOW, stored.updatedAtEpochMs)
        }

    @Test
    fun `binding write-back returns null and writes nothing for a terminal binding`() =
        runTest {
            seedBinding(status = CacSessionStatus.DONE)
            val service = newService()
            val state =
                CacSessionState(
                    sessionId = "session-1",
                    status = CacSessionStatus.RUNNING,
                    environment = "stratum",
                    project = "enclave",
                )

            assertNull(service.refreshBindingFromDaemonState("chat-1", state))
            assertNull(service.recordBindingStatusIfWritable("chat-1", CacSessionStatus.STOPPED))
            assertNull(service.refreshBindingFromDaemonState("missing-chat", state))

            val stored = store.stored("chat-1")!!
            assertEquals(CacSessionStatus.DONE, stored.status)
            assertEquals(TEST_NOW, stored.updatedAtEpochMs)
        }

    private companion object {
        const val TEST_NOW = 1_000L
        const val NORMALIZED_DAEMON_URL = "https://daemon.example.com/mcp"
        const val GATEWAY_URL = "https://us-central1-test-project.cloudfunctions.net/cacGateway"
    }
    @Test
    fun `createAndBind writes the living document contract into the session`() =
        runTest {
            val binding = newService().createAndBind("chat-1", environment = null, project = null)

            val written =
                sessionPort.readFile(
                    binding.sessionId,
                    com.browntowndev.enclave.domain.model.cac.LivingDocumentContract.CONTRACT_PATH,
                )
            assertTrue(written.contains("window.CACBridge.getState()"))
            assertTrue(written.contains("outbox/outbox-manifest.json"))
            // Brand-new document (ENC-1480 acceptance 3): the base contract
            // is byte-identical, with no replaces section.
            assertEquals(
                com.browntowndev.enclave.domain.model.cac.LivingDocumentContract.CONTRACT_TEXT,
                written,
            )
            assertNull(store.stored("chat-1")!!.livingDocumentEditContext)
        }

    @Test
    fun `createAndBind appends living document session context when provided`() =
        runTest {
            val context =
                com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext(
                    replacesItemId = "item-9",
                    currentStateJson = "{\"done\":true}",
                    schemaJson = null,
                )
            val binding =
                newService().createAndBind(
                    "chat-1",
                    environment = null,
                    project = null,
                    livingDocumentContext = context,
                )

            val written =
                sessionPort.readFile(
                    binding.sessionId,
                    com.browntowndev.enclave.domain.model.cac.LivingDocumentContract.CONTRACT_PATH,
                )
            assertTrue(written.contains("replaces_item_id: item-9"))
            assertTrue(written.contains("{\"done\":true}"))
        }

    @Test
    fun `createAndBind still binds when the contract write fails`() =
        runTest {
            // ENC-1466: every error-type branch emits one bounded telemetry warning.
            val cases =
                listOf(
                    com.browntowndev.enclave.domain.model.cac.CacRemoteException.TransportIo() to
                        com.browntowndev.enclave.domain.model.telemetry.OperationErrorType.NETWORK_OFFLINE,
                    com.browntowndev.enclave.domain.model.cac.CacRemoteException.Unreachable() to
                        com.browntowndev.enclave.domain.model.telemetry.OperationErrorType.NETWORK_OFFLINE,
                    com.browntowndev.enclave.domain.model.cac.CacRemoteException.Unauthorized to
                        com.browntowndev.enclave.domain.model.telemetry.OperationErrorType.AUTH_UNAUTHENTICATED,
                    com.browntowndev.enclave.domain.model.cac.CacRemoteException.DaemonError("boom") to
                        com.browntowndev.enclave.domain.model.telemetry.OperationErrorType.HTTP_5XX,
                    com.browntowndev.enclave.domain.model.cac.CacRemoteException.SessionGone("session-1") to
                        com.browntowndev.enclave.domain.model.telemetry.OperationErrorType.RESOURCE_NOT_FOUND,
                    com.browntowndev.enclave.domain.model.cac.CacRemoteException.InvalidUrl to
                        com.browntowndev.enclave.domain.model.telemetry.OperationErrorType.VALIDATION_FAILED,
                    com.browntowndev.enclave.domain.model.cac.CacRemoteException.NotMcpEndpoint to
                        com.browntowndev.enclave.domain.model.telemetry.OperationErrorType.VALIDATION_FAILED,
                    com.browntowndev.enclave.domain.model.cac.CacRemoteException.NotConfigured to
                        com.browntowndev.enclave.domain.model.telemetry.OperationErrorType.RESOURCE_NOT_FOUND,
                    IllegalStateException("unexpected") to
                        com.browntowndev.enclave.domain.model.telemetry.OperationErrorType.UNKNOWN,
                )
            cases.forEach { (failure, expected) ->
                sessionPort.writeFileFailure = failure
                val telemetry = com.browntowndev.enclave.core.testing.FakeTelemetry()

                val binding =
                    newService(telemetry = telemetry).createAndBind("chat-1", environment = null, project = null)

                assertEquals(binding.sessionId, store.stored("chat-1")!!.sessionId)
                val outcomes = telemetry.emittedOperationOutcomes
                assertEquals(1, outcomes.size, "$failure -> $outcomes")
                assertEquals("cac.contract.write", outcomes.single().operationName.value)
                assertEquals(expected, outcomes.single().errorType, failure.toString())
            }
        }

    @Test
    fun `createAndBind carries daemon outbox placement on running and provisioning paths`() =
        runTest {
            sessionPort.createOutboxDir = "outbox"
            sessionPort.createOutboxGuidance = "Leave finished deliverables in outbox/."

            val running = newService().createAndBind("chat-1", environment = null, project = null)
            assertEquals("outbox", running.outboxDir)
            assertEquals("Leave finished deliverables in outbox/.", running.outboxGuidance)
            assertEquals("outbox", store.stored("chat-1")!!.outboxDir)

            sessionPort.createStatus = CacSessionStatus.PROVISIONING
            sessionPort.provisioningGetStateResponses = 1
            sessionPort.settledStatus = CacSessionStatus.RUNNING

            val provisioned = newService().createAndBind("chat-2", environment = null, project = null)

            assertEquals(CacSessionStatus.RUNNING, provisioned.status)
            assertEquals("outbox", provisioned.outboxDir)
            assertEquals("Leave finished deliverables in outbox/.", provisioned.outboxGuidance)
            assertEquals("outbox", store.stored("chat-2")!!.outboxDir)
        }

    @Test
    fun `contract write cancellation propagates`() =
        runTest {
            sessionPort.writeFileFailure = kotlinx.coroutines.CancellationException("cancelled")

            assertThrows(kotlinx.coroutines.CancellationException::class.java) {
                kotlinx.coroutines.runBlocking {
                    newService().createAndBind("chat-1", environment = null, project = null)
                }
            }
        }

    @Test
    fun `contract write is skipped while still provisioning after poll timeout`() =
        runTest {
            sessionPort.createStatus = CacSessionStatus.PROVISIONING
            sessionPort.provisioningGetStateResponses = 100

            val binding =
                newService(pollTimeoutMs = 1L).createAndBind("chat-1", environment = null, project = null)

            assertEquals(CacSessionStatus.PROVISIONING, binding.status)
            assertTrue(sessionPort.toolCalls.none { it.startsWith("writeFile:") })
        }

    @Test
    fun `provisioning completion heal writes the edit context persisted on the binding`() =
        runTest {
            sessionPort.createStatus = CacSessionStatus.PROVISIONING
            sessionPort.provisioningGetStateResponses = 100
            val context =
                com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext(
                    replacesItemId = "item-9",
                    currentStateJson = """{"done":true}""",
                    schemaJson = """{"version":1,"keys":{}}""",
                    title = "Living Budget",
                )
            val service = newService(pollTimeoutMs = 1L)

            val binding =
                service.createAndBind(
                    "chat-1",
                    environment = null,
                    project = null,
                    livingDocumentContext = context,
                )
            assertEquals(CacSessionStatus.PROVISIONING, binding.status)
            assertTrue(sessionPort.toolCalls.none { it.startsWith("writeFile:") })

            val refreshed =
                service.refreshBindingFromDaemonState(
                    "chat-1",
                    CacSessionState(
                        sessionId = binding.sessionId,
                        status = CacSessionStatus.RUNNING,
                        environment = "stratum",
                        project = "enclave",
                    ),
                )

            assertEquals(CacSessionStatus.RUNNING, refreshed!!.status)
            // ENC-1480 acceptance 1: the context persisted at bind carried
            // the heal (no process-local snapshot, no re-resolution).
            val stored = store.stored("chat-1")!!
            assertEquals(context, stored.livingDocumentEditContext)
            val written = writtenContract(binding.sessionId)
            assertTrue(written.contains("replaces_item_id: item-9"), written)
            assertTrue(written.contains("""{"done":true}"""))
            assertTrue(written.contains("""{"version":1,"keys":{}}"""))
            assertTrue(written.contains("Document title: Living Budget"))
        }

    @Test
    fun `reattach heal writes the edit context persisted on the binding`() =
        runTest {
            seedBinding(
                livingDocumentEditContext =
                    LivingDocumentEditContext(
                        replacesItemId = "living-doc",
                        currentStateJson = """{"balance":10}""",
                        schemaJson = """{"version":1,"keys":{}}""",
                        title = "Living Budget",
                    ),
            )
            seedDaemonState()

            val outcome = newService().reattach("chat-1")

            assertTrue(outcome is CacReattachOutcome.Active, outcome.toString())
            // ENC-1480 acceptance 2: reattach heals from the binding alone.
            val written = writtenContract("session-1")
            assertTrue(written.contains("replaces_item_id: living-doc"), written)
            assertTrue(written.contains("""{"balance":10}"""))
            assertTrue(written.contains("""{"version":1,"keys":{}}"""))
            assertTrue(written.contains("Document title: Living Budget"))
        }

    @Test
    fun `reattach heal writes the plain contract for a non-edit binding`() =
        runTest {
            seedBinding()
            seedDaemonState()
            // Even with a document attached to the chat, a binding stored
            // without an edit context never gains a replaces section
            // (ENC-1480 acceptance 4): the binding is the only owner.
            val itemPort = FakeLibraryItemPort()
            itemPort.seed(attachedDocument(id = "living-doc", chatId = "chat-1"))

            val outcome = newService(itemPort = itemPort).reattach("chat-1")

            assertTrue(outcome is CacReattachOutcome.Active, outcome.toString())
            val written = writtenContract("session-1")
            assertTrue(written.contains("window.CACBridge.getState()"))
            assertFalse(written.contains("This session replaces a document"), written)
        }

    private suspend fun writtenContract(sessionId: String): String =
        sessionPort.readFile(
            sessionId,
            com.browntowndev.enclave.domain.model.cac.LivingDocumentContract.CONTRACT_PATH,
        )

    @Test
    fun `pullArtifactsAfterTurn enqueues backstop and keeps the session alive`() =
        runTest {
            seedBinding()
            seedDaemonState()
            val origin = com.browntowndev.enclave.domain.model.chat.MessageId("msg-turn")

            newService().pullArtifactsAfterTurn("chat-1", origin)

            assertEquals(listOf(Triple("session-1", "chat-1", "msg-turn")), artifactScheduler.enqueued)
            assertTrue(sessionPort.calls.isEmpty())
            val stored = store.stored("chat-1")!!
            assertEquals(CacSessionStatus.RUNNING, stored.status)
            assertTrue(!stored.pendingStop)
        }

    @Test
    fun `pullArtifactsAfterTurn runs the inline ingest anchored to the origin message`() =
        runTest {
            seedBinding()
            seedDaemonState()
            val artifactPort = com.browntowndev.enclave.core.testing.FakeCacArtifactPort()
            val itemPort = com.browntowndev.enclave.core.testing.FakeLibraryItemPort()
            val bytes = "turn output".toByteArray()
            val sha =
                java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            artifactPort.seed(
                "session-1",
                com.browntowndev.enclave.domain.model.cac.CacArtifactInfo(
                    "art-1",
                    "notes.txt",
                    "text/plain",
                    bytes.size.toLong(),
                    sha,
                ),
                com.browntowndev.enclave.domain.model.cac.CacArtifactDownload(bytes, "text/plain"),
            )
            val origin = com.browntowndev.enclave.domain.model.chat.MessageId("msg-turn")

            newService(artifactPort = artifactPort, itemPort = itemPort)
                .pullArtifactsAfterTurn("chat-1", origin)

            val items = itemPort.observeAllItems().first()
            assertEquals(1, items.size)
            assertEquals(origin, items.single().provenance.messageId)
            assertEquals(listOf("art-1"), artifactPort.ackedArtifactIds)
        }

    @Test
    fun `pullArtifactsAfterTurn pulls nothing for terminal pending-stop or missing bindings`() =
        runTest {
            val origin = com.browntowndev.enclave.domain.model.chat.MessageId("msg-turn")

            newService().pullArtifactsAfterTurn("chat-missing", origin)
            assertTrue(artifactScheduler.enqueued.isEmpty())

            seedBinding(status = CacSessionStatus.DONE)
            newService().pullArtifactsAfterTurn("chat-1", origin)
            assertTrue(artifactScheduler.enqueued.isEmpty())

            seedBinding(pendingStop = true)
            newService().pullArtifactsAfterTurn("chat-1", origin)
            assertTrue(artifactScheduler.enqueued.isEmpty())
            assertTrue(sessionPort.calls.isEmpty())
        }

}

/** Real ingest use case over empty fakes: inline pull is a no-op list call in lifecycle tests. */
internal fun testIngestArtifactsUseCase(messagePort: com.browntowndev.enclave.application.port.repository.MessagePort =
    com.browntowndev.enclave.core.testing.FakeMessagePort(),
    artifactPort: com.browntowndev.enclave.core.testing.FakeCacArtifactPort =
        com.browntowndev.enclave.core.testing.FakeCacArtifactPort(),
    itemPort: com.browntowndev.enclave.core.testing.FakeLibraryItemPort =
        com.browntowndev.enclave.core.testing.FakeLibraryItemPort(),
): com.browntowndev.enclave.application.usecase.cac.IngestCacSessionArtifactsUseCase =
    com.browntowndev.enclave.core.testing.fakeIngestCacSessionArtifactsUseCase(
        messagePort = messagePort,
        artifactPort = artifactPort,
        itemPort = itemPort,
    )
