package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.cac.CacEnvironmentResult
import com.browntowndev.enclave.application.usecase.cac.GetCacEnvironmentForApprovalUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectUrlUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase
import com.browntowndev.enclave.application.usecase.cac.ListCacEnvironmentsUseCase
import com.browntowndev.enclave.application.usecase.cac.ObserveCacBindingUseCase
import com.browntowndev.enclave.application.usecase.cac.StartCacProgressPollingUseCase
import com.browntowndev.enclave.application.usecase.cac.StartCacSessionUseCase
import com.browntowndev.enclave.application.usecase.cac.StopCacProgressPollingUseCase
import com.browntowndev.enclave.application.usecase.cac.StopCacSessionUseCase
import com.browntowndev.enclave.application.usecase.cac.StopIdleCacSessionsUseCase
import com.browntowndev.enclave.application.usecase.chat.CreateChatUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptUiState
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.core.ui.cac.cacRemoteExceptionCopy
import com.browntowndev.enclave.core.ui.cac.repoPickerAllowsSubmit
import com.browntowndev.enclave.core.ui.cac.toRepoPickerUiState
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentInfo
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.toCacAccess
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.toUi
import com.browntowndev.enclave.feature.chat.CacSessionBannerUi
import com.browntowndev.enclave.feature.chat.CacSessionChooserUiState
import com.browntowndev.enclave.feature.chat.CacSessionPhaseUi
import com.browntowndev.enclave.feature.chat.CacSessionStartConfirmUi
import com.browntowndev.enclave.feature.chat.CacSessionUiState
import com.browntowndev.enclave.feature.chat.ChatOperationNames
import com.browntowndev.enclave.feature.chat.isTerminalPhase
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
 * Owns CAC remote-session UI state for chat (ENC-384/ENC-1032):
 * entitlement-gated availability, the persistent session banner, the
 * session chooser, and the first-session start confirmation.
 *
 * The banner is fed exclusively by the host-side binding record (observed
 * through ObserveCacBindingUseCase); the UI never polls the daemon and
 * never sees the daemon session id. Banner derivation is the pure
 * [deriveCacBanner] reducer: terminal bindings are retained by the
 * lifecycle layer, so DONE/FAILED stickiness and dismissal stickiness are
 * derived there instead of mutating coordinator fields mid-emission.
 *
 * Starting a session goes through the chooser confirmation (environment
 * named) and then StartCacSessionUseCase; tool-call starts keep flowing
 * through the inference gate unchanged. Actions take the caller scope
 * (ViewModel passes viewModelScope, like the settings delegates); the
 * flows passed to [start] are the long-lived inputs and are read
 * directly instead of mirrored into fields.
 */
