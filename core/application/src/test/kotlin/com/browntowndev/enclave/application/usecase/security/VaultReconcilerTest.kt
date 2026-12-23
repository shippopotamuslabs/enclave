package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.core.testing.FakeApiKeyProvider
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeBiometricPort
import com.browntowndev.enclave.core.testing.FakeCleanupRepository
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingRegenerationEnqueuePort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeSyncOrchestrator
import com.browntowndev.enclave.core.testing.FakeVaultMetadataPort
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * ENC-1023: pins [VaultReconciler] sequencing with a shared ordering recorder over
 * recording use-case fakes. Sync must start only after detection (and unlock when the DEK
 * is not yet cached) or after a confirmed adoption.
 */
class VaultReconcilerTest {
    private val events = mutableListOf<String>()
    private val cryptoManager = FakeCryptoManagerPort()
    private val cloudSyncPort = FakeCloudSyncPort()
    private val vaultMetadataPort = FakeVaultMetadataPort()
    private val detect = RecordingDetect(events)
    private val bootstrap = RecordingBootstrap(events)
    private val unlock = RecordingUnlock(events)
    private val create = RecordingCreate(events)
    private val adopt = RecordingAdopt(events)
    private val startSync = RecordingStartSync(events)

    private lateinit var reconciler: VaultReconciler

    @BeforeEach
    fun setUp() {
        reconciler =
            VaultReconciler(
                cryptoManager = cryptoManager,
                cloudSyncPort = cloudSyncPort,
                vaultMetadataPort = vaultMetadataPort,
                detectVaultReconciliationStateUseCase = detect,
                bootstrapCloudVaultFromLocalUseCase = bootstrap,
                unlockVaultFromStoredMetadataUseCase = unlock,
                createVaultUseCase = create,
                adoptCloudVaultUseCase = adopt,
                startInitialSyncUseCase = startSync,
            )
    }

    private fun clobberPayload() =
        VaultReconciliationOutcome.MismatchRequiresClobber(
            cloudDek = ByteArray(32) { 0x33 },
            cloudSalt = "cloud-salt",
            cloudWrappedDek = "cloud-wrapped",
            cloudVerification = null,
        )

    @Test
    fun `prepareForReauth clears key before stopping listening`() {
        cryptoManager.events = events
        cloudSyncPort.events = events

        reconciler.prepareForReauth()

        assertEquals(listOf("clearKey", "stopListening"), events)
    }

    @Test
    fun `already matching with cached dek detects then starts sync without unlock`() =
        runTest {
            detect.result = Result.success(VaultReconciliationOutcome.AlreadyMatching)

            val result = reconciler.reconcile("password", dekAlreadyCached = true)

            assertEquals(listOf("detect", "startSync"), events)
            assertEquals(listOf(true), startSync.calls)
            assertTrue(unlock.calls.isEmpty())
            assertTrue(result is VaultReconcileResult.SyncStarted)
            assertNull((result as VaultReconcileResult.SyncStarted).bootstrapCause)
        }

    @Test
    fun `already matching without cached dek detects then unlocks then starts sync`() =
        runTest {
            detect.result = Result.success(VaultReconciliationOutcome.AlreadyMatching)

            val result = reconciler.reconcile("password", dekAlreadyCached = false)

            assertEquals(listOf("detect", "unlock", "startSync"), events)
            assertTrue(result is VaultReconcileResult.SyncStarted)
        }

    @Test
    fun `no local vault without cached dek unlocks then starts sync`() =
        runTest {
            detect.result = Result.success(VaultReconciliationOutcome.NoLocalVault)

            val result = reconciler.reconcile("password", dekAlreadyCached = false)

            assertEquals(listOf("detect", "unlock", "startSync"), events)
            assertTrue(result is VaultReconcileResult.SyncStarted)
        }

    @Test
    fun `no cloud vault with cached dek bootstraps then starts sync`() =
        runTest {
            detect.result = Result.success(VaultReconciliationOutcome.NoCloudVault)

            val result = reconciler.reconcile("password", dekAlreadyCached = true)

            assertEquals(listOf("detect", "bootstrap", "startSync"), events)
            assertTrue(result is VaultReconcileResult.SyncStarted)
            assertNull((result as VaultReconcileResult.SyncStarted).bootstrapCause)
        }

