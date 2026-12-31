package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.usecase.security.StartCloudSyncResult
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.testing.MainViewModelTestFixture
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension

/**
 * ENC-1364 (3b-1): pins device-key cold-start behavior of [MainViewModel]: no password,
 * no reconciliation, no sync on unlock. (Was ENC-1023 password characterization.)
 */
@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelVaultCharacterizationTest {
    private val testDispatcher = StandardTestDispatcher()

    @JvmField
    @RegisterExtension
    val mainDispatcherRule = MainDispatcherRule(testDispatcher)

    private val fixture = MainViewModelTestFixture()
    private val events get() = fixture.events

    @BeforeEach
    fun setUp() {
        fixture.cryptoManager.events = events
        fixture.vaultMetadataPort.events = events
        fixture.cloudSyncPort.events = events
        fixture.fakeInitializeModelsUseCase.result =
            DownloadModelsResult(
                allModels = emptyMap(),
                modelsToDownload = emptyList(),
                scanResult =
                    ModelScanResult(
                        missingModels = emptyList(),
                        partialDownloads = emptyMap(),
                        allValid = true,
                    ),
            )
        fixture.vaultMetadataPort.salt = "c2FsdA=="
        fixture.syncOrchestrator.startHandler = { uploadLocalFirst ->
            val result =
                runBlocking {
                    fixture.startCloudSyncListeningUseCase(uploadLocalFirst, null)
                }
            when (result) {
                is StartCloudSyncResult.Started,
                is StartCloudSyncResult.SubscriptionRequired,
                -> Result.success(Unit)
                is StartCloudSyncResult.Failed -> Result.failure(result.cause)
            }
        }
        runBlocking { fixture.settingsPort.updateOnboardingCompleted(true) }
    }

    private fun stubAuthenticatedExistingVaultUnlock() {
        fixture.authManager.setAuthState(AuthState.Authenticated(UserProfile("u", "n", "e", null)))
        fixture.cryptoManager.hasCachedKeyValue = true
    }

    private fun readyState(viewModel: MainViewModel): AppStartupState.Ready =
        viewModel.startupState.value as AppStartupState.Ready

    @Test
    fun `device-key unlock starts sync once`() =
        runTest(testDispatcher) {
            stubAuthenticatedExistingVaultUnlock()

            val viewModel = fixture.createViewModel()
            advanceUntilIdle()
            viewModel.unlockVault()
            advanceUntilIdle()

            val state = readyState(viewModel)
            assertFalse(state.isVaultLocked)
            assertFalse(state.cloudSyncDeferred)
            assertFalse(state.pendingAccountSwitchWipe)
        }

    @Test
    fun `unlock starts sync without bootstrap`() =
        runTest(testDispatcher) {
            stubAuthenticatedExistingVaultUnlock()

            val viewModel = fixture.createViewModel()
            advanceUntilIdle()
            viewModel.unlockVault()
            advanceUntilIdle()

            assertFalse(events.contains("bootstrap"))
            val state = readyState(viewModel)
            assertFalse(state.isVaultLocked)
            assertFalse(state.cloudSyncDeferred)
            assertNull(state.vaultErrorMessage)
            assertFalse(state.pendingAccountSwitchWipe)
        }

    @Test
    fun `unlock keeps local session without error`() =
        runTest(testDispatcher) {
            stubAuthenticatedExistingVaultUnlock()

            val viewModel = fixture.createViewModel()
            advanceUntilIdle()
            viewModel.unlockVault()
            advanceUntilIdle()

            assertEquals(0, fixture.cloudSyncPort.count("startListening"))
            val state = readyState(viewModel)
            assertFalse(state.isVaultLocked)
            assertFalse(state.cloudSyncDeferred)
            assertNull(state.vaultErrorMessage)
            assertFalse(state.pendingAccountSwitchWipe)
        }

    @Test
    fun `unlock starts sync without password check`() =
        runTest(testDispatcher) {
            stubAuthenticatedExistingVaultUnlock()

            val viewModel = fixture.createViewModel()
            advanceUntilIdle()
            viewModel.unlockVault()
            advanceUntilIdle()

            assertEquals(0, fixture.cloudSyncPort.count("startListening"))
            val state = readyState(viewModel)
            assertFalse(state.isVaultLocked)
            assertFalse(state.cloudSyncDeferred, "no sync attempted, nothing deferred")
            assertNull(state.vaultErrorMessage)
            assertFalse(state.pendingAccountSwitchWipe)
        }

    @Test
    fun `uid change raises wipe confirmation without wiping or starting sync`() =
        runTest(testDispatcher) {
            fixture.cryptoManager.hasCachedKeyValue = true
            fixture.authManager.setAuthState(
                AuthState.Authenticated(UserProfile("uid-a", "User A", "a@test.com", null)),
            )
            fixture.authManager.signInResult =
                Result.success(UserProfile("uid-b", "User B", "b@test.com", null))
            fixture.syncOrchestrator.syncProgressFlow = flowOf(null)

            val viewModel = fixture.createViewModel()
            advanceUntilIdle()
            viewModel.loginWithGoogle()
            advanceUntilIdle()

            assertEquals(0, fixture.cleanupRepository.clearAllDataCallCount)
            assertEquals(0, fixture.cloudSyncPort.count("startListening"))
            val state = readyState(viewModel)
            assertTrue(state.isVaultLocked)
            assertTrue(state.pendingAccountSwitchWipe)
            assertTrue(state.cloudSyncDeferred)
        }

    @Test
    fun `confirm wipe deletes local data before starting sync without upload`() =
        runTest(testDispatcher) {
            fixture.cryptoManager.hasCachedKeyValue = true
            fixture.authManager.setAuthState(
                AuthState.Authenticated(UserProfile("uid-a", "User A", "a@test.com", null)),
            )
            fixture.authManager.signInResult =
                Result.success(UserProfile("uid-b", "User B", "b@test.com", null))
            fixture.syncOrchestrator.syncProgressFlow = flowOf(null)

            val viewModel = fixture.createViewModel()
            advanceUntilIdle()
            viewModel.loginWithGoogle()
            advanceUntilIdle()

            // Clear any cold-start sync record so only the confirm-driven start counts.
            fixture.startCloudSyncListeningUseCase.calls.clear()
            viewModel.confirmAccountSwitchWipe()
            advanceUntilIdle()

            assertEquals(1, fixture.cleanupRepository.clearAllDataCallCount)
            assertEquals(listOf(false), fixture.startCloudSyncListeningUseCase.calls)
            val state = readyState(viewModel)
            assertFalse(state.pendingAccountSwitchWipe)
            assertFalse(state.isVaultLocked)
            assertFalse(state.cloudSyncDeferred)
        }

    @Test
    fun `confirm wipe then sync start failure keeps confirmation with error`() =
        runTest(testDispatcher) {
            fixture.startCloudSyncListeningUseCase.result =
                StartCloudSyncResult.Failed(IllegalStateException("sync boom"))
            fixture.cryptoManager.hasCachedKeyValue = true
            fixture.authManager.setAuthState(
                AuthState.Authenticated(UserProfile("uid-a", "User A", "a@test.com", null)),
            )
            fixture.authManager.signInResult =
                Result.success(UserProfile("uid-b", "User B", "b@test.com", null))
            fixture.syncOrchestrator.syncProgressFlow = flowOf(null)

            val viewModel = fixture.createViewModel()
            advanceUntilIdle()
            viewModel.loginWithGoogle()
            advanceUntilIdle()

            viewModel.confirmAccountSwitchWipe()
            advanceUntilIdle()

            assertEquals(1, fixture.cleanupRepository.clearAllDataCallCount)
            val state = readyState(viewModel)
            assertTrue(state.pendingAccountSwitchWipe)
            assertEquals("Failed to start cloud sync", state.vaultErrorMessage)
            assertTrue(state.cloudSyncDeferred)
        }

    @Test
    fun `google sign in with changed uid clears key before stopping listener`() =
        runTest(testDispatcher) {
            fixture.cryptoManager.hasCachedKeyValue = true
            fixture.authManager.setAuthState(
                AuthState.Authenticated(UserProfile("uid-a", "User A", "a@test.com", null)),
            )
            fixture.authManager.signInResult =
                Result.success(UserProfile("uid-b", "User B", "b@test.com", null))
            fixture.syncOrchestrator.syncProgressFlow = flowOf(null)

            val viewModel = fixture.createViewModel()
            advanceUntilIdle()
            viewModel.loginWithGoogle()
            advanceUntilIdle()

            assertTrue(events.indexOf("clearKey") >= 0)
            assertTrue(events.indexOf("clearKey") < events.indexOf("stopListening"))
            assertEquals(0, fixture.cloudSyncPort.count("startListening"))
            val state = readyState(viewModel)
            assertTrue(state.isVaultLocked)
            assertTrue(state.cloudSyncDeferred)
            assertTrue(state.pendingAccountSwitchWipe)
        }
}
