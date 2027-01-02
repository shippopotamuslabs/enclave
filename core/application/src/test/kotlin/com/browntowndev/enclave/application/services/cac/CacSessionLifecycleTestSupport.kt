package com.browntowndev.enclave.application.services.cac

import com.browntowndev.enclave.core.testing.FakeCacArtifactPort
import com.browntowndev.enclave.core.testing.FakeCacArtifactIngestSchedulerPort
import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeCacEffectiveEndpointPort
import com.browntowndev.enclave.core.testing.FakeCacPendingStopSchedulerPort
import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.core.testing.FakeLibraryItemPort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext
import com.browntowndev.enclave.domain.util.Clock

/**
 * Shared fakes, service factory, and seed helpers for the
 * CacSessionLifecycleService suites (ENC-1492). JUnit's default
 * PER_METHOD lifecycle gives every test a fresh subclass instance, so
 * every test gets fresh fakes; the endpoint is seeded to the normalized
 * daemon URL at construction, matching the former per-class `@BeforeEach`.
 */
open class CacSessionLifecycleTestSupport {
    val store = FakeCacChatBindingStorePort()
    val sessionPort = FakeCacSessionPort()
    val endpointPort = FakeCacEffectiveEndpointPort()
    val scheduler = FakeCacPendingStopSchedulerPort()
    val artifactScheduler = FakeCacArtifactIngestSchedulerPort()
    val messagePort = FakeMessagePort()

    init {
        seedEndpointUrl(NORMALIZED_DAEMON_URL)
    }

    fun newService(
        pollIntervalMs: Long = 10L,
        pollTimeoutMs: Long = 50L,
        artifactPort: FakeCacArtifactPort = FakeCacArtifactPort(),
        itemPort: FakeLibraryItemPort = FakeLibraryItemPort(),
        telemetry: FakeTelemetry = FakeTelemetry(),
    ): CacSessionLifecycleService =
        CacSessionLifecycleService(
            sessionPort,
            store,
            endpointPort,
            scheduler,
            CacSessionArtifactPull(
                scheduler = artifactScheduler,
                ingestArtifacts = testIngestArtifactsUseCase(messagePort, artifactPort, itemPort),
                messagePort = messagePort,
            ),
            LivingContractWriter(
                sessionPort,
                telemetry,
                object : Clock {
                    override fun currentTimeMillis(): Long = TEST_NOW
                },
            ),
            pollIntervalMs,
            pollTimeoutMs,
        ) { TEST_NOW }

    /** Points the effective-endpoint fake at [url] (already in pinned, normalized form). */
    fun seedEndpointUrl(url: String?) {
        endpointPort.endpointUrl = url
        endpointPort.endpointError = null
    }

    suspend fun seedBinding(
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

    fun seedDaemonState(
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

    companion object {
        const val TEST_NOW = 1_000L
        const val NORMALIZED_DAEMON_URL = "https://daemon.example.com/mcp"
        const val GATEWAY_URL = "https://us-central1-test-project.cloudfunctions.net/cacGateway"
    }
}
