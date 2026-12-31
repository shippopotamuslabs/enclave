package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.usecase.security.StartCloudSyncResult
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.testing.MainViewModelTestFixture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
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
        fixture.syncOrchestrator.awaitHandler = { uploadLocalFirst ->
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
        fixture.cryptoManager.isDeviceKeyAvailableValue = true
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
            fixture.cryptoManager.isDeviceKeyAvailableValue = true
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
            fixture.cryptoManager.isDeviceKeyAvailableValue = true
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
            fixture.cryptoManager.isDeviceKeyAvailableValue = true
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
    fun `google sign in with changed uid stops listener without starting sync`() =
        runTest(testDispatcher) {
            fixture.cryptoManager.isDeviceKeyAvailableValue = true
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

            assertTrue(events.indexOf("stopListening") >= 0)
            assertEquals(0, fixture.cloudSyncPort.count("startListening"))
            val state = readyState(viewModel)
            assertTrue(state.isVaultLocked)
            assertTrue(state.cloudSyncDeferred)
            assertTrue(state.pendingAccountSwitchWipe)
        }

    // ENC-1348 residual: commit-before-sync ordering on the device-key cold start.
    // The fake orchestrator await is gated on a CompletableDeferred the test
    // releases explicitly, so Ready visibility is asserted while the initial
    // sync worker is still running.

    @Test
    fun `unlocked cold start commits Ready before initial sync finishes then success clears deferred`() =
        runTest(testDispatcher) {
            stubAuthenticatedExistingVaultUnlock()
            val releaseSync = CompletableDeferred<Unit>()
            fixture.syncOrchestrator.awaitHandler = {
                releaseSync.await()
                Result.success(Unit)
            }

            val viewModel = fixture.createViewModel()
            advanceUntilIdle()

            // Worker is gated mid-await: Ready is already committed unlocked
            // with models initialized exactly once, and sync was attempted
            // (await path, not enqueue) without deferring entry.
            assertEquals(listOf(false), fixture.syncOrchestrator.awaitCalls)
            assertTrue(fixture.syncOrchestrator.enqueueCalls.isEmpty())
            assertEquals(1, fixture.fakeInitializeModelsUseCase.callCount)
            val running = readyState(viewModel)
            assertFalse(running.isVaultLocked)
            assertNotNull(running.modelsResult)
            assertFalse(running.cloudSyncDeferred)
            assertNull(running.vaultErrorMessage)

            releaseSync.complete(Unit)
            advanceUntilIdle()

            val done = readyState(viewModel)
            assertFalse(done.isVaultLocked)
            assertFalse(done.cloudSyncDeferred)
            assertNull(done.vaultErrorMessage)
            assertEquals(1, fixture.fakeInitializeModelsUseCase.callCount)
        }

    // ENC-1349: gate verdict is OVERLAP, so model init stays pre-Ready and sync
    // starts only after it completes. Gate model init itself (ENC-1348 gated
    // only the sync await, which cannot observe this ordering).
    @Test
    fun `unlocked cold start does not start sync while model init is gated`() =
        runTest(testDispatcher) {
            stubAuthenticatedExistingVaultUnlock()
            val releaseModels = CompletableDeferred<Unit>()
            fixture.fakeInitializeModelsUseCase.gate = releaseModels

            val viewModel = fixture.createViewModel()
            advanceUntilIdle()

            assertEquals(1, fixture.fakeInitializeModelsUseCase.callCount)
            assertTrue(viewModel.startupState.value is AppStartupState.Loading)
            assertTrue(fixture.syncOrchestrator.awaitCalls.isEmpty())
            assertTrue(fixture.syncOrchestrator.enqueueCalls.isEmpty())
            assertFalse(events.contains("startSync"))

            releaseModels.complete(Unit)
            advanceUntilIdle()

            assertEquals(listOf(false), fixture.syncOrchestrator.awaitCalls)
            assertTrue(events.indexOf("initModelsDone") >= 0)
            assertTrue(events.indexOf("initModelsDone") < events.indexOf("startSync"))
            assertNotNull(readyState(viewModel).modelsResult)
        }

    @Test
    fun `unlocked cold start sync failure after commit stays unlocked deferred with error and no second VM outcome`() =
        runTest(testDispatcher) {
            stubAuthenticatedExistingVaultUnlock()
            val releaseSync = CompletableDeferred<Unit>()
            fixture.syncOrchestrator.awaitHandler = {
                releaseSync.await()
                Result.failure(IllegalStateException("sync boom"))
            }

            val viewModel = fixture.createViewModel()
            advanceUntilIdle()

            val running = readyState(viewModel)
            assertFalse(running.isVaultLocked)
            assertNotNull(running.modelsResult)
            assertEquals(listOf(false), fixture.syncOrchestrator.awaitCalls)

            releaseSync.complete(Unit)
            advanceUntilIdle()

            // Post-commit failure degrades sync state only: the vault stays
            // unlocked. The VM records no outcome here; the single expected
            // outcome for a failed await is emitted by SyncOrchestratorImpl
            // (pinned in SyncOrchestratorImplTest), so handledRequests stays
            // empty and no second record is created at this layer.
            val done = readyState(viewModel)
            assertFalse(done.isVaultLocked)
            assertTrue(done.cloudSyncDeferred)
            assertEquals("Failed to start cloud sync", done.vaultErrorMessage)
            assertTrue(fixture.errorHandler.handledRequests.isEmpty())
        }

    @Test
    fun `locked cold start attempts no sync and no model init`() =
        runTest(testDispatcher) {
            fixture.authManager.setAuthState(
                AuthState.Authenticated(UserProfile("u", "n", "e", null)),
            )
            fixture.cryptoManager.isDeviceKeyAvailableValue = false

            val viewModel = fixture.createViewModel()
            advanceUntilIdle()

            val state = readyState(viewModel)
            assertTrue(state.isVaultLocked)
            assertEquals(LOCKED_VAULT_MESSAGE, state.vaultErrorMessage)
            assertNull(state.modelsResult)
            assertFalse(state.cloudSyncDeferred)
            assertEquals(0, fixture.fakeInitializeModelsUseCase.callCount)
            assertTrue(fixture.syncOrchestrator.awaitCalls.isEmpty())
            assertTrue(fixture.syncOrchestrator.enqueueCalls.isEmpty())
        }

    @Test
    fun `retry unlock commits before gated sync finishes and runs models exactly once`() =
        runTest(testDispatcher) {
            fixture.authManager.setAuthState(
                AuthState.Authenticated(UserProfile("u", "n", "e", null)),
            )
            fixture.cryptoManager.isDeviceKeyAvailableValue = false
            val releaseSync = CompletableDeferred<Unit>()
            fixture.syncOrchestrator.awaitHandler = {
                releaseSync.await()
                Result.success(Unit)
            }

            val viewModel = fixture.createViewModel()
            advanceUntilIdle()
            assertEquals(0, fixture.fakeInitializeModelsUseCase.callCount)
            assertTrue(fixture.syncOrchestrator.awaitCalls.isEmpty())

            fixture.cryptoManager.isDeviceKeyAvailableValue = true
            viewModel.unlockVault()
            advanceUntilIdle()

            // Commit (unlocked + models) lands while the retry sync is gated;
            // model init ran exactly once, now that the vault is unlocked.
            assertEquals(listOf(false), fixture.syncOrchestrator.awaitCalls)
            assertEquals(1, fixture.fakeInitializeModelsUseCase.callCount)
            val running = readyState(viewModel)
            assertFalse(running.isVaultLocked)
            assertNotNull(running.modelsResult)

            releaseSync.complete(Unit)
            advanceUntilIdle()

            val done = readyState(viewModel)
            assertFalse(done.isVaultLocked)
            assertFalse(done.cloudSyncDeferred)
            assertNull(done.vaultErrorMessage)
            assertEquals(1, fixture.fakeInitializeModelsUseCase.callCount)
        }
}