    @Test
    fun `no cloud vault with cached dek reports bootstrap failure but still starts sync`() =
        runTest {
            val boom = IllegalStateException("bootstrap boom")
            detect.result = Result.success(VaultReconciliationOutcome.NoCloudVault)
            bootstrap.result = Result.failure(boom)

            val result = reconciler.reconcile("password", dekAlreadyCached = true)

            assertEquals(listOf("detect", "bootstrap", "startSync"), events)
            assertTrue(result is VaultReconcileResult.SyncStarted)
            assertSame(boom, (result as VaultReconcileResult.SyncStarted).bootstrapCause)
        }

    @Test
    fun `no cloud vault with cached dek reports bootstrap failure on sync failure`() =
        runTest {
            val bootstrapBoom = IllegalStateException("bootstrap boom")
            val syncBoom = IllegalStateException("replay boom")
            detect.result = Result.success(VaultReconciliationOutcome.NoCloudVault)
            bootstrap.result = Result.failure(bootstrapBoom)
            startSync.result = StartCloudSyncResult.Failed(syncBoom)

            val result = reconciler.reconcile("password", dekAlreadyCached = true)

            assertEquals(listOf("detect", "bootstrap", "startSync"), events)
            assertTrue(result is VaultReconcileResult.SyncFailed)
            assertSame(syncBoom, (result as VaultReconcileResult.SyncFailed).cause)
            assertSame(bootstrapBoom, (result as VaultReconcileResult.SyncFailed).bootstrapCause)
        }

    @Test
    fun `no cloud vault with cached dek reports bootstrap failure on subscription required`() =
        runTest {
            val bootstrapBoom = IllegalStateException("bootstrap boom")
            detect.result = Result.success(VaultReconciliationOutcome.NoCloudVault)
            bootstrap.result = Result.failure(bootstrapBoom)
            startSync.result = StartCloudSyncResult.SubscriptionRequired

            val result = reconciler.reconcile("password", dekAlreadyCached = true)

            assertEquals(listOf("detect", "bootstrap", "startSync"), events)
            assertTrue(result is VaultReconcileResult.SyncSubscriptionRequired)
            assertSame(
                bootstrapBoom,
                (result as VaultReconcileResult.SyncSubscriptionRequired).bootstrapCause,
            )
        }

    @Test
    fun `no cloud vault reauth with local material bootstraps unlocks then syncs`() =
        runTest {
            detect.result = Result.success(VaultReconciliationOutcome.NoCloudVault)
            vaultMetadataPort.salt = "salt-b64"
            vaultMetadataPort.wrappedDek = "wrapped-b64"

            val result = reconciler.reconcile("password", dekAlreadyCached = false)

            assertEquals(listOf("detect", "bootstrap", "unlock", "startSync"), events)
            assertEquals(listOf(true), startSync.calls)
            assertTrue(result is VaultReconcileResult.SyncStarted)
        }

    @Test
    fun `no cloud vault reauth bootstrap failure stops without unlock or sync`() =
        runTest {
            val boom = IllegalStateException("bootstrap boom")
            detect.result = Result.success(VaultReconciliationOutcome.NoCloudVault)
            bootstrap.result = Result.failure(boom)
            vaultMetadataPort.salt = "salt-b64"
            vaultMetadataPort.wrappedDek = "wrapped-b64"

            val result = reconciler.reconcile("password", dekAlreadyCached = false)

            assertEquals(listOf("detect", "bootstrap"), events)
            assertTrue(unlock.calls.isEmpty())
            assertTrue(startSync.calls.isEmpty())
            assertTrue(result is VaultReconcileResult.BootstrapFailed)
            assertSame(boom, (result as VaultReconcileResult.BootstrapFailed).cause)
        }

    @Test
    fun `no cloud vault reauth without local material creates vault then syncs without upload`() =
        runTest {
            detect.result = Result.success(VaultReconciliationOutcome.NoCloudVault)
            cryptoManager.encryptResult = Result.success(ByteArray(8) { 0x33 })
            create.result = Result.success(ByteArray(32) { 0x22 })

            val result = reconciler.reconcile("password", dekAlreadyCached = false)

            assertEquals(listOf("detect", "create", "startSync"), events)
            assertEquals(listOf(false), startSync.calls)
            assertEquals(1, vaultMetadataPort.savedSalts.size)
            assertEquals(1, vaultMetadataPort.savedWrappedDeks.size)
            assertEquals(1, cloudSyncPort.uploadedVaultMetadata.size)
            assertTrue(result is VaultReconcileResult.SyncStarted)
        }

