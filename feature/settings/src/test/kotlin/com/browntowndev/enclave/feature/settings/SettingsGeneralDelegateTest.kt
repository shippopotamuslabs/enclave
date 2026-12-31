package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.security.LocalDataOwner
import com.browntowndev.enclave.application.usecase.security.StartCloudSyncResult
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.application.usecase.security.StartInitialSyncUseCase
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeBiometricPort
import com.browntowndev.enclave.core.testing.FakeCleanupRepository
import com.browntowndev.enclave.core.testing.FakeVaultMetadataPort
import com.browntowndev.enclave.domain.model.settings.AppTheme
import com.browntowndev.enclave.domain.model.settings.DictationStyle
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class SettingsGeneralDelegateTest {
    private val preferencesUseCases = FakeSettingsPreferencesUseCases()
    private val authUseCases = FakeSettingsAuthUseCases()
    private val errorHandler = FakeViewModelErrorHandler()
    private val vaultFlowEvents = mutableListOf<String>()
    private val startInitialSyncUseCase = FakeStartInitialSyncUseCase(vaultFlowEvents)
    private val cryptoManager = FakeCryptoManagerPort()
    private val vaultMetadataPort = FakeVaultMetadataPort()
    private val cloudSyncPort = FakeCloudSyncPort()
    private val cleanupRepository = FakeCleanupRepository()
    private val biometricPort = FakeBiometricPort()
    private val transientState = SettingsTransientStateHolder()
    private val settingsPort = FakeSettingsPort()
    private val localDataOwner = LocalDataOwner(settingsPort)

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
                        biometricPort = biometricPort,
                        startInitialSyncUseCase = startInitialSyncUseCase,
                    ),
                    transientState = transientState,
                    localDataOwner = localDataOwner,
                )
    }

    // ENC-1371: sheetless path — sign in, prepare, start sync in one call.
    private fun TestScope.signInAndStartSync(target: SettingsGeneralDelegate = delegate) {
        authUseCases.loginWithGoogle.result =
            Result.success(UserProfile(uid = "uid-1", displayName = null, email = null, photoUrl = null))
        target.onLoginWithGoogle(this)
        advanceUntilIdle()
    }

    @Test
    fun `transcription mode change persists when signed in`() =
        runTest {
            authUseCases.getAuthState.authState.value =
                AuthState.Authenticated(UserProfile(uid = "uid-1", displayName = null, email = null, photoUrl = null))

            delegate.onTranscriptionModeChange(this, TranscriptionMode.CLOUD)
            advanceUntilIdle()

            assertEquals(listOf(TranscriptionMode.CLOUD), preferencesUseCases.updateTranscriptionMode.calls)
        }

    @Test
    fun `cloud transcription mode is blocked while signed out`() =
        runTest {
            // FakeGetAuthStateUseCase defaults to Loading (not authenticated).
            delegate.onTranscriptionModeChange(this, TranscriptionMode.CLOUD)
            advanceUntilIdle()

            assertTrue(preferencesUseCases.updateTranscriptionMode.calls.isEmpty())

            delegate.onTranscriptionModeChange(this, TranscriptionMode.LOCAL)
            advanceUntilIdle()

            assertEquals(listOf(TranscriptionMode.LOCAL), preferencesUseCases.updateTranscriptionMode.calls)
        }

    @Test
    fun `dictation style change persists`() =
        runTest {
            delegate.onDictationStyleChange(this, DictationStyle.POLISHED)
            advanceUntilIdle()

            assertEquals(listOf(DictationStyle.POLISHED), preferencesUseCases.updateDictationStyle.calls)
        }

    @Test
    fun `google sign-in clears cached dek and stops cloud listeners before sync starts`() =
        runTest {
            signInAndStartSync()

            assertEquals(1, cryptoManager.clearKeyCallCount)
            assertEquals(1, cloudSyncPort.count("stopListening"))
            assertEquals(0, cloudSyncPort.count("startListening"))
        }

    @Test
    fun `sign-in starts sync and never wipes local data`() =
        runTest {
            signInAndStartSync()

            assertEquals(listOf(false), startInitialSyncUseCase.calls)
            assertEquals(0, cleanupRepository.clearAllDataCallCount)
            assertFalse(transientState.pendingAccountSwitchWipe.value)
        }

    @Test
    fun `sign-in with no local vault material starts sync`() =
        runTest {
            startInitialSyncUseCase.result = StartCloudSyncResult.Started

            signInAndStartSync()

            assertEquals(listOf(false), startInitialSyncUseCase.calls)
            assertEquals(0, cloudSyncPort.count("startListening"))
            assertEquals(0, cleanupRepository.clearAllDataCallCount)
        }

    @Test
    fun `sign-in starts cloud sync (sheetless)`() =
        runTest {
            signInAndStartSync()

            assertEquals(listOf("startSync"), vaultFlowEvents)
        }

    @Test
    fun `sign-in starts sync without password check (sheetless)`() =
        runTest {
            signInAndStartSync()

            assertEquals(listOf(false), startInitialSyncUseCase.calls)
        }

    @Test
    fun `sync start failure surfaces snackbar error (sheetless)`() =
        runTest {
            startInitialSyncUseCase.result = StartCloudSyncResult.Failed(IllegalStateException("replay failed"))

            signInAndStartSync()

            assertEquals(listOf("Failed to start cloud sync"), errorHandler.handledUserMessages)
            assertEquals(listOf(false), startInitialSyncUseCase.calls)
        }

    @Test
    fun `sync subscription required surfaces distinct message (sheetless)`() =
        runTest {
            startInitialSyncUseCase.result = StartCloudSyncResult.SubscriptionRequired

            signInAndStartSync()

            assertEquals(listOf("Cloud sync needs an Enclave subscription."), errorHandler.handledUserMessages)
            assertEquals(listOf(false), startInitialSyncUseCase.calls)
        }

    @Test
    fun `SCN-ENTRY-003 settings sign-in starts ordered sync (sheetless)`() =
        runTest {
            val salt = ByteArray(16) { 0x11 }
            val wrappedDek = ByteArray(32) { 0x22 }
            // Drive the entry path through a REAL use case so the test fails when the use case
            // does not actually replay before starting the listener.
            cloudSyncPort.syncRemoteResult =
                Result.success(
                    com.browntowndev.enclave.domain.model.sync.CloudSyncEventReplayResult(
                        eventsApplied = 0,
                        lastAppliedSequence = 0,
                        hasMore = false,
                    ),
                )
            val syncOrchestrator =
                com.browntowndev.enclave.core.testing
                    .FakeSyncOrchestrator()
            val realStartUseCase =
                StartInitialSyncUseCase(
                    syncOrchestrator,
                    com.browntowndev.enclave.core.testing.FakeEntitlementPort(
                        com.browntowndev.enclave.domain.model.entitlement.EntitlementState
                            .Entitled(),
                    ),
                    com.browntowndev.enclave.core.testing
                        .FakeEmbeddingRegenerationEnqueuePort(),
                )
            val realDelegate =
                SettingsGeneralDelegate(
                    preferencesUseCases = preferencesUseCases,
                    authUseCases = authUseCases,
                    errorHandler = errorHandler,
                    vaultReconciler =
                        com.browntowndev.enclave.application.usecase.security.VaultReconciler(
                            cryptoManager = cryptoManager,
                            cloudSyncPort = cloudSyncPort,
                            cleanupPort = cleanupRepository,
                            biometricPort = biometricPort,
                            startInitialSyncUseCase = realStartUseCase,
                        ),
                        transientState = transientState,
                        localDataOwner = localDataOwner,
                    )

            vaultMetadataPort.salt = "salt-b64"
            vaultMetadataPort.wrappedDek = "wrapped-b64"
            cryptoManager.decodeBase64Override = { encoded ->
                when (encoded) {
                    "salt-b64" -> salt
                    "wrapped-b64" -> wrappedDek
                    else -> ByteArray(0)
                }
            }

            signInAndStartSync(realDelegate)

            assertEquals(0, cleanupRepository.clearAllDataCallCount)
            assertEquals(listOf(false), syncOrchestrator.startCalls)

        }

    @Test
    fun `onRetrySyncAndIndexing delegates to startInitialSyncUseCase retrySyncAndIndexing`() =
        runTest {
            delegate.onRetrySyncAndIndexing(this)
            advanceUntilIdle()

            assertEquals(1, startInitialSyncUseCase.retryCount)
        }

    @Test
    fun `theme update throw records bounded error context (ENC-1184)`() =
        runTest {
            preferencesUseCases.updateTheme.failure = IllegalStateException("prefs boom")
            delegate.onThemeChange(CoroutineScope(coroutineContext + SupervisorJob()), AppTheme.DARK)
            advanceUntilIdle()

            val request = errorHandler.handledRequests.single()
            assertEquals("settings.general.theme.update", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals("Failed to update theme", request.devMessage)
        }

    @Test
    fun `google sign-in failure records auth error type (ENC-1184)`() =
        runTest {
            delegate.onLoginWithGoogle(CoroutineScope(coroutineContext + SupervisorJob()))
            advanceUntilIdle()

            val request = errorHandler.handledRequests.single()
            assertEquals("auth.google.signin", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, request.errorType)
            assertEquals("Failed to sign in with Google", request.devMessage)
        }

    // ENC-1185: one EXPECTED outcome per typed re-auth Result variant. The
    // single() assertions also pin the no-double-emit pairing: a returned
    // variant never reaches the launch handler, so exactly one record lands.

    private fun assertSingleVaultRequest(
        operationName: String,
        reason: String,
        errorType: OperationErrorType,
    ) {
        val request = errorHandler.handledRequests.single()
        assertEquals(operationName, request.operationName)
        assertEquals(FailureClassification.EXPECTED, request.classification)
        assertEquals(errorType, request.errorType)
        assertEquals(reason, request.devMessage)
    }

    @Test
    fun `wipe failure records one expected vault outcome (ENC-1185)`() =
        runTest {
            signInWithChangedUid()
            cleanupRepository.clearAllDataFailure = IllegalStateException("wipe boom")

            delegate.onConfirmAccountSwitchWipe(this)
            advanceUntilIdle()

            assertSingleVaultRequest("vault.reconcile", "vault_wipe_failed", OperationErrorType.HTTP_5XX)
            assertTrue(transientState.pendingAccountSwitchWipe.value)
        }

    @Test
    fun `sync subscription required records one expected vault outcome (ENC-1185)`() =
        runTest {
            startInitialSyncUseCase.result = StartCloudSyncResult.SubscriptionRequired
            signInAndStartSync()
            assertSingleVaultRequest("vault.reconcile", "vault_sync_subscription_required", OperationErrorType.AUTH_NOT_ENTITLED)
        }

    @Test
    fun `sync failed records one expected vault outcome (ENC-1185)`() =
        runTest {
            startInitialSyncUseCase.result = StartCloudSyncResult.Failed(IllegalStateException("sync boom"))
            signInAndStartSync()
            assertSingleVaultRequest("vault.reconcile", "vault_sync_failed", OperationErrorType.HTTP_5XX)
        }

    // ENC-1371 Fix 2: subscription gate enqueues no work, so retain retry.
    @Test
    fun `subscription required sign-in retains sync retry until retry launches`() =
        runTest {
            startInitialSyncUseCase.result = StartCloudSyncResult.SubscriptionRequired

            signInAndStartSync()

            assertTrue(transientState.syncRetryRequired.value)
            assertFalse(transientState.isGoogleSignInInFlight.value)

            delegate.onRetrySyncAndIndexing(this)
            advanceUntilIdle()

            assertFalse(transientState.syncRetryRequired.value)
            assertEquals(1, startInitialSyncUseCase.retryCount)
        }

    @Test
    fun `sync started sign-in clears retained sync retry`() =
        runTest {
            startInitialSyncUseCase.result = StartCloudSyncResult.SubscriptionRequired
            signInAndStartSync()
            assertTrue(transientState.syncRetryRequired.value)

            startInitialSyncUseCase.result = StartCloudSyncResult.Started
            signInAndStartSync()

            assertFalse(transientState.syncRetryRequired.value)
        }

    @Test
    fun `sync failed sign-in does not retain sync retry`() =
        runTest {
            startInitialSyncUseCase.result = StartCloudSyncResult.Failed(IllegalStateException("sync boom"))

            signInAndStartSync()

            assertFalse(transientState.syncRetryRequired.value)
        }

    // ENC-1371 Fix 3: double-tap performs one login sequence.
    @Test
    fun `second concurrent google sign-in performs one login sequence`() =
        runTest {
            authUseCases.loginWithGoogle.result =
                Result.success(UserProfile(uid = "uid-1", displayName = null, email = null, photoUrl = null))

            delegate.onLoginWithGoogle(this)
            delegate.onLoginWithGoogle(this)
            assertTrue(transientState.isGoogleSignInInFlight.value)
            advanceUntilIdle()

            assertEquals(1, authUseCases.loginWithGoogle.callCount)
            assertFalse(transientState.isGoogleSignInInFlight.value)

            delegate.onLoginWithGoogle(this)
            advanceUntilIdle()

            assertEquals(2, authUseCases.loginWithGoogle.callCount)
        }

    // ENC-1372: sign in as a different account than the persisted local-data owner.
    private fun TestScope.signInWithChangedUid() {
        settingsPort.seed(SettingsData(localDataOwnerUid = "uid-a"))
        authUseCases.getAuthState.authState.value =
            AuthState.Authenticated(UserProfile(uid = "uid-a", displayName = null, email = null, photoUrl = null))
        authUseCases.loginWithGoogle.result =
            Result.success(UserProfile(uid = "uid-b", displayName = null, email = null, photoUrl = null))
        delegate.onLoginWithGoogle(this)
        advanceUntilIdle()
    }

    @Test
    fun `uid change sign-in raises wipe confirmation without starting sync`() =
        runTest {
            signInWithChangedUid()

            assertTrue(transientState.pendingAccountSwitchWipe.value)
            assertTrue(startInitialSyncUseCase.calls.isEmpty())
            assertEquals(0, cleanupRepository.clearAllDataCallCount)
            assertEquals(1, cryptoManager.clearKeyCallCount)
        }

    @Test
    fun `uid change confirm wipes local data then starts sync without upload`() =
        runTest {
            signInWithChangedUid()

            delegate.onConfirmAccountSwitchWipe(this)
            advanceUntilIdle()

            assertEquals(1, cleanupRepository.clearAllDataCallCount)
            assertEquals(listOf(false), startInitialSyncUseCase.calls)
            assertFalse(transientState.pendingAccountSwitchWipe.value)
            assertFalse(transientState.isAccountSwitchWipeRunning.value)
        }

    @Test
    fun `uid change cancel signs out of new account without wiping and shows snackbar`() =
        runTest {
            signInWithChangedUid()
            val snackbars = mutableListOf<String>()

            delegate.onCancelAccountSwitchWipe(this) { snackbars.add(it) }
            advanceUntilIdle()

            assertEquals(1, authUseCases.signOutWithoutLocalTeardown.callCount)
            assertEquals(0, authUseCases.logout.callCount)
            assertEquals(0, cleanupRepository.clearAllDataCallCount)
            assertTrue(startInitialSyncUseCase.calls.isEmpty())
            assertFalse(transientState.pendingAccountSwitchWipe.value)
            assertEquals(listOf("Signed out. Your local data stays on this device."), snackbars)
        }

    // ENC-1372 regression: the owner is persisted, so signing in as a different
    // account from a signed-out state still hits the wipe gate (no sync started).
    @Test
    fun `signed-out sign-in as different account than persisted owner raises wipe confirmation`() =
        runTest {
            settingsPort.seed(SettingsData(localDataOwnerUid = "uid-a"))
            authUseCases.getAuthState.authState.value = AuthState.Unauthenticated
            authUseCases.loginWithGoogle.result =
                Result.success(UserProfile(uid = "uid-b", displayName = null, email = null, photoUrl = null))

            delegate.onLoginWithGoogle(this)
            advanceUntilIdle()

            assertTrue(transientState.pendingAccountSwitchWipe.value)
            assertTrue(startInitialSyncUseCase.calls.isEmpty())
            assertEquals(0, cleanupRepository.clearAllDataCallCount)
            assertEquals(1, cryptoManager.clearKeyCallCount)
        }

    @Test
    fun `same uid sign-in starts sync without wipe confirmation`() =
        runTest {
            authUseCases.getAuthState.authState.value =
                AuthState.Authenticated(UserProfile(uid = "uid-1", displayName = null, email = null, photoUrl = null))

            signInAndStartSync()

            assertEquals(listOf(false), startInitialSyncUseCase.calls)
            assertEquals(0, cleanupRepository.clearAllDataCallCount)
            assertFalse(transientState.pendingAccountSwitchWipe.value)
        }


}
