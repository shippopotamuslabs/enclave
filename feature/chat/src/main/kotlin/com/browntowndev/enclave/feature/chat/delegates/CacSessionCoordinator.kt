package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.port.cac.CacConnectionTestRequest
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.cac.ObserveCacBindingUseCase
import com.browntowndev.enclave.application.usecase.cac.StartCacSessionUseCase
import com.browntowndev.enclave.application.usecase.cac.StopCacSessionUseCase
import com.browntowndev.enclave.application.usecase.cac.TestCacConnectionUseCase
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacConnectionTestResult
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.feature.chat.CacSessionBannerUi
import com.browntowndev.enclave.feature.chat.CacSessionChooserUiState
import com.browntowndev.enclave.feature.chat.CacSessionPhaseUi
import com.browntowndev.enclave.feature.chat.CacSessionStartConfirmUi
import com.browntowndev.enclave.feature.chat.CacSessionUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.URI
import javax.inject.Inject

/**
 * Owns CAC remote-session UI state for chat (ENC-384): configuration
 * presence, the persistent session banner, the session chooser, and the
 * first-session start confirmation.
 *
 * The banner is fed exclusively by the host-side binding record (observed
 * through ObserveCacBindingUseCase); the UI never polls the daemon and
 * never sees the daemon session id. Terminal bindings are retained by the
 * lifecycle layer, so DONE/FAILED/STOPPED sticky phases are derived here:
 * a binding that ends while this chat is open keeps showing its terminal
 * phase until dismissed, instead of flashing through DONE into STOPPED.
 *
 * Starting a session goes through the chooser confirmation (host +
 * environment named) and then StartCacSessionUseCase; tool-call starts
 * keep flowing through the inference gate unchanged.
 */
