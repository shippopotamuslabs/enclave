package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.usecase.security.VaultReconciliationOutcome
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeVaultMetadataPort
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * ENC-1023 characterization: pins the two-phase settings re-auth ordering and error paths
 * before the shared VaultReconciler extraction. The refactor must keep every assertion
 * here green without changing expected behavior.
 */
class SettingsVaultReauthCharacterizationTest {
    private val preferencesUseCases = FakeSettingsPreferencesUseCases()
    private val authUseCases = FakeSettingsAuthUseCases()
    private val errorHandler = FakeViewModelErrorHandler()
    private val vaultFlowEvents = mutableListOf<String>()
    private val detectVaultReconciliationStateUseCase =
        FakeDetectVaultReconciliationStateUseCase(vaultFlowEvents)
    private val adoptCloudVaultUseCase = FakeAdoptCloudVaultUseCase(vaultFlowEvents)
    private val bootstrapCloudVaultFromLocalUseCase =
        FakeBootstrapCloudVaultFromLocalUseCase(vaultFlowEvents)
    private val createVaultUseCase = FakeCreateVaultUseCase(vaultFlowEvents)
    private val unlockVaultFromStoredMetadataUseCase =
        FakeUnlockVaultFromStoredMetadataUseCase(vaultFlowEvents)
    private val startInitialSyncUseCase = FakeStartInitialSyncUseCase(vaultFlowEvents)
    private val cryptoManager = FakeCryptoManagerPort()
    private val vaultMetadataPort = FakeVaultMetadataPort()
    private val cloudSyncPort = FakeCloudSyncPort()

    private lateinit var delegate: SettingsGeneralDelegate

    @BeforeEach
    fun setup() {
        delegate =
            SettingsGeneralDelegate(
                preferencesUseCases = preferencesUseCases,
                authUseCases = authUseCases,
                errorHandler = errorHandler,
                vaultReconciler =
                    com.browntowndev.enclave.application.usecase.security.VaultReconciler(
                        cryptoManager = cryptoManager,
                        cloudSyncPort = cloudSyncPort,
                        vaultMetadataPort = vaultMetadataPort,
                        detectVaultReconciliationStateUseCase = detectVaultReconciliationStateUseCase,
                        bootstrapCloudVaultFromLocalUseCase = bootstrapCloudVaultFromLocalUseCase,
                        unlockVaultFromStoredMetadataUseCase = unlockVaultFromStoredMetadataUseCase,
                        createVaultUseCase = createVaultUseCase,
                        adoptCloudVaultUseCase = adoptCloudVaultUseCase,
                        startInitialSyncUseCase = startInitialSyncUseCase,
                    ),
                recordAccountPresenceChoiceUseCase = com.browntowndev.enclave.application.usecase.auth.RecordAccountPresenceChoiceUseCase(com.browntowndev.enclave.core.testing.FakeSettingsPort()),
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
    fun `google sign in clears key then stops listening before enter password sheet`() =
        runTest {
            val recorder = mutableListOf<String>()
            cryptoManager.events = recorder
            cloudSyncPort.events = recorder
            val sheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
            authUseCases.loginWithGoogle.result =
                Result.success(UserProfile(uid = "uid-1", displayName = null, email = null, photoUrl = null))

            delegate.onLoginWithGoogle(this, sheet)
            advanceUntilIdle()

            assertEquals(listOf("clearKey", "stopListening"), recorder)
            assertEquals(VaultReauthSheetState.EnterPassword(), sheet.value)
            assertEquals(0, cloudSyncPort.count("startListening"))
        }

    @Test
    fun `no cloud vault with local material detects then bootstraps then unlocks then syncs`() =
        runTest {
            val sheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.NoCloudVault)
            vaultMetadataPort.salt = "salt-b64"
            vaultMetadataPort.wrappedDek = "wrapped-b64"

            delegate.onSubmitVaultReauthPassword(this, sheet, "password")
            advanceUntilIdle()

            assertEquals(listOf("detect", "bootstrap", "unlock", "startSync"), vaultFlowEvents)
            assertEquals(listOf(true), startInitialSyncUseCase.calls)
            assertEquals(VaultReauthSheetState.Hidden, sheet.value)
        }

    @Test
    fun `no cloud vault bootstrap failure keeps sheet open without unlock or sync`() =
        runTest {
            val sheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.NoCloudVault)
            bootstrapCloudVaultFromLocalUseCase.result =
                Result.failure(IllegalStateException("bootstrap boom"))
            vaultMetadataPort.salt = "salt-b64"
            vaultMetadataPort.wrappedDek = "wrapped-b64"

            delegate.onSubmitVaultReauthPassword(this, sheet, "password")
            advanceUntilIdle()

            assertEquals(listOf("detect", "bootstrap"), vaultFlowEvents)
            assertTrue(unlockVaultFromStoredMetadataUseCase.calls.isEmpty())
            assertTrue(startInitialSyncUseCase.calls.isEmpty())
            assertEquals(
                VaultReauthSheetState.EnterPassword(
                    isUnlocking = false,
                    errorMessage = "Vault not initialized yet",
                ),
                sheet.value,
            )
        }

