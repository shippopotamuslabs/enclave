package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.usecase.auth.LoginWithGoogleUseCase.Companion.VAULT_VERIFICATION_MAGIC_STRING
import com.browntowndev.enclave.application.usecase.security.AdoptCloudVaultUseCase
import com.browntowndev.enclave.application.usecase.security.BootstrapCloudVaultFromLocalUseCase
import com.browntowndev.enclave.application.usecase.security.CreateVaultUseCase
import com.browntowndev.enclave.application.usecase.security.DetectVaultReconciliationStateUseCase
import com.browntowndev.enclave.application.usecase.security.StartCloudSyncResult
import com.browntowndev.enclave.application.usecase.security.StartInitialSyncUseCase
import com.browntowndev.enclave.application.usecase.security.UnlockVaultFromStoredMetadataUseCase
import com.browntowndev.enclave.application.usecase.security.VaultCryptoUseCase
import com.browntowndev.enclave.application.usecase.security.VaultMetadataUseCase
import com.browntowndev.enclave.application.usecase.security.VaultReconciliationOutcome
import com.browntowndev.enclave.application.usecase.settings.SettingsAuthUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsPreferencesUseCases
import com.browntowndev.enclave.application.usecase.sync.CloudSyncControlUseCase
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelOperationNames
import com.browntowndev.enclave.domain.model.security.VaultAadContexts
import com.browntowndev.enclave.domain.model.security.VaultMetadata
import com.browntowndev.enclave.domain.model.settings.AppTheme
import com.browntowndev.enclave.domain.model.settings.DictationStyle
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Settings-screen counterpart to `MainViewModel`'s vault flow. Owns the two-phase login:
 *  1. `onLoginWithGoogle` performs sign-in then opens the [VaultReauthSheetState] bottom
 *     sheet. Cloud sync is NOT started yet — the listener would race the reconciliation.
 *  2. `onSubmitVaultReauthPassword` runs [DetectVaultReconciliationStateUseCase] and
 *     branches to bootstrap, start cloud sync, surface a confirmation, or close out.
 *
 * This keeps the destructive [AdoptCloudVaultUseCase] gated behind explicit user consent in
 * [onConfirmAdoptCloud].
 */
