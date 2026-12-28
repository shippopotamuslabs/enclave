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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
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
            )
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
    fun `google sign-in clears cached dek and stops cloud listeners before re-auth sheet`() =
        runTest {
            val sheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
            authUseCases.loginWithGoogle.result =
                Result.success(UserProfile(uid = "uid-1", displayName = null, email = null, photoUrl = null))

            delegate.onLoginWithGoogle(this, sheet)
            advanceUntilIdle()

            assertEquals(VaultReauthSheetState.EnterPassword(), sheet.value)
            assertEquals(1, cryptoManager.clearKeyCallCount)
            assertEquals(1, cloudSyncPort.count("stopListening"))
            assertEquals(0, cloudSyncPort.count("startListening"))
        }

    @Test
    fun `no cloud vault with local material bootstraps then unlocks and syncs`() =
        runTest {
            val sheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.NoCloudVault)
            vaultMetadataPort.salt = "salt-b64"
            vaultMetadataPort.wrappedDek = "wrapped-b64"

            delegate.onSubmitVaultReauthPassword(this, sheet, "password")
            advanceUntilIdle()

            assertEquals(VaultReauthSheetState.Hidden, sheet.value)
            assertEquals(1, bootstrapCloudVaultFromLocalUseCase.callCount)
            assertEquals(listOf("password"), unlockVaultFromStoredMetadataUseCase.calls)
            assertEquals(listOf(true), startInitialSyncUseCase.calls)
            assertTrue(createVaultUseCase.calls.isEmpty())
        }

    @Test
    fun `no cloud vault and no local vault creates the first vault`() =
        runTest {
            val sheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
            val salt = ByteArray(16) { 0x11 }
            val wrappedDek = ByteArray(32) { 0x22 }
            val verificationCiphertext = ByteArray(8) { 0x33 }

            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.NoCloudVault)
            cryptoManager.generatedSalt = salt
            cryptoManager.encryptResult = Result.success(verificationCiphertext)
            createVaultUseCase.result = Result.success(wrappedDek)
            startInitialSyncUseCase.result = StartCloudSyncResult.Started

            delegate.onSubmitVaultReauthPassword(this, sheet, "password")
            advanceUntilIdle()

            assertEquals(VaultReauthSheetState.Hidden, sheet.value)
            assertEquals(1, createVaultUseCase.calls.size)
            assertEquals("password", createVaultUseCase.calls.single().first)
            assertTrue(salt.contentEquals(createVaultUseCase.calls.single().second))
            val expectedSalt = "v2:${CryptoManagerPort.CURRENT_KDF_ITERATIONS}:${cryptoManager.encodeBase64(salt)}"
            assertEquals(listOf(expectedSalt), vaultMetadataPort.savedSalts)
            assertTrue(vaultMetadataPort.savedSalts.single().startsWith("v2:600000:"))
            assertEquals(listOf(expectedSalt), cloudSyncPort.uploadedVaultMetadata.map { it.salt })
            assertTrue(
                cloudSyncPort.uploadedVaultMetadata
                    .single()
                    .salt
                    .startsWith("v2:600000:"),
            )
            assertEquals(listOf(cryptoManager.encodeBase64(wrappedDek)), vaultMetadataPort.savedWrappedDeks)
            assertEquals(
                listOf(cryptoManager.encodeBase64(verificationCiphertext)),
                vaultMetadataPort.savedVerificationData,
            )
            assertEquals(1, cloudSyncPort.count("uploadVaultMetadata"))
            assertEquals(listOf(false), startInitialSyncUseCase.calls)
            assertEquals(0, cloudSyncPort.count("startListening"))
            assertEquals(0, bootstrapCloudVaultFromLocalUseCase.callCount)
        }

    @Test
    fun `already matching unlocks starts cloud sync and hides sheet`() =
        runTest {
            val sheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.AlreadyMatching)

            delegate.onSubmitVaultReauthPassword(this, sheet, "password")
            advanceUntilIdle()

            assertEquals(VaultReauthSheetState.Hidden, sheet.value)
            assertEquals(listOf("detect", "unlock", "startSync"), vaultFlowEvents)
            assertEquals(0, bootstrapCloudVaultFromLocalUseCase.callCount)
            assertTrue(createVaultUseCase.calls.isEmpty())
        }

    @Test
    fun `password mismatch shows inline error and keeps sheet open`() =
        runTest {
            val sheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.PasswordMismatch)

            delegate.onSubmitVaultReauthPassword(this, sheet, "wrong")
            advanceUntilIdle()

            assertEquals(
                VaultReauthSheetState.EnterPassword(
                    isUnlocking = false,
                    errorMessage = "Incorrect Vault Password",
                ),
                sheet.value,
            )
            assertTrue(unlockVaultFromStoredMetadataUseCase.calls.isEmpty())
            assertTrue(startInitialSyncUseCase.calls.isEmpty())
        }

    @Test
    fun `sync start failure keeps reauth sheet open with error`() =
        runTest {
            val sheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.AlreadyMatching)
            startInitialSyncUseCase.result = StartCloudSyncResult.Failed(IllegalStateException("replay failed"))

            delegate.onSubmitVaultReauthPassword(this, sheet, "password")
            advanceUntilIdle()

            assertEquals(
                VaultReauthSheetState.EnterPassword(
                    isUnlocking = false,
                    errorMessage = "Failed to start cloud sync",
                ),
                sheet.value,
            )
            assertEquals(listOf(true), startInitialSyncUseCase.calls)
        }

    @Test
    fun `sync subscription required surfaces distinct message and keeps sheet open`() =
        runTest {
            val sheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
            detectVaultReconciliationStateUseCase.result =
                Result.success(VaultReconciliationOutcome.AlreadyMatching)
            startInitialSyncUseCase.result = StartCloudSyncResult.SubscriptionRequired

            delegate.onSubmitVaultReauthPassword(this, sheet, "password")
            advanceUntilIdle()

            assertEquals(
                VaultReauthSheetState.EnterPassword(
                    isUnlocking = false,
                    errorMessage = "Cloud sync needs an Enclave subscription.",
                ),
                sheet.value,
            )
            assertEquals(listOf(true), startInitialSyncUseCase.calls)
        }

    @Test
    fun `SCN-ENTRY-003 settings reauth and adoption start ordered sync`() =
        runTest {
            val sheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
            val salt = ByteArray(16) { 0x11 }
            val wrappedDek = ByteArray(32) { 0x22 }
            val payload =
                VaultReconciliationOutcome.MismatchRequiresClobber(
                    cloudDek = ByteArray(32) { 0x33 },
                    cloudSalt = "cloud-salt",
                    cloudWrappedDek = "cloud-wrapped",
                    cloudVerification = null,
                )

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

            realDelegate.onSubmitVaultReauthPassword(this, sheet, "password")
            advanceUntilIdle()

            assertEquals(VaultReauthSheetState.Hidden, sheet.value)
            assertEquals(listOf("password"), unlockVaultFromStoredMetadataUseCase.calls)
            assertEquals(listOf(true), syncOrchestrator.startCalls)

            detectVaultReconciliationStateUseCase.result = Result.success(payload)

            realDelegate.onSubmitVaultReauthPassword(this, sheet, "password")
            advanceUntilIdle()
            realDelegate.onConfirmAdoptCloud(this, sheet)
            advanceUntilIdle()

            // Adoption path must skip upload (uploadLocalFirst = false).
            assertEquals(listOf(payload), adoptCloudVaultUseCase.calls)
            assertEquals(listOf(true, false), syncOrchestrator.startCalls)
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
            val sheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
            delegate.onLoginWithGoogle(CoroutineScope(coroutineContext + SupervisorJob()), sheet)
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

    private fun TestScope.submitReauth(): MutableStateFlow<VaultReauthSheetState> {
        val sheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
        delegate.onSubmitVaultReauthPassword(this, sheet, "password")
        advanceUntilIdle()
        return sheet
    }

    private fun TestScope.driveToConfirmClobber(): MutableStateFlow<VaultReauthSheetState> {
        detectVaultReconciliationStateUseCase.result =
            Result.success(
                VaultReconciliationOutcome.MismatchRequiresClobber(
                    cloudDek = ByteArray(32) { 0x33 },
                    cloudSalt = "cloud-salt",
                    cloudWrappedDek = "cloud-wrapped",
                    cloudVerification = null,
                ),
            )
        val sheet = submitReauth()
        assertEquals(VaultReauthSheetState.ConfirmClobber(), sheet.value)
        assertTrue(errorHandler.handledRequests.isEmpty())
        return sheet
    }

    @Test
    fun `detector failure records one expected vault outcome (ENC-1185)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result = Result.failure(IllegalStateException("detector boom"))
            submitReauth()
            assertSingleVaultRequest("vault.reconcile", "vault_detector_failed", OperationErrorType.HTTP_5XX)
        }

    @Test
    fun `password mismatch records one expected vault outcome (ENC-1185)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result = Result.success(VaultReconciliationOutcome.PasswordMismatch)
            submitReauth()
            assertSingleVaultRequest("vault.reconcile", "vault_password_mismatch", OperationErrorType.AUTH_UNAUTHENTICATED)
        }

    @Test
    fun `unlock failure records one expected vault outcome (ENC-1185)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result = Result.success(VaultReconciliationOutcome.AlreadyMatching)
            unlockVaultFromStoredMetadataUseCase.result = Result.failure(IllegalStateException("bad password"))
            submitReauth()
            assertSingleVaultRequest("vault.reconcile", "vault_unlock_failed", OperationErrorType.AUTH_UNAUTHENTICATED)
        }

    @Test
    fun `bootstrap failure records one expected vault outcome (ENC-1185)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result = Result.success(VaultReconciliationOutcome.NoCloudVault)
            bootstrapCloudVaultFromLocalUseCase.result = Result.failure(IllegalStateException("bootstrap boom"))
            vaultMetadataPort.salt = "salt-b64"
            vaultMetadataPort.wrappedDek = "wrapped-b64"
            submitReauth()
            assertSingleVaultRequest("vault.reconcile", "vault_bootstrap_failed", OperationErrorType.HTTP_5XX)
        }

    @Test
    fun `vault not initialized records one expected vault outcome (ENC-1185)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result = Result.success(VaultReconciliationOutcome.NoCloudVault)
            vaultMetadataPort.salt = "salt-b64"
            vaultMetadataPort.wrappedDek = null
            submitReauth()
            assertSingleVaultRequest("vault.reconcile", "vault_not_initialized", OperationErrorType.RESOURCE_NOT_FOUND)
        }

    @Test
    fun `create vault failure records one expected vault outcome (ENC-1185)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result = Result.success(VaultReconciliationOutcome.NoCloudVault)
            vaultMetadataPort.salt = null
            vaultMetadataPort.wrappedDek = null
            cryptoManager.generatedSalt = ByteArray(16) { 0x11 }
            createVaultUseCase.result = Result.failure(IllegalStateException("create boom"))
            submitReauth()
            assertSingleVaultRequest("vault.reconcile", "vault_create_failed", OperationErrorType.HTTP_5XX)
        }

    @Test
    fun `sync subscription required records one expected vault outcome (ENC-1185)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result = Result.success(VaultReconciliationOutcome.AlreadyMatching)
            startInitialSyncUseCase.result = StartCloudSyncResult.SubscriptionRequired
            submitReauth()
            assertSingleVaultRequest("vault.reconcile", "vault_sync_subscription_required", OperationErrorType.AUTH_NOT_ENTITLED)
        }

    @Test
    fun `sync failed records one expected vault outcome (ENC-1185)`() =
        runTest {
            detectVaultReconciliationStateUseCase.result = Result.success(VaultReconciliationOutcome.AlreadyMatching)
            startInitialSyncUseCase.result = StartCloudSyncResult.Failed(IllegalStateException("sync boom"))
            submitReauth()
            assertSingleVaultRequest("vault.reconcile", "vault_sync_failed", OperationErrorType.HTTP_5XX)
        }

    @Test
    fun `adopt failure records one expected adopt outcome (ENC-1185)`() =
        runTest {
            adoptCloudVaultUseCase.result = Result.failure(IllegalStateException("adopt boom"))
            val sheet = driveToConfirmClobber()
            delegate.onConfirmAdoptCloud(this, sheet)
            advanceUntilIdle()
            assertSingleVaultRequest("vault.cloud.adopt", "vault_adopt_failed", OperationErrorType.HTTP_5XX)
        }

    @Test
    fun `confirm sync failed records one expected adopt outcome (ENC-1185)`() =
        runTest {
            startInitialSyncUseCase.result = StartCloudSyncResult.Failed(IllegalStateException("sync boom"))
            val sheet = driveToConfirmClobber()
            delegate.onConfirmAdoptCloud(this, sheet)
            advanceUntilIdle()
            assertSingleVaultRequest("vault.cloud.adopt", "vault_sync_failed", OperationErrorType.HTTP_5XX)
        }

    @Test
    fun `confirm subscription required records one expected adopt outcome (ENC-1185)`() =
        runTest {
            startInitialSyncUseCase.result = StartCloudSyncResult.SubscriptionRequired
            val sheet = driveToConfirmClobber()
            delegate.onConfirmAdoptCloud(this, sheet)
            advanceUntilIdle()
            assertSingleVaultRequest("vault.cloud.adopt", "vault_sync_subscription_required", OperationErrorType.AUTH_NOT_ENTITLED)
        }
}
