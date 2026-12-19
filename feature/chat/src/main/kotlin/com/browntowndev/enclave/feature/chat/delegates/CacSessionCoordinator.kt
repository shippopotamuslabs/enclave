package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.port.inference.AuthProvider
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectUrlUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase
import com.browntowndev.enclave.application.usecase.cac.ListCacEnvironmentsUseCase
import com.browntowndev.enclave.application.usecase.cac.ObserveCacBindingUseCase
import com.browntowndev.enclave.application.usecase.cac.StartCacProgressPollingUseCase
import com.browntowndev.enclave.application.usecase.cac.StartCacSessionUseCase
import com.browntowndev.enclave.application.usecase.cac.StopCacProgressPollingUseCase
import com.browntowndev.enclave.application.usecase.cac.StopCacSessionUseCase
import com.browntowndev.enclave.application.usecase.cac.StopIdleCacSessionsUseCase
import com.browntowndev.enclave.application.usecase.inference.ObserveProviderAuthPromptUseCase
import com.browntowndev.enclave.application.usecase.inference.ResolveProviderAuthPromptUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.core.ui.cac.ProviderAuthCardUiState
import com.browntowndev.enclave.core.ui.cac.cacRemoteExceptionCopy
import com.browntowndev.enclave.core.ui.cac.isValidGitHubConnectUrl
import com.browntowndev.enclave.core.ui.cac.repoPickerAllowsSubmit
import com.browntowndev.enclave.core.ui.cac.toRepoPickerUiState
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacConnectionTestResult
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import com.browntowndev.enclave.domain.model.cac.cacDaemonHost
import com.browntowndev.enclave.feature.chat.CacSessionChooserUiState
import com.browntowndev.enclave.feature.chat.CacSessionPhaseUi
import com.browntowndev.enclave.feature.chat.CacSessionStartConfirmUi
import com.browntowndev.enclave.feature.chat.CacSessionUiState
import com.browntowndev.enclave.feature.chat.ChatOperationNames
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Owns CAC remote-session UI state for chat (ENC-384): configuration
 * presence, the persistent session banner, the session chooser, and the
 * first-session start confirmation.
 *
 * The banner is fed exclusively by the host-side binding record (observed
 * through ObserveCacBindingUseCase); the UI never polls the daemon and
 * never sees the daemon session id. Banner derivation is the pure
 * [deriveCacBanner] reducer: terminal bindings are retained by the
 * lifecycle layer, so DONE/FAILED stickiness and dismissal stickiness are
 * derived there instead of mutating coordinator fields mid-emission.
 *
 * Starting a session goes through the chooser confirmation (host +
 * environment named) and then StartCacSessionUseCase; tool-call starts
 * keep flowing through the inference gate unchanged. Actions take the
 * caller scope (ViewModel passes viewModelScope, like the settings
 * delegates); the flows passed to [start] are the long-lived inputs and
 * are read directly instead of mirrored into fields.
 */
