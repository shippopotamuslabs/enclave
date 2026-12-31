package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.cac.BindCacEnvironmentRepoUseCase
import com.browntowndev.enclave.application.usecase.cac.CacEnvironmentResult
import com.browntowndev.enclave.application.usecase.cac.GetCacEnvironmentForApprovalUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectUrlUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase
import com.browntowndev.enclave.application.usecase.cac.ListCacEnvironmentsUseCase
import com.browntowndev.enclave.application.usecase.cac.ObserveCacBindingUseCase
import com.browntowndev.enclave.application.usecase.cac.StartCacProgressPollingUseCase
import com.browntowndev.enclave.application.telemetry.NoopTelemetry
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.decisionTrace
import com.browntowndev.enclave.application.telemetry.emitDecisionTraceSafely
import com.browntowndev.enclave.application.usecase.cac.StartCacSessionUseCase
import com.browntowndev.enclave.application.usecase.cac.StopCacProgressPollingUseCase
import com.browntowndev.enclave.application.usecase.cac.StopCacSessionUseCase
import com.browntowndev.enclave.application.usecase.cac.StopIdleCacSessionsUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptUiState
import com.browntowndev.enclave.core.ui.cac.GITHUB_CONNECT_FAILED_COPY
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.core.ui.cac.cacRemoteExceptionCopy
import com.browntowndev.enclave.core.ui.cac.toRepoPickerUiState
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.toCacAccess
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.telemetry.DecisionSurface
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.domain.model.telemetry.toTraceKind
import com.browntowndev.enclave.feature.chat.handleChatExceptionalFailure
import com.browntowndev.enclave.feature.chat.handleChatFailure
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private data class LaunchCacActionArgs(
    val scope: CoroutineScope,
    val operationName: String,
    val message: String,
    val userMessage: (Throwable) -> String,
    val onError: () -> Unit = {},
)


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
// ENC-943 (LargeClass, 390 lines): Large cohesive implementation/facade over delegated logic.; grouping rejected: splitting would scatter one lifecycle across classes.
// ENC-943 (TooManyFunctions, 29 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("LargeClass", "TooManyFunctions")
class CacSessionCoordinator
    // ENC-943 (LongParameterList, 15 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        internal val observeCacBindingUseCase: ObserveCacBindingUseCase,
        private val startCacSessionUseCase: StartCacSessionUseCase,
        private val stopCacSessionUseCase: StopCacSessionUseCase,
        private val listCacEnvironmentsUseCase: ListCacEnvironmentsUseCase,
        private val getGitHubConnectionUseCase: GetGitHubConnectionUseCase,
        private val getCacEnvironmentForApprovalUseCase: GetCacEnvironmentForApprovalUseCase,
        private val getGitHubConnectUrlUseCase: GetGitHubConnectUrlUseCase,
        internal val bindCacEnvironmentRepoUseCase: BindCacEnvironmentRepoUseCase,
        internal val stopIdleCacSessionsUseCase: StopIdleCacSessionsUseCase,
        private val startCacProgressPollingUseCase: StartCacProgressPollingUseCase,
        private val stopCacProgressPollingUseCase: StopCacProgressPollingUseCase,
        internal val observeEntitlementStateUseCase: ObserveEntitlementStateUseCase,
        private val activeChatIdOwner: ActiveChatIdOwner,
        internal val errorHandler: ViewModelErrorHandler,
        internal val telemetry: Telemetry = NoopTelemetry,
    ) {
        internal val _uiState = MutableStateFlow(CacSessionUiState())
        val uiState: StateFlow<CacSessionUiState> = _uiState.asStateFlow()

        private var started = false
        private var chatIdState: StateFlow<String?>? = null
        private var settingsFlow: StateFlow<SettingsData>? = null
        internal var derivation = CacBannerDerivation()
        internal var lastBinding: CacChatBinding? = null
        internal var startJob: Job? = null
        internal var bindJob: Job? = null
        internal var repoLoadJob: Job? = null
        internal var repoConnectJob: Job? = null
        internal var envLoadJob: Job? = null
        private var pollingChatId: String? = null
        private var coordinatorScope: CoroutineScope? = null
        internal var lastBannerPhase: CacSessionPhaseUi? = null
        internal var lastDerivedBanner: CacSessionBannerUi? = null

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
            observeEntitlementAccess(scope)
            observeChatBindings(scope, chatIdState)
        }








        fun openChooser(scope: CoroutineScope) {
            if (_uiState.value.access == CacAccessUi.Paywall) {
                _uiState.update { it.copy(pendingPaywall = true) }
                return
            }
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
            cancelChooserJobs()
            _uiState.update { state ->
                state.copy(
                    chooser =
                        CacSessionChooserUiState(
                            isLoadingEnvironments = true,
                            selectedEnvironment = savedEnvironment,
                            project = savedProject,
                            repoPicker = GitHubRepoPickerUiState.Loading,
                            step = CacChooserStepUi.Browse(),
                            justAddedEnvironment = null,
                        ),
                )
            }
            // ENC-1360: gate verdict at open, so a disabled Start leaves a
            // SESSION_GATE trace with its inputs instead of silence.
            scope.launch {
                val entitlement = observeEntitlementStateUseCase().value
                telemetry.emitDecisionTraceSafely(
                    decisionTrace(
                        point = DecisionTracePoint.GATE_ENTRY,
                        surface = DecisionSurface.SESSION_GATE,
                        entitlementStateKind = entitlement.toTraceKind(),
                        cacAccess = entitlement.toCacAccess(),
                        settled = entitlement != EntitlementState.Checking,
                    ),
                )
            }
            loadEnvironments(scope)
            loadRepositories(scope, savedProject)
        }

        /**
         * Silent chooser reload (ENC-1130 resume, ENC-1146 env-load retry):
         * a no-op while the sheet is closed; the repo reload never sets
         * Loading first, so the current picker stays put until fresh state
         * lands. [reloadEnvironments] also re-runs the sheet-open
         * environment load (same saved-default fallback on failure).
         */
        fun refreshChooser(scope: CoroutineScope, reloadEnvironments: Boolean = false) {
            val chooser = _uiState.value.chooser ?: return
            if (reloadEnvironments) {
                loadEnvironments(scope)
            }
            loadRepositories(scope, chooser.project)
        }

        /**
         * Environment load for the chooser (sheet-open and ENC-1146 retry):
         * a no-op while a load is already running. The job is retained so
         * dismiss/reopen/chat-switch/access-loss can cancel it instead of
         * letting a stale completion land in the new chooser.
         */
        private fun loadEnvironments(scope: CoroutineScope) {
            _uiState.value.chooser ?: return
            if (envLoadJob?.isActive == true) return
            val savedEnvironment =
                settingsFlow
                    ?.value
                    ?.cacConfig
                    ?.defaultEnvironment
                    .orEmpty()
            _uiState.update { state ->
                state.chooser?.let { current ->
                    state.copy(chooser = current.copy(isLoadingEnvironments = true, envLoadFailed = false))
                } ?: state
            }
            envLoadJob =
                launchCacAction(
                    launchCacActionArgs = LaunchCacActionArgs(
                        scope = scope,
                        operationName = "chat.cac.environments.load",
                        message = "Failed to load CAC environments",
                        userMessage = { "Connection test failed" },
                        onError = {
                        _uiState.update { state ->
                            state.chooser?.let { current ->
                                val rows = savedEnvironmentRows(savedEnvironment)
                                state.copy(
                                    chooser =
                                        current.copy(
                                            isLoadingEnvironments = false,
                                            environments = rows,
                                            selectedEnvironment = rows.firstOrNull()?.name.orEmpty(),
                                            envLoadFailed = true,
                                        ),
                                )
                            } ?: state
                        }
                    },
                    ),
                ) {
                    val result = listCacEnvironmentsUseCase()
                    _uiState.update { state ->
                        state.chooser?.let { current ->
                            state.copy(chooser = current.withEnvironments(result, savedEnvironment))
                        } ?: state
                    }
                }
        }

        private fun loadRepositories(scope: CoroutineScope, savedProject: String) {
            repoLoadJob?.cancel()
            repoLoadJob = scope.launch {
                val picker =
                    try {
                        getGitHubConnectionUseCase().toRepoPickerUiState()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        errorHandler.handleChatExceptionalFailure(
                            operationName = ChatOperationNames.CAC_REPOSITORIES_LOAD,
                            cause = error,
                            devMessage = "CAC repo picker load failed (" + error.javaClass.simpleName + ")",
                        )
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
            if (repoConnectJob?.isActive == true) return
            repoConnectJob =
                scope.launch {
                    val url = getGitHubConnectUrlUseCase.fetchValidGitHubConnectUrl()
                    if (_uiState.value.chooser == null) return@launch
                    if (url != null) openUrl(url) else
                        onBrowserOpenFailed(IllegalArgumentException("Invalid GitHub connect URL"))
                }
        }
        fun onBrowserOpenFailed(error: Exception) {
            DebugLog.d(TAG, "CAC repo picker browser open failed (" + error.javaClass.simpleName + ")")
            // ENC-1338: a failed connect tap from the Empty (connected,
            // zero repositories) state must not misreport the user as
            // Disconnected; surface the failure copy as Failed instead.
            updateChooser { chooser ->
                val next =
                    if (chooser.repoPicker == GitHubRepoPickerUiState.Empty) {
                        GitHubRepoPickerUiState.Failed(GITHUB_CONNECT_FAILED_COPY)
                    } else {
                        GitHubRepoPickerUiState.Disconnected(GITHUB_CONNECT_FAILED_COPY)
                    }
                chooser.copy(repoPicker = next)
            }
        }
        internal fun updateChooser(transform: (CacSessionChooserUiState) -> CacSessionChooserUiState) {
            _uiState.update { state -> state.chooser?.let { state.copy(chooser = transform(it)) } ?: state }
        }

        fun onEnvironmentSelected(environment: String) {
            _uiState.update { state ->
                state.chooser?.let {
                    state.copy(chooser = it.copy(selectedEnvironment = environment, justAddedEnvironment = null))
                } ?: state
            }
        }

        /** Whole-sheet/picker search text (ENC-1130): UI-only, routed to the current step. */
        fun onChooserSearchQueryChange(query: String) =
            updateChooser { chooser ->
                when (val step = chooser.step) {
                    is CacChooserStepUi.Browse -> chooser.copy(step = step.copy(searchQuery = query))
                    is CacChooserStepUi.RepoPicker -> chooser.copy(step = step.copy(searchQuery = query))
                }
            }

        /** Enters the repo-picker step (ENC-1130); a no-op while GitHub is hidden. */
        fun onFromGitHubClicked() {
            if (_uiState.value.chooser?.repoPicker == GitHubRepoPickerUiState.Hidden) return
            updateChooser { it.toRepoPickerStep() }
        }

        fun onRepoPickerBack() {
            repoConnectJob?.cancel()
            repoConnectJob = null
            bindJob?.cancel()
            bindJob = null
            updateChooser { it.toBrowseStep() }
        }

        /**
         * Continue from the repo picker (ENC-1130): select the environment
         * already bound to the picked repo without a bind call, otherwise
         * create+bind a derived-name environment on the daemon.
         */
        fun onRepoPickerContinue(scope: CoroutineScope) {
            val chooser = _uiState.value.chooser ?: return
            val repo = chooser.validPickerRepo(isLive = _uiState.value.access == CacAccessUi.Live) ?: return
            val existing = chooser.environments.firstOrNull { it.repoSlug == repo }
            if (existing != null) {
                selectExistingEnvironment(existing.name, repo)
                return
            }
            bindPickedRepo(scope, repo)
        }






        fun dismissChooser() {
            cancelChooserJobs()
            _uiState.update { it.copy(chooser = null) }
        }

        fun requestStart() {
            val chooser = _uiState.value.chooser ?: return
            if (!chooser.canStart) return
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

        /** Dismisses the transient start-confirm and paywall sheets (mutually exclusive). */
        fun dismissPendingSheets() {
            _uiState.update { it.copy(pendingStartConfirm = null, pendingPaywall = false) }
        }

        fun onCacAccessClick(onLive: () -> Unit) {
            when (_uiState.value.access) {
                CacAccessUi.Live -> onLive()
                CacAccessUi.Paywall -> _uiState.update { it.copy(pendingPaywall = true) }
                CacAccessUi.Hidden -> Unit
            }
        }

        fun confirmStart(scope: CoroutineScope) {
            val confirm = _uiState.value.pendingStartConfirm ?: return
            if (_uiState.value.isStarting) return
            _uiState.update { it.copy(pendingStartConfirm = null, isStarting = true) }
            startJob =
                scope.launch {
                    try {
                        val chatId = chatIdState?.value ?: activeChatIdOwner.ensurePersistedChatId().value
                        startCacSessionUseCase(
                            chatId = chatId,
                            environment = confirm.environment,
                            project = confirm.project.takeIf { it.isNotBlank() },
                        )
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: CacRemoteException) {
                        errorHandler.handleChatFailure(
                            operationName = ChatOperationNames.CAC_SESSION_START,
                            userMessage = cacRemoteExceptionCopy(error),
                            cause = error,
                            devMessage = "Failed to start CAC session",
                        )
                    } catch (error: Exception) {
                        errorHandler.handleChatExceptionalFailure(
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
                launchCacActionArgs = LaunchCacActionArgs(
                    scope = scope,
                    operationName = "chat.cac.session.stop",
                    message = "Failed to stop CAC session",
                    userMessage = { "An unexpected error occurred" },
                ),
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

        internal fun stopPollingExcept(chatIdToKeep: String?) {
            val polling = pollingChatId
            if (polling != null && polling != chatIdToKeep) {
                stopCacProgressPollingUseCase(polling)
                pollingChatId = null
            }
        }

        internal fun publishBanner(binding: CacChatBinding?) {
            syncPolling(binding)
            lastBinding = binding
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

        internal fun checkPendingEnvironmentApproval() {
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
            launchCacActionArgs: LaunchCacActionArgs,
            block: suspend () -> Unit,
        ): Job {
            return launchCacActionArgs.scope.launch {
                try {
                    block()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    errorHandler.handleChatFailure(
                        operationName = launchCacActionArgs.operationName,
                        userMessage = launchCacActionArgs.userMessage(error),
                        cause = error,
                        devMessage = launchCacActionArgs.message,
                    )
                    launchCacActionArgs.onError()
                }
            }
        }

        companion object {
            const val TAG = "CacSessionCoordinator"
        }
    }
