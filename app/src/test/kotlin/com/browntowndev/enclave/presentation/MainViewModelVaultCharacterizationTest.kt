package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.usecase.security.StartCloudSyncResult
import com.browntowndev.enclave.application.usecase.security.VaultReconciliationOutcome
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
 * ENC-1023 characterization: pins the cold-start vault reconciliation ordering and error
 * paths of [MainViewModel] before the shared VaultReconciler extraction. The refactor must
 * keep every assertion here green without changing expected behavior.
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
        fixture.vaultMetadataPort.salt = "c2FsdA=="
        fixture.vaultMetadataPort.wrappedDek = "d3JhcA=="
        fixture.vaultMetadataPort.verificationData = null
    }

    private fun readyState(viewModel: MainViewModel): AppStartupState.Ready =
        viewModel.startupState.value as AppStartupState.Ready

    @Test
    fun `already matching unlocks locally once then detects then starts sync`() =
        runTest(testDispatcher) {
            stubAuthenticatedExistingVaultUnlock()
            fixture.detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.AlreadyMatching)

            val viewModel = fixture.createViewModel()
            advanceUntilIdle()
            viewModel.unlockVault("password")
            advanceUntilIdle()

            assertEquals(1, fixture.unlockVaultUseCase.callCount)
            assertEquals(listOf("password"), fixture.detectVaultReconciliationStateUseCase.calls)
            assertTrue(events.indexOf("detect") >= 0)
            assertTrue(events.indexOf("detect") < events.indexOf("startSync"))
            assertEquals(listOf(true), fixture.startCloudSyncListeningUseCase.calls)
            val state = readyState(viewModel)
            assertFalse(state.isVaultLocked)
            assertFalse(state.cloudSyncDeferred)
            assertNull(state.pendingVaultReconciliation)
        }

    @Test
    fun `no cloud vault bootstrap failure still starts sync`() =
        runTest(testDispatcher) {
            stubAuthenticatedExistingVaultUnlock()
            fixture.detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.NoCloudVault)
            fixture.bootstrapCloudVaultFromLocalUseCase.result =
                Result.failure(IllegalStateException("bootstrap boom"))

            val viewModel = fixture.createViewModel()
            advanceUntilIdle()
            viewModel.unlockVault("password")
            advanceUntilIdle()

            assertTrue(events.indexOf("bootstrap") >= 0)
            assertTrue(events.indexOf("bootstrap") < events.indexOf("startSync"))
            assertEquals(listOf(true), fixture.startCloudSyncListeningUseCase.calls)
            val state = readyState(viewModel)
            assertFalse(state.isVaultLocked)
            assertFalse(state.cloudSyncDeferred)
            assertNull(state.vaultErrorMessage)
            assertNull(state.pendingVaultReconciliation)
        }

    @Test
    fun `detector failure keeps local unlock without starting sync or error`() =
        runTest(testDispatcher) {
            stubAuthenticatedExistingVaultUnlock()
            fixture.detectVaultReconciliationStateUseCase.result =
                Result.failure(IllegalStateException("detector boom"))

            val viewModel = fixture.createViewModel()
            advanceUntilIdle()
            viewModel.unlockVault("password")
            advanceUntilIdle()

            assertTrue(fixture.startCloudSyncListeningUseCase.calls.isEmpty())
            assertTrue(fixture.syncOrchestrator.startCalls.isEmpty())
            assertEquals(0, fixture.cloudSyncPort.count("startListening"))
            val state = readyState(viewModel)
            assertFalse(state.isVaultLocked)
            assertFalse(state.cloudSyncDeferred)
            assertNull(state.vaultErrorMessage)
            assertNull(state.pendingVaultReconciliation)
        }

    @Test
    fun `password mismatch defers sync without error and without starting listener`() =
        runTest(testDispatcher) {
            stubAuthenticatedExistingVaultUnlock()
            fixture.detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.PasswordMismatch)

            val viewModel = fixture.createViewModel()
            advanceUntilIdle()
            viewModel.unlockVault("password")
            advanceUntilIdle()

            assertTrue(fixture.startCloudSyncListeningUseCase.calls.isEmpty())
            assertTrue(fixture.syncOrchestrator.startCalls.isEmpty())
            assertEquals(0, fixture.cloudSyncPort.count("startListening"))
            assertFalse(events.contains("startSync"))
            val state = readyState(viewModel)
            assertFalse(state.isVaultLocked)
            assertTrue(state.cloudSyncDeferred)
            assertNull(state.vaultErrorMessage)
            assertNull(state.pendingVaultReconciliation)
        }

    @Test
    fun `mismatch requires clobber does not start sync or adopt`() =
        runTest(testDispatcher) {
            stubAuthenticatedExistingVaultUnlock()
            val payload =
                VaultReconciliationOutcome.MismatchRequiresClobber(
                    cloudDek = ByteArray(32) { 0xCC.toByte() },
                    cloudSalt = "cloud-salt",
                    cloudWrappedDek = "cloud-wrapped",
                    cloudVerification = null,
                )
            fixture.detectVaultReconciliationStateUseCase.result = Result.success(payload)

            val viewModel = fixture.createViewModel()
            advanceUntilIdle()
            viewModel.unlockVault("password")
            advanceUntilIdle()

            assertTrue(fixture.startCloudSyncListeningUseCase.calls.isEmpty())
            assertTrue(fixture.syncOrchestrator.startCalls.isEmpty())
            assertTrue(fixture.adoptCloudVaultUseCase.calls.isEmpty())
            assertFalse(events.contains("startSync"))
            val state = readyState(viewModel)
            assertFalse(state.isVaultLocked)
            assertNull(state.vaultErrorMessage)
            assertTrue(state.pendingVaultReconciliation != null)
        }

    @Test
    fun `confirm adopt runs adoption before starting sync without upload`() =
        runTest(testDispatcher) {
            stubAuthenticatedExistingVaultUnlock()
            val payload =
                VaultReconciliationOutcome.MismatchRequiresClobber(
                    cloudDek = ByteArray(32) { 0xCC.toByte() },
                    cloudSalt = "cloud-salt",
                    cloudWrappedDek = "cloud-wrapped",
                    cloudVerification = null,
                )
            fixture.detectVaultReconciliationStateUseCase.result = Result.success(payload)

            val viewModel = fixture.createViewModel()
            advanceUntilIdle()
            viewModel.unlockVault("password")
            advanceUntilIdle()
            viewModel.confirmAdoptCloud()
            advanceUntilIdle()

            assertEquals(listOf(payload), fixture.adoptCloudVaultUseCase.calls)
            assertTrue(events.indexOf("adopt") >= 0)
            assertTrue(events.indexOf("adopt") < events.indexOf("startSync"))
            assertEquals(listOf(false), fixture.startCloudSyncListeningUseCase.calls)
            val state = readyState(viewModel)
            assertNull(state.pendingVaultReconciliation)
            assertFalse(state.cloudSyncDeferred)
        }

    @Test
    fun `confirm adopt then sync start failure defers sync with error message`() =
        runTest(testDispatcher) {
            stubAuthenticatedExistingVaultUnlock()
            val payload =
                VaultReconciliationOutcome.MismatchRequiresClobber(
                    cloudDek = ByteArray(32) { 0xCC.toByte() },
                    cloudSalt = "cloud-salt",
                    cloudWrappedDek = "cloud-wrapped",
                    cloudVerification = null,
                )
            fixture.detectVaultReconciliationStateUseCase.result = Result.success(payload)
            fixture.startCloudSyncListeningUseCase.result =
                StartCloudSyncResult.Failed(IllegalStateException("sync boom"))

            val viewModel = fixture.createViewModel()
            advanceUntilIdle()
            viewModel.unlockVault("password")
            advanceUntilIdle()
            viewModel.confirmAdoptCloud()
            advanceUntilIdle()

            assertEquals(listOf(payload), fixture.adoptCloudVaultUseCase.calls)
            assertEquals(listOf(false), fixture.startCloudSyncListeningUseCase.calls)
            val state = readyState(viewModel)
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
            assertFalse(state.isBiometricUnlockPossible)
        }
}
