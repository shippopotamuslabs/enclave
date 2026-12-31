package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.core.testing.FakeBiometricPort
import com.browntowndev.enclave.core.testing.FakeCleanupRepository
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingRegenerationEnqueuePort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeSyncOrchestrator
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.security.VaultKeystoreAliases
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * ENC-1372: pins [VaultReconciler] sequencing after the detector family deletion:
 * prepare-for-reauth ordering, sync pass-through, and the confirmed account-switch
 * wipe (stop listening, clear local data, clear biometric alias) before sync starts
 * without uploading local data.
 */
class VaultReconcilerTest {
    private val events = mutableListOf<String>()
    private val cloudSyncPort = FakeCloudSyncPort()
    private val cleanup = FakeCleanupRepository()
    private val biometric = FakeBiometricPort()
    private val startSync = RecordingStartSync(events)

    private lateinit var reconciler: VaultReconciler

    @BeforeEach
    fun setUp() {
        reconciler =
            VaultReconciler(
                cloudSyncPort = cloudSyncPort,
                cleanupPort = cleanup,
                biometricPort = biometric,
                startInitialSyncUseCase = startSync,
            )
    }

    @Test
    fun `prepareForReauth stops listening`() {
        cloudSyncPort.events = events

        reconciler.prepareForReauth()

        assertEquals(listOf("stopListening"), events)
    }

    @Test
    fun `confirmAccountSwitchWipe wipes local data then starts sync without upload`() =
        runTest {
            val result = reconciler.confirmAccountSwitchWipe()

            assertEquals(1, cloudSyncPort.count("stopListeningAndAwait"))
            assertEquals(1, cleanup.clearAllDataCallCount)
            assertEquals(
                listOf(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY),
                biometric.clearSecureValueCalls,
            )
            assertEquals(listOf(false), startSync.calls)
            assertTrue(result is VaultReconcileResult.SyncStarted)
        }

    @Test
    fun `confirmAccountSwitchWipe clear failure is after-destructive and stops without sync`() =
        runTest {
            cleanup.clearAllDataFailure = IllegalStateException("wipe boom")

            val result = reconciler.confirmAccountSwitchWipe()

            assertTrue(startSync.calls.isEmpty())
            assertTrue(result is VaultReconcileResult.WipeFailedAfterDestructiveStart)
            assertEquals(
                "wipe boom",
                (result as VaultReconcileResult.WipeFailedAfterDestructiveStart).cause?.message,
            )
        }

    @Test
    fun `confirmAccountSwitchWipe stop-listening failure is before-destructive`() =
        runTest {
            cloudSyncPort.stopListeningAndAwaitFailure = IllegalStateException("stop boom")

            val result = reconciler.confirmAccountSwitchWipe()

            assertTrue(result is VaultReconcileResult.WipeFailedBeforeDestructive)
            assertEquals(
                "stop boom",
                (result as VaultReconcileResult.WipeFailedBeforeDestructive).cause?.message,
            )
            assertEquals(0, cleanup.clearAllDataCallCount)
            assertTrue(startSync.calls.isEmpty())
        }

    @Test
    fun `confirmAccountSwitchWipe biometric clear failure never fails the wipe`() =
        runTest {
            biometric.clearSecureValueFailure = IllegalStateException("biometric boom")

            val result = reconciler.confirmAccountSwitchWipe()

            assertEquals(1, cleanup.clearAllDataCallCount)
            assertEquals(listOf(false), startSync.calls)
            assertTrue(result is VaultReconcileResult.SyncStarted)
        }

    @Test
    fun `prepareForReauth cancels sync work`() {
        reconciler.prepareForReauth()

        assertEquals(1, startSync.orchestrator.cancelSyncWorkCallCount)
    }

    @Test
    fun `confirmAccountSwitchWipe sync failure passes through after wipe`() =
        runTest {
            val boom = IllegalStateException("replay boom")
            startSync.result = StartCloudSyncResult.Failed(boom)

            val result = reconciler.confirmAccountSwitchWipe()

            assertEquals(1, cleanup.clearAllDataCallCount)
            assertEquals(listOf(false), startSync.calls)
            assertTrue(result is VaultReconcileResult.SyncFailed)
            assertSame(boom, (result as VaultReconcileResult.SyncFailed).cause)
        }

    @Test
    fun `startSync passes subscription required through with upload flag`() =
        runTest {
            startSync.result = StartCloudSyncResult.SubscriptionRequired

            val result = reconciler.startSync(uploadLocalFirst = true)

            assertEquals(listOf(true), startSync.calls)
            assertTrue(result is VaultReconcileResult.SyncSubscriptionRequired)
        }

    @Test
    fun `startSync passes failure cause through`() =
        runTest {
            val boom = IllegalStateException("replay boom")
            startSync.result = StartCloudSyncResult.Failed(boom)

            val result = reconciler.startSync(uploadLocalFirst = false)

            assertTrue(result is VaultReconcileResult.SyncFailed)
            assertSame(boom, (result as VaultReconcileResult.SyncFailed).cause)
        }
}

private class RecordingStartSync(
    private val events: MutableList<String>,
    val orchestrator: FakeSyncOrchestrator = FakeSyncOrchestrator(),
) : StartInitialSyncUseCase(
        orchestrator,
        FakeEntitlementPort(EntitlementState.Entitled()),
        FakeEmbeddingRegenerationEnqueuePort(),
    ) {
    val calls = mutableListOf<Boolean>()
    var result: StartCloudSyncResult = StartCloudSyncResult.Started

    override suspend fun invoke(uploadLocalFirst: Boolean): StartCloudSyncResult {
        calls += uploadLocalFirst
        events.add("startSync")
        return result
    }

    override suspend fun enqueue(uploadLocalFirst: Boolean): StartCloudSyncResult {
        calls += uploadLocalFirst
        return result
    }

    override suspend fun awaitInitialSync(uploadLocalFirst: Boolean): StartCloudSyncResult {
        calls += uploadLocalFirst
        events.add("startSync")
        return result
    }
}
