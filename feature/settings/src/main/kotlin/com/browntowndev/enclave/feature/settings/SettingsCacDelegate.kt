package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.settings.SettingsPreferencesUseCases
import com.browntowndev.enclave.application.usecase.sync.CloudSyncControlUseCase
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.settings.CacConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * CAC remote-coding editor handlers (ENC-381), following the
 * `SettingsSearchDelegate` shape. Field edits live in [CacTransientState];
 * the connection-test fingerprint mirrors the BYOK pattern
 * (`apiConnectionFingerprint`): a SUCCESS result is invalidated as soon as
 * the URL or the effective password changes.
 */
internal class SettingsCacDelegate
    @Inject
    constructor(
        private val preferencesUseCases: SettingsPreferencesUseCases,
        private val cloudSyncControlUseCase: CloudSyncControlUseCase,
        private val errorHandler: ViewModelErrorHandler,
    ) {
        fun buildCacEditorUiState(
            persisted: SettingsData,
            transient: CacTransientState,
            currentPassword: String,
        ): CacEditorUiState =
            CacEditorUiState(
                url = transient.url ?: persisted.cacConfig.daemonUrl,
                currentPassword = currentPassword,
                passwordPresent = persisted.cacPasswordPresent,
                connectionTestStatus = transient.connectionTestStatus,
                connectionTestFingerprint = transient.connectionTestFingerprint,
                environments = transient.environments,
                defaultEnvironment = transient.defaultEnvironment ?: persisted.cacConfig.defaultEnvironment,
                defaultProject = transient.defaultProject ?: persisted.cacConfig.defaultProject,
            )

        fun onCacUrlChange(
            cacState: MutableStateFlow<CacTransientState>,
            currentCacPassword: MutableStateFlow<String>,
            editorState: CacEditorUiState,
            url: String,
        ) {
            cacState.update { state ->
                val fingerprint =
                    cacConnectionFingerprint(
                        url = url,
                        password = currentCacPassword.value,
                        passwordPresent = editorState.passwordPresent,
                    )
                val nextStatus = state.connectionTestStatusForFingerprint(fingerprint)
                state.copy(
                    url = url,
                    connectionTestStatus = nextStatus,
                    connectionTestFingerprint = if (nextStatus == CacConnectionTestStatus.SUCCESS) fingerprint else null,
                )
            }
        }

        fun onCacPasswordChange(
            cacState: MutableStateFlow<CacTransientState>,
            currentCacPassword: MutableStateFlow<String>,
            editorState: CacEditorUiState,
            password: String,
        ) {
            currentCacPassword.value = password
            cacState.update { state ->
                val fingerprint =
                    cacConnectionFingerprint(
                        url = editorState.url,
                        password = password,
                        passwordPresent = editorState.passwordPresent,
                    )
                val nextStatus = state.connectionTestStatusForFingerprint(fingerprint)
                state.copy(
                    connectionTestStatus = nextStatus,
                    connectionTestFingerprint = if (nextStatus == CacConnectionTestStatus.SUCCESS) fingerprint else null,
                )
            }
        }

        fun onCacDefaultEnvironmentChange(
            cacState: MutableStateFlow<CacTransientState>,
            environment: String,
        ) {
            cacState.update { it.copy(defaultEnvironment = environment) }
        }

        fun onCacProjectChange(
            cacState: MutableStateFlow<CacTransientState>,
            project: String,
        ) {
            cacState.update { it.copy(defaultProject = project) }
        }

        fun onCacConnectionTestStarted(cacState: MutableStateFlow<CacTransientState>) {
            cacState.update {
                it.copy(
                    connectionTestStatus = CacConnectionTestStatus.TESTING,
                    connectionTestFingerprint = null,
                )
            }
        }

        fun onCacConnectionTestSucceeded(
            cacState: MutableStateFlow<CacTransientState>,
            currentCacPassword: MutableStateFlow<String>,
            editorState: CacEditorUiState,
            environments: List<String>,
        ) {
            val fingerprint =
                cacConnectionFingerprint(
                    url = editorState.url,
                    password = currentCacPassword.value,
                    passwordPresent = editorState.passwordPresent,
                )
            cacState.update {
                it.copy(
                    environments = environments,
                    connectionTestStatus = CacConnectionTestStatus.SUCCESS,
                    connectionTestFingerprint = fingerprint,
                )
            }
        }

        fun onCacConnectionTestFailed(cacState: MutableStateFlow<CacTransientState>) {
            cacState.update {
                it.copy(
                    connectionTestStatus = CacConnectionTestStatus.IDLE,
                    connectionTestFingerprint = null,
                )
            }
        }

        fun onSaveCacSettings(
            scope: CoroutineScope,
            tag: String,
            editorState: CacEditorUiState,
            currentCacPassword: MutableStateFlow<String>,
            onSuccess: () -> Unit,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    tag,
                    "Failed to save CAC settings",
                    "Failed to save CAC settings",
                ),
            ) {
                if (!editorState.canSave) {
                    throw IllegalStateException("A CAC daemon URL and MCP password are required")
                }

                preferencesUseCases.saveCacConfig(
                    CacConfig(
                        daemonUrl = editorState.url.trim(),
                        defaultEnvironment = editorState.defaultEnvironment.trim(),
                        defaultProject = editorState.defaultProject.trim(),
                    ),
                )
                val enteredPassword = currentCacPassword.value.trim()
                if (enteredPassword.isNotBlank()) {
                    preferencesUseCases.saveCacMcpPassword(enteredPassword)
                }

                cloudSyncControlUseCase.triggerSync()

                currentCacPassword.value = ""
                onSuccess()
            }
        }

        fun onClearCacMcpPassword(
            scope: CoroutineScope,
            tag: String,
            cacState: MutableStateFlow<CacTransientState>,
            currentCacPassword: MutableStateFlow<String>,
        ) {
            scope.launch(errorHandler.coroutineExceptionHandler(tag, "Failed to clear CAC MCP password", "Failed to clear CAC password")) {
                preferencesUseCases.clearCacMcpPassword()
                currentCacPassword.value = ""
                cacState.update {
                    it.copy(
                        connectionTestStatus = CacConnectionTestStatus.IDLE,
                        connectionTestFingerprint = null,
                    )
                }
            }
        }

        fun onRemoveCacSettings(
            scope: CoroutineScope,
            tag: String,
            cacState: MutableStateFlow<CacTransientState>,
            currentCacPassword: MutableStateFlow<String>,
            onSuccess: () -> Unit,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    tag,
                    "Failed to remove CAC settings",
                    "Failed to remove CAC settings",
                ),
            ) {
                preferencesUseCases.clearCacMcpPassword()
                preferencesUseCases.clearCacConfig()

                cloudSyncControlUseCase.triggerSync()

                currentCacPassword.value = ""
                cacState.value = CacTransientState()
                onSuccess()
            }
        }

        private fun CacTransientState.connectionTestStatusForFingerprint(fingerprint: String): CacConnectionTestStatus =
            if (connectionTestStatus == CacConnectionTestStatus.SUCCESS && connectionTestFingerprint != fingerprint) {
                CacConnectionTestStatus.IDLE
            } else {
                connectionTestStatus
            }
    }

/**
 * Fingerprint of the values a successful connection test proved. Mirrors
 * `apiConnectionFingerprint`: when no password was entered, a stable
 * sentinel stands in for the stored credential (its value is never read
 * into the UI layer), so editing either field after a success produces a
 * different fingerprint and the delegate resets the status to IDLE.
 */
internal fun cacConnectionFingerprint(
    url: String,
    password: String,
    passwordPresent: Boolean,
): String =
    "${url.trim()}|${password.trim().ifBlank { if (passwordPresent) STORED_CAC_PASSWORD_PART else "" }}"

private const val STORED_CAC_PASSWORD_PART = "<stored-cac-mcp-password>"
