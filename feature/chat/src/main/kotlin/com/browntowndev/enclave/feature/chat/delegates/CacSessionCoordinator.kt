package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.telemetry.NoopTelemetry
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.usecase.cac.BindCacEnvironmentRepoUseCase
import com.browntowndev.enclave.application.usecase.cac.CacEnvironmentResult
import com.browntowndev.enclave.application.usecase.cac.GetCacEnvironmentForApprovalUseCase
import com.browntowndev.enclave.application.usecase.cac.GetCacSessionDockUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectUrlUseCase
import com.browntowndev.enclave.application.usecase.cac.GetGitHubConnectionUseCase
import com.browntowndev.enclave.application.usecase.cac.ListCacEnvironmentBranchesUseCase
import com.browntowndev.enclave.application.usecase.cac.ListCacEnvironmentsUseCase
import com.browntowndev.enclave.application.usecase.cac.ListCacSessionCheckpointsUseCase
import com.browntowndev.enclave.application.usecase.cac.ObserveCacBindingUseCase
import com.browntowndev.enclave.application.usecase.cac.StartCacProgressPollingUseCase
import com.browntowndev.enclave.application.usecase.cac.StartCacSessionUseCase
import com.browntowndev.enclave.application.usecase.cac.StopCacProgressPollingUseCase
import com.browntowndev.enclave.application.usecase.cac.StopCacSessionUseCase
import com.browntowndev.enclave.application.usecase.security.ObserveEntitlementStateUseCase
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentApprovalPromptUiState
import com.browntowndev.enclave.core.ui.cac.GITHUB_CONNECT_FAILED_COPY
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerUiState
import com.browntowndev.enclave.core.ui.cac.cacRemoteExceptionCopy
import com.browntowndev.enclave.core.ui.cac.toRepoPickerUiState
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.cac.CacCheckpointStopResult
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacCreateSessionRequest
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.SystemClock
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.CacChooserModeUi
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.feature.chat.CacDockStopStateUi
import com.browntowndev.enclave.feature.chat.CacPrTabUi
import com.browntowndev.enclave.feature.chat.CacRestoreStateUi
import com.browntowndev.enclave.feature.chat.CacSessionChooserUiState
import com.browntowndev.enclave.feature.chat.CacSessionPhaseUi
import com.browntowndev.enclave.feature.chat.CacSessionUiState
import com.browntowndev.enclave.feature.chat.ChatOperationNames
import com.browntowndev.enclave.feature.chat.handleChatExceptionalFailure
import com.browntowndev.enclave.feature.chat.handleChatFailure
import com.browntowndev.enclave.feature.chat.handleGitHubBrowserOpenFailed
import com.browntowndev.enclave.feature.chat.isTerminalPhase
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Owns CAC remote-session UI state for chat (ENC-384/ENC-1032):
 * entitlement-gated availability, the persistent session banner, and
 * the session chooser.
 *
 * The banner is fed exclusively by the host-side binding record (observed
 * through ObserveCacBindingUseCase); the UI never polls the daemon and
 * never sees the daemon session id. Banner derivation is the pure
 * [deriveCacBanner] reducer: terminal bindings are retained by the
 * lifecycle layer, so DONE/FAILED stickiness and dismissal stickiness are
 * derived there instead of mutating coordinator fields mid-emission.
 *
 * Tapping Start session in the chooser starts directly through
 * StartCacSessionUseCase, with no extra confirmation (ENC-1476);
 * tool-call starts keep flowing
 * through the inference gate unchanged. Actions take the caller scope
 * (ViewModel passes viewModelScope, like the settings delegates); the
 * flows passed to [start] are the long-lived inputs and are read
 * directly instead of mirrored into fields.
 */
