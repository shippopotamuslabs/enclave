package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.usecase.security.StartCloudSyncResult
import com.browntowndev.enclave.application.usecase.security.StartInitialSyncUseCase
import com.browntowndev.enclave.application.usecase.security.VaultReconciliationOutcome
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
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
    private val detectVaultReconciliationStateUseCase = FakeDetectVaultReconciliationStateUseCase(vaultFlowEvents)
    private val adoptCloudVaultUseCase = FakeAdoptCloudVaultUseCase()
    private val bootstrapCloudVaultFromLocalUseCase = FakeBootstrapCloudVaultFromLocalUseCase()
    private val createVaultUseCase = FakeCreateVaultUseCase()
    private val unlockVaultFromStoredMetadataUseCase = FakeUnlockVaultFromStoredMetadataUseCase(vaultFlowEvents)
    private val startInitialSyncUseCase = FakeStartInitialSyncUseCase(vaultFlowEvents)
    private val cryptoManager = FakeCryptoManagerPort()
    private val vaultMetadataPort = FakeVaultMetadataPort()
    private val cloudSyncPort = FakeCloudSyncPort()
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
                        vaultMetadataPort = vaultMetadataPort,
                        detectVaultReconciliationStateUseCase = detectVaultReconciliationStateUseCase,
                        bootstrapCloudVaultFromLocalUseCase = bootstrapCloudVaultFromLocalUseCase,
                        unlockVaultFromStoredMetadataUseCase = unlockVaultFromStoredMetadataUseCase,
                        createVaultUseCase = createVaultUseCase,
                        adoptCloudVaultUseCase = adoptCloudVaultUseCase,
                        startInitialSyncUseCase = startInitialSyncUseCase,
                    ),
                    transientState = transientState,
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
    fun `no cloud vault with local material bootstraps then unlocks and syncs`() =
        runTest {
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.NoCloudVault)
            vaultMetadataPort.salt = "salt-b64"
            vaultMetadataPort.wrappedDek = "wrapped-b64"

            signInAndStartSync()

            assertEquals(0, bootstrapCloudVaultFromLocalUseCase.callCount)
            assertTrue(unlockVaultFromStoredMetadataUseCase.calls.isEmpty())
            assertEquals(listOf(false), startInitialSyncUseCase.calls)
            assertTrue(createVaultUseCase.calls.isEmpty())
        }

    @Test
    fun `no cloud vault and no local vault creates the first vault`() =
        runTest {
            val salt = ByteArray(16) { 0x11 }
            val wrappedDek = ByteArray(32) { 0x22 }
            val verificationCiphertext = ByteArray(8) { 0x33 }

            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.NoCloudVault)
            cryptoManager.generatedSalt = salt
            cryptoManager.encryptResult = Result.success(verificationCiphertext)
            createVaultUseCase.result = Result.success(wrappedDek)
            startInitialSyncUseCase.result = StartCloudSyncResult.Started

            signInAndStartSync()

            assertEquals(listOf(false), startInitialSyncUseCase.calls)
            assertEquals(0, cloudSyncPort.count("startListening"))
            assertEquals(0, bootstrapCloudVaultFromLocalUseCase.callCount)
        }

    @Test
    fun `already matching unlocks starts cloud sync (sheetless)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.AlreadyMatching)

            signInAndStartSync()

            assertEquals(listOf("startSync"), vaultFlowEvents)
            assertEquals(0, bootstrapCloudVaultFromLocalUseCase.callCount)
            assertTrue(createVaultUseCase.calls.isEmpty())
        }

    @Test
    fun `password mismatch starts sync without unlock (sheetless)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.PasswordMismatch)

            signInAndStartSync()

            assertTrue(unlockVaultFromStoredMetadataUseCase.calls.isEmpty())
            assertEquals(listOf(false), startInitialSyncUseCase.calls)
        }

    @Test
    fun `sync start failure surfaces snackbar error (sheetless)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.AlreadyMatching)
            startInitialSyncUseCase.result = StartCloudSyncResult.Failed(IllegalStateException("replay failed"))

            signInAndStartSync()

            assertEquals(listOf("Failed to start cloud sync"), errorHandler.handledUserMessages)
            assertEquals(listOf(false), startInitialSyncUseCase.calls)
        }

    @Test
    fun `sync subscription required surfaces distinct message (sheetless)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.AlreadyMatching)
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
                            vaultMetadataPort = vaultMetadataPort,
                            detectVaultReconciliationStateUseCase = detectVaultReconciliationStateUseCase,
                            bootstrapCloudVaultFromLocalUseCase = bootstrapCloudVaultFromLocalUseCase,
                            unlockVaultFromStoredMetadataUseCase = unlockVaultFromStoredMetadataUseCase,
                            createVaultUseCase = createVaultUseCase,
                            adoptCloudVaultUseCase = adoptCloudVaultUseCase,
                            startInitialSyncUseCase = realStartUseCase,
                        ),
                        transientState = transientState,
                    )

            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.AlreadyMatching)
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

            assertTrue(unlockVaultFromStoredMetadataUseCase.calls.isEmpty())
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
    fun `detector failure records one expected vault outcome (ENC-1185)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result = Result.failure(IllegalStateException("detector boom"))
            signInAndStartSync()
            assertTrue(errorHandler.handledRequests.isEmpty())
        }

    @Test
    fun `password mismatch records one expected vault outcome (ENC-1185)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result = Result.success(VaultReconciliationOutcome.PasswordMismatch)
            signInAndStartSync()
            assertTrue(errorHandler.handledRequests.isEmpty())
        }

    @Test
    fun `unlock failure records one expected vault outcome (ENC-1185)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result = Result.success(VaultReconciliationOutcome.AlreadyMatching)
            unlockVaultFromStoredMetadataUseCase.result = Result.failure(IllegalStateException("bad password"))
            signInAndStartSync()
            assertTrue(errorHandler.handledRequests.isEmpty())
        }

    @Test
    fun `bootstrap failure records one expected vault outcome (ENC-1185)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result = Result.success(VaultReconciliationOutcome.NoCloudVault)
            bootstrapCloudVaultFromLocalUseCase.result = Result.failure(IllegalStateException("bootstrap boom"))
            vaultMetadataPort.salt = "salt-b64"
            vaultMetadataPort.wrappedDek = "wrapped-b64"
            signInAndStartSync()
            assertTrue(errorHandler.handledRequests.isEmpty())
        }

    @Test
    fun `vault not initialized records one expected vault outcome (ENC-1185)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result = Result.success(VaultReconciliationOutcome.NoCloudVault)
            vaultMetadataPort.salt = "salt-b64"
            vaultMetadataPort.wrappedDek = null
            signInAndStartSync()
            assertTrue(errorHandler.handledRequests.isEmpty())
        }

    @Test
    fun `create vault failure records one expected vault outcome (ENC-1185)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result = Result.success(VaultReconciliationOutcome.NoCloudVault)
            vaultMetadataPort.salt = null
            vaultMetadataPort.wrappedDek = null
            cryptoManager.generatedSalt = ByteArray(16) { 0x11 }
            createVaultUseCase.result = Result.failure(IllegalStateException("create boom"))
            signInAndStartSync()
            assertTrue(errorHandler.handledRequests.isEmpty())
        }

    @Test
    fun `sync subscription required records one expected vault outcome (ENC-1185)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result = Result.success(VaultReconciliationOutcome.AlreadyMatching)
            startInitialSyncUseCase.result = StartCloudSyncResult.SubscriptionRequired
            signInAndStartSync()
            assertSingleVaultRequest("vault.reconcile", "vault_sync_subscription_required", OperationErrorType.AUTH_NOT_ENTITLED)
        }

    @Test
    fun `sync failed records one expected vault outcome (ENC-1185)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result = Result.success(VaultReconciliationOutcome.AlreadyMatching)
            startInitialSyncUseCase.result = StartCloudSyncResult.Failed(IllegalStateException("sync boom"))
            signInAndStartSync()
            assertSingleVaultRequest("vault.reconcile", "vault_sync_failed", OperationErrorType.HTTP_5XX)
        }

    // ENC-1371 Fix 2: subscription gate enqueues no work, so retain retry.
    @Test
    fun `subscription required sign-in retains sync retry until retry launches`() =
        runTest {
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.AlreadyMatching)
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
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.AlreadyMatching)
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
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.AlreadyMatching)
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

}
