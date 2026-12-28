package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.SettingsDataControlsUseCases
import com.browntowndev.enclave.application.usecase.settings.SettingsPreferencesUseCases
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelErrorRequest
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

// ENC-943 (TooManyFunctions, 14 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
internal class SettingsDataControlsDelegate
    @Inject
    constructor(
        private val dataControlsUseCases: SettingsDataControlsUseCases,
        private val preferencesUseCases: SettingsPreferencesUseCases,
        private val errorHandler: ViewModelErrorHandler,
    ) {
        fun onShowDataControlsSheet(
            sheetVisibility: MutableStateFlow<SheetVisibilityState>,
            dataControlsState: MutableStateFlow<DataControlsTransientState>,
            show: Boolean,
        ) {
            sheetVisibility.update { it.copy(dataControls = show) }
            if (!show) {
                dataControlsState.update { DataControlsTransientState() }
            }
        }

        fun onRequestDeleteAllChats(dataControlsState: MutableStateFlow<DataControlsTransientState>) {
            dataControlsState.update {
                it.copy(pendingAction = DataControlsPendingAction.DeleteChats, isDeleting = false)
            }
        }

        fun onRequestDeleteAllMedia(dataControlsState: MutableStateFlow<DataControlsTransientState>) {
            dataControlsState.update {
                it.copy(pendingAction = DataControlsPendingAction.DeleteMedia, isDeleting = false)
            }
        }

        fun onRequestDeleteAllMemories(dataControlsState: MutableStateFlow<DataControlsTransientState>) {
            dataControlsState.update {
                it.copy(pendingAction = DataControlsPendingAction.DeleteMemories, isDeleting = false)
            }
        }

        fun onRequestDeleteAllArtifacts(dataControlsState: MutableStateFlow<DataControlsTransientState>) {
            dataControlsState.update {
                it.copy(pendingAction = DataControlsPendingAction.DeleteArtifacts, isDeleting = false)
            }
        }

        fun onRequestDeleteAccount(dataControlsState: MutableStateFlow<DataControlsTransientState>) {
            dataControlsState.update {
                it.copy(pendingAction = DataControlsPendingAction.DeleteAccount, isDeleting = false)
            }
        }

        fun onDismissDataControlsConfirmation(dataControlsState: MutableStateFlow<DataControlsTransientState>) {
            dataControlsState.update { current ->
                if (current.isDeleting) {
                    current
                } else {
                    current.copy(pendingAction = null, isDeleting = false)
                }
            }
        }

        fun onAutomaticErrorTrackingChange(
            scope: CoroutineScope,
            enabled: Boolean,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.data.errorTracking.update",
                    "Failed to update automatic error tracking setting",
                    "Failed to update setting",
                    classification = FailureClassification.EXPECTED,
                    errorTypeForCause = ::settingsFailureErrorType,
                ),
            ) {
                preferencesUseCases.updateAutomaticErrorTrackingEnabled(enabled)
            }
        }

        private fun reportDeleteFailure(
            operationName: String,
            devMessage: String,
            userMessage: String,
            throwable: Throwable,
            dataControlsState: MutableStateFlow<DataControlsTransientState>,
        ) {
            errorHandler.handleError(
                ViewModelErrorRequest(
                    operationName = operationName,
                    classification = FailureClassification.EXPECTED,
                    userMessage = userMessage,
                    cause = throwable,
                    devMessage = devMessage,
                ),
            )
            dataControlsState.update {
                DataControlsTransientState(
                    deleteError = throwable.message ?: userMessage,
                    pendingAction = null,
                    isDeleting = false,
                )
            }
        }

        fun onConfirmDeleteAllChats(
            scope: CoroutineScope,
            dataControlsState: MutableStateFlow<DataControlsTransientState>,
            onSuccess: (String) -> Unit = {},
        ) {
            dataControlsState.update { it.copy(isDeleting = true, deleteError = null) }
            scope.launch {
                suspendRunCatching { dataControlsUseCases.deleteAllChats.invoke() }
                    .fold(
                        onSuccess = {
                            dataControlsState.update { DataControlsTransientState() }
                            onSuccess("All chats deleted locally. Cloud data scheduled for deletion.")
                        },
                        onFailure = { e ->
                            reportDeleteFailure(
                                "settings.data.delete.chats",
                                "Failed to delete all chats",
                                "Couldn't delete chats",
                                e,
                                dataControlsState,
                            )
                        },
                    )
            }
        }

        fun onConfirmDeleteAllMedia(
            scope: CoroutineScope,
            dataControlsState: MutableStateFlow<DataControlsTransientState>,
            onSuccess: (String) -> Unit = {},
        ) {
            dataControlsState.update { it.copy(isDeleting = true, deleteError = null) }
            scope.launch {
                suspendRunCatching { dataControlsUseCases.deleteAllMedia.invoke() }
                    .fold(
                        onSuccess = {
                            dataControlsState.update { DataControlsTransientState() }
                            onSuccess("All media deleted locally. Cloud data scheduled for deletion.")
                        },
                        onFailure = { e ->
                            reportDeleteFailure(
                                "settings.data.delete.media",
                                "Failed to delete all media",
                                "Couldn't delete media",
                                e,
                                dataControlsState,
                            )
                        },
                    )
            }
        }

        fun onConfirmDeleteAllMemories(
            scope: CoroutineScope,
            dataControlsState: MutableStateFlow<DataControlsTransientState>,
            onSuccess: (String) -> Unit = {},
        ) {
            dataControlsState.update { it.copy(isDeleting = true, deleteError = null) }
            scope.launch {
                suspendRunCatching { dataControlsUseCases.deleteAllMemories.invoke() }
                    .fold(
                        onSuccess = {
                            dataControlsState.update { DataControlsTransientState() }
                            onSuccess("All memories deleted locally. Cloud data scheduled for deletion.")
                        },
                        onFailure = { e ->
                            reportDeleteFailure(
                                "settings.data.delete.memories",
                                "Failed to delete all memories",
                                "Couldn't delete memories",
                                e,
                                dataControlsState,
                            )
                        },
                    )
            }
        }

        fun onConfirmDeleteAllArtifacts(
            scope: CoroutineScope,
            dataControlsState: MutableStateFlow<DataControlsTransientState>,
            onSuccess: (String) -> Unit = {},
        ) {
            dataControlsState.update { it.copy(isDeleting = true, deleteError = null) }
            scope.launch {
                suspendRunCatching { dataControlsUseCases.deleteAllArtifacts.invoke() }
                    .fold(
                        onSuccess = {
                            dataControlsState.update { DataControlsTransientState() }
                            onSuccess("All artifacts deleted locally. Cloud data scheduled for deletion.")
                        },
                        onFailure = { e ->
                            reportDeleteFailure(
                                "settings.data.delete.artifacts",
                                "Failed to delete all artifacts",
                                "Couldn't delete artifacts",
                                e,
                                dataControlsState,
                            )
                        },
                    )
            }
        }

        fun onConfirmDeleteAccount(
            scope: CoroutineScope,
            dataControlsState: MutableStateFlow<DataControlsTransientState>,
        ) {
            dataControlsState.update { it.copy(isDeleting = true, deleteError = null) }
            scope.launch {
                suspendRunCatching { dataControlsUseCases.deleteAccount.invoke() }
                    .fold(
                        onFailure = { e ->
                            reportDeleteFailure(
                                "settings.data.delete.account",
                                "Failed to delete account",
                                "Couldn't delete account",
                                e,
                                dataControlsState,
                            )
                        },
                        onSuccess = { result ->
                            result.fold(
                                onSuccess = { dataControlsState.update { DataControlsTransientState() } },
                                onFailure = { e ->
                                    reportDeleteFailure(
                                        "settings.data.delete.account",
                                        "Failed to delete account",
                                        "Couldn't delete account",
                                        e,
                                        dataControlsState,
                                    )
                                },
                            )
                        },
                    )
            }
        }
    }
