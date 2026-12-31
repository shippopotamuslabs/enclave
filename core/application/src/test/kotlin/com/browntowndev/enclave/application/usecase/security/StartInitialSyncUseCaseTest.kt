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
            // invoke() delegates to awaitInitialSync(), so the port await path records the call
            // and the legacy start alias is not taken through the use case.
            assertEquals(listOf(true), orchestrator.awaitCalls)
            assertTrue(orchestrator.startCalls.isEmpty())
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
            assertTrue(orchestrator.awaitCalls.isEmpty())
        }

    @Test
    fun `enqueue enqueues through orchestrator for entitled user without awaiting`() =
        runTest {
            val orchestrator = FakeSyncOrchestrator()
            val useCase =
                StartInitialSyncUseCase(
                    orchestrator,
                    FakeEntitlementPort(EntitlementState.Entitled()),
                    FakeEmbeddingRegenerationEnqueuePort(),
                )

            val result = useCase.enqueue(uploadLocalFirst = true)

            assertEquals(StartCloudSyncResult.Started, result)
            assertEquals(listOf(true), orchestrator.enqueueCalls)
            assertTrue(orchestrator.awaitCalls.isEmpty())
            assertTrue(orchestrator.startCalls.isEmpty())
        }

    @Test
    fun `enqueue gate cases do not enqueue`() =
        runTest {
            val orchestrator = FakeSyncOrchestrator()
            val enqueuePort = FakeEmbeddingRegenerationEnqueuePort()

            val notEntitled =
                StartInitialSyncUseCase(orchestrator, FakeEntitlementPort(EntitlementState.NotEntitled), enqueuePort)
            assertEquals(StartCloudSyncResult.SubscriptionRequired, notEntitled.enqueue())

            val signedOut =
                StartInitialSyncUseCase(orchestrator, FakeEntitlementPort(EntitlementState.SignedOut), enqueuePort)
            val signedOutResult = signedOut.enqueue()
            assertTrue(signedOutResult is StartCloudSyncResult.Failed)
            assertTrue(orchestrator.enqueueCalls.isEmpty())
            assertTrue(orchestrator.awaitCalls.isEmpty())
            assertTrue(orchestrator.startCalls.isEmpty())
        }

    @Test
    fun `awaitInitialSync awaits through orchestrator for entitled user`() =
        runTest {
            val orchestrator = FakeSyncOrchestrator()
            val useCase =
                StartInitialSyncUseCase(
                    orchestrator,
                    FakeEntitlementPort(EntitlementState.Entitled()),
                    FakeEmbeddingRegenerationEnqueuePort(),
                )

            val result = useCase.awaitInitialSync(uploadLocalFirst = true)

            assertEquals(StartCloudSyncResult.Started, result)
            assertEquals(listOf(true), orchestrator.awaitCalls)
            assertTrue(orchestrator.startCalls.isEmpty())
            assertTrue(orchestrator.enqueueCalls.isEmpty())
        }

    @Test
    fun `awaitInitialSync gate cases do not await`() =
        runTest {
            val orchestrator = FakeSyncOrchestrator()
            val enqueuePort = FakeEmbeddingRegenerationEnqueuePort()

            val notEntitled =
                StartInitialSyncUseCase(orchestrator, FakeEntitlementPort(EntitlementState.NotEntitled), enqueuePort)
            assertEquals(StartCloudSyncResult.SubscriptionRequired, notEntitled.awaitInitialSync())

            val signedOut =
                StartInitialSyncUseCase(orchestrator, FakeEntitlementPort(EntitlementState.SignedOut), enqueuePort)
            val signedOutResult = signedOut.awaitInitialSync()
            assertTrue(signedOutResult is StartCloudSyncResult.Failed)
            assertTrue(orchestrator.awaitCalls.isEmpty())
            assertTrue(orchestrator.startCalls.isEmpty())
        }

    @Test
    fun `awaitInitialSync maps orchestrator failure to Failed`() =
        runTest {
            val orchestrator = FakeSyncOrchestrator()
            val boom = IllegalStateException("sync boom")
            orchestrator.startHandler = { Result.failure(boom) }
            val useCase =
                StartInitialSyncUseCase(
                    orchestrator,
                    FakeEntitlementPort(EntitlementState.Entitled()),
                    FakeEmbeddingRegenerationEnqueuePort(),
                )

            val result = useCase.awaitInitialSync(uploadLocalFirst = false)

            assertTrue(result is StartCloudSyncResult.Failed)
            assertEquals(boom, (result as StartCloudSyncResult.Failed).cause)
            assertEquals(listOf(false), orchestrator.awaitCalls)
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