// ENC-943 (LargeClass, 382 lines): Large cohesive implementation/facade over delegated logic.; grouping rejected: splitting would scatter one lifecycle across classes.
// ENC-943 (TooManyFunctions, 28 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("LargeClass", "TooManyFunctions")
internal class SettingsGeneralDelegate
    // ENC-943 (LongParameterList, 12 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val preferencesUseCases: SettingsPreferencesUseCases,
        private val authUseCases: SettingsAuthUseCases,
        private val errorHandler: ViewModelErrorHandler,
        private val detectVaultReconciliationStateUseCase: DetectVaultReconciliationStateUseCase,
        private val adoptCloudVaultUseCase: AdoptCloudVaultUseCase,
        internal val bootstrapCloudVaultFromLocalUseCase: BootstrapCloudVaultFromLocalUseCase,
        private val createVaultUseCase: CreateVaultUseCase,
        private val unlockVaultFromStoredMetadataUseCase: UnlockVaultFromStoredMetadataUseCase,
        private val startInitialSyncUseCase: StartInitialSyncUseCase,
        private val vaultCryptoUseCase: VaultCryptoUseCase,
        internal val vaultMetadataUseCase: VaultMetadataUseCase,
        private val cloudSyncControlUseCase: CloudSyncControlUseCase,
    ) {
        internal var pendingCloudClobberPayload: VaultReconciliationOutcome.MismatchRequiresClobber? = null

        fun onThemeChange(
            scope: CoroutineScope,
            theme: AppTheme,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.general.theme.update",
                    "Failed to update theme",
                    "Failed to update theme",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                preferencesUseCases.updateTheme(theme)
            }
        }

        fun onHapticResponseChange(
            scope: CoroutineScope,
            enabled: Boolean,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.general.haptics.update",
                    "Failed to update haptic response setting",
                    "Failed to update setting",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                preferencesUseCases.updateHapticResponse(enabled)
            }
        }

        fun onBackgroundInferenceChange(
            scope: CoroutineScope,
            enabled: Boolean,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.general.backgroundInference.update",
                    "Failed to update background inference setting",
                    "Failed to update setting",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                preferencesUseCases.updateBackgroundInferenceEnabled(enabled)
            }
        }

        fun onTranscriptionModeChange(
            scope: CoroutineScope,
            mode: TranscriptionMode,
        ) {
            // ENC-1157: cloud transcription needs an account (Provided picker
            // precedent); signed-out selection stays on the local path.
            if (mode == TranscriptionMode.CLOUD && authUseCases.getAuthState().value !is AuthState.Authenticated) return
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.general.transcriptionMode.update",
                    "Failed to update transcription mode",
                    "Failed to update setting",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                preferencesUseCases.updateTranscriptionMode(mode)
            }
        }

        fun onDictationStyleChange(
            scope: CoroutineScope,
            style: DictationStyle,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.general.dictationStyle.update",
                    "Failed to update dictation style",
                    "Failed to update setting",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                preferencesUseCases.updateDictationStyle(style)
            }
        }

        /**
         * Phase 1 — sign in with Google then open the re-auth bottom sheet. Sync is intentionally
         * NOT started here; the listener has to wait until the user re-supplies their vault
         * password and the resulting reconciliation completes (or is cancelled).
         */
        fun onLoginWithGoogle(
            scope: CoroutineScope,
            vaultReauthSheet: MutableStateFlow<VaultReauthSheetState>,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    ViewModelOperationNames.AUTH_GOOGLE_SIGNIN,
                    "Failed to sign in with Google",
                    "Failed to sign in",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                authUseCases.loginWithGoogle().getOrThrow()
                pendingCloudClobberPayload = null
                // Drop any in-memory DEK so Application-level auth listeners cannot sync with a
                // stale local key while the user re-enters their vault password.
                vaultCryptoUseCase.clearKey()
                cloudSyncControlUseCase.stopListening()
                vaultReauthSheet.value = VaultReauthSheetState.EnterPassword()
            }
        }

        fun onLogout(scope: CoroutineScope) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "auth.signout",
                    "Failed to sign out",
                    "Failed to sign out",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                authUseCases.logout().getOrThrow()
            }
        }

        /**
         * Phase 2 — user supplied their vault password in the re-auth sheet. Run the detector
         * and branch:
         *   - `AlreadyMatching` / `NoLocalVault` — start sync + listener and dismiss sheet.
         *   - `NoCloudVault` — bootstrap if local vault material exists, or create the first
         *     vault on a fresh install, then start sync + listener and dismiss sheet.
         *   - `MismatchRequiresClobber` — flip the sheet to [VaultReauthSheetState.ConfirmClobber]
         *     so the dialog overlay can request user confirmation. Adoption only happens after
         *     [onConfirmAdoptCloud].
         *   - `PasswordMismatch` — show inline "Incorrect Vault Password" error, sheet stays open.
         */
        fun onSubmitVaultReauthPassword(
            scope: CoroutineScope,
            vaultReauthSheet: MutableStateFlow<VaultReauthSheetState>,
            password: String,
        ) {
            if (password.isBlank()) return
            vaultReauthSheet.update { current ->
                (current as? VaultReauthSheetState.EnterPassword)?.copy(isUnlocking = true, errorMessage = null)
                    ?: VaultReauthSheetState.EnterPassword(isUnlocking = true)
            }
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "vault.reconcile",
                    "Failed to reconcile vault from settings",
                    "Failed to reconcile vault",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val outcome =
                    detectVaultReconciliationStateUseCase(password).getOrElse {
                        showReauthError(vaultReauthSheet, "Reconciliation failed. Try again.")
                        return@launch
                    }
                applyReconciliationOutcome(outcome, password, vaultReauthSheet)
            }
        }

        /** User accepted the destructive clobber from the sheet's confirmation overlay. */
        fun onConfirmAdoptCloud(
            scope: CoroutineScope,
            vaultReauthSheet: MutableStateFlow<VaultReauthSheetState>,
        ) {
            val current = vaultReauthSheet.value as? VaultReauthSheetState.ConfirmClobber ?: return
            if (current.isReconciling) return
            vaultReauthSheet.value = current.copy(isReconciling = true)
            val payload =
                pendingCloudClobberPayload ?: run {
                    vaultReauthSheet.value = VaultReauthSheetState.Hidden
                    return
                }

            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    ViewModelOperationNames.VAULT_CLOUD_ADOPT,
                    "Failed to adopt cloud vault",
                    "Failed to replace local data",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val result = adoptCloudVaultUseCase(payload)
                if (result.isFailure) {
                    vaultReauthSheet.value =
                        VaultReauthSheetState.EnterPassword(
                            isUnlocking = false,
                            errorMessage = "Failed to replace local data with cloud",
                        )
                    return@launch
                }
                pendingCloudClobberPayload = null
                if (!startCloudSync(uploadLocalFirst = false, vaultReauthSheet = vaultReauthSheet)) {
                    return@launch
                }
                vaultReauthSheet.value = VaultReauthSheetState.Hidden
            }
        }

        /** User declined the destructive clobber, or dismissed the sheet entirely. */
        fun onCancelVaultReauth(vaultReauthSheet: MutableStateFlow<VaultReauthSheetState>) {
            pendingCloudClobberPayload = null
            vaultReauthSheet.value = VaultReauthSheetState.Hidden
        }

        fun onRetrySyncAndIndexing(scope: CoroutineScope) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.sync.retry",
                    "Failed to retry sync and indexing",
                    "Failed to retry sync",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                startInitialSyncUseCase.retrySyncAndIndexing()
            }
        }

        internal suspend fun initializeVaultFromScratch(password: String): Result<Unit> =
            suspendRunCatching {
                val salt = vaultCryptoUseCase.generateSalt()
                val saltBase64 =
                    vaultCryptoUseCase.encodeSalt(salt)
                val wrappedDek = createVaultUseCase(password, salt).getOrThrow()
                val wrappedDekBase64 = vaultCryptoUseCase.encodeBase64(wrappedDek)

                vaultMetadataUseCase.saveVaultSalt(saltBase64)
                vaultMetadataUseCase.saveWrappedDek(wrappedDekBase64)

                val verificationBase64 = ensureVerificationStored()
                runCatching {
                    cloudSyncControlUseCase.uploadVaultMetadata(
                        VaultMetadata(
                            salt = saltBase64,
                            verification = verificationBase64,
                            wrappedDek = wrappedDekBase64,
                        ),
                    )
                }
                Unit
            }

        internal suspend fun unlockVaultAndStartCloudSync(
            password: String,
            vaultReauthSheet: MutableStateFlow<VaultReauthSheetState>,
        ): Boolean {
            val unlockResult = unlockVaultFromStoredMetadataUseCase(password)
            if (unlockResult.isFailure) {
                vaultReauthSheet.value =
                    VaultReauthSheetState.EnterPassword(
                        isUnlocking = false,
                        errorMessage = "Incorrect Vault Password",
                    )
                return false
            }
            if (!startCloudSync(uploadLocalFirst = true, vaultReauthSheet = vaultReauthSheet)) {
                return false
            }
            return true
        }

        internal suspend fun startCloudSync(
            uploadLocalFirst: Boolean,
            vaultReauthSheet: MutableStateFlow<VaultReauthSheetState>,
        ): Boolean =
            when (startInitialSyncUseCase(uploadLocalFirst = uploadLocalFirst)) {
                is StartCloudSyncResult.Started -> true
                is StartCloudSyncResult.SubscriptionRequired -> {
                    vaultReauthSheet.value =
                        VaultReauthSheetState.EnterPassword(
                            isUnlocking = false,
                            errorMessage = "Cloud sync needs an Enclave subscription.",
                        )
                    false
                }
                is StartCloudSyncResult.Failed -> {
                    vaultReauthSheet.value =
                        VaultReauthSheetState.EnterPassword(
                            isUnlocking = false,
                            errorMessage = "Failed to start cloud sync",
                        )
                    false
                }
            }

        private suspend fun ensureVerificationStored(): String? {
            val existing = vaultMetadataUseCase.getVaultVerificationData()?.takeIf { it.isNotBlank() }
            if (existing != null) return existing

            val encryptResult =
                vaultCryptoUseCase.encrypt(VAULT_VERIFICATION_MAGIC_STRING, VaultAadContexts.vaultVerification)
            return encryptResult.getOrNull()?.let { ciphertext ->
                val base64Ciphertext = vaultCryptoUseCase.encodeBase64(ciphertext)
                vaultMetadataUseCase.saveVaultVerificationData(base64Ciphertext)
                base64Ciphertext
            }
        }

        fun onShowCustomizationSheet(
            sheetVisibility: MutableStateFlow<SheetVisibilityState>,
            show: Boolean,
        ) {
            sheetVisibility.update { it.copy(customization = show) }
        }

        fun onShowVisionSettingsSheet(
            sheetVisibility: MutableStateFlow<SheetVisibilityState>,
            show: Boolean,
        ) {
            sheetVisibility.update { it.copy(visionSettings = show) }
        }

        fun onShowSearchSkillSheet(
            sheetVisibility: MutableStateFlow<SheetVisibilityState>,
            show: Boolean,
        ) {
            sheetVisibility.update { it.copy(searchSkill = show) }
        }

        fun onSearchSkillTabChange(
            sheetVisibility: MutableStateFlow<SheetVisibilityState>,
            index: Int,
        ) {
            sheetVisibility.update { it.copy(searchSkillTabIndex = index) }
        }

        fun onCustomizationEnabledChange(
            scope: CoroutineScope,
            enabled: Boolean,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.general.customization.update",
                    "Failed to update customization setting",
                    "Failed to update setting",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                preferencesUseCases.updateCustomizationEnabled(enabled)
            }
        }

        fun onPromptOptionChange(
            scope: CoroutineScope,
            option: SystemPromptOptionUi,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.general.prompt.option.update",
                    "Failed to update prompt option",
                    "Failed to update setting",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                preferencesUseCases.updateSelectedPromptOption(option.toDomain())
            }
        }

        fun onCustomPromptTextChange(
            scope: CoroutineScope,
            text: String,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.general.customPrompt.update",
                    "Failed to update custom prompt",
                    "Failed to update setting",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                preferencesUseCases.updateCustomPromptText(text)
            }
        }

        fun onSaveCustomization(sheetVisibility: MutableStateFlow<SheetVisibilityState>) {
            sheetVisibility.update { it.copy(customization = false) }
        }

        fun onShowTosSheet(
            sheetVisibility: MutableStateFlow<SheetVisibilityState>,
            show: Boolean,
        ) {
            sheetVisibility.update { it.copy(tos = show) }
        }

        fun onShowFeedbackSheet(
            sheetVisibility: MutableStateFlow<SheetVisibilityState>,
            show: Boolean,
        ) {
            sheetVisibility.update { it.copy(feedback = show) }
        }

        fun onShowOssLicensesSheet(
            sheetVisibility: MutableStateFlow<SheetVisibilityState>,
            show: Boolean,
        ) {
            sheetVisibility.update { it.copy(ossLicenses = show) }
        }

        fun onFeedbackTextChange(
            feedbackText: MutableStateFlow<String>,
            text: String,
        ) {
            feedbackText.value = text
        }

        fun onSubmitFeedback(
            feedbackText: MutableStateFlow<String>,
            sheetVisibility: MutableStateFlow<SheetVisibilityState>,
        ) {
            feedbackText.value = ""
            sheetVisibility.update { it.copy(feedback = false) }
        }
    }

