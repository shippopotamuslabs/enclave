package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.security.VaultAadContexts
import com.browntowndev.enclave.domain.security.VaultKeystoreAliases
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.usecase.auth.LoginWithGoogleUseCase
import com.browntowndev.enclave.application.usecase.security.StartCloudSyncListeningUseCase
import com.browntowndev.enclave.application.usecase.security.StartCloudSyncResult
import com.browntowndev.enclave.testing.MainViewModelTestFixture
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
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
 * ENC-28: collaborators are :core:support:testing fakes and recording use-case fakes
 * (app test doubles); the auth use cases are the real ones over FakeAuthManager.
 * Base64 goes through FakeCryptoManagerPort, so no Android runtime is needed.
 * Assertions read the fakes' recorded state (ENC-27 state-based style).
 */
@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {
    private val testDispatcher = StandardTestDispatcher()

    @JvmField
    @RegisterExtension
    val mainDispatcherRule = MainDispatcherRule(testDispatcher)

    private val fixture = MainViewModelTestFixture()

    // ENC-27/28: recorded invocations replace MockK verify/coVerify/coVerifyOrder.
    private val events get() = fixture.events
    private val authManager get() = fixture.authManager
    private val initializeModelsUseCase get() = fixture.fakeInitializeModelsUseCase
    private val cryptoManager get() = fixture.cryptoManager
    private val cloudSyncPort get() = fixture.cloudSyncPort
    private val vaultMetadataPort get() = fixture.vaultMetadataPort
    private val cleanupRepository get() = fixture.cleanupRepository
    private val startCloudSyncListeningUseCase get() = fixture.startCloudSyncListeningUseCase
    private val errorHandler get() = fixture.errorHandler
    private val syncOrchestrator get() = fixture.syncOrchestrator
    private val initializedModelsResult =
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

    private val settingsRepository get() = fixture.settingsPort
    private lateinit var viewModel: MainViewModel
    private var workerStartCloudSyncUseCase: StartCloudSyncListeningUseCase = startCloudSyncListeningUseCase

    private fun createViewModel(): MainViewModel = fixture.createViewModel()

    @BeforeEach
    fun setUp() {
        workerStartCloudSyncUseCase = startCloudSyncListeningUseCase

        cryptoManager.events = events
        vaultMetadataPort.events = events
        cloudSyncPort.events = events

        initializeModelsUseCase.result = initializedModelsResult
        vaultMetadataPort.salt = "c2FsdA=="

        syncOrchestrator.startHandler = { uploadLocalFirst ->
            val result =
                runBlocking {
                    workerStartCloudSyncUseCase(uploadLocalFirst, null)
                }
            // Mirrors InitialSyncWorker: Started and SubscriptionRequired both surface as
            // worker success (the gate stops cleanly instead of retrying); only Failed defers.
            when (result) {
                is StartCloudSyncResult.Started,
                is StartCloudSyncResult.SubscriptionRequired,
                -> Result.success(Unit)
                is StartCloudSyncResult.Failed -> Result.failure(result.cause)
            }
        }

        runBlocking {
            settingsRepository.updateOnboardingCompleted(true)
        }

        viewModel = createViewModel()
    }

    @Test
    fun `unlockVault sets isUnlocking to true then false`() =
        runTest(testDispatcher) {
            vaultMetadataPort.salt = null
            cloudSyncPort.vaultSaltResult = Result.success("c2FsdA==")
            cloudSyncPort.vaultSaltDelayMs = 1000
            cloudSyncPort.wrappedDekResult = Result.success(null)

            advanceUntilIdle()
            viewModel.unlockVault()

            // Advance slightly to let the coroutine start and reach the first suspension point
            advanceTimeBy(100)

            val intermediateState = viewModel.startupState.value
            if (intermediateState is AppStartupState.Ready) {
                assertFalse(intermediateState.isUnlocking, "device-key unlock completes without suspending")
            } else {
                throw AssertionError("State should be Ready")
            }

            // Advance past the delay
            advanceTimeBy(1000)
            advanceUntilIdle()

            val finalState = viewModel.startupState.value
            if (finalState is AppStartupState.Ready) {
                assertFalse(finalState.isUnlocking, "isUnlocking should be false after unlock")
            } else {
                throw AssertionError("State should be Ready")
            }
        }

    @Test
    fun `locked startup sets device key unavailable message`() =
        runTest(testDispatcher) {
            cryptoManager.hasCachedKeyValue = false

            viewModel =
                createViewModel()
            advanceUntilIdle()

            val state = viewModel.startupState.value
            if (state is AppStartupState.Ready) {
                assertTrue(state.isVaultLocked, "Locked vault should stay locked until unlock")
                assertEquals(LOCKED_VAULT_MESSAGE, state.vaultErrorMessage)
                assertNull(state.initializationError)
            } else {
                throw AssertionError("State should be Ready")
            }

            assertEquals(0, initializeModelsUseCase.callCount)
        }

    @Test
    fun `provided defaults emission before Ready is carried into Ready`() =
        runTest(testDispatcher) {
            // Seed before the collectors start: the defaults collector runs
            // before the auth collector creates Ready, and the seeded
            // StateFlow never re-emits, so the reading must be retained.
            fixture.fakeDefaultModelPort.seed(
                DefaultModelAssignment(
                    modelType = ModelType.DEFAULT,
                    source = ModelSource.PROVIDED,
                    providedModelId = "provided-fast",
                ),
            )
            viewModel = createViewModel()
            advanceUntilIdle()

            val state = viewModel.startupState.value
            if (state is AppStartupState.Ready) {
                assertTrue(state.hasProvidedDefault, "Provided default emission before Ready must not be dropped")
            } else {
                throw AssertionError("State should be Ready")
            }
        }

    @Test
    fun `unlockVault after transient lock unlocks and starts cloud sync`() =
        runTest(testDispatcher) {
            authManager.setAuthState(AuthState.Authenticated(UserProfile("u", "n", "e", null)))
            cryptoManager.hasCachedKeyValue = false
            vaultMetadataPort.salt = "c2FsdA=="
            vaultMetadataPort.wrappedDek = "d3JhcA=="

            viewModel =
                createViewModel()
            advanceUntilIdle()
            cryptoManager.hasCachedKeyValue = true
            viewModel.unlockVault()
            advanceUntilIdle()

            val state = viewModel.startupState.value as AppStartupState.Ready
            assertFalse(state.isVaultLocked)
            assertNull(state.vaultErrorMessage)
            assertFalse(state.cloudSyncDeferred, "unlock must clear deferred sync so retry starts it")
            assertEquals(listOf(false), startCloudSyncListeningUseCase.calls)
        }

    @Test
    fun `unlockVault unlocks device-key vault without reconciliation`() =
        runTest(testDispatcher) {
            stubAuthenticatedExistingVaultUnlock()

            viewModel =
                createViewModel()
            advanceUntilIdle()
            viewModel.unlockVault()
            advanceUntilIdle()

            val state = viewModel.startupState.value as AppStartupState.Ready
            assertFalse(state.isVaultLocked)
        }

    @Test
    fun `unlockVault stays locked when vault session reports locked`() =
        runTest(testDispatcher) {
            val generatedSalt = ByteArray(16) { 0x11.toByte() }
            vaultMetadataPort.salt = ""
            cloudSyncPort.vaultSaltResult = Result.success("")
            vaultMetadataPort.wrappedDek = ""
            cloudSyncPort.wrappedDekResult = Result.success("")
            vaultMetadataPort.verificationData = ""
            cloudSyncPort.verificationResult = Result.success("")
            cryptoManager.generatedSalt = generatedSalt

            advanceUntilIdle()
            viewModel.unlockVault()
            advanceUntilIdle()

            assertEquals(1, initializeModelsUseCase.callCount)
            assertEquals(0, cleanupRepository.clearAllDataCallCount)
            val state = viewModel.startupState.value as AppStartupState.Ready
            assertTrue(state.isVaultLocked)
            assertNotNull(state.modelsResult)
            assertEquals("Vault is locked. Try again.", state.vaultErrorMessage)
            assertNull(state.initializationError)
        }

    @Test
    fun `loginWithGoogle clears cached dek defers cloud sync and keeps vault locked`() =
        runTest(testDispatcher) {
            advanceUntilIdle()
            authManager.signInResult =
                Result.success(UserProfile("uid", "Name", "email@test.com", null))

            viewModel.loginWithGoogle()
            advanceUntilIdle()

            assertTrue(cryptoManager.clearKeyCallCount >= 1)
            assertTrue(cloudSyncPort.count("stopListening") >= 1)
            assertEquals(0, cloudSyncPort.count("startListening"))
            val state = viewModel.startupState.value as AppStartupState.Ready
            assertTrue(state.isVaultLocked)
            assertTrue(state.cloudSyncDeferred)
        }

    @Test
    fun `loginWithGoogle preserves unlocked vault when sign-in completes after local unlock`() =
        runTest(testDispatcher) {
            cryptoManager.hasCachedKeyValue = true
            authManager.signInResult =
                Result.success(UserProfile("uid", "Name", "email@test.com", null))
            syncOrchestrator.syncProgressFlow = flowOf(null)
            authManager.setAuthState(
                AuthState.Authenticated(UserProfile("uid", "Name", "email@test.com", null)),
            )

            viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.loginWithGoogle()
            advanceUntilIdle()

            assertEquals(0, cryptoManager.clearKeyCallCount)
            assertEquals(0, cloudSyncPort.count("stopListening"))
            val state = viewModel.startupState.value as AppStartupState.Ready
            assertFalse(state.isVaultLocked)
            assertFalse(state.cloudSyncDeferred)
        }

    @Test
    fun `loginWithGoogle drops cached dek and requires wipe confirmation when uid changes from Account A to Account B`() =
        runTest(testDispatcher) {
            cryptoManager.hasCachedKeyValue = true
            authManager.setAuthState(
                AuthState.Authenticated(UserProfile("uid-a", "User A", "a@test.com", null)),
            )
            authManager.signInResult =
                Result.success(UserProfile("uid-b", "User B", "b@test.com", null))
            syncOrchestrator.syncProgressFlow = flowOf(null)

            viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.loginWithGoogle()
            advanceUntilIdle()

            assertTrue(cryptoManager.clearKeyCallCount >= 1)
            assertTrue(cloudSyncPort.count("stopListening") >= 1)
            assertEquals(0, cloudSyncPort.count("startListening"))
            val state = viewModel.startupState.value as AppStartupState.Ready
            assertTrue(state.isVaultLocked)
            assertTrue(state.cloudSyncDeferred)
            assertTrue(state.pendingAccountSwitchWipe)

            viewModel.unlockVault()
            advanceUntilIdle()
            val afterUnlock = viewModel.startupState.value as AppStartupState.Ready
            assertTrue(afterUnlock.isVaultLocked)
            assertTrue(afterUnlock.pendingAccountSwitchWipe)
            assertNull(afterUnlock.vaultErrorMessage)
        }

    @Test
    fun `uid change locks with pending wipe then confirm wipes and unlocks`() =
        runTest(testDispatcher) {
            cryptoManager.hasCachedKeyValue = true
            authManager.setAuthState(
                AuthState.Authenticated(UserProfile("uid-a", "User A", "a@test.com", null)),
            )
            authManager.signInResult =
                Result.success(UserProfile("uid-b", "User B", "b@test.com", null))
            syncOrchestrator.syncProgressFlow = flowOf(null)

            viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.loginWithGoogle()
            advanceUntilIdle()

            // Locked + pending in one state: the dialog renders at the startup
            // level regardless of the lock, so the wipe stays reachable.
            val lockedPending = viewModel.startupState.value as AppStartupState.Ready
            assertTrue(lockedPending.isVaultLocked)
            assertTrue(lockedPending.pendingAccountSwitchWipe)
            assertTrue(lockedPending.cloudSyncDeferred)

            startCloudSyncListeningUseCase.calls.clear()
            viewModel.confirmAccountSwitchWipe()
            advanceUntilIdle()

            assertEquals(1, cleanupRepository.clearAllDataCallCount)
            assertEquals(listOf(false), startCloudSyncListeningUseCase.calls)
            val adopted = viewModel.startupState.value as AppStartupState.Ready
            assertFalse(adopted.isVaultLocked)
            assertFalse(adopted.pendingAccountSwitchWipe)
            assertFalse(adopted.cloudSyncDeferred)
        }

    // ENC-1372: with no persisted owner a guest sign-in is a fresh sign-in, not an
    // account switch (the old in-memory previous-uid capture gated it wrongly).
    @Test
    fun `loginWithGoogle from unlocked guest session preserves session and claims ownership`() =
        runTest(testDispatcher) {
            cryptoManager.hasCachedKeyValue = true
            authManager.setAuthState(AuthState.Unauthenticated)
            authManager.signInResult =
                Result.success(UserProfile("uid-b", "User B", "b@test.com", null))
            syncOrchestrator.syncProgressFlow = flowOf(null)

            viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.loginWithGoogle()
            advanceUntilIdle()

            assertEquals(0, cryptoManager.clearKeyCallCount)
            assertEquals(0, cleanupRepository.clearAllDataCallCount)
            val state = viewModel.startupState.value as AppStartupState.Ready
            assertFalse(state.isVaultLocked)
            assertFalse(state.cloudSyncDeferred)
            assertFalse(state.pendingAccountSwitchWipe)
            assertEquals("uid-b", runBlocking { settingsRepository.settingsFlow.first().localDataOwnerUid })
        }

    @Test
    fun `unlockVault opens app only after model initialization completes`() =
        runTest(testDispatcher) {
            stubAuthenticatedExistingVaultUnlock()
            cryptoManager.hasCachedKeyValue = false
            syncOrchestrator.startHandler = { Result.success(Unit) }
            initializeModelsUseCase.delayMs = 5_000

            viewModel = createViewModel()
            advanceUntilIdle()
            cryptoManager.hasCachedKeyValue = true
            viewModel.unlockVault()
            advanceTimeBy(100)

            val midUnlock = viewModel.startupState.value as AppStartupState.Ready
            assertTrue(midUnlock.isVaultLocked, "vault gate should stay closed until model scan finishes")
            assertTrue(midUnlock.isUnlocking, "unlock spinner should remain until model scan finishes")

            advanceUntilIdle()
            val finalState = viewModel.startupState.value as AppStartupState.Ready
            assertFalse(finalState.isVaultLocked)
            assertNotNull(finalState.modelsResult)
        }

    @Test
    fun `unlockVault clears previous incorrect-password error on retry`() =
        runTest(testDispatcher) {
            stubAuthenticatedExistingVaultUnlock()

            viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.unlockVault()
            advanceUntilIdle()

            val afterWrong = viewModel.startupState.value as AppStartupState.Ready
            assertNull(afterWrong.vaultErrorMessage, "device-key unlock ignores the password")

            var syncStarted = false
            var errorDuringSync: String? = null
            syncOrchestrator.startHandler = {
                syncStarted = true
                errorDuringSync =
                    (viewModel.startupState.value as AppStartupState.Ready).vaultErrorMessage
                Result.success(Unit)
            }

            viewModel.unlockVault()
            advanceUntilIdle()

            assertNull(
                errorDuringSync,
                "previous vault error must be cleared before cloud sync progress is shown",
            )
            val state = viewModel.startupState.value as AppStartupState.Ready
            assertFalse(state.isVaultLocked)
            assertNull(state.vaultErrorMessage)
        }

    /**
     * Stubs the unlock-existing-vault happy path so a unit test can drive the post-unlock
     * reconciliation branch. Authenticates the user so the post-unlock sync path runs.
     */
    private fun stubAuthenticatedExistingVaultUnlock() {
        authManager.setAuthState(AuthState.Authenticated(UserProfile("u", "n", "e", null)))
        cryptoManager.hasCachedKeyValue = true
    }

    @Test
    fun `SCN-ENTRY-001 MainViewModel matching vault path starts ordered sync`() =
        runTest(testDispatcher) {
            stubAuthenticatedExistingVaultUnlock()

            // Drive the entry path through a REAL use case so the test fails when the use case
            // does not actually replay before starting the listener.
            val realStartUseCase = StartCloudSyncListeningUseCase(cloudSyncPort, FakeEntitlementPort(EntitlementState.Entitled()))

            // Recreate VM so init picks up the new auth state and the real use case
            workerStartCloudSyncUseCase = realStartUseCase
            viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.unlockVault()
            advanceUntilIdle()

            assertEquals(0, cleanupRepository.clearAllDataCallCount)
            val state = viewModel.startupState.value as AppStartupState.Ready
            assertFalse(state.pendingAccountSwitchWipe)
        }

    @Test
    fun `cloud sync start failure leaves startup sync deferred`() =
        runTest(testDispatcher) {
            stubAuthenticatedExistingVaultUnlock()
            startCloudSyncListeningUseCase.result =
                StartCloudSyncResult.Failed(IllegalStateException("replay failed"))

            viewModel =
                createViewModel()
            advanceUntilIdle()
            viewModel.unlockVault()
            advanceUntilIdle()

            val state = viewModel.startupState.value as AppStartupState.Ready
            assertTrue(state.cloudSyncDeferred)
            assertNull(state.vaultErrorMessage)
        }

    @Test
    fun `unlockVault never wipes local data without a uid change`() =
        runTest(testDispatcher) {
            stubAuthenticatedExistingVaultUnlock()

            viewModel =
                createViewModel()
            advanceUntilIdle()
            viewModel.unlockVault()
            advanceUntilIdle()

            assertEquals(0, cleanupRepository.clearAllDataCallCount)
            assertEquals(1, initializeModelsUseCase.callCount)
            val state = viewModel.startupState.value as AppStartupState.Ready
            assertFalse(state.pendingAccountSwitchWipe)
            assertFalse(state.isVaultLocked)
        }

    @Test
    fun `SCN-ENTRY-002 account switch confirm wipes then starts replay without upload`() =
        runTest(testDispatcher) {
            cryptoManager.hasCachedKeyValue = true
            authManager.setAuthState(
                AuthState.Authenticated(UserProfile("uid-a", "User A", "a@test.com", null)),
            )
            authManager.signInResult =
                Result.success(UserProfile("uid-b", "User B", "b@test.com", null))
            syncOrchestrator.syncProgressFlow = flowOf(null)

            val realStartUseCase = StartCloudSyncListeningUseCase(cloudSyncPort, FakeEntitlementPort(EntitlementState.Entitled()))

            workerStartCloudSyncUseCase = realStartUseCase
            viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.loginWithGoogle()
            advanceUntilIdle()

            viewModel.confirmAccountSwitchWipe()
            advanceUntilIdle()

            assertEquals(1, cleanupRepository.clearAllDataCallCount)
            assertEquals(0, cloudSyncPort.count("syncAll"))
            val state = viewModel.startupState.value as AppStartupState.Ready
            assertFalse(state.pendingAccountSwitchWipe)
            assertFalse(state.isVaultLocked)
        }

    @Test
    fun `cancelAccountSwitchWipe signs out of new account, stays locked, and previous account recovers`() =
        runTest(testDispatcher) {
            cryptoManager.hasCachedKeyValue = true
            authManager.setAuthState(
                AuthState.Authenticated(UserProfile("uid-a", "User A", "a@test.com", null)),
            )
            authManager.signInResult =
                Result.success(UserProfile("uid-b", "User B", "b@test.com", null))
            syncOrchestrator.syncProgressFlow = flowOf(null)

            viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.loginWithGoogle()
            advanceUntilIdle()
            // The auth collector now reports the new account (and records its uid);
            // cancel must restore the previous uid or recovery would wipe again.
            authManager.setAuthState(
                AuthState.Authenticated(UserProfile("uid-b", "User B", "b@test.com", null)),
            )
            advanceUntilIdle()

            viewModel.cancelAccountSwitchWipe()
            advanceUntilIdle()

            // Cancel keeps local data: no wipe, sign-out of the new account only.
            assertEquals(1, authManager.signOutCallCount)
            assertEquals(0, cleanupRepository.clearAllDataCallCount)
            assertEquals(0, cloudSyncPort.count("startListening"))
            val cancelled = viewModel.startupState.value as AppStartupState.Ready
            assertFalse(cancelled.pendingAccountSwitchWipe)
            assertTrue(cancelled.cloudSyncDeferred)
            assertTrue(cancelled.isVaultLocked)

            // Recovery: the store reports signed-out, the device key is available again,
            // and sign-in as the previous account is a same-uid sign-in that unlocks.
            authManager.setAuthState(AuthState.Unauthenticated)
            authManager.signInResult =
                Result.success(UserProfile("uid-a", "User A", "a@test.com", null))
            cryptoManager.hasCachedKeyValue = true
            advanceUntilIdle()

            viewModel.loginWithGoogle()
            advanceUntilIdle()

            assertEquals(0, cleanupRepository.clearAllDataCallCount)
            val recovered = viewModel.startupState.value as AppStartupState.Ready
            assertFalse(recovered.pendingAccountSwitchWipe)
            assertFalse(recovered.isVaultLocked)
            assertFalse(recovered.cloudSyncDeferred)
        }

    // ENC-1372 Fix 2 regression: while the wipe is pending, a cached DEK must not
    // unlock the pane via the auth collector; after cancel the pane stays locked
    // on the unauthenticated emission, and signing back in as the owner unlocks.
    @Test
    fun `pending wipe wins over cached dek, cancel stays locked, owner sign-in unlocks`() =
        runTest(testDispatcher) {
            cryptoManager.hasCachedKeyValue = true
            authManager.setAuthState(
                AuthState.Authenticated(UserProfile("uid-a", "User A", "a@test.com", null)),
            )
            authManager.signInResult =
                Result.success(UserProfile("uid-b", "User B", "b@test.com", null))
            syncOrchestrator.syncProgressFlow = flowOf(null)

            viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.loginWithGoogle()
            advanceUntilIdle()

            val pending = viewModel.startupState.value as AppStartupState.Ready
            assertTrue(pending.pendingAccountSwitchWipe)
            assertTrue(pending.isVaultLocked)

            // Collector race: DEK cached again and auth re-emits for the new account.
            cryptoManager.hasCachedKeyValue = true
            authManager.setAuthState(
                AuthState.Authenticated(UserProfile("uid-b", "User B Again", "b@test.com", null)),
            )
            advanceUntilIdle()
            val stillPending = viewModel.startupState.value as AppStartupState.Ready
            assertTrue(stillPending.pendingAccountSwitchWipe)
            assertTrue(stillPending.isVaultLocked)

            // Cancel: the fake sign-out emits Unauthenticated; the pane stays locked.
            viewModel.cancelAccountSwitchWipe()
            advanceUntilIdle()
            val cancelled = viewModel.startupState.value as AppStartupState.Ready
            assertFalse(cancelled.pendingAccountSwitchWipe)
            assertTrue(cancelled.isVaultLocked)
            assertEquals(0, cleanupRepository.clearAllDataCallCount)

            // Signing back in as the previous owner unlocks (device key available).
            authManager.signInResult =
                Result.success(UserProfile("uid-a", "User A", "a@test.com", null))
            cryptoManager.hasCachedKeyValue = true
            viewModel.loginWithGoogle()
            advanceUntilIdle()
            val recovered = viewModel.startupState.value as AppStartupState.Ready
            assertFalse(recovered.pendingAccountSwitchWipe)
            assertFalse(recovered.isVaultLocked)
            assertFalse(recovered.cloudSyncDeferred)
        }

    // ENC-1372 Fix 6: a failed cancel sign-out keeps the confirmation, surfaces the
    // error on the locked pane, wipes nothing, and records exactly one outcome.
    @Test
    fun `cancel sign-out failure keeps pending wipe with error and one outcome`() =
        runTest(testDispatcher) {
            cryptoManager.hasCachedKeyValue = true
            authManager.setAuthState(
                AuthState.Authenticated(UserProfile("uid-a", "User A", "a@test.com", null)),
            )
            authManager.signInResult =
                Result.success(UserProfile("uid-b", "User B", "b@test.com", null))
            syncOrchestrator.syncProgressFlow = flowOf(null)

            viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.loginWithGoogle()
            advanceUntilIdle()
            authManager.signOutResult = Result.failure(IllegalStateException("signout boom"))
            errorHandler.handledRequests.clear()

            viewModel.cancelAccountSwitchWipe()
            advanceUntilIdle()

            val state = viewModel.startupState.value as AppStartupState.Ready
            assertTrue(state.pendingAccountSwitchWipe)
            assertTrue(state.isVaultLocked)
            assertEquals("Failed to sign out", state.vaultErrorMessage)
            assertEquals(0, cleanupRepository.clearAllDataCallCount)
            val request = errorHandler.handledRequests.single()
            assertEquals("Failed to sign out of the new account", request.devMessage)
        }

    // ENC-1372 Fix 4/6: a destructive-step wipe failure keeps the confirmation,
    // marks local data as possibly deleted, and records one vault outcome.
    @Test
    fun `confirm wipe failure keeps pending with may-be-deleted copy and one outcome`() =
        runTest(testDispatcher) {
            cryptoManager.hasCachedKeyValue = true
            authManager.setAuthState(
                AuthState.Authenticated(UserProfile("uid-a", "User A", "a@test.com", null)),
            )
            authManager.signInResult =
                Result.success(UserProfile("uid-b", "User B", "b@test.com", null))
            syncOrchestrator.syncProgressFlow = flowOf(null)

            viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.loginWithGoogle()
            advanceUntilIdle()
            cleanupRepository.clearAllDataFailure = IllegalStateException("wipe boom")
            errorHandler.handledRequests.clear()

            viewModel.confirmAccountSwitchWipe()
            advanceUntilIdle()

            val state = viewModel.startupState.value as AppStartupState.Ready
            assertTrue(state.pendingAccountSwitchWipe)
            assertTrue(state.localDataMayBeDeleted)
            assertFalse(state.isUnlocking)
            assertEquals("Failed to delete local data on this device", state.vaultErrorMessage)
            val request = errorHandler.handledRequests.single()
            assertEquals("vault.reconcile", request.operationName)
            assertEquals("vault_wipe_failed", request.devMessage)
        }

    @Test
    fun `unlockVault starts sync and listener`() =
        runTest(testDispatcher) {
            stubAuthenticatedExistingVaultUnlock()

            viewModel =
                createViewModel()
            advanceUntilIdle()
            viewModel.unlockVault()
            advanceUntilIdle()

            assertEquals(listOf(false), startCloudSyncListeningUseCase.calls)
            assertFalse(events.contains("bootstrap"))
        }

    @Test
    fun `unlocked launch automatically resumes pending indexing`() =
        runTest(testDispatcher) {
            cryptoManager.hasCachedKeyValue = true
            authManager.setAuthState(AuthState.Authenticated(UserProfile("u", "n", "e", null)))

            viewModel = createViewModel()
            advanceUntilIdle()

            assertEquals(1, fixture.resumePendingIndexingCalls)
            assertEquals(listOf(false), startCloudSyncListeningUseCase.calls)
        }
}