    @Test
    fun `no cloud vault reauth create failure stops without sync`() =
        runTest {
            val boom = IllegalStateException("create boom")
            detect.result = Result.success(VaultReconciliationOutcome.NoCloudVault)
            create.result = Result.failure(boom)

            val result = reconciler.reconcile("password", dekAlreadyCached = false)

            assertEquals(listOf("detect", "create"), events)
            assertTrue(startSync.calls.isEmpty())
            assertTrue(result is VaultReconcileResult.CreateVaultFailed)
            assertSame(boom, (result as VaultReconcileResult.CreateVaultFailed).cause)
        }

    @Test
    fun `no cloud vault reauth with partial material stops without bootstrap create unlock or sync`() =
        runTest {
            detect.result = Result.success(VaultReconciliationOutcome.NoCloudVault)
            vaultMetadataPort.salt = "salt-b64"
            vaultMetadataPort.wrappedDek = null

            val result = reconciler.reconcile("password", dekAlreadyCached = false)

            assertEquals(listOf("detect"), events)
            assertEquals(0, bootstrap.callCount)
            assertTrue(create.calls.isEmpty())
            assertTrue(unlock.calls.isEmpty())
            assertTrue(startSync.calls.isEmpty())
            assertTrue(result is VaultReconcileResult.VaultNotInitialized)
        }

    @Test
    fun `password mismatch stops without unlock or sync`() =
        runTest {
            detect.result = Result.success(VaultReconciliationOutcome.PasswordMismatch)

            val result = reconciler.reconcile("wrong", dekAlreadyCached = false)

            assertEquals(listOf("detect"), events)
            assertTrue(unlock.calls.isEmpty())
            assertTrue(startSync.calls.isEmpty())
            assertTrue(result is VaultReconcileResult.PasswordMismatch)
        }

    @Test
    fun `mismatch requires clobber returns payload without unlock or sync`() =
        runTest {
            val payload = clobberPayload()
            detect.result = Result.success(payload)

            val result = reconciler.reconcile("password", dekAlreadyCached = false)

            assertEquals(listOf("detect"), events)
            assertTrue(unlock.calls.isEmpty())
            assertTrue(startSync.calls.isEmpty())
            assertTrue(result is VaultReconcileResult.RequiresClobber)
            assertSame(payload, (result as VaultReconcileResult.RequiresClobber).payload)
        }

    @Test
    fun `detector failure returns DetectorFailed without unlock or sync`() =
        runTest {
            val boom = IllegalStateException("detector boom")
            detect.result = Result.failure(boom)

            val result = reconciler.reconcile("password", dekAlreadyCached = false)

            assertEquals(listOf("detect"), events)
            assertTrue(unlock.calls.isEmpty())
            assertTrue(startSync.calls.isEmpty())
            assertTrue(result is VaultReconcileResult.DetectorFailed)
            assertSame(boom, (result as VaultReconcileResult.DetectorFailed).cause)
        }

    @Test
    fun `reauth unlock failure stops without sync`() =
        runTest {
            detect.result = Result.success(VaultReconciliationOutcome.AlreadyMatching)
            unlock.result = Result.failure(IllegalStateException("bad password"))

            val result = reconciler.reconcile("password", dekAlreadyCached = false)

            assertEquals(listOf("detect", "unlock"), events)
            assertTrue(startSync.calls.isEmpty())
            assertTrue(result is VaultReconcileResult.UnlockFailed)
        }

    @Test
    fun `reauth sync subscription required passes through`() =
        runTest {
            detect.result = Result.success(VaultReconciliationOutcome.AlreadyMatching)
            startSync.result = StartCloudSyncResult.SubscriptionRequired

            val result = reconciler.reconcile("password", dekAlreadyCached = false)

            assertEquals(listOf("detect", "unlock", "startSync"), events)
            assertTrue(result is VaultReconcileResult.SyncSubscriptionRequired)
        }

