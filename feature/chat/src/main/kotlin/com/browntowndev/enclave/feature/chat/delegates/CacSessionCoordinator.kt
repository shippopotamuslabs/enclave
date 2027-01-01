package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.telemetry.NoopTelemetry
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.usecase.cac.BindCacEnvironmentRepoUseCase
import com.browntowndev.enclave.application.usecase.cac.CacEnvironmentResult
import com.browntowndev.enclave.application.usecase.cac.FetchChatSessionPullRequestsUseCase
import com.browntowndev.enclave.application.usecase.cac.FetchChatWorkingDiffUseCase
import com.browntowndev.enclave.application.usecase.cac.GetCacEnvironmentForApprovalUseCase
import com.browntowndev.enclave.application.usecase.cac.GetCacSessionStateUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectUrlUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase
import com.browntowndev.enclave.application.usecase.cac.ListCacEnvironmentsUseCase
import com.browntowndev.enclave.application.usecase.cac.ObserveCacBindingUseCase
import com.browntowndev.enclave.application.usecase.cac.StartCacProgressPollingUseCase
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
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStateResult
import com.browntowndev.enclave.domain.model.cac.CacTodoItem
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFile
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffResult
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.feature.chat.CacChangeRowUi
import com.browntowndev.enclave.feature.chat.CacChangesSheetUiState
import com.browntowndev.enclave.feature.chat.CacDockChangesUi
import com.browntowndev.enclave.feature.chat.CacDockPullRequestsUi
import com.browntowndev.enclave.feature.chat.CacPrRowUi
import com.browntowndev.enclave.feature.chat.CacPrSheetUiState
import com.browntowndev.enclave.feature.chat.CacPrStateKindUi
import com.browntowndev.enclave.feature.chat.CacPrTabUi
import com.browntowndev.enclave.feature.chat.CacDockStepsUi
import com.browntowndev.enclave.feature.chat.CacSessionBannerUi
import com.browntowndev.enclave.feature.chat.CacSessionChooserUiState
import com.browntowndev.enclave.feature.chat.CacSessionPhaseUi
import com.browntowndev.enclave.feature.chat.CacSessionStartConfirmUi
import com.browntowndev.enclave.feature.chat.CacSessionUiState
import com.browntowndev.enclave.feature.chat.CacStepKindUi
import com.browntowndev.enclave.feature.chat.CacStepRowUi
import com.browntowndev.enclave.feature.chat.CacStepsSheetUiState
import com.browntowndev.enclave.feature.chat.ChatOperationNames
import com.browntowndev.enclave.feature.chat.handleChatExceptionalFailure
import com.browntowndev.enclave.feature.chat.handleChatFailure
import com.browntowndev.enclave.feature.chat.handleGitHubBrowserOpenFailed
import com.browntowndev.enclave.feature.chat.isTerminalPhase
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
// ENC-1437 (TooManyFunctions, kept): facade over the CacSession* collaborators; ChatViewModel reaches one cohesive session surface here, extraction would scatter it.
@Suppress("LargeClass", "TooManyFunctions")
class CacSessionCoordinator
    // ENC-1437 (LongParameterList, kept): Hilt DI constructor; each of the 18 parameters is a distinct CAC use case and a holder would hide the injected graph.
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
        private val getCacSessionStateUseCase: GetCacSessionStateUseCase,
        private val fetchChatWorkingDiffUseCase: FetchChatWorkingDiffUseCase,
        private val fetchChatSessionPullRequestsUseCase: FetchChatSessionPullRequestsUseCase,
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
        private var pollingChatId: String? = null
        private var coordinatorScope: CoroutineScope? = null

        // Session dock counts (ENC-1425), keyed by (chatId, sessionId,
        // branch). Presentation-only: the pure derivation stays the phase
        // source and these counts merge into the published banner copy.
        // The daemon folded state carries no branch, so the branch key is
        // the preferred PR head branch once the PR list loads.
        private var dockChatId: String? = null
        private var dockSessionId: String? = null
        private var dockBranch: String? = null
        // Retained change rows (ENC-1427): one store fed by the same fetch
        // as the pill; pill totals derive from these rows. Null means never
        // loaded; empty means a successful clean diff (pill "0").
        private var dockChangeRows: List<CacChangeRowUi>? = null
        private val dockChanges: CacDockChangesUi?
            get() =
                dockChangeRows?.let { rows ->
                    CacDockChangesUi(
                        additions = rows.sumOf { it.additions },
                        deletions = rows.sumOf { it.deletions },
                    )
                }
        // Todos captured at the last branch change (ENC-1425 correction):
        // while fetched todos still equal this snapshot they belong to the
        // previous branch, so the Steps pill stays hidden. A differing set
        // clears the snapshot and shows.
        private var dockStepsSnapshot: List<CacTodoItem>? = null
        // Set when a branch change lands in a cycle whose state fetch failed
        // (ENC-1426 correction): the next successful state apply snapshots
        // that set instead of showing it as the new branch's steps.
        private var dockStepsSnapshotPending: Boolean = false
        // Sheet rows (ENC-1426): the single retained steps store, fed by the
        // same fetch as the pill. Emptied whenever the snapshot rule hides
        // the pill; pill counts derive from these rows.
        private var dockStepRows: List<CacStepRowUi> = emptyList()
        private val dockSteps: CacDockStepsUi?
            get() =
                dockStepRows.takeIf { it.isNotEmpty() }?.let { rows ->
                    CacDockStepsUi(done = rows.count { it.kind == CacStepKindUi.DONE }, total = rows.size)
                }
        private var dockPullRequests: CacDockPullRequestsUi? = null
        // Retained PR rows (ENC-1428): one store fed by the same fetch as
        // the pill; null means never loaded. Failure keeps the last rows.
        private var dockPrRows: List<CacPrRowUi>? = null
        private var dockSignature: CacDockSignature? = null
        private var dockGeneration: Int = 0
        private var dockJob: Job? = null

        internal val shared = CacSessionSharedState()
        internal val chooserJobs = CacSessionChooserJobs()
        private val actionRunner = CacActionRunner(errorHandler)
        private val gateTracer =
            CacSessionGateTracer(_uiState, observeEntitlementStateUseCase, telemetry)
        private val chooserLoader =
            CacSessionChooserLoader(
                uiState = _uiState,
                jobs = chooserJobs,
                listCacEnvironmentsUseCase = listCacEnvironmentsUseCase,
                getGitHubConnectionUseCase = getGitHubConnectionUseCase,
                actionRunner = actionRunner,
                gateTracer = gateTracer,
            )
        private val repoBinder =
            CacSessionRepoBinder(
                uiState = _uiState,
                jobs = chooserJobs,
                bindCacEnvironmentRepoUseCase = bindCacEnvironmentRepoUseCase,
                errorHandler = errorHandler,
            )
        private val accessObserver =
            CacSessionAccessObserver(
                uiState = _uiState,
                shared = shared,
                observeCacBindingUseCase = observeCacBindingUseCase,
                observeEntitlementStateUseCase = observeEntitlementStateUseCase,
                stopIdleCacSessionsUseCase = stopIdleCacSessionsUseCase,
                hooks =
                    CacSessionObserverHooks(
                        telemetry = telemetry,
                        publishBinding = { publishBanner(it) },
                        onChatSwitchReset = { stopPollingExcept(it) },
                        checkPendingEnvironmentApproval = { checkPendingEnvironmentApproval() },
                        cancelChooserJobs = { chooserJobs.cancelChooserJobs() },
                    ),
            )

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
            accessObserver.observeEntitlementAccess(scope)
            accessObserver.observeChatBindings(scope, chatIdState)
        }








        fun openChooser(scope: CoroutineScope) {
            if (_uiState.value.access == CacAccessUi.Paywall) {
                _uiState.update { it.copy(pendingPaywall = true) }
                return
            }
            if (isChooserBlocked(_uiState.value, shared.lastBinding?.pendingStop == true)) return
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
            chooserJobs.cancelChooserJobs()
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
            scope.launch { gateTracer.emitSessionGateTrace(DecisionTracePoint.GATE_ENTRY) }
            chooserLoader.loadEnvironments(scope, savedEnvironment)
            chooserLoader.loadRepositories(scope, savedProject)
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
                chooserLoader.loadEnvironments(
                    scope,
                    settingsFlow?.value?.cacConfig?.defaultEnvironment.orEmpty(),
                )
            }
            chooserLoader.loadRepositories(scope, chooser.project)
        }

        fun onRepositorySelected(repository: String) = updateChooser { it.copy(project = repository) }
        fun onRepoRetry(scope: CoroutineScope) {
            updateChooser { it.copy(repoPicker = GitHubRepoPickerUiState.Loading) }
            chooserLoader.loadRepositories(scope, _uiState.value.chooser?.project.orEmpty())
        }
        fun onRepoConnectClick(scope: CoroutineScope, openUrl: (String) -> Unit) {
            if (chooserJobs.repoConnectJob?.isActive == true) return
            chooserJobs.repoConnectJob =
                scope.launch {
                    val url = getGitHubConnectUrlUseCase.fetchValidGitHubConnectUrl()
                    if (_uiState.value.chooser == null) return@launch
                    if (url != null) openUrl(url) else
                        onBrowserOpenFailed(IllegalArgumentException("Invalid GitHub connect URL"))
                }
        }
        fun onBrowserOpenFailed(error: Exception) {
            if (_uiState.value.chooser == null) return
            val devMessage =
                errorHandler.handleGitHubBrowserOpenFailed(
                    operationName = "chat.cac.github.connect",
                    label = "CAC repo picker browser open failed",
                    error = error,
                )
            DebugLog.d(TAG, devMessage)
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
            chooserJobs.cancelRepoPickerJobs()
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
                repoBinder.selectExistingEnvironment(existing.name, repo)
                return
            }
            repoBinder.bindPickedRepo(scope, repo)
        }






        fun dismissChooser() {
            chooserJobs.cancelChooserJobs()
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
            shared.startJob =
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
            shared.startJob?.cancel()
            shared.startJob = null
            val chatId = chatIdState?.value ?: return
            actionRunner.launch(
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
            val sessionId = shared.lastBinding?.sessionId ?: return
            shared.derivation = shared.derivation.copy(dismissedKey = cacBannerKey(sessionId, banner.phase))
            resetDock()
            _uiState.update {
                it.copy(
                    banner = null,
                    stepsSheet = CacStepsSheetUiState(),
                    changesSheet = CacChangesSheetUiState(),
                    prSheet = CacPrSheetUiState(),
                )
            }
        }

        /**
         * Steps pill tap (ENC-1426): flips sheet visibility — rows and branch
         * were already synced by the dock publish — then forces one refresh
         * cycle so the list is fresh. A no-op while no Steps pill is published.
         */
        fun onStepsClick() {
            if (_uiState.value.banner?.steps == null) return
            _uiState.update { it.copy(stepsSheet = it.stepsSheet.copy(visible = true)) }
            dockSignature = null
            shared.lastBinding?.let { triggerDockRefresh(it) }
        }

        /**
         * Changes pill tap (ENC-1427): flips sheet visibility — rows and
         * branch were already synced by the dock publish — then forces one
         * refresh cycle so the list is fresh. A no-op while no Changes
         * pill is published.
         */
        fun onChangesClick() {
            if (_uiState.value.banner?.changes == null) return
            _uiState.update { it.copy(changesSheet = it.changesSheet.copy(visible = true)) }
            dockSignature = null
            shared.lastBinding?.let { triggerDockRefresh(it) }
        }

        /** Changes sheet dismissed (ENC-1427): hides only; retained rows serve the next open. */
        fun onChangesSheetDismiss() {
            _uiState.update { it.copy(changesSheet = it.changesSheet.copy(visible = false)) }
        }

        /**
         * Changes-sheet file tap (ENC-1427): hides the sheet; navigation to
         * the working diff is the caller's next step in the same tap.
         */
        fun onChangesSheetFileClick() = onChangesSheetDismiss()

        /** Full changes-sheet reset for chat/session switches (ENC-1427): hidden, no rows, not clean. */
        private fun resetChangesSheetState() {
            _uiState.update { it.copy(changesSheet = CacChangesSheetUiState()) }
        }

        /** Steps sheet dismissed (ENC-1426): hides only; retained rows serve the next open. */
        fun onStepsSheetDismiss() {
            _uiState.update { it.copy(stepsSheet = it.stepsSheet.copy(visible = false)) }
        }

        /** Full sheet reset for chat/session switches (ENC-1426): hidden, no rows, no branch. */
        private fun resetStepsSheetState() {
            _uiState.update { it.copy(stepsSheet = CacStepsSheetUiState()) }
        }

        /**
         * PRs pill tap (ENC-1428): exactly one retained PR navigates
         * straight to its detail; any other count opens the list sheet.
         * A no-op while no PRs pill is published.
         */
        fun onPrsClick(navigateToPullRequest: (Int) -> Unit) {
            if (_uiState.value.banner?.pullRequests == null) return
            val rows = dockPrRows.orEmpty()
            if (rows.size == 1) {
                navigateToPullRequest(rows.single().number)
            } else {
                openPrSheet()
            }
        }

        /**
         * Opens the PR sheet with the retained rows, then forces one
         * refresh cycle so the list is fresh. Shared by the dock pill
         * (many/zero PRs) and the detail switcher return (ENC-1428).
         */
        fun openPrSheet() {
            _uiState.update { it.copy(prSheet = it.prSheet.copy(visible = true)) }
            dockSignature = null
            shared.lastBinding?.let { triggerDockRefresh(it) }
        }

        /** PR sheet dismissed (ENC-1428): hides and resets the tab; retained rows serve the next open. */
        fun onPrSheetDismiss() {
            _uiState.update {
                it.copy(prSheet = it.prSheet.copy(visible = false, selectedTab = CacPrTabUi.ALL))
            }
        }

        /**
         * PR-sheet row tap (ENC-1428): dismisses (with the tab reset);
         * navigation to the detail is the caller's next step in the same tap.
         */
        fun onPrSheetRowClick() = onPrSheetDismiss()

        /** PR sheet tab selection (ENC-1428): presentation-only; filtering derives from the retained rows. */
        fun onPrSheetTabSelected(tab: CacPrTabUi) {
            _uiState.update { it.copy(prSheet = it.prSheet.copy(selectedTab = tab)) }
        }

        /** Full PR sheet reset for chat/session switches (ENC-1428): hidden, ALL tab, no rows. */
        private fun resetPrSheetState() {
            _uiState.update { it.copy(prSheet = CacPrSheetUiState()) }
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
            shared.lastBinding = binding
            if (binding == null) {
                resetDock()
                resetStepsSheetState()
                resetChangesSheetState()
                resetPrSheetState()
            } else if (dockChatId != binding.chatId || dockSessionId != binding.sessionId) {
                clearDockCounts()
                resetStepsSheetState()
                resetChangesSheetState()
                resetPrSheetState()
                dockChatId = binding.chatId
                dockSessionId = binding.sessionId
            }
            val (banner, nextDerivation) = deriveCacBanner(binding, shared.derivation)
            shared.derivation = nextDerivation
            shared.lastDerivedBanner = banner?.withDockCountsFor(binding)
            applyVisibleBanner(binding)
            if (binding != null) triggerDockRefresh(binding)
            // ENC-814: a session that just completed may have been the agent
            // setting up an environment. If the daemon now lists an
            // environment pending approval, surface the in-chat approval
            // prompt; the approval itself happens in the workbench.
            val live = _uiState.value.access == CacAccessUi.Live
            val phase = banner?.phase
            if (live && phase == CacSessionPhaseUi.COMPLETE && shared.lastBannerPhase != CacSessionPhaseUi.COMPLETE) {
                checkPendingEnvironmentApproval()
            }
            shared.lastBannerPhase = phase
        }

        private fun applyVisibleBanner(binding: CacChatBinding?) {
            val visibleBanner = shared.lastDerivedBanner.takeIf { _uiState.value.access == CacAccessUi.Live }
            _uiState.update {
                it.copy(
                    banner = visibleBanner,
                    isPendingStop = binding?.pendingStop == true && visibleBanner != null,
                )
            }
        }

        private fun CacSessionBannerUi.withDockCountsFor(binding: CacChatBinding?): CacSessionBannerUi =
            if (binding != null && dockChatId == binding.chatId && dockSessionId == binding.sessionId) {
                copy(
                    branch = dockBranch,
                    changes = dockChanges,
                    steps = dockSteps,
                    pullRequests = dockPullRequests,
                )
            } else {
                this
            }

        private fun clearDockCounts() {
            dockBranch = null
            dockChangeRows = null
            dockStepsSnapshot = null
            dockStepsSnapshotPending = false
            dockStepRows = emptyList()
            dockPullRequests = null
            dockPrRows = null
        }

        private fun resetDock() {
            clearDockCounts()
            dockChatId = null
            dockSessionId = null
            dockSignature = null
            dockGeneration++
            dockJob?.cancel()
            dockJob = null
        }

        /**
         * Dock refresh (ENC-1425): one fetch cycle per distinct binding
         * signature (chat, session, updatedAt, phase). Progress polling
         * refreshes the binding about every 15s while active, which drives
         * the cadence; identical re-emissions dedupe here. Failures keep
         * the last good counts and never surface in the dock.
         */
        private fun triggerDockRefresh(binding: CacChatBinding) {
            if (_uiState.value.access != CacAccessUi.Live) return
            val phase = shared.lastDerivedBanner?.phase ?: return
            val signature =
                CacDockSignature(
                    chatId = binding.chatId,
                    sessionId = binding.sessionId,
                    updatedAtEpochMs = binding.updatedAtEpochMs,
                    phase = phase,
                )
            if (signature == dockSignature) return
            dockSignature = signature
            val scope = coordinatorScope ?: return
            val generation = dockGeneration
            dockJob?.cancel()
            dockJob = scope.launch { refreshDock(binding, generation, signature) }
        }

        private suspend fun refreshDock(
            binding: CacChatBinding,
            generation: Int,
            signature: CacDockSignature,
        ) {
            val chatId = binding.chatId
            val outcomes =
                try {
                    coroutineScope {
                        val stateDeferred = async { getCacSessionStateUseCase(chatId) }
                        val pullRequestsDeferred = async { fetchChatSessionPullRequestsUseCase(chatId) }
                        val diffDeferred = async { fetchChatWorkingDiffUseCase(chatId) }
                        CacDockOutcomes(
                            state = stateDeferred.await(),
                            pullRequests = pullRequestsDeferred.await(),
                            diff = diffDeferred.await(),
                        )
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    // Typed failures are values below; anything thrown here is
                    // unexpected. Report it once through the existing
                    // exceptional path and keep last-good counts on screen.
                    actionRunner.reportExceptionalFailure(
                        operationName = "chat.cac.dock.refresh",
                        cause = error,
                        devMessage = "Failed to refresh CAC session dock",
                    )
                    clearDockSignatureIfCurrent(signature, generation)
                    return
                }
            if (generation != dockGeneration) return
            if (dockChatId != binding.chatId || dockSessionId != binding.sessionId) return
            applyDockOutcomes(outcomes)
            val anySuccess =
                outcomes.state is CacSessionStateResult.Success ||
                    outcomes.pullRequests is GitHubPrResult.Success ||
                    outcomes.diff is CacWorkingDiffResult.Success
            if (!anySuccess) clearDockSignatureIfCurrent(signature, generation)
        }

        private fun clearDockSignatureIfCurrent(
            signature: CacDockSignature,
            generation: Int,
        ) {
            if (generation == dockGeneration && dockSignature == signature) {
                dockSignature = null
            }
        }

        private fun applyDockOutcomes(outcomes: CacDockOutcomes) {
            val state = (outcomes.state as? CacSessionStateResult.Success)?.value
            val pullRequests = (outcomes.pullRequests as? GitHubPrResult.Success)?.value
            val diff = (outcomes.diff as? CacWorkingDiffResult.Success)?.value

            val preferred =
                pullRequests?.firstOrNull { it.state == GitHubPullRequestState.OPEN }
                    ?: pullRequests?.firstOrNull()
            val newBranch = preferred?.headBranch?.takeIf { it.isNotBlank() }
            // First discovery (no previous branch) is not a change: nothing
            // stale renders yet, and the snapshot must not hide fresh steps.
            val branchChanged = newBranch != null && dockBranch != null && newBranch != dockBranch
            if (branchChanged) {
                // Branch-scoped reset (ENC-1425): counts from the previous
                // branch must not render against the new one. This cycle's
                // fresh values below repopulate what loaded.
                clearDockCounts()
            }
            if (branchChanged && state == null) {
                // The state fetch failed this cycle, so no snapshot could be
                // captured: flag the next successful apply to snapshot its
                // set instead of showing the previous branch's todos.
                dockStepsSnapshotPending = true
            }
            if (pullRequests != null) {
                // A successful empty list clears the branch label too; a
                // failed fetch retains the last good branch and rows.
                dockBranch = newBranch
                dockPullRequests =
                    CacDockPullRequestsUi(
                        total = pullRequests.size,
                        open = pullRequests.count { it.state == GitHubPullRequestState.OPEN },
                    )
                dockPrRows = pullRequests.map { it.toPrRowUi() }
            }
            if (state != null) {
                applyDockSteps(state.todos, branchChanged)
            }
            if (diff != null) {
                dockChangeRows = diff.files.map { it.toChangeRowUi() }
            }
            publishDockOutcome()
        }

        /**
         * Single dock publish (ENC-1426 correction): the docked banner and
         * the synced sheet rows/branch land in one _uiState update, so
         * observers never see pill counts disagreeing with sheet rows. The
         * banner only publishes while Live with a visible banner (unchanged);
         * sheet rows sync either way, preserving visibility.
         */
        private fun publishDockOutcome() {
            val docked =
                shared.lastBinding?.let { binding ->
                    shared.lastDerivedBanner?.withDockCountsFor(binding)
                }
            if (docked != null) {
                shared.lastDerivedBanner = docked
            }
            _uiState.update { state ->
                var next =
                    state.copy(
                        stepsSheet = state.stepsSheet.copy(branch = dockBranch, rows = dockStepRows),
                        changesSheet =
                            state.changesSheet.copy(
                                rows = dockChangeRows ?: emptyList(),
                                clean = dockChangeRows?.isEmpty() == true,
                            ),
                        prSheet = state.prSheet.copy(rows = dockPrRows ?: emptyList()),
                    )
                if (docked != null && state.access == CacAccessUi.Live && state.banner != null) {
                    next = next.copy(banner = docked)
                }
                next
            }
        }

        private fun applyDockSteps(
            todos: List<CacTodoItem>,
            branchChanged: Boolean,
        ) {
            if (branchChanged || dockStepsSnapshotPending) {
                // Snapshot the set that arrived with (or first succeeds) the
                // branch change: it is (or may still be) the previous
                // branch's todos, so pill and rows stay hidden until a
                // differing set is fetched. Counts derive from the rows.
                dockStepsSnapshotPending = false
                dockStepsSnapshot = todos
                dockStepRows = emptyList()
                return
            }
            val snapshot = dockStepsSnapshot
            if (snapshot != null && todos == snapshot) {
                dockStepRows = emptyList()
                return
            }
            dockStepsSnapshot = null
            dockStepRows = todos.map { it.toStepRowUi() }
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

        companion object {
            const val TAG = "CacSessionCoordinator"
        }
    }

/** Typed outcomes of one concurrent dock fetch cycle (ENC-1425 correction). */
private data class CacDockOutcomes(
    val state: CacSessionStateResult<CacSessionState>,
    val pullRequests: GitHubPrResult<List<GitHubPullRequest>>,
    val diff: CacWorkingDiffResult<CacWorkingDiff>,
)

/**
 * Daemon todo status to sheet row kind (ENC-1426), derived once here so no
 * status logic reaches the composable: done wins, then the in-progress
 * literal; every other status (pending, unknown) is pending.
 */
private fun CacTodoItem.toStepRowUi(): CacStepRowUi =
    CacStepRowUi(
        text = text,
        kind =
            when {
                isDone -> CacStepKindUi.DONE
                isInProgress -> CacStepKindUi.IN_PROGRESS
                else -> CacStepKindUi.PENDING
            },
    )

/**
 * Working-diff file to changes-sheet row (ENC-1427), derived once here so
 * no domain type reaches the sheet.
 */
private fun CacWorkingDiffFile.toChangeRowUi(): CacChangeRowUi =
    CacChangeRowUi(
        path = path,
        fileName = path.substringAfterLast('/'),
        directory = path.substringBeforeLast('/', "").takeIf { it.isNotBlank() },
        additions = additions,
        deletions = deletions,
    )

/**
 * Session PR to PR-sheet row (ENC-1428), derived once here so no domain
 * type reaches the sheet: an open draft is its own kind, never Open.
 */
private fun GitHubPullRequest.toPrRowUi(): CacPrRowUi =
    CacPrRowUi(
        number = ref.number,
        title = title,
        stateKind =
            when (state) {
                GitHubPullRequestState.OPEN -> if (isDraft) CacPrStateKindUi.DRAFT else CacPrStateKindUi.OPEN
                GitHubPullRequestState.MERGED -> CacPrStateKindUi.MERGED
                GitHubPullRequestState.CLOSED -> CacPrStateKindUi.CLOSED
            },
        additions = additions,
        deletions = deletions,
    )

/** One dock fetch cycle identity (ENC-1425): re-emissions with the same signature dedupe. */
private data class CacDockSignature(
    val chatId: String,
    val sessionId: String,
    val updatedAtEpochMs: Long,
    val phase: CacSessionPhaseUi,
)
