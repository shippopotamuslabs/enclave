package com.browntowndev.enclave.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.settings.SettingsPreferencesUseCases
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val STATE_SHARING_TIMEOUT_MS = 5_000L

/**
 * Destination-scoped ViewModel for the CAC Remote Coding configure screen (ENC-887).
 * Owns transient editor state and connection-test events independently from [SettingsViewModel].
 */
@HiltViewModel
internal class CacConfigureViewModel
    @Inject
    constructor(
        preferencesUseCases: SettingsPreferencesUseCases,
        private val cacDelegate: SettingsCacDelegate,
        private val errorHandler: ViewModelErrorHandler,
    ) : ViewModel() {
        private val _cacState = MutableStateFlow(CacTransientState())
        private val _currentCacPassword = MutableStateFlow("")
        private val _snackbarMessages = Channel<String>(Channel.BUFFERED)

        val snackbarMessages: Flow<String> = _snackbarMessages.receiveAsFlow()

        private val persistedSettingsFlow = preferencesUseCases.getSettings()

        val uiState: StateFlow<CacEditorUiState> =
            combine(
                persistedSettingsFlow
                    .distinctUntilChangedBy { it.cacConfig to it.cacPasswordPresent },
                _cacState,
                _currentCacPassword,
            ) { persisted, transient, password ->
                cacDelegate.buildCacEditorUiState(persisted, transient, password)
            }.distinctUntilChanged()
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(STATE_SHARING_TIMEOUT_MS),
                    initialValue = CacEditorUiState(),
                )

        fun onCacUrlChange(url: String) {
            _cacState.update { state ->
                state.copy(
                    url = url,
                    connectionTestDiagnostic = null,
                    connectionTestFingerprint =
                        if (state.connectionTestStatus == CacConnectionTestStatus.SUCCESS) {
                            state.connectionTestFingerprint
                        } else {
                            null
                        },
                )
            }
            if (_cacState.value.connectionTestStatus == CacConnectionTestStatus.SUCCESS) {
                viewModelScope.launch(
                    errorHandler.coroutineExceptionHandler(
                        "settings.cac.url.change",
                        "Failed to update CAC URL",
                        "",
                        classification = FailureClassification.EXPECTED,
                    ),
                ) {
                    val persisted = persistedSettingsFlow.first()
                    if (_cacState.value.connectionTestStatus != CacConnectionTestStatus.SUCCESS) return@launch
                    val latestUrl = _cacState.value.url ?: persisted.cacConfig.daemonUrl
                    cacDelegate.onCacUrlChange(_cacState, _currentCacPassword, buildCacEditorState(persisted), latestUrl)
                }
            }
        }

        fun onCacPasswordChange(password: String) {
            _currentCacPassword.value = password
            _cacState.update { state ->
                state.copy(
                    connectionTestDiagnostic = null,
                    connectionTestFingerprint =
                        if (state.connectionTestStatus == CacConnectionTestStatus.SUCCESS) {
                            state.connectionTestFingerprint
                        } else {
                            null
                        },
                )
            }
            if (_cacState.value.connectionTestStatus == CacConnectionTestStatus.SUCCESS) {
                viewModelScope.launch(
                    errorHandler.coroutineExceptionHandler(
                        "settings.cac.password.change",
                        "Failed to update CAC password",
                        "",
                        classification = FailureClassification.EXPECTED,
                    ),
                ) {
                    val persisted = persistedSettingsFlow.first()
                    if (_cacState.value.connectionTestStatus != CacConnectionTestStatus.SUCCESS) return@launch
                    cacDelegate.onCacPasswordChange(
                        _cacState,
                        _currentCacPassword,
                        buildCacEditorState(persisted),
                        _currentCacPassword.value,
                    )
                }
            }
        }

        fun onCacDefaultEnvironmentChange(environment: String) =
            cacDelegate.onCacDefaultEnvironmentChange(_cacState, environment)

        fun onCacProjectChange(project: String) =
            cacDelegate.onCacProjectChange(_cacState, project)

        fun onCacConnectionTestStarted() =
            cacDelegate.onCacConnectionTestStarted(_cacState)

        fun onCacConnectionTestSucceeded(
            environments: List<String>,
            diagnostic: CacConnectionDiagnostic? = null,
        ) {
            viewModelScope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.cac.connection.testSucceeded",
                    "Failed to apply CAC connection test result",
                    "",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val persisted = persistedSettingsFlow.first()
                cacDelegate.onCacConnectionTestSucceeded(
                    _cacState,
                    _currentCacPassword,
                    buildCacEditorState(persisted),
                    environments,
                    diagnostic,
                )
            }
        }

        fun onCacConnectionTestFailed(diagnostic: CacConnectionDiagnostic? = null) =
            cacDelegate.onCacConnectionTestFailed(_cacState, diagnostic)

        fun onTestCacConnection() {
            if (_cacState.value.connectionTestStatus == CacConnectionTestStatus.TESTING) return
            viewModelScope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.cac.connection.test",
                    "Failed to test CAC connection",
                    "Connection test failed",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val persisted = persistedSettingsFlow.first()
                cacDelegate.onCacTestConnection(
                    viewModelScope,
                    _cacState,
                    _currentCacPassword,
                    buildCacEditorState(persisted),
                ) { message -> _snackbarMessages.trySend(message) }
            }
        }

        fun onSaveCacSettings(onSuccess: () -> Unit) {
            viewModelScope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.cac.save",
                    "Failed to save CAC settings",
                    "Failed to save CAC settings",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val persisted = persistedSettingsFlow.first()
                cacDelegate.onSaveCacSettings(viewModelScope, buildCacEditorState(persisted), _currentCacPassword, onSuccess)
            }
        }

        fun onClearCacMcpPassword() =
            cacDelegate.onClearCacMcpPassword(viewModelScope, _cacState, _currentCacPassword)

        fun onRemoveCacSettings(onSuccess: () -> Unit) =
            cacDelegate.onRemoveCacSettings(viewModelScope, _cacState, _currentCacPassword, onSuccess)

        private fun buildCacEditorState(persisted: SettingsData): CacEditorUiState =
            cacDelegate.buildCacEditorUiState(
                persisted = persisted,
                transient = _cacState.value,
                currentPassword = _currentCacPassword.value,
            )
    }