    @Test
    fun `reauth sync failure passes through cause`() =
        runTest {
            val boom = IllegalStateException("replay boom")
            detect.result = Result.success(VaultReconciliationOutcome.AlreadyMatching)
            startSync.result = StartCloudSyncResult.Failed(boom)

            val result = reconciler.reconcile("password", dekAlreadyCached = false)

            assertTrue(result is VaultReconcileResult.SyncFailed)
            assertSame(boom, (result as VaultReconcileResult.SyncFailed).cause)
        }

    @Test
    fun `confirmAdoption adopts before starting sync without upload`() =
        runTest {
            val payload = clobberPayload()

            val result = reconciler.confirmAdoption(payload)

            assertEquals(listOf("adopt", "startSync"), events)
            assertEquals(listOf(payload), adopt.calls)
            assertEquals(listOf(false), startSync.calls)
            assertTrue(result is VaultReconcileResult.SyncStarted)
        }

    @Test
    fun `confirmAdoption failure stops without sync`() =
        runTest {
            val boom = IllegalStateException("adopt boom")
            adopt.result = Result.failure(boom)

            val result = reconciler.confirmAdoption(clobberPayload())

            assertEquals(listOf("adopt"), events)
            assertTrue(startSync.calls.isEmpty())
            assertTrue(result is VaultReconcileResult.AdoptFailed)
            assertSame(boom, (result as VaultReconcileResult.AdoptFailed).cause)
        }

    @Test
    fun `confirmAdoption sync failure passes through after adoption`() =
        runTest {
            val boom = IllegalStateException("replay boom")
            startSync.result = StartCloudSyncResult.Failed(boom)

            val result = reconciler.confirmAdoption(clobberPayload())

            assertEquals(listOf("adopt", "startSync"), events)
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
}

private class RecordingDetect(
    private val events: MutableList<String>,
) : DetectVaultReconciliationStateUseCase(FakeCryptoManagerPort(), FakeVaultMetadataPort(), FakeCloudSyncPort()) {
    var result: Result<VaultReconciliationOutcome> = Result.success(VaultReconciliationOutcome.AlreadyMatching)

    override suspend fun invoke(password: String): Result<VaultReconciliationOutcome> {
        events.add("detect")
        return result
    }
}

private class RecordingBootstrap(
    private val events: MutableList<String>,
) : BootstrapCloudVaultFromLocalUseCase(FakeVaultMetadataPort(), FakeCloudSyncPort()) {
    var callCount = 0
    var result: Result<Unit> = Result.success(Unit)

    override suspend fun invoke(): Result<Unit> {
        callCount++
        events.add("bootstrap")
        return result
    }
}

private class RecordingUnlock(
    private val events: MutableList<String>,
) : UnlockVaultFromStoredMetadataUseCase(
        UnlockVaultUseCase(FakeCryptoManagerPort(), FakeApiModelPort(), FakeApiKeyProvider()),
        FakeCryptoManagerPort(),
        FakeVaultMetadataPort(),
        FakeCloudSyncPort(),
    ) {
    val calls = mutableListOf<String>()
    var result: Result<Unit> = Result.success(Unit)

    override suspend fun invoke(password: String): Result<Unit> {
        calls += password
        events.add("unlock")
        return result
    }
}

private class RecordingCreate(
    private val events: MutableList<String>,
) : CreateVaultUseCase(FakeCryptoManagerPort()) {
    val calls = mutableListOf<Pair<String, ByteArray>>()
    var result: Result<ByteArray> = Result.success(ByteArray(32) { 0x22 })

    override suspend fun invoke(
        password: String,
        salt: ByteArray,
    ): Result<ByteArray> {
        calls += password to salt
        events.add("create")
        return result
    }
}

private class RecordingAdopt(
    private val events: MutableList<String>,
) : AdoptCloudVaultUseCase(
        FakeCryptoManagerPort(),
        FakeVaultMetadataPort(),
        FakeCleanupRepository(),
        FakeBiometricPort(),
        FakeCloudSyncPort(),
    ) {
    val calls = mutableListOf<VaultReconciliationOutcome.MismatchRequiresClobber>()
    var result: Result<Unit> = Result.success(Unit)

    override suspend fun invoke(payload: VaultReconciliationOutcome.MismatchRequiresClobber): Result<Unit> {
        calls += payload
        events.add("adopt")
        return result
    }
}

private class RecordingStartSync(
    private val events: MutableList<String>,
) : StartInitialSyncUseCase(
        FakeSyncOrchestrator(),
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
}