private data class LocalVaultMaterial(
    val salt: String?,
    val wrappedDek: String?,
) {
    val hasBoth: Boolean get() = salt != null && wrappedDek != null
    val hasNone: Boolean get() = salt == null && wrappedDek == null
}

private fun SettingsGeneralDelegate.showReauthError(
    vaultReauthSheet: MutableStateFlow<VaultReauthSheetState>,
    message: String,
) {
    vaultReauthSheet.value =
        VaultReauthSheetState.EnterPassword(
            isUnlocking = false,
            errorMessage = message,
        )
}

private suspend fun SettingsGeneralDelegate.applyReconciliationOutcome(
    outcome: VaultReconciliationOutcome,
    password: String,
    vaultReauthSheet: MutableStateFlow<VaultReauthSheetState>,
) {
    when (outcome) {
        is VaultReconciliationOutcome.AlreadyMatching,
        is VaultReconciliationOutcome.NoLocalVault,
        -> {
            if (unlockVaultAndStartCloudSync(password, vaultReauthSheet)) {
                vaultReauthSheet.value = VaultReauthSheetState.Hidden
            }
        }
        is VaultReconciliationOutcome.NoCloudVault -> {
            if (!handleNoCloudVault(password, vaultReauthSheet)) {
                vaultReauthSheet.value = VaultReauthSheetState.Hidden
            }
        }
        is VaultReconciliationOutcome.PasswordMismatch -> {
            showReauthError(vaultReauthSheet, "Incorrect Vault Password")
        }
        is VaultReconciliationOutcome.MismatchRequiresClobber -> {
            pendingCloudClobberPayload = outcome
            vaultReauthSheet.value = VaultReauthSheetState.ConfirmClobber()
        }
    }
}