    @Test
    fun `no cloud vault with partial local material keeps sheet open without bootstrap or create`() =
        runTest {
            val sheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.NoCloudVault)
            vaultMetadataPort.salt = "salt-b64"
            vaultMetadataPort.wrappedDek = null

            delegate.onSubmitVaultReauthPassword(this, sheet, "password")
            advanceUntilIdle()

            assertEquals(listOf("detect"), vaultFlowEvents)
            assertEquals(0, bootstrapCloudVaultFromLocalUseCase.callCount)
            assertTrue(createVaultUseCase.calls.isEmpty())
            assertTrue(unlockVaultFromStoredMetadataUseCase.calls.isEmpty())
            assertTrue(startInitialSyncUseCase.calls.isEmpty())
            assertEquals(
                VaultReauthSheetState.EnterPassword(
                    isUnlocking = false,
                    errorMessage = "Vault not initialized yet",
                ),
                sheet.value,
            )
        }

    @Test
    fun `no cloud vault and no local vault detects then creates then syncs without upload`() =
        runTest {
            val sheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.NoCloudVault)
            vaultMetadataPort.salt = null
            vaultMetadataPort.wrappedDek = null
            cryptoManager.generatedSalt = ByteArray(16) { 0x11 }
            cryptoManager.encryptResult = Result.success(ByteArray(8) { 0x33 })
            createVaultUseCase.result = Result.success(ByteArray(32) { 0x22 })

            delegate.onSubmitVaultReauthPassword(this, sheet, "password")
            advanceUntilIdle()

            assertEquals(listOf("detect", "create", "startSync"), vaultFlowEvents)
            assertEquals(listOf(false), startInitialSyncUseCase.calls)
            assertEquals(0, bootstrapCloudVaultFromLocalUseCase.callCount)
            assertEquals(VaultReauthSheetState.Hidden, sheet.value)
        }

    @Test
    fun `detector failure keeps sheet open with generic error without unlock or sync`() =
        runTest {
            val sheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
            detectVaultReconciliationStateUseCase.result =
                Result.failure(IllegalStateException("detector boom"))

            delegate.onSubmitVaultReauthPassword(this, sheet, "password")
            advanceUntilIdle()

            assertEquals(listOf("detect"), vaultFlowEvents)
            assertTrue(unlockVaultFromStoredMetadataUseCase.calls.isEmpty())
            assertTrue(startInitialSyncUseCase.calls.isEmpty())
            assertEquals(
                VaultReauthSheetState.EnterPassword(
                    isUnlocking = false,
                    errorMessage = "Reconciliation failed. Try again.",
                ),
                sheet.value,
            )
        }

    @Test
    fun `already matching unlock failure keeps sheet open without sync`() =
        runTest {
            val sheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.AlreadyMatching)
            unlockVaultFromStoredMetadataUseCase.result =
                Result.failure(IllegalStateException("bad password"))

            delegate.onSubmitVaultReauthPassword(this, sheet, "password")
            advanceUntilIdle()

            assertEquals(listOf("detect", "unlock"), vaultFlowEvents)
            assertTrue(startInitialSyncUseCase.calls.isEmpty())
            assertEquals(
                VaultReauthSheetState.EnterPassword(
                    isUnlocking = false,
                    errorMessage = "Incorrect Vault Password",
                ),
                sheet.value,
            )
        }

    @Test
    fun `confirm adopt runs adoption before starting sync without upload then hides sheet`() =
        runTest {
            val sheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
            val payload = clobberPayload()
            detectVaultReconciliationStateUseCase.result = Result.success(payload)

            delegate.onSubmitVaultReauthPassword(this, sheet, "password")
            advanceUntilIdle()
            assertEquals(VaultReauthSheetState.ConfirmClobber(), sheet.value)

            vaultFlowEvents.clear()
            delegate.onConfirmAdoptCloud(this, sheet)
            advanceUntilIdle()

            assertEquals(listOf("adopt", "startSync"), vaultFlowEvents)
            assertEquals(listOf(false), startInitialSyncUseCase.calls)
            assertEquals(VaultReauthSheetState.Hidden, sheet.value)
            assertNull(delegate.pendingCloudClobberPayload)
        }

    @Test
    fun `adopt failure keeps sheet open with error and retains payload without sync`() =
        runTest {
            val sheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
            val payload = clobberPayload()
            detectVaultReconciliationStateUseCase.result = Result.success(payload)
            adoptCloudVaultUseCase.result = Result.failure(IllegalStateException("adopt boom"))

            delegate.onSubmitVaultReauthPassword(this, sheet, "password")
            advanceUntilIdle()
            vaultFlowEvents.clear()
            delegate.onConfirmAdoptCloud(this, sheet)
            advanceUntilIdle()

            assertEquals(listOf("adopt"), vaultFlowEvents)
            assertTrue(startInitialSyncUseCase.calls.isEmpty())
            assertEquals(
                VaultReauthSheetState.EnterPassword(
                    isUnlocking = false,
                    errorMessage = "Failed to replace local data with cloud",
                ),
                sheet.value,
            )
            assertSame(payload, delegate.pendingCloudClobberPayload)
        }
}
