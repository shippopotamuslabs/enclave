package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.usecase.security.VaultReconciliationOutcome
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeVaultMetadataPort
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * ENC-1023 characterization, adapted in ENC-1371 to the sheetless sign-in flow:
 * sign-in, prepare-for-reauth, then start-sync in one completion path. Outcome
 * assertions (flow events, use-case calls) are preserved; sheet-state assertions
 * are gone with the sheet. The settings confirm-adopt tests were deleted with
 * the dead clobber plumbing (payload was never set in production).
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
                transientState = SettingsTransientStateHolder(),
            )
    }

    // ENC-1371: sheetless path — sign in, prepare, start sync in one call.
    private fun TestScope.signInAndStartSync() {
        authUseCases.loginWithGoogle.result =
            Result.success(UserProfile(uid = "uid-1", displayName = null, email = null, photoUrl = null))
        delegate.onLoginWithGoogle(this)
        advanceUntilIdle()
    }

    @Test
    fun `google sign in clears key then stops listening before sync starts`() =
        runTest {
            val recorder = mutableListOf<String>()
            cryptoManager.events = recorder
            cloudSyncPort.events = recorder

            signInAndStartSync()

            assertEquals(listOf("clearKey", "stopListening"), recorder)
            assertEquals(0, cloudSyncPort.count("startListening"))
        }

    @Test
    fun `no cloud vault with local material detects then bootstraps then unlocks then syncs`() =
        runTest {
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.NoCloudVault)
            vaultMetadataPort.salt = "salt-b64"
            vaultMetadataPort.wrappedDek = "wrapped-b64"

            signInAndStartSync()

            assertEquals(listOf("startSync"), vaultFlowEvents)
            assertEquals(listOf(false), startInitialSyncUseCase.calls)
        }

    @Test
    fun `no cloud vault bootstrap failure starts sync without unlock (sheetless)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.NoCloudVault)
            bootstrapCloudVaultFromLocalUseCase.result =
                Result.failure(IllegalStateException("bootstrap boom"))
            vaultMetadataPort.salt = "salt-b64"
            vaultMetadataPort.wrappedDek = "wrapped-b64"

            signInAndStartSync()

            assertEquals(listOf("startSync"), vaultFlowEvents)
            assertTrue(unlockVaultFromStoredMetadataUseCase.calls.isEmpty())
            assertEquals(listOf(false), startInitialSyncUseCase.calls)
        }

    @Test
    fun `no cloud vault with partial local material starts sync without bootstrap or create (sheetless)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.NoCloudVault)
            vaultMetadataPort.salt = "salt-b64"
            vaultMetadataPort.wrappedDek = null

            signInAndStartSync()

            assertEquals(listOf("startSync"), vaultFlowEvents)
            assertEquals(0, bootstrapCloudVaultFromLocalUseCase.callCount)
            assertTrue(createVaultUseCase.calls.isEmpty())
            assertTrue(unlockVaultFromStoredMetadataUseCase.calls.isEmpty())
            assertEquals(listOf(false), startInitialSyncUseCase.calls)
        }

    @Test
    fun `no cloud vault and no local vault detects then creates then syncs without upload`() =
        runTest {
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.NoCloudVault)
            vaultMetadataPort.salt = null
            vaultMetadataPort.wrappedDek = null
            cryptoManager.generatedSalt = ByteArray(16) { 0x11 }
            cryptoManager.encryptResult = Result.success(ByteArray(8) { 0x33 })
            createVaultUseCase.result = Result.success(ByteArray(32) { 0x22 })

            signInAndStartSync()

            assertEquals(listOf("startSync"), vaultFlowEvents)
            assertEquals(listOf(false), startInitialSyncUseCase.calls)
            assertEquals(0, bootstrapCloudVaultFromLocalUseCase.callCount)
        }

    @Test
    fun `detector failure starts sync without unlock (sheetless)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result =
                Result.failure(IllegalStateException("detector boom"))

            signInAndStartSync()

            assertEquals(listOf("startSync"), vaultFlowEvents)
            assertTrue(unlockVaultFromStoredMetadataUseCase.calls.isEmpty())
            assertEquals(listOf(false), startInitialSyncUseCase.calls)
        }

    @Test
    fun `already matching unlock failure still starts sync (sheetless)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.AlreadyMatching)
            unlockVaultFromStoredMetadataUseCase.result =
                Result.failure(IllegalStateException("bad password"))

            signInAndStartSync()

            assertEquals(listOf("startSync"), vaultFlowEvents)
            assertEquals(listOf(false), startInitialSyncUseCase.calls)
        }

}
