package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.usecase.security.VaultReconcileResult
import com.browntowndev.enclave.application.usecase.security.VaultReconciler
import com.browntowndev.enclave.application.usecase.security.VaultReconciliationOutcome
import com.browntowndev.enclave.application.usecase.settings.SettingsAuthUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsPreferencesUseCases
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelOperationNames
import com.browntowndev.enclave.domain.model.settings.AppTheme
import com.browntowndev.enclave.domain.model.settings.DictationStyle
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Settings-screen counterpart to `MainViewModel`'s vault flow. Owns the two-phase login:
 *  1. `onLoginWithGoogle` performs sign-in then opens the [VaultReauthSheetState] bottom
 *     sheet. Cloud sync is NOT started yet — the listener would race the reconciliation.
 *  2. `onSubmitVaultReauthPassword` runs [VaultReconciler] and maps its result to sheet
 *     state: dismiss, inline error, or a confirmation gated behind explicit user consent
 *     in [onConfirmAdoptCloud].
 *
 * All vault sequencing (clear key, stop listening, detect, unlock, sync start) lives in
 * [VaultReconciler]; this delegate only maps results to sheet state.
 */
// ENC-943 (LargeClass, 382 lines): Large cohesive implementation/facade over delegated logic.; grouping rejected: splitting would scatter one lifecycle across classes.
// ENC-943 (TooManyFunctions, 28 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("LargeClass", "TooManyFunctions")
internal class SettingsGeneralDelegate
    @Inject
    constructor(
        private val preferencesUseCases: SettingsPreferencesUseCases,
        private val authUseCases: SettingsAuthUseCases,
        private val errorHandler: ViewModelErrorHandler,
        private val vaultReconciler: VaultReconciler,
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
                    errorTypeForCause = ::settingsFailureErrorType,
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
                    errorTypeForCause = ::settingsFailureErrorType,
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
                    errorTypeForCause = ::settingsFailureErrorType,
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
                    errorTypeForCause = ::settingsFailureErrorType,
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
                    errorTypeForCause = ::settingsFailureErrorType,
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
                    errorType = OperationErrorType.AUTH_UNAUTHENTICATED,
                ),
            ) {
                authUseCases.loginWithGoogle().getOrThrow()
                pendingCloudClobberPayload = null
                // Drop any in-memory DEK and stop listening before the re-auth sheet opens,
                // so Application-level auth listeners cannot sync with a stale local key
                // while the user re-enters their vault password.
                vaultReconciler.prepareForReauth()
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
                    errorType = OperationErrorType.AUTH_UNAUTHENTICATED,
                ),
            ) {
                authUseCases.logout().getOrThrow()
            }
        }

        /**
         * Phase 2 — user supplied their vault password in the re-auth sheet. The reconciler
         * detects, unlocks, and starts sync + listener as needed; this maps its result:
         *   - sync started — dismiss sheet.
         *   - `RequiresClobber` — flip the sheet to [VaultReauthSheetState.ConfirmClobber]
         *     so the dialog overlay can request user confirmation. Adoption only happens after
         *     [onConfirmAdoptCloud].
         *   - password, unlock, bootstrap, creation, and sync failures — inline error,
         *     sheet stays open.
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
                    errorTypeForCause = ::settingsFailureErrorType,
                ),
            ) {
                when (val result = vaultReconciler.reconcile(password, dekAlreadyCached = false)) {
                    is VaultReconcileResult.SyncStarted -> vaultReauthSheet.value = VaultReauthSheetState.Hidden
                    is VaultReconcileResult.SyncSubscriptionRequired ->
                        showReauthError(vaultReauthSheet, "Cloud sync needs an Enclave subscription.")
                    is VaultReconcileResult.SyncFailed ->
                        showReauthError(vaultReauthSheet, "Failed to start cloud sync")
                    is VaultReconcileResult.DetectorFailed ->
                        showReauthError(vaultReauthSheet, "Reconciliation failed. Try again.")
                    is VaultReconcileResult.PasswordMismatch,
                    is VaultReconcileResult.UnlockFailed,
                    -> showReauthError(vaultReauthSheet, "Incorrect Vault Password")
                    is VaultReconcileResult.BootstrapFailed,
                    is VaultReconcileResult.VaultNotInitialized,
                    -> showReauthError(vaultReauthSheet, "Vault not initialized yet")
                    is VaultReconcileResult.CreateVaultFailed ->
                        showReauthError(vaultReauthSheet, "Failed to initialize vault")
                    is VaultReconcileResult.RequiresClobber -> {
                        pendingCloudClobberPayload = result.payload
                        vaultReauthSheet.value = VaultReauthSheetState.ConfirmClobber()
                    }
                    is VaultReconcileResult.AdoptFailed ->
                        showReauthError(vaultReauthSheet, "Reconciliation failed. Try again.")
                }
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
                    errorTypeForCause = ::settingsFailureErrorType,
                ),
            ) {
                when (val result = vaultReconciler.confirmAdoption(payload)) {
                    is VaultReconcileResult.SyncStarted -> {
                        pendingCloudClobberPayload = null
                        vaultReauthSheet.value = VaultReauthSheetState.Hidden
                    }
                    is VaultReconcileResult.SyncSubscriptionRequired -> {
                        pendingCloudClobberPayload = null
                        showReauthError(vaultReauthSheet, "Cloud sync needs an Enclave subscription.")
                    }
                    is VaultReconcileResult.SyncFailed -> {
                        pendingCloudClobberPayload = null
                        showReauthError(vaultReauthSheet, "Failed to start cloud sync")
                    }
                    is VaultReconcileResult.AdoptFailed ->
                        showReauthError(vaultReauthSheet, "Failed to replace local data with cloud")
                    else -> showReauthError(vaultReauthSheet, "Failed to replace local data with cloud")
                }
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
                    errorTypeForCause = ::settingsFailureErrorType,
                ),
            ) {
                vaultReconciler.retrySyncAndIndexing()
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
                    errorTypeForCause = ::settingsFailureErrorType,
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
                    errorTypeForCause = ::settingsFailureErrorType,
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
                    errorTypeForCause = ::settingsFailureErrorType,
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
