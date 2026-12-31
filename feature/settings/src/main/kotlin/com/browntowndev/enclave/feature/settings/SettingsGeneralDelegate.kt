package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.usecase.security.VaultReconcileResult
import com.browntowndev.enclave.application.usecase.security.VaultReconciler
import com.browntowndev.enclave.application.usecase.settings.SettingsAuthUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsPreferencesUseCases
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelOperationNames
import com.browntowndev.enclave.domain.model.settings.AppTheme
import com.browntowndev.enclave.domain.model.settings.DictationStyle
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

/**
 * Settings-screen counterpart to `MainViewModel`'s vault flow. `onLoginWithGoogle`
 * signs in, drops the cached DEK and stops listening ([VaultReconciler.prepareForReauth]),
 * then starts sync directly. Typed failures record one outcome and surface through the
 * error handler's snackbar channel; there is no re-auth sheet (ENC-1371).
 *
 * All vault sequencing (clear key, stop listening, sync start) lives in
 * [VaultReconciler]; this delegate only maps results to failure reports.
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
        private val transientState: SettingsTransientStateHolder,
    ) {
        // ENC-1371: single-flight guard for the Google sign-in sequence.
        private val googleSignInInFlight = AtomicBoolean(false)

        fun onThemeChange(
            scope: CoroutineScope,
            theme: AppTheme,
        ) {
            scope.launch(
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.general.theme.update",
                    "Failed to update theme",
                    "Failed to update theme",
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
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.general.haptics.update",
                    "Failed to update haptic response setting",
                    "Failed to update setting",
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
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.general.backgroundInference.update",
                    "Failed to update background inference setting",
                    "Failed to update setting",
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
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.general.transcriptionMode.update",
                    "Failed to update transcription mode",
                    "Failed to update setting",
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
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.general.dictationStyle.update",
                    "Failed to update dictation style",
                    "Failed to update setting",
                ),
            ) {
                preferencesUseCases.updateDictationStyle(style)
            }
        }

        /**
         * Sign in with Google, drop the cached DEK and stop listening, then start sync.
         * Single-flight: a second call while one sequence is in flight returns immediately.
         * [com.browntowndev.enclave.application.usecase.security.VaultReconcileResult.SyncStarted]
         * clears any retained sync-retry flag; `SyncSubscriptionRequired` enqueues no work
         * (the entitlement gate stops `StartInitialSyncUseCase` before the orchestrator),
         * so it retains the retry flag for the account retry action while indexing stays Idle.
         * Worker-failure `SyncFailed` already surfaces through the Failed indexing status
         * and sets no retained flag. `RequiresClobber` records nothing (it was silent behind the
         * deleted sheet too — see ENC-1371 report); every failure variant records one
         * outcome via [reportVaultSyncFailure] and surfaces as a snackbar message.
         */
        fun onLoginWithGoogle(scope: CoroutineScope) {
            if (!googleSignInInFlight.compareAndSet(false, true)) return
            transientState.isGoogleSignInInFlight.value = true
            scope.launch {
                try {
                    var signedIn = false
                    scope
                        .launch(
                            errorHandler.settingsCoroutineExceptionHandler(
                                ViewModelOperationNames.AUTH_GOOGLE_SIGNIN,
                                "Failed to sign in with Google",
                                "Failed to sign in",
                                errorTypeForCause = { OperationErrorType.AUTH_UNAUTHENTICATED },
                            ),
                        ) {
                            authUseCases.loginWithGoogle().getOrThrow()
                            signedIn = true
                        }.join()
                    if (!signedIn) return@launch
                    scope
                        .launch(
                            errorHandler.settingsCoroutineExceptionHandler(
                                VAULT_RECONCILE_OPERATION,
                                "Failed to reconcile vault from settings",
                                "Failed to reconcile vault",
                            ),
                        ) {
                            // Drop any in-memory DEK and stop listening before sync starts, so
                            // Application-level auth listeners cannot sync with a stale local key.
                            vaultReconciler.prepareForReauth()
                            val result = vaultReconciler.startSync(uploadLocalFirst = false)
                            when (result) {
                                is VaultReconcileResult.SyncStarted ->
                                    transientState.syncRetryRequired.value = false
                                is VaultReconcileResult.SyncSubscriptionRequired ->
                                    transientState.syncRetryRequired.value = true
                                else -> Unit
                            }
                            if (result !is VaultReconcileResult.SyncStarted) {
                                vaultSyncFailureSignal(result)?.let { signal ->
                                    reportVaultSyncFailure(signal, VAULT_RECONCILE_OPERATION, signal.userMessage)
                                }
                            }
                        }.join()
                } finally {
                    googleSignInInFlight.set(false)
                    transientState.isGoogleSignInInFlight.value = false
                }
            }
        }

        fun onLogout(scope: CoroutineScope) {
            scope.launch(
                errorHandler.settingsCoroutineExceptionHandler(
                    "auth.signout",
                    "Failed to sign out",
                    "Failed to sign out",
                    errorTypeForCause = { OperationErrorType.AUTH_UNAUTHENTICATED },
                ),
            ) {
                authUseCases.logout().getOrThrow()
            }
        }

        /**
         * ENC-1185: one bounded signal with its error type resolved at
         * mapping time: the variant's forced type where set, else the
         * settings mapping of the carried cause (of the synthetic cause
         * for a null cause, matching the record the reporter made before
         * this resolution moved here).
         */
        private fun failureSignal(
            reason: String,
            cause: Throwable?,
            userMessage: String,
            forcedErrorType: OperationErrorType? = null,
        ): VaultSyncFailureSignal =
            VaultSyncFailureSignal(
                reason = reason,
                cause = cause,
                userMessage = userMessage,
                errorType = forcedErrorType ?: settingsFailureErrorType(cause ?: IllegalStateException(reason)),
            )

        /**
         * ENC-1185/ENC-1371: maps one typed sheetless sign-in sync-failure
         * variant to its bounded signal, or null for non-failure variants
         * (SyncStarted and RequiresClobber record nothing). The dev message
         * is the bounded reason; the user message surfaces as a snackbar.
         */
        private fun vaultSyncFailureSignal(result: VaultReconcileResult): VaultSyncFailureSignal? =
            when (result) {
                is VaultReconcileResult.SyncStarted, is VaultReconcileResult.RequiresClobber -> null
                is VaultReconcileResult.SyncSubscriptionRequired ->
                    failureSignal(
                        "vault_sync_subscription_required", result.bootstrapCause,
                        "Cloud sync needs an Enclave subscription.", OperationErrorType.AUTH_NOT_ENTITLED,
                    )
                is VaultReconcileResult.SyncFailed ->
                    failureSignal("vault_sync_failed", result.cause, "Failed to start cloud sync")
                is VaultReconcileResult.DetectorFailed ->
                    failureSignal("vault_detector_failed", result.cause, "Reconciliation failed. Try again.")
                is VaultReconcileResult.PasswordMismatch ->
                    failureSignal(
                        "vault_password_mismatch", null, "Incorrect Vault Password",
                        OperationErrorType.AUTH_UNAUTHENTICATED,
                    )
                is VaultReconcileResult.UnlockFailed ->
                    failureSignal(
                        "vault_unlock_failed", null, "Incorrect Vault Password",
                        OperationErrorType.AUTH_UNAUTHENTICATED,
                    )
                is VaultReconcileResult.BootstrapFailed ->
                    failureSignal("vault_bootstrap_failed", result.cause, "Vault not initialized yet")
                is VaultReconcileResult.VaultNotInitialized ->
                    failureSignal(
                        "vault_not_initialized", null, "Vault not initialized yet",
                        OperationErrorType.RESOURCE_NOT_FOUND,
                    )
                is VaultReconcileResult.CreateVaultFailed ->
                    failureSignal("vault_create_failed", result.cause, "Failed to initialize vault")
                is VaultReconcileResult.AdoptFailed ->
                    failureSignal("vault_adopt_failed", result.cause, "Reconciliation failed. Try again.")
            }

        /**
         * ENC-1185: records exactly one EXPECTED outcome for [signal] under
         * the phase's launch-handler operation name, so a thrown failure
         * (handler) and a returned variant (here) each record once and
         * never both. [userMessage] is the final snackbar copy, resolved by
         * the caller.
         */
        private fun reportVaultSyncFailure(
            signal: VaultSyncFailureSignal,
            operationName: String,
            userMessage: String,
        ) {
            errorHandler.handleSettingsFailure(
                operationName = operationName,
                userMessage = userMessage,
                cause = signal.cause ?: IllegalStateException(signal.reason),
                devMessage = signal.reason,
                errorTypeForCause = { signal.errorType },
            )
        }
        fun onRetrySyncAndIndexing(scope: CoroutineScope) {
            // ENC-1371: launching retry clears the retained gated-start flag;
            // retrySyncAndIndexing re-checks the entitlement gate itself.
            transientState.syncRetryRequired.value = false
            scope.launch(
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.sync.retry",
                    "Failed to retry sync and indexing",
                    "Failed to retry sync",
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
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.general.customization.update",
                    "Failed to update customization setting",
                    "Failed to update setting",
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
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.general.prompt.option.update",
                    "Failed to update prompt option",
                    "Failed to update setting",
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
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.general.customPrompt.update",
                    "Failed to update custom prompt",
                    "Failed to update setting",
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

/** ENC-1185: bounded operation name shared by the vault.reconcile launch handler and its Result-failure reports. */
private const val VAULT_RECONCILE_OPERATION = "vault.reconcile"

/** ENC-1185/ENC-1371: bounded failure detail for one typed sheetless sign-in sync-failure variant. */
private data class VaultSyncFailureSignal(
    val reason: String,
    val cause: Throwable?,
    val userMessage: String,
    val errorType: OperationErrorType,
)