class CacSessionCoordinator
    @Inject
    constructor(
        private val observeCacBindingUseCase: ObserveCacBindingUseCase,
        private val startCacSessionUseCase: StartCacSessionUseCase,
        private val stopCacSessionUseCase: StopCacSessionUseCase,
        private val listCacEnvironmentsUseCase: ListCacEnvironmentsUseCase,
        private val getGitHubConnectionUseCase: GetGitHubConnectionUseCase,
        private val getCacEnvironmentForApprovalUseCase: GetCacEnvironmentForApprovalUseCase,
        private val getGitHubConnectUrlUseCase: GetGitHubConnectUrlUseCase,
        private val stopIdleCacSessionsUseCase: StopIdleCacSessionsUseCase,
        private val startCacProgressPollingUseCase: StartCacProgressPollingUseCase,
        private val stopCacProgressPollingUseCase: StopCacProgressPollingUseCase,
        private val observeEntitlementStateUseCase: ObserveEntitlementStateUseCase,
        private val createChatUseCase: CreateChatUseCase,
        private val errorHandler: ViewModelErrorHandler,
        private val loggingPort: LoggingPort,
    ) {
        private val _uiState = MutableStateFlow(CacSessionUiState())
        val uiState: StateFlow<CacSessionUiState> = _uiState.asStateFlow()

        /** Invoked when [openChooser] persists a new chat for a fresh unsaved session. */
        var onChatIdPersisted: ((ChatId) -> Unit)? = null

        private var started = false
        private var chatIdState: StateFlow<String?>? = null
        private var settingsFlow: StateFlow<SettingsData>? = null
        private var derivation = CacBannerDerivation()
        private var lastBinding: CacChatBinding? = null
        private var startJob: Job? = null
        private var repoLoadJob: Job? = null
        private var pollingChatId: String? = null
        private var coordinatorScope: CoroutineScope? = null
        private var lastBannerPhase: CacSessionPhaseUi? = null
        private var lastDerivedBanner: CacSessionBannerUi? = null
        private var pendingChooserChatId: String? = null
        private var isCreatingChatForChooser = false

        fun start(
            scope: CoroutineScope,
            chatIdState: StateFlow<String?>,
            settingsFlow: StateFlow<SettingsData>,
        ) {
            if (started) return
            started = true
            coordinatorScope = scope
            this.chatIdState = chatIdState
            this.settingsFlow = settingsFlow
            observeEntitlementStateUseCase()
                .onEach { entitlement ->
                    val access = entitlement.toCacAccess().toUi()
                    val returningToLive =
                        access == CacAccessUi.Live && _uiState.value.access != CacAccessUi.Live
                    val visibleBanner = lastDerivedBanner.takeIf { access == CacAccessUi.Live }
                    _uiState.update { state ->
                        state.copy(
                            access = access,
                            banner = visibleBanner,
                            isPendingStop = lastBinding?.pendingStop == true && visibleBanner != null,
                            chooser = if (access == CacAccessUi.Live) state.chooser else null,
                            pendingStartConfirm =
                                if (access == CacAccessUi.Live) {
                                    state.pendingStartConfirm
                                } else {
                                    null
                                },
                            pendingEnvironmentApproval =
                                if (access == CacAccessUi.Live) {
                                    state.pendingEnvironmentApproval
                                } else {
                                    null
                                },
                            pendingPaywall = access == CacAccessUi.Paywall && state.pendingPaywall,
                        )
                    }
                    if (
                        returningToLive &&
                        lastDerivedBanner?.phase == CacSessionPhaseUi.COMPLETE
                    ) {
                        checkPendingEnvironmentApproval()
                    }
                }.launchIn(scope)
            chatIdState
                .onEach { chatId ->
                    stopPollingExcept(chatId)
                    derivation = CacBannerDerivation()
                    lastBinding = null
                    lastDerivedBanner = null
                    startJob?.cancel()
                    startJob = null
                    lastBannerPhase = null
                    val preserveChooser = chatId != null && chatId == pendingChooserChatId
                    if (chatId != null) {
                        pendingChooserChatId = null
                    }
                    _uiState.update {
                        it.copy(
                            banner = null,
                            chooser = if (preserveChooser) it.chooser else null,
                            pendingStartConfirm = null,
                            pendingEnvironmentApproval = null,
                            isStarting = false,
                            isPendingStop = false,
                        )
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
        }

        fun openChooser(scope: CoroutineScope) {
            if (_uiState.value.access == CacAccessUi.Paywall) {
                _uiState.update { it.copy(pendingPaywall = true) }
                return
            }
            if (isChooserBlocked(_uiState.value, lastBinding?.pendingStop == true)) return
            if (chatIdState?.value == null && pendingChooserChatId == null) {
                if (isCreatingChatForChooser) return
                val persistCallback = onChatIdPersisted
                if (persistCallback == null) {
                    errorHandler.handleExpected(
                        operationName = ChatOperationNames.CAC_SESSION_START,
                        userMessage = "Open a saved chat to start a remote session.",
                        cause = IllegalStateException("No chat is open and no persistence callback is registered"),
                        devMessage = "Failed to open CAC chooser for unpersisted chat",
                    )
                    return
                }
                isCreatingChatForChooser = true
                scope.launch {
                    try {
                        val newChatId = createChatUseCase()
                        pendingChooserChatId = newChatId.value
                        persistCallback(newChatId)
                        openChooserForReadyChat(scope)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        pendingChooserChatId = null
                        errorHandler.handleExpected(
                            operationName = ChatOperationNames.CAC_SESSION_START,
                            userMessage = "Could not create a chat for this remote session.",
                            cause = error,
                            devMessage = "Failed to create chat for CAC chooser",
                        )
                    } finally {
                        isCreatingChatForChooser = false
                    }
                }
                return
            }
            openChooserForReadyChat(scope)
        }

        private fun openChooserForReadyChat(scope: CoroutineScope) {
            if (isChooserBlocked(_uiState.value, lastBinding?.pendingStop == true)) return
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
                val url = getGitHubConnectUrlUseCase.fetchValidGitHubConnectUrl()
                if (url != null) openUrl(url) else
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
            if (_uiState.value.access != CacAccessUi.Live) return
            _uiState.update { state ->
                state.copy(
                    chooser = null,
                    pendingStartConfirm =
                        CacSessionStartConfirmUi(
                            environment = chooser.selectedEnvironment,
                            project = chooser.project.trim(),
                        ),
                )
            }
        }

        fun dismissStartConfirm() {
            _uiState.update { it.copy(pendingStartConfirm = null) }
        }

        fun dismissPaywall() {
            _uiState.update { it.copy(pendingPaywall = false) }
        }

        fun showPaywall() {
            if (_uiState.value.access == CacAccessUi.Paywall) {
                _uiState.update { it.copy(pendingPaywall = true) }
            }
        }

        fun onCacAccessClick(onLive: () -> Unit) {
            when (_uiState.value.access) {
                CacAccessUi.Live -> onLive()
                CacAccessUi.Paywall -> showPaywall()
                CacAccessUi.Hidden -> Unit
            }
        }

        fun confirmStart(scope: CoroutineScope) {
            val confirm = _uiState.value.pendingStartConfirm ?: return
            if (_uiState.value.isStarting) return
            _uiState.update { it.copy(pendingStartConfirm = null, isStarting = true) }
            val chatId = chatIdState?.value ?: pendingChooserChatId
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
                            userMessage = cacRemoteExceptionCopy(error),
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
            lastBinding = binding
            publishBanner(binding)
        }

        private fun publishBanner(binding: CacChatBinding?) {
            val (banner, nextDerivation) = deriveCacBanner(binding, derivation)
            derivation = nextDerivation
            lastDerivedBanner = banner
            applyVisibleBanner(binding)
            // ENC-814: a session that just completed may have been the agent
            // setting up an environment. If the daemon now lists an
            // environment pending approval, surface the in-chat approval
            // prompt; the approval itself happens in the workbench.
            val live = _uiState.value.access == CacAccessUi.Live
            val phase = banner?.phase
            if (live && phase == CacSessionPhaseUi.COMPLETE && lastBannerPhase != CacSessionPhaseUi.COMPLETE) {
                checkPendingEnvironmentApproval()
            }
            lastBannerPhase = phase
        }

        private fun applyVisibleBanner(binding: CacChatBinding?) {
            val visibleBanner = lastDerivedBanner.takeIf { _uiState.value.access == CacAccessUi.Live }
            _uiState.update {
                it.copy(
                    banner = visibleBanner,
                    isPendingStop = binding?.pendingStop == true && visibleBanner != null,
                )
            }
        }

        private fun checkPendingEnvironmentApproval() {
            val scope = coordinatorScope ?: return
            scope.launch {
                val environments = listCacEnvironmentsUseCase().getOrNull() ?: return@launch
                val pending =
                    environments.firstOrNull { it.status == CacEnvironmentStatus.PENDING_APPROVAL }
                        ?: return@launch
                val summaryResult = getCacEnvironmentForApprovalUseCase(pending.name)
                if (summaryResult !is CacEnvironmentResult.Success) return@launch
                val summary = summaryResult.value
                _uiState.update {
                    it.copy(
                        pendingEnvironmentApproval =
                            CacEnvironmentApprovalPromptUiState(
                                environmentName = summary.name,
                                repoSlug = summary.repoSlug,
                            ),
                    )
                }
            }
        }

        /** The prompt was followed or dismissed: clear it (ENC-814). */
        fun clearPendingEnvironmentApproval() {
            _uiState.update { it.copy(pendingEnvironmentApproval = null) }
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

        private companion object {
            const val TAG = "CacSessionCoordinator"
        }
    }

private fun isChooserBlocked(
    state: CacSessionUiState,
    isPendingStop: Boolean,
): Boolean {
    val banner = state.banner
    return state.access != CacAccessUi.Live ||
        state.isStarting ||
        isPendingStop ||
        (banner != null && !banner.phase.isTerminalPhase())
}

private fun CacSessionChooserUiState.withEnvironments(
    result: Result<List<CacEnvironmentInfo>>,
    savedEnvironment: String,
): CacSessionChooserUiState {
    val environments = result.getOrNull()
    if (environments == null) {
        return copy(
            isLoadingEnvironments = false,
            environments = listOfNotNull(savedEnvironment.takeIf { it.isNotBlank() }),
            envLoadFailed = true,
        )
    }
    val options =
        environments.map { it.name }.ifEmpty {
            listOfNotNull(savedEnvironment.takeIf { it.isNotBlank() })
        }
    return copy(
        isLoadingEnvironments = false,
        environments = options,
        selectedEnvironment =
            options.firstOrNull { it == selectedEnvironment } ?: options.firstOrNull().orEmpty(),
        envLoadFailed = false,
    )
}