// ENC-1437 (TooManyFunctions, kept): facade over the CacSession* collaborators; ChatViewModel reaches one cohesive session surface here, extraction would scatter it.
@Suppress("LargeClass", "TooManyFunctions")
class CacSessionCoordinator
    // ENC-1437 (LongParameterList, kept): Hilt DI constructor; each of the 16 parameters is a distinct CAC use case/collaborator and a holder would hide the injected graph.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        internal val observeCacBindingUseCase: ObserveCacBindingUseCase,
        private val startCacSessionUseCase: StartCacSessionUseCase,
        private val stopCacSessionUseCase: StopCacSessionUseCase,
        private val listCacEnvironmentsUseCase: ListCacEnvironmentsUseCase,
        private val listCacEnvironmentBranchesUseCase: ListCacEnvironmentBranchesUseCase,
        private val listCacSessionCheckpointsUseCase: ListCacSessionCheckpointsUseCase,
        private val getGitHubConnectionUseCase: GetGitHubConnectionUseCase,
        private val getCacEnvironmentForApprovalUseCase: GetCacEnvironmentForApprovalUseCase,
        private val getGitHubConnectUrlUseCase: GetGitHubConnectUrlUseCase,
        internal val bindCacEnvironmentRepoUseCase: BindCacEnvironmentRepoUseCase,
        private val startCacProgressPollingUseCase: StartCacProgressPollingUseCase,
        private val stopCacProgressPollingUseCase: StopCacProgressPollingUseCase,
        private val getCacSessionDockUseCase: GetCacSessionDockUseCase,
        internal val observeEntitlementStateUseCase: ObserveEntitlementStateUseCase,
        private val activeChatIdOwner: ActiveChatIdOwner,
        internal val errorHandler: ViewModelErrorHandler,
        internal val telemetry: Telemetry = NoopTelemetry,
        internal val clock: Clock = SystemClock(),
    ) {
        internal val _uiState = MutableStateFlow(CacSessionUiState())
        val uiState: StateFlow<CacSessionUiState> = _uiState.asStateFlow()

        private var started = false
        private var chatIdState: StateFlow<String?>? = null
        private var settingsFlow: StateFlow<SettingsData>? = null
        private var pollingChatId: String? = null
        private var coordinatorScope: CoroutineScope? = null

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
        private val drillDownController =
            CacSessionChooserDrillDownController(
                uiState = _uiState,
                jobs = chooserJobs,
                listCacEnvironmentBranchesUseCase = listCacEnvironmentBranchesUseCase,
                listCacSessionCheckpointsUseCase = listCacSessionCheckpointsUseCase,
                restoreHooks =
                    CacSessionDrillDownRestoreHooks(
                        shared = shared,
                        startCacSessionUseCase = startCacSessionUseCase,
                        errorHandler = errorHandler,
                        chatIdProvider = {
                            chatIdState?.value ?: activeChatIdOwner.ensurePersistedChatId().value
                        },
                        bindingProvider = { chatId -> observeCacBindingUseCase(chatId).first() },
                    ),
            )
        private val accessObserver =
            CacSessionAccessObserver(
                uiState = _uiState,
                shared = shared,
                observeCacBindingUseCase = observeCacBindingUseCase,
                observeEntitlementStateUseCase = observeEntitlementStateUseCase,
                hooks =
                    CacSessionObserverHooks(
                        telemetry = telemetry,
                        publishBinding = { publishBanner(it) },
                        onChatSwitchReset = { chatId ->
                            stopPollingExcept(chatId)
                            dockController.setStopState(null, CacDockStopStateUi.Idle)
                        },
                        checkPendingEnvironmentApproval = { checkPendingEnvironmentApproval() },
                        cancelChooserJobs = { chooserJobs.cancelChooserJobs() },
                    ),
            )
        private val dockController =
            CacSessionDockController(
                uiState = _uiState,
                hooks =
                    CacSessionDockHooks(
                        bindingProvider = { shared.lastBinding },
                        derivedBannerProvider = { shared.lastDerivedBanner },
                        onDockedBanner = { shared.lastDerivedBanner = it },
                    ),
                getCacSessionDockUseCase = getCacSessionDockUseCase,
                actionRunner = actionRunner,
            )

        fun start(
            scope: CoroutineScope,
            chatIdState: StateFlow<String?>,
            settingsFlow: StateFlow<SettingsData>,
        ) {
            if (started) return
            started = true
            coordinatorScope = scope
            dockController.bindScope(scope)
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
                    is CacChooserStepUi.EnvironmentDetail -> chooser.copy(step = step.copy(branchSearchQuery = query))
                }
            }

        fun onEnvironmentDrillDown(
            scope: CoroutineScope,
            environmentName: String,
        ) = drillDownController.openEnvironmentDrillDown(scope, environmentName)

        fun onDrillDownBack() = drillDownController.onDrillDownBack()

        fun onChooserModeSelected(mode: CacChooserModeUi) = drillDownController.onModeSelected(mode)

        fun onChooserBranchSelected(branch: String) = drillDownController.onBranchSelected(branch)

        fun onChooserCheckpointSelected(checkpointId: String) = drillDownController.onCheckpointSelected(checkpointId)

        fun onRetryBranchesLoad(scope: CoroutineScope) = drillDownController.retryBranchesLoad(scope)

        fun onRetryCheckpointsLoad(scope: CoroutineScope) = drillDownController.retryCheckpointsLoad(scope)

        fun onRetryRestore(scope: CoroutineScope) = drillDownController.onRetryRestore(scope)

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
            val detail = _uiState.value.chooser?.step as? CacChooserStepUi.EnvironmentDetail
            if (detail?.restoreState is CacRestoreStateUi.Restoring) return
            chooserJobs.cancelChooserJobs()
            _uiState.update { it.copy(chooser = null) }
        }

        fun requestStart(scope: CoroutineScope) {
            val chooser = _uiState.value.chooser ?: return
            if (!chooser.canStart || _uiState.value.access != CacAccessUi.Live || _uiState.value.isStarting) return
            val detail = chooser.step as? CacChooserStepUi.EnvironmentDetail
            val environment = detail?.environmentName ?: chooser.selectedEnvironment
            val project = chooser.project.trim().takeIf { it.isNotBlank() }
            if (detail != null && detail.mode == CacChooserModeUi.RESUME) {
                detail.selectedCheckpointId?.let {
                    drillDownController.startCheckpointRestore(scope, environment, project, it)
                }
                return
            }
            launchSessionStart(
                scope,
                environment,
                project,
                detail?.takeIf { it.mode == CacChooserModeUi.BRANCH }?.selectedBranch,
            )
        }

        private fun launchSessionStart(
            scope: CoroutineScope,
            environment: String,
            project: String?,
            branch: String?,
        ) {
            _uiState.update { it.copy(chooser = null, isStarting = true) }
            shared.startJob =
                scope.launch {
                    try {
                        val chatId = chatIdState?.value ?: activeChatIdOwner.ensurePersistedChatId().value
                        startCacSessionUseCase(
                            chatId = chatId,
                            request =
                                CacCreateSessionRequest(
                                    environment = environment,
                                    project = project,
                                    branch = branch,
                                ),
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

        /** Dismisses the transient paywall sheet. */
        fun dismissPaywall() {
            _uiState.update { it.copy(pendingPaywall = false) }
        }

        fun onCacAccessClick(onLive: () -> Unit) {
            when (_uiState.value.access) {
                CacAccessUi.Live -> onLive()
                CacAccessUi.Paywall -> _uiState.update { it.copy(pendingPaywall = true) }
                CacAccessUi.Hidden -> Unit
            }
        }

        fun stopSession(scope: CoroutineScope) {
            if (shared.stopJob?.isActive == true) return
            // A stop during provisioning wins over the in-flight create poll:
            // cancel the start job first (the lifecycle poll also re-reads
            // the store and aborts on terminal bindings).
            shared.startJob?.cancel()
            shared.startJob = null
            val chatId = chatIdState?.value ?: return
            val sessionId = shared.lastBinding?.sessionId
            val capturedBranch = shared.lastDerivedBanner?.branch ?: _uiState.value.banner?.branch
            updateStopState(sessionId, CacDockStopStateUi.Saving)
            var stopResult: CacCheckpointStopResult? = null
            val ownJob = mutableListOf<Job>()
            val args =
                LaunchCacActionArgs(
                    scope = scope,
                    operationName = "chat.cac.session.stop",
                    message = "Failed to checkpoint-stop CAC session",
                    userMessage = { throwable -> cacRemoteExceptionCopy(throwable as CacRemoteException) },
                    hooks = stopOutcomeHooks(sessionId, capturedBranch, ownJob) { stopResult },
                )
            val job = actionRunner.launch(args) { stopResult = stopCacSessionUseCase(chatId) }
            ownJob += job
            shared.stopJob = job
        }

        /** Per-type checkpoint-stop outcomes (ENC-1492): Saved/Idle, Failed (recorded), Idle on cancel. */
        private fun stopOutcomeHooks(
            sessionId: String?,
            capturedBranch: String?,
            ownJob: List<Job>,
            stopResult: () -> CacCheckpointStopResult?,
        ): CacActionOutcomeHooks =
            CacActionOutcomeHooks(
                onSuccess = {
                    val nextState =
                        if (stopResult()?.checkpointId != null) {
                            CacDockStopStateUi.Saved(
                                branch = capturedBranch,
                                dateLabel = formatCheckpointDate(clock.currentTimeMillis()),
                            )
                        } else {
                            CacDockStopStateUi.Idle
                        }
                    updateStopState(sessionId, nextState)
                },
                onRemoteFailure = { error ->
                    errorHandler.handleChatFailure(
                        operationName = "chat.cac.session.stop",
                        userMessage = cacRemoteExceptionCopy(error),
                        cause = error,
                        devMessage = "Failed to checkpoint-stop CAC session",
                    )
                    updateStopState(sessionId, CacDockStopStateUi.Failed)
                },
                onGenericFailure = { error ->
                    actionRunner.reportExceptionalFailure(
                        operationName = "chat.cac.session.stop",
                        cause = error,
                        devMessage = "Failed to stop CAC session",
                    )
                    updateStopState(sessionId, CacDockStopStateUi.Failed)
                },
                onCancelled = { updateStopState(sessionId, CacDockStopStateUi.Idle) },
                onFinally = {
                    // ENC-1492: a cancelled stop unwinding after a
                    // replacement stop started must not drop the live job.
                    if (shared.stopJob === ownJob.firstOrNull()) {
                        shared.stopJob = null
                    }
                },
            )

        private fun updateStopState(
            sessionId: String?,
            next: CacDockStopStateUi,
        ) {
            if (!dockController.setStopState(sessionId, next)) return
            shared.lastDerivedBanner =
                shared.lastDerivedBanner?.let { dockController.withDockCounts(it, shared.lastBinding) }
            applyVisibleBanner(shared.lastBinding)
        }

        fun dismissBanner() {
            val banner = _uiState.value.banner ?: return
            if (!banner.phase.isTerminalPhase()) return
            val sessionId = shared.lastBinding?.sessionId ?: return
            shared.derivation = shared.derivation.copy(dismissedKey = cacBannerKey(sessionId, banner.phase))
            dockController.resetDock()
            _uiState.update { it.copy(banner = null).resetCacSheets() }
        }

        /**
         * Steps pill tap (ENC-1426): flips sheet visibility — rows and branch
         * were already synced by the dock publish — then forces one refresh
         * cycle so the list is fresh. A no-op while no Steps pill is published.
         */
        fun onStepsClick() =
            openDockSheet(_uiState.value.banner?.steps != null) {
                it.copy(stepsSheet = it.stepsSheet.copy(visible = true))
            }

        /**
         * Changes pill tap (ENC-1427): flips sheet visibility — rows and
         * branch were already synced by the dock publish — then forces one
         * refresh cycle so the list is fresh. A no-op while no Changes
         * pill is published.
         */
        fun onChangesClick() =
            openDockSheet(_uiState.value.banner?.changes != null) {
                it.copy(changesSheet = it.changesSheet.copy(visible = true))
            }

        /**
         * Shared dock-sheet open (ENC-1428): flips visibility, then forces
         * one refresh cycle so the list is fresh. [guard] is the caller's
         * pill-presence (or binding-presence) check; rows were already
         * synced by the dock publish.
         */
        private fun openDockSheet(
            guard: Boolean,
            update: (CacSessionUiState) -> CacSessionUiState,
        ) {
            if (!guard) return
            _uiState.update(update)
            dockController.forceRefresh(shared.lastBinding, shared.lastDerivedBanner?.phase)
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

        /** Steps sheet dismissed (ENC-1426): hides only; retained rows serve the next open. */
        fun onStepsSheetDismiss() {
            _uiState.update { it.copy(stepsSheet = it.stepsSheet.copy(visible = false)) }
        }

        /**
         * PRs pill tap (ENC-1428): exactly one retained PR navigates
         * straight to its detail; any other count opens the list sheet.
         * A no-op while no PRs pill is published.
         */
        fun onPrsClick(navigateToPullRequest: (Int) -> Unit) {
            if (_uiState.value.banner?.pullRequests == null) return
            val rows = dockController.prRows.orEmpty()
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
         * A no-op until a binding has loaded: publishBanner refreshes on
         * binding arrival, which syncs rows for the next open.
         */
        fun openPrSheet() =
            openDockSheet(shared.lastBinding != null) {
                it.copy(prSheet = it.prSheet.copy(visible = true))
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
            dockController.onBinding(binding)
            val (banner, nextDerivation) = deriveCacBanner(binding, shared.derivation)
            shared.derivation = nextDerivation
            shared.lastDerivedBanner = banner?.let { dockController.withDockCounts(it, binding) }
            applyVisibleBanner(binding)
            if (binding != null) dockController.triggerRefresh(binding, shared.lastDerivedBanner?.phase)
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

internal fun formatCheckpointDate(
    epochMs: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
): String =
    Instant
        .ofEpochMilli(epochMs)
        .atZone(zoneId)
        .format(DateTimeFormatter.ofPattern("MMM d", Locale.US))
