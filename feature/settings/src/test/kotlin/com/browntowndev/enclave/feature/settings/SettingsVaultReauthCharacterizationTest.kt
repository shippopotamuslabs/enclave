package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.core.testing.FakeBiometricPort
import com.browntowndev.enclave.core.testing.FakeCleanupRepository
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * ENC-1023 characterization, adapted in ENC-1371 to the sheetless sign-in flow and in
 * ENC-1372 to the account-switch wipe gate: sign-in, prepare-for-reauth, then start-sync
 * in one completion path. The detector-outcome tests pinned inert stubs after ENC-1364
 * (the device key has no password/metadata path), so they collapsed into the live
 * ordering and no-wipe assertions below. Sheet-state assertions are gone with the sheet.
 */
class SettingsVaultReauthCharacterizationTest {
    private val preferencesUseCases = FakeSettingsPreferencesUseCases()
    private val authUseCases = FakeSettingsAuthUseCases()
    private val errorHandler = FakeViewModelErrorHandler()
    private val vaultFlowEvents = mutableListOf<String>()
    private val startInitialSyncUseCase = FakeStartInitialSyncUseCase(vaultFlowEvents)
    private val cryptoManager = FakeCryptoManagerPort()
    private val cloudSyncPort = FakeCloudSyncPort()
    private val cleanupRepository = FakeCleanupRepository()
    private val transientState = SettingsTransientStateHolder()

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
                        cleanupPort = cleanupRepository,
                        biometricPort = FakeBiometricPort(),
                        startInitialSyncUseCase = startInitialSyncUseCase,
                    ),
                transientState = transientState,
                localDataOwner = com.browntowndev.enclave.application.usecase.security.LocalDataOwner(
                    com.browntowndev.enclave.core.testing.FakeSettingsPort(),
                ),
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
    fun `fresh sign-in starts sync without upload and never wipes`() =
        runTest {
            signInAndStartSync()

            assertEquals(listOf("startSync"), vaultFlowEvents)
            assertEquals(listOf(false), startInitialSyncUseCase.calls)
            assertEquals(0, cleanupRepository.clearAllDataCallCount)
            assertFalse(transientState.pendingAccountSwitchWipe.value)
        }
}
