package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.core.testing.FakeEmbeddingRegenerationEnqueuePort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeSyncOrchestrator
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StartInitialSyncUseCaseTest {
    @Test
    fun `entitled user runs initial sync through orchestrator`() =
        runTest {
            val orchestrator = FakeSyncOrchestrator()
            val enqueuePort = FakeEmbeddingRegenerationEnqueuePort()
            val useCase = StartInitialSyncUseCase(orchestrator, FakeEntitlementPort(EntitlementState.Entitled()), enqueuePort)

            val result = useCase(uploadLocalFirst = true)

            assertEquals(StartCloudSyncResult.Started, result)
            assertEquals(listOf(true), orchestrator.startCalls)
        }

    @Test
    fun `non entitled and signed out states do not start initial sync`() =
        runTest {
            val orchestrator = FakeSyncOrchestrator()
            val enqueuePort = FakeEmbeddingRegenerationEnqueuePort()

            val notEntitled = StartInitialSyncUseCase(orchestrator, FakeEntitlementPort(EntitlementState.NotEntitled), enqueuePort)
            assertEquals(StartCloudSyncResult.SubscriptionRequired, notEntitled())

            val signedOut = StartInitialSyncUseCase(orchestrator, FakeEntitlementPort(EntitlementState.SignedOut), enqueuePort)
            val signedOutResult = signedOut()
            assertTrue(signedOutResult is StartCloudSyncResult.Failed)
            assertTrue(orchestrator.startCalls.isEmpty())
        }

    @Test
    fun `retrySyncAndIndexing enqueues non-uploading sync for entitled user and full embedding regeneration`() =
        runTest {
            val orchestrator = FakeSyncOrchestrator()
            val enqueuePort = FakeEmbeddingRegenerationEnqueuePort()
            val useCase = StartInitialSyncUseCase(orchestrator, FakeEntitlementPort(EntitlementState.Entitled()), enqueuePort)

            useCase.retrySyncAndIndexing()

            assertEquals(listOf(false), orchestrator.enqueueCalls)
            assertEquals(1, enqueuePort.enqueueCount)
        }

    @Test
    fun `retrySyncAndIndexing skips cloud enqueue when entitlement unknown but still re-enqueues indexing`() =
        runTest {
            val orchestrator = FakeSyncOrchestrator()
            val enqueuePort = FakeEmbeddingRegenerationEnqueuePort()
            val useCase = StartInitialSyncUseCase(orchestrator, FakeEntitlementPort(EntitlementState.Checking), enqueuePort)

            useCase.retrySyncAndIndexing()

            assertTrue(orchestrator.enqueueCalls.isEmpty())
            assertEquals(1, enqueuePort.enqueueCount)
        }

    @Test
    fun `retrySyncAndIndexing skips cloud enqueue when signed out but still re-enqueues indexing`() =
        runTest {
            val orchestrator = FakeSyncOrchestrator()
            val enqueuePort = FakeEmbeddingRegenerationEnqueuePort()
            val useCase = StartInitialSyncUseCase(orchestrator, FakeEntitlementPort(EntitlementState.SignedOut), enqueuePort)

            useCase.retrySyncAndIndexing()

            assertTrue(orchestrator.enqueueCalls.isEmpty())
            assertEquals(1, enqueuePort.enqueueCount)
        }
}