private suspend fun SettingsGeneralDelegate.localVaultMaterial(): LocalVaultMaterial =
    LocalVaultMaterial(
        salt = vaultMetadataUseCase.getVaultSalt()?.takeIf { it.isNotBlank() },
        wrappedDek = vaultMetadataUseCase.getWrappedDek()?.takeIf { it.isNotBlank() },
    )

private suspend fun SettingsGeneralDelegate.handleNoCloudVault(
    password: String,
    vaultReauthSheet: MutableStateFlow<VaultReauthSheetState>,
): Boolean {
    val material = localVaultMaterial()
    return when {
        material.hasBoth -> bootstrapExistingVault(password, vaultReauthSheet)
        material.hasNone -> createFreshVault(password, vaultReauthSheet)
        else -> {
            showReauthError(vaultReauthSheet, "Vault not initialized yet")
            true
        }
    }
}

private suspend fun SettingsGeneralDelegate.bootstrapExistingVault(
    password: String,
    vaultReauthSheet: MutableStateFlow<VaultReauthSheetState>,
): Boolean {
    val bootstrap = bootstrapCloudVaultFromLocalUseCase()
    if (bootstrap.isFailure) {
        showReauthError(vaultReauthSheet, "Vault not initialized yet")
        return true
    }
    return !unlockVaultAndStartCloudSync(password, vaultReauthSheet)
}

private suspend fun SettingsGeneralDelegate.createFreshVault(
    password: String,
    vaultReauthSheet: MutableStateFlow<VaultReauthSheetState>,
): Boolean {
    val createResult = initializeVaultFromScratch(password)
    if (createResult.isFailure) {
        showReauthError(vaultReauthSheet, "Failed to initialize vault")
        return true
    }
    return !startCloudSync(uploadLocalFirst = false, vaultReauthSheet = vaultReauthSheet)
}