class CacSessionCoordinator
    @Inject
    constructor(
        private val observeCacBindingUseCase: ObserveCacBindingUseCase,
        private val startCacSessionUseCase: StartCacSessionUseCase,
        private val stopCacSessionUseCase: StopCacSessionUseCase,
        private val testCacConnectionUseCase: TestCacConnectionUseCase,
        private val errorHandler: ViewModelErrorHandler,
    ) {
        private val _uiState = MutableStateFlow(CacSessionUiState())
        val uiState: StateFlow<CacSessionUiState> = _uiState.asStateFlow()

        private var scope: CoroutineScope? = null
        private var currentChatId: String? = null
        private var latestSettings: SettingsData? = null
        private var lastActivePhase: CacSessionPhaseUi? = null
        private var stickyTerminalBanner: CacSessionBannerUi? = null
        private var bannerDismissed = false

        fun start(
            scope: CoroutineScope,
            chatIdFlow: Flow<String?>,
            settingsFlow: Flow<SettingsData>,
        ) {
            this.scope = scope
            scope.launch {
                settingsFlow.collect { settings ->
                    latestSettings = settings
                    _uiState.update { state ->
                        state.copy(
                            isConfigured = settings.isCacConfigured,
                            daemonHost = cacDaemonHost(settings.cacConfig.daemonUrl),
                        )
                    }
                }
            }
            scope.launch {
                chatIdFlow
                    .onEach { chatId ->
                        currentChatId = chatId
                        lastActivePhase = null
                        stickyTerminalBanner = null
                        bannerDismissed = false
                        _uiState.update { it.copy(banner = null, chooser = null, pendingStartConfirm = null) }
                    }.flatMapLatest { chatId ->
                        if (chatId == null) flowOf(null) else observeCacBindingUseCase(chatId)
                    }.collect { binding -> onBinding(binding) }
            }
        }

        fun openChooser() {
            if (!_uiState.value.isConfigured) return
            val banner = _uiState.value.banner
            if (banner != null && !banner.phase.isTerminalPhase()) return
            val savedEnvironment = latestSettings?.cacConfig?.defaultEnvironment.orEmpty()
            val savedProject = latestSettings?.cacConfig?.defaultProject.orEmpty()
            _uiState.update { state ->
                state.copy(
                    chooser =
                        CacSessionChooserUiState(
                            isLoadingEnvironments = true,
                            selectedEnvironment = savedEnvironment,
                            project = savedProject,
                        ),
                )
            }
            val activeScope = scope ?: return
            activeScope.launch {
                val result =
                    try {
                        testCacConnectionUseCase(CacConnectionTestRequest())
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        errorHandler.handleError(TAG, "Failed to load CAC environments", error, "Connection test failed")
                        CacConnectionTestResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
                    }
                _uiState.update { state ->
                    val chooser = state.chooser ?: return@update state
                    state.copy(chooser = chooser.withEnvironments(result, savedEnvironment))
                }
            }
        }

        fun onEnvironmentSelected(environment: String) {
            _uiState.update { state ->
                state.chooser?.let { state.copy(chooser = it.copy(selectedEnvironment = environment)) } ?: state
            }
        }

        fun onProjectChange(project: String) {
            _uiState.update { state ->
                state.chooser?.let { state.copy(chooser = it.copy(project = project)) } ?: state
            }
        }

        fun dismissChooser() {
            _uiState.update { it.copy(chooser = null) }
        }

        fun requestStart() {
            val chooser = _uiState.value.chooser ?: return
            if (chooser.selectedEnvironment.isBlank()) return
            _uiState.update { state ->
                state.copy(
                    chooser = null,
                    pendingStartConfirm =
                        CacSessionStartConfirmUi(
                            host = state.daemonHost.orEmpty(),
                            environment = chooser.selectedEnvironment,
                            project = chooser.project.trim(),
                        ),
                )
            }
        }

        fun dismissStartConfirm() {
            _uiState.update { it.copy(pendingStartConfirm = null) }
        }

        fun confirmStart() {
            val confirm = _uiState.value.pendingStartConfirm ?: return
            val chatId = currentChatId ?: return
            _uiState.update { it.copy(pendingStartConfirm = null) }
            val activeScope = scope ?: return
            activeScope.launch {
                try {
                    startCacSessionUseCase(
                        chatId = chatId,
                        environment = confirm.environment,
                        project = confirm.project.takeIf { it.isNotBlank() },
                    )
                } catch (error: CancellationException) {
                    throw error
                } catch (error: CacRemoteException) {
                    errorHandler.handleError(TAG, "Failed to start CAC session", error, startErrorCopy(error))
                } catch (error: Exception) {
                    errorHandler.handleError(TAG, "Failed to start CAC session", error)
                }
            }
        }

        fun stopSession() {
            val chatId = currentChatId ?: return
            val activeScope = scope ?: return
            activeScope.launch {
                try {
                    stopCacSessionUseCase(chatId)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    errorHandler.handleError(TAG, "Failed to stop CAC session", error)
                }
            }
        }

        fun dismissBanner() {
            bannerDismissed = true
            _uiState.update { state ->
                if (state.banner?.phase?.isTerminalPhase() == true) state.copy(banner = null) else state
            }
        }

        private fun onBinding(binding: CacChatBinding?) {
            _uiState.update { state ->
                if (binding == null) {
                    lastActivePhase = null
                    stickyTerminalBanner = null
                    state.copy(banner = null)
                } else {
                    state.copy(banner = bannerFor(binding))
                }
            }
        }

        private fun bannerFor(binding: CacChatBinding): CacSessionBannerUi? {
            if (binding.pendingStop) return stickyTerminalBanner?.takeUnless { bannerDismissed }
            return when (binding.status) {
                CacSessionStatus.PROVISIONING -> activeBanner(CacSessionPhaseUi.STARTING, binding)
                CacSessionStatus.RUNNING,
                CacSessionStatus.IDLE,
                CacSessionStatus.WAITING,
                CacSessionStatus.UNKNOWN,
                -> activeBanner(CacSessionPhaseUi.RUNNING, binding)
                CacSessionStatus.DONE -> terminalBanner(CacSessionPhaseUi.COMPLETE, binding)
                CacSessionStatus.FAILED -> terminalBanner(CacSessionPhaseUi.FAILED, binding)
                CacSessionStatus.STOPPED ->
                    stickyTerminalBanner?.takeUnless { bannerDismissed }
                        ?: stoppedBanner(binding)
            }
        }

        private fun activeBanner(
            phase: CacSessionPhaseUi,
            binding: CacChatBinding,
        ): CacSessionBannerUi {
            lastActivePhase = phase
            bannerDismissed = false
            return CacSessionBannerUi(phase = phase, environment = binding.environment, project = binding.project)
        }

        private fun terminalBanner(
            phase: CacSessionPhaseUi,
            binding: CacChatBinding,
        ): CacSessionBannerUi {
            val banner = CacSessionBannerUi(phase = phase, environment = binding.environment, project = binding.project)
            stickyTerminalBanner = banner
            bannerDismissed = false
            return banner
        }

        private fun stoppedBanner(binding: CacChatBinding): CacSessionBannerUi? {
            if (lastActivePhase == null || bannerDismissed) return null
            val banner =
                CacSessionBannerUi(
                    phase = CacSessionPhaseUi.STOPPED,
                    environment = binding.environment,
                    project = binding.project,
                )
            stickyTerminalBanner = banner
            return banner
        }

        private fun CacSessionChooserUiState.withEnvironments(
            result: CacConnectionTestResult,
            savedEnvironment: String,
        ): CacSessionChooserUiState =
            when (result) {
                is CacConnectionTestResult.Success -> {
                    val options =
                        result.environments.map { it.name }.ifEmpty {
                            listOfNotNull(savedEnvironment.takeIf { it.isNotBlank() })
                        }
                    copy(
                        isLoadingEnvironments = false,
                        environments = options,
                        selectedEnvironment =
                            options.firstOrNull { it == selectedEnvironment } ?: options.firstOrNull().orEmpty(),
                        envLoadFailed = result.diagnostic == CacConnectionDiagnostic.ENV_LIST_FAILED,
                    )
                }
                is CacConnectionTestResult.Failure ->
                    copy(
                        isLoadingEnvironments = false,
                        environments = listOfNotNull(savedEnvironment.takeIf { it.isNotBlank() }),
                        envLoadFailed = true,
                    )
            }

        private fun CacSessionPhaseUi.isTerminalPhase(): Boolean =
            this == CacSessionPhaseUi.COMPLETE ||
                this == CacSessionPhaseUi.FAILED ||
                this == CacSessionPhaseUi.STOPPED

        private fun startErrorCopy(error: CacRemoteException): String =
            when (error) {
                CacRemoteException.NotConfigured -> "Enter a daemon URL and MCP password in settings first."
                CacRemoteException.InvalidUrl -> "Enter a valid https daemon address in settings."
                CacRemoteException.Unauthorized ->
                    "MCP password rejected. Enter the CAC_MCP_PASSWORD value from the daemon configuration."
                is CacRemoteException.Unreachable ->
                    "Could not reach the daemon. Check the address, and that the daemon is running."
                CacRemoteException.NotMcpEndpoint -> "That address answered, but it is not a CAC daemon."
                is CacRemoteException.TransportIo,
                is CacRemoteException.DaemonError,
                is CacRemoteException.SessionGone,
                -> "Could not start the CAC session. Try again."
            }

        private fun cacDaemonHost(url: String): String? = runCatching { URI(url.trim()).host }.getOrNull()

        private companion object {
            const val TAG = "CacSessionCoordinator"
        }
    }