class CacSessionCoordinator
    @Inject
    constructor(
        private val observeCacBindingUseCase: ObserveCacBindingUseCase,
        private val startCacSessionUseCase: StartCacSessionUseCase,
        private val stopCacSessionUseCase: StopCacSessionUseCase,
        private val listCacEnvironmentsUseCase: ListCacEnvironmentsUseCase,
        private val getGitHubConnectionUseCase: GetGitHubConnectionUseCase,
        private val getGitHubConnectUrlUseCase: GetGitHubConnectUrlUseCase,
        private val observeProviderAuthPromptUseCase: ObserveProviderAuthPromptUseCase,
        private val resolveProviderAuthPromptUseCase: ResolveProviderAuthPromptUseCase,
        private val stopIdleCacSessionsUseCase: StopIdleCacSessionsUseCase,
        private val startCacProgressPollingUseCase: StartCacProgressPollingUseCase,
        private val stopCacProgressPollingUseCase: StopCacProgressPollingUseCase,
        private val errorHandler: ViewModelErrorHandler,
        private val loggingPort: LoggingPort,
    ) {
        private val _uiState = MutableStateFlow(CacSessionUiState())
        val uiState: StateFlow<CacSessionUiState> = _uiState.asStateFlow()

        private var started = false
        private var chatIdState: StateFlow<String?>? = null
        private var settingsFlow: StateFlow<SettingsData>? = null
        private var derivation = CacBannerDerivation()
        private var lastBinding: CacChatBinding? = null
        private var startJob: Job? = null
        private var repoLoadJob: Job? = null
        private var authCheckJob: Job? = null
        private var pollingChatId: String? = null

        fun start(
            scope: CoroutineScope,
            chatIdState: StateFlow<String?>,
            settingsFlow: StateFlow<SettingsData>,
        ) {
            if (started) return
            started = true
            this.chatIdState = chatIdState
            this.settingsFlow = settingsFlow
            settingsFlow
                .onEach { settings ->
                    _uiState.update { state ->
                        state.copy(
                            isConfigured = settings.isCacConfigured,
                            daemonHost = cacDaemonHost(settings.cacConfig.daemonUrl),
                        )
                    }
                }.launchIn(scope)
            chatIdState
                .onEach { chatId ->
                    stopPollingExcept(chatId)
                    derivation = CacBannerDerivation()
                    lastBinding = null
                    startJob?.cancel()
                    startJob = null
                    _uiState.update {
                        it.copy(banner = null, chooser = null, pendingStartConfirm = null, isStarting = false)
                    }
                    if (chatId != null) {
                        // On-chat-open idle check (ENC-389): silent and
                        // best-effort; the periodic worker is the backstop.
                        scope.launch {
                            try {
                                stopIdleCacSessionsUseCase.checkChat(chatId)
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                loggingPort.debug(
                                    TAG,
                                    "CAC idle check on chat open failed (" + error.javaClass.simpleName + ")",
                                )
                            }
                        }
                    }
                }.flatMapLatest { chatId ->
                    if (chatId == null) flowOf(null) else observeCacBindingUseCase(chatId)
                }.onEach { binding -> onBinding(binding) }
                .launchIn(scope)
            observeProviderAuthPromptUseCase()
                .onEach { request ->
                    if (request == null || request.provider != AuthProvider.GITHUB) {
                        _uiState.update { it.copy(providerAuthCard = null) }
                    } else if (_uiState.value.providerAuthCard?.requestId != request.requestId) {
                        _uiState.update {
                            it.copy(providerAuthCard = ProviderAuthCardUiState.Waiting(request.requestId))
                        }
                        checkProviderAuthConnection(scope, request.requestId)
                    }
                }.launchIn(scope)
        }

        fun onProviderAuthConnectClick(
            scope: CoroutineScope,
            openUrl: (String) -> Unit,
        ) {
            val requestId = _uiState.value.providerAuthCard?.requestId ?: return
            scope.launch {
                val url = (getGitHubConnectUrlUseCase() as? GitHubConnectionResult.Success)?.value
                if (url != null && isValidGitHubConnectUrl(url)) {
                    _uiState.update {
                        it.copy(
                            providerAuthCard =
                                ProviderAuthCardUiState.Waiting(requestId, isBrowserOpen = true),
                        )
                    }
                    openUrl(url)
                } else {
                    onProviderAuthBrowserOpenFailed(IllegalArgumentException("Invalid GitHub connect URL"))
                }
            }
        }

        fun onProviderAuthBrowserOpenFailed(error: Exception) {
            val requestId = _uiState.value.providerAuthCard?.requestId ?: return
            loggingPort.debug(TAG, "Provider auth browser open failed (" + error.javaClass.simpleName + ")")
            _uiState.update {
                it.copy(providerAuthCard = ProviderAuthCardUiState.Failed(requestId, ""))
            }
        }

        fun onProviderAuthResume(scope: CoroutineScope) {
            val card = _uiState.value.providerAuthCard ?: return
            if (card is ProviderAuthCardUiState.Waiting && card.isBrowserOpen) {
                checkProviderAuthConnection(scope, card.requestId)
            }
        }

        fun onProviderAuthRetry(scope: CoroutineScope) {
            val requestId = _uiState.value.providerAuthCard?.requestId ?: return
            _uiState.update { it.copy(providerAuthCard = ProviderAuthCardUiState.Waiting(requestId)) }
            checkProviderAuthConnection(scope, requestId)
        }

        fun onProviderAuthContinue() {
            val requestId = _uiState.value.providerAuthCard?.requestId ?: return
            _uiState.update { it.copy(providerAuthCard = null) }
            resolveProviderAuthPromptUseCase(requestId = requestId, connected = true)
        }

        fun onProviderAuthCancel() {
            val requestId = _uiState.value.providerAuthCard?.requestId ?: return
            authCheckJob?.cancel()
            _uiState.update { it.copy(providerAuthCard = null) }
            resolveProviderAuthPromptUseCase(requestId = requestId, connected = false)
        }

        private fun checkProviderAuthConnection(
            scope: CoroutineScope,
            requestId: String,
        ) {
            authCheckJob?.cancel()
            authCheckJob =
                scope.launch {
                    val result =
                        try {
                            getGitHubConnectionUseCase()
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            loggingPort.debug(TAG, "Provider auth check failed (" + error.javaClass.simpleName + ")")
                            _uiState.update {
                                it.copy(providerAuthCard = ProviderAuthCardUiState.Failed(requestId, ""))
                            }
                            return@launch
                        }
                    if (_uiState.value.providerAuthCard?.requestId != requestId) return@launch
                    when (result) {
                        is GitHubConnectionResult.Failure ->
                            if (result.diagnostic == CacConnectionDiagnostic.NOT_CONFIGURED) {
                                _uiState.update { it.copy(providerAuthCard = null) }
                                resolveProviderAuthPromptUseCase(requestId = requestId, connected = false)
                            } else {
                                _uiState.update {
                                    it.copy(providerAuthCard = ProviderAuthCardUiState.Failed(requestId, ""))
                                }
                            }
                        is GitHubConnectionResult.Success ->
                            when (val state = result.value) {
                                is GitHubConnectionState.Connected -> {
                                    _uiState.update {
                                        it.copy(
                                            providerAuthCard =
                                                ProviderAuthCardUiState.Connected(
                                                    requestId = requestId,
                                                    accountLogin = state.accountLogin,
                                                    repositoryCount = state.repositories.size,
                                                ),
                                        )
                                    }
                                    resolveProviderAuthPromptUseCase(requestId = requestId, connected = true)
                                }
                                is GitHubConnectionState.Disconnected ->
                                    _uiState.update {
                                        it.copy(
                                            providerAuthCard =
                                                ProviderAuthCardUiState.Waiting(requestId, isBrowserOpen = false),
                                        )
                                    }
                            }
                    }
                }
        }

        fun openChooser(scope: CoroutineScope) {
            if (!_uiState.value.isConfigured) return
            if (chatIdState?.value == null) return
            if (_uiState.value.isStarting) return
            if (lastBinding?.pendingStop == true) return
            val banner = _uiState.value.banner
            if (banner != null && !banner.phase.isTerminalPhase()) return
            val savedEnvironment =
                settingsFlow
                    ?.value
                    ?.cacConfig
                    ?.defaultEnvironment
                    .orEmpty()
            val savedProject =
                settingsFlow
                    ?.value
                    ?.cacConfig
                    ?.defaultProject
                    .orEmpty()
            _uiState.update { state ->
                state.copy(
                    chooser =
                        CacSessionChooserUiState(
                            isLoadingEnvironments = true,
                            selectedEnvironment = savedEnvironment,
                            project = savedProject,
                            repoPicker = GitHubRepoPickerUiState.Loading,
                        ),
                )
            }
            launchCacAction(
                scope = scope,
                operationName = "chat.cac.environments.load",
                message = "Failed to load CAC environments",
                userMessage = { "Connection test failed" },
                onError = {
                    _uiState.update { state ->
                        state.chooser?.let { chooser ->
                            state.copy(
                                chooser =
                                    chooser.copy(
                                        isLoadingEnvironments = false,
                                        environments = listOfNotNull(savedEnvironment.takeIf { it.isNotBlank() }),
                                        envLoadFailed = true,
                                    ),
                            )
                        } ?: state
                    }
                },
            ) {
                val result = listCacEnvironmentsUseCase()
                _uiState.update { state ->
                    state.chooser?.let { chooser ->
                        state.copy(chooser = chooser.withEnvironments(result, savedEnvironment))
                    } ?: state
                }
            }
            loadRepositories(scope, savedProject)
        }

        private fun loadRepositories(scope: CoroutineScope, savedProject: String) {
            repoLoadJob?.cancel()
            repoLoadJob = scope.launch {
                val picker =
                    try {
                        getGitHubConnectionUseCase().toRepoPickerUiState()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        GitHubRepoPickerUiState.Failed()
                    }
                _uiState.update { state ->
                    state.chooser?.let { chooser ->
                        val stale = picker is GitHubRepoPickerUiState.Ready && chooser.project !in picker.repositories
                        val project = if (stale) savedProject.takeIf { it in picker.repositories }.orEmpty() else chooser.project
                        state.copy(chooser = chooser.copy(repoPicker = picker, project = project))
                    } ?: state
                }
            }
        }
        fun onRepositorySelected(repository: String) = updateChooser { it.copy(project = repository) }
        fun onRepoRetry(scope: CoroutineScope) {
            updateChooser { it.copy(repoPicker = GitHubRepoPickerUiState.Loading) }
            loadRepositories(scope, _uiState.value.chooser?.project.orEmpty())
        }
        fun onRepoConnectClick(scope: CoroutineScope, openUrl: (String) -> Unit) {
            scope.launch {
                val url = (getGitHubConnectUrlUseCase() as? GitHubConnectionResult.Success)?.value
                if (url != null && isValidGitHubConnectUrl(url)) openUrl(url) else
                    onBrowserOpenFailed(IllegalArgumentException("Invalid GitHub connect URL"))
            }
        }
        fun onBrowserOpenFailed(error: Exception) {
            loggingPort.debug(TAG, "CAC repo picker browser open failed (" + error.javaClass.simpleName + ")")
            updateChooser { it.copy(repoPicker = GitHubRepoPickerUiState.Failed()) }
        }
        private fun updateChooser(transform: (CacSessionChooserUiState) -> CacSessionChooserUiState) {
            _uiState.update { state -> state.chooser?.let { state.copy(chooser = transform(it)) } ?: state }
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
            repoLoadJob?.cancel()
            _uiState.update { it.copy(chooser = null) }
        }

        fun requestStart() {
            val chooser = _uiState.value.chooser ?: return
            if (chooser.selectedEnvironment.isBlank()) return
            if (!repoPickerAllowsSubmit(chooser.repoPicker, chooser.project)) return
            val host = _uiState.value.daemonHost
            if (host.isNullOrBlank()) {
                // Never ask the user to confirm a destination they were not shown.
                errorHandler.handleExpected(
                    operationName = ChatOperationNames.CAC_SESSION_START,
                    userMessage = "Set a valid daemon URL in settings first.",
                    cause = IllegalStateException("Daemon host could not be parsed from the configured URL"),
                    devMessage = "Missing CAC daemon host",
                )
                return
            }
            _uiState.update { state ->
                state.copy(
                    chooser = null,
                    pendingStartConfirm =
                        CacSessionStartConfirmUi(
                            host = host,
                            environment = chooser.selectedEnvironment,
                            project = chooser.project.trim(),
                        ),
                )
            }
        }

        fun dismissStartConfirm() {
            _uiState.update { it.copy(pendingStartConfirm = null) }
        }

        fun confirmStart(scope: CoroutineScope) {
            val confirm = _uiState.value.pendingStartConfirm ?: return
            if (_uiState.value.isStarting) return
            _uiState.update { it.copy(pendingStartConfirm = null, isStarting = true) }
            val chatId = chatIdState?.value
            if (chatId == null) {
                _uiState.update { it.copy(isStarting = false) }
                errorHandler.handleExpected(
                    operationName = ChatOperationNames.CAC_SESSION_START,
                    userMessage = "Open a saved chat to start a remote session.",
                    cause = IllegalStateException("No chat is open"),
                    devMessage = "Failed to start CAC session",
                )
                return
            }
            val confirmHost = _uiState.value.daemonHost
            startJob =
                scope.launch {
                    try {
                        startCacSessionUseCase(
                            chatId = chatId,
                            environment = confirm.environment,
                            project = confirm.project.takeIf { it.isNotBlank() },
                        )
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: CacRemoteException) {
                        errorHandler.handleExpected(
                            operationName = ChatOperationNames.CAC_SESSION_START,
                            userMessage = cacRemoteExceptionCopy(error, confirmHost),
                            cause = error,
                            devMessage = "Failed to start CAC session",
                        )
                    } catch (error: Exception) {
                        errorHandler.handleExceptional(
                            operationName = ChatOperationNames.CAC_SESSION_START,
                            cause = error,
                            devMessage = "Failed to start CAC session",
                        )
                    } finally {
                        _uiState.update { it.copy(isStarting = false) }
                    }
                }
        }

        fun stopSession(scope: CoroutineScope) {
            // A stop during provisioning wins over the in-flight create poll:
            // cancel the start job first (the lifecycle poll also re-reads
            // the store and aborts on terminal bindings).
            startJob?.cancel()
            startJob = null
            val chatId = chatIdState?.value ?: return
            launchCacAction(
                scope = scope,
                operationName = "chat.cac.session.stop",
                message = "Failed to stop CAC session",
                userMessage = { "An unexpected error occurred" },
            ) {
                stopCacSessionUseCase(chatId)
            }
        }

        fun dismissBanner() {
            val banner = _uiState.value.banner ?: return
            if (!banner.phase.isTerminalPhase()) return
            val sessionId = lastBinding?.sessionId ?: return
            derivation = derivation.copy(dismissedKey = cacBannerKey(sessionId, banner.phase))
            _uiState.update { it.copy(banner = null) }
        }

        /**
         * Background progress polling follows binding activity (ENC-390):
         * start when this chat's binding becomes active, stop when it ends
         * or closes. Transitions only - repeated emissions are no-ops.
         */
        private fun syncPolling(binding: CacChatBinding?) {
            val activeChatId =
                binding
                    ?.takeIf { !it.pendingStop && !it.status.isTerminal }
                    ?.chatId
            // Single stop owner (ENC-390 review): stopPollingExcept ends any
            // previous chat's polling, then start only on a fresh activation.
            stopPollingExcept(activeChatId)
            if (activeChatId != null && pollingChatId != activeChatId) {
                startCacProgressPollingUseCase(activeChatId)
                pollingChatId = activeChatId
            }
        }

        private fun stopPollingExcept(chatIdToKeep: String?) {
            val polling = pollingChatId
            if (polling != null && polling != chatIdToKeep) {
                stopCacProgressPollingUseCase(polling)
                pollingChatId = null
            }
        }

        private fun onBinding(binding: CacChatBinding?) {
            syncPolling(binding)
            val (banner, nextDerivation) = deriveCacBanner(binding, derivation)
            derivation = nextDerivation
            lastBinding = binding
            _uiState.update { it.copy(banner = banner) }
        }

        /**
         * One launch-and-report shape for CAC chat actions: rethrows
         * cancellation, reports every other failure through the error
         * handler, then runs [onError] so partial UI (e.g. chooser loading)
         * settles instead of sticking.
         */
        private fun launchCacAction(
            scope: CoroutineScope,
            operationName: String,
            message: String,
            userMessage: (Throwable) -> String,
            onError: () -> Unit = {},
            block: suspend () -> Unit,
        ) {
            scope.launch {
                try {
                    block()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    errorHandler.handleExpected(
                        operationName = operationName,
                        userMessage = userMessage(error),
                        cause = error,
                        devMessage = message,
                    )
                    onError()
                }
            }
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

        private companion object {
            const val TAG = "CacSessionCoordinator"
        }
    }
