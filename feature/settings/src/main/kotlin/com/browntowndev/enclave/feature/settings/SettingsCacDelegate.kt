package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.cac.CacConnectionTestRequest
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.cac.TestCacConnectionUseCase
import com.browntowndev.enclave.application.usecase.settings.SettingsPreferencesUseCases
import com.browntowndev.enclave.application.usecase.sync.CloudSyncControlUseCase
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacConnectionTestResult
import com.browntowndev.enclave.domain.model.settings.CacConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.URI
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
        private val testCacConnectionUseCase: TestCacConnectionUseCase,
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
                connectionTestDiagnostic = transient.connectionTestDiagnostic,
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
                    connectionTestDiagnostic = null,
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
                    connectionTestDiagnostic = null,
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
                    connectionTestDiagnostic = null,
                )
            }
        }

        fun onCacConnectionTestSucceeded(
            cacState: MutableStateFlow<CacTransientState>,
            currentCacPassword: MutableStateFlow<String>,
            editorState: CacEditorUiState,
            environments: List<String>,
            diagnostic: CacConnectionDiagnostic? = null,
        ) {
            val fingerprint =
                cacConnectionFingerprint(
                    url = editorState.url,
                    password = currentCacPassword.value,
                    passwordPresent = editorState.passwordPresent,
                )
            cacState.update { state ->
                // Preserve the effective selection when the daemon still lists
                // it; otherwise clear transiently (empty string overrides the
                // persisted fallback) so the picker never shows a stale name.
                val effectiveSelection = state.defaultEnvironment ?: editorState.defaultEnvironment
                val preservedSelection =
                    if (effectiveSelection in environments) state.defaultEnvironment else ""
                state.copy(
                    environments = environments,
                    defaultEnvironment = preservedSelection,
                    connectionTestStatus = CacConnectionTestStatus.SUCCESS,
                    connectionTestFingerprint = fingerprint,
                    connectionTestDiagnostic = diagnostic?.toUi(),
                )
            }
        }

        fun onCacConnectionTestFailed(
            cacState: MutableStateFlow<CacTransientState>,
            diagnostic: CacConnectionDiagnostic? = null,
        ) {
            cacState.update {
                it.copy(
                    connectionTestStatus = CacConnectionTestStatus.IDLE,
                    connectionTestFingerprint = null,
                    connectionTestDiagnostic = diagnostic?.toUi(),
                )
            }
        }

        /**
         * Runs one CAC connection test against the values currently in the
         * editor (ENC-383), mirroring the BYOK coordinator shape. Exactly
         * one attempt: the use case owns the single-attempt policy, and the
         * TESTING guard here keeps a double-tap from starting a second.
         * The port contract returns typed failures instead of throwing; an
         * escaping exception is mapped to TRANSPORT_IO so the editor never
         * sticks in TESTING.
         */
        fun onCacTestConnection(
            scope: CoroutineScope,
            tag: String,
            cacState: MutableStateFlow<CacTransientState>,
            currentCacPassword: MutableStateFlow<String>,
            editorState: CacEditorUiState,
            onShowSnackbar: (String) -> Unit,
        ) {
            if (editorState.connectionTestStatus == CacConnectionTestStatus.TESTING) return
            if (editorState.url.isBlank() || !editorState.hasPassword) return
            onCacConnectionTestStarted(cacState)
            scope.launch(
                errorHandler.coroutineExceptionHandler(tag, "Failed to test CAC connection", "Connection test failed"),
            ) {
                var handledByErrorHandler = false
                val result =
                    try {
                        testCacConnectionUseCase(
                            CacConnectionTestRequest(
                                url = editorState.url.takeIf { it.isNotBlank() },
                                enteredPassword = currentCacPassword.value.takeIf { it.isNotBlank() },
                            ),
                        )
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        handledByErrorHandler = true
                        errorHandler.handleError(tag, "Failed to test CAC connection", error, "Connection test failed")
                        CacConnectionTestResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
                    }
                when (result) {
                    is CacConnectionTestResult.Success -> {
                        onCacConnectionTestSucceeded(
                            cacState = cacState,
                            currentCacPassword = currentCacPassword,
                            editorState = editorState,
                            environments = result.environments.map { it.name },
                            diagnostic = result.diagnostic,
                        )
                        result.diagnostic?.let { diagnostic ->
                            onShowSnackbar(cacConnectionCopy(diagnostic.toUi(), cacDaemonHost(editorState.url)))
                        }
                    }
                    is CacConnectionTestResult.Failure -> {
                        onCacConnectionTestFailed(cacState, result.diagnostic)
                        // An escaping exception was already reported (and shown)
                        // by the error handler above; typed failures show here.
                        if (!handledByErrorHandler) {
                            onShowSnackbar(cacConnectionCopy(result.diagnostic.toUi(), cacDaemonHost(editorState.url)))
                        }
                    }
                }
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
                        connectionTestDiagnostic = null,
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
): String = "${url.trim()}|${password.trim().ifBlank { if (passwordPresent) STORED_CAC_PASSWORD_PART else "" }}"

private const val STORED_CAC_PASSWORD_PART = "<stored-cac-mcp-password>"

/**
 * Display copy for a CAC connection-test diagnostic (ENC-383). Presentation
 * layer only: domain carries the typed code, this maps it to words. The
 * unreachable copy names the daemon host when one can be parsed.
 */
internal fun cacConnectionCopy(
    diagnostic: CacConnectionDiagnosticUi,
    daemonHost: String?,
): String =
    when (diagnostic) {
        CacConnectionDiagnosticUi.NOT_CONFIGURED -> "Enter a daemon URL and MCP password first."
        CacConnectionDiagnosticUi.INVALID_URL -> "Enter a valid https address. The /mcp path gets added for you."
        CacConnectionDiagnosticUi.UNAUTHORIZED ->
            "MCP password rejected. Enter the CAC_MCP_PASSWORD value from the daemon configuration."
        CacConnectionDiagnosticUi.UNREACHABLE ->
            if (daemonHost.isNullOrBlank()) {
                "Couldn't reach the daemon. Check the address, and that the daemon is running."
            } else {
                "Couldn't reach " + daemonHost + ". Check the address, and that the daemon is running."
            }
        CacConnectionDiagnosticUi.NOT_MCP_ENDPOINT -> "That address answered, but it is not a CAC daemon."
        CacConnectionDiagnosticUi.TRANSPORT_IO -> "The connection dropped while testing. Try again."
        CacConnectionDiagnosticUi.ENV_LIST_FAILED -> "Connected. Listing environments failed, so the picker is empty."
    }

/** Maps the domain diagnostic onto its UI-layer mirror for editor state. */
internal fun CacConnectionDiagnostic.toUi(): CacConnectionDiagnosticUi =
    when (this) {
        CacConnectionDiagnostic.NOT_CONFIGURED -> CacConnectionDiagnosticUi.NOT_CONFIGURED
        CacConnectionDiagnostic.INVALID_URL -> CacConnectionDiagnosticUi.INVALID_URL
        CacConnectionDiagnostic.UNAUTHORIZED -> CacConnectionDiagnosticUi.UNAUTHORIZED
        CacConnectionDiagnostic.UNREACHABLE -> CacConnectionDiagnosticUi.UNREACHABLE
        CacConnectionDiagnostic.NOT_MCP_ENDPOINT -> CacConnectionDiagnosticUi.NOT_MCP_ENDPOINT
        CacConnectionDiagnostic.TRANSPORT_IO -> CacConnectionDiagnosticUi.TRANSPORT_IO
        CacConnectionDiagnostic.ENV_LIST_FAILED -> CacConnectionDiagnosticUi.ENV_LIST_FAILED
    }

/** Host portion of [url] for copy, or null when unparseable. Never carries credentials. */
internal fun cacDaemonHost(url: String): String? = runCatching { URI(url.trim()).host }.getOrNull()
