package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.usecase.cac.CacSessionDockOutcome
import com.browntowndev.enclave.application.usecase.cac.GetCacSessionDockUseCase
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacSessionStateResult
import com.browntowndev.enclave.domain.model.cac.CacTodoItem
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFile
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffResult
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.CacChangeRowUi
import com.browntowndev.enclave.feature.chat.CacChangesSheetUiState
import com.browntowndev.enclave.feature.chat.CacDockChangesUi
import com.browntowndev.enclave.feature.chat.CacDockStopStateUi
import com.browntowndev.enclave.feature.chat.CacDockPullRequestsUi
import com.browntowndev.enclave.feature.chat.CacDockStepsUi
import com.browntowndev.enclave.feature.chat.CacPrRowUi
import com.browntowndev.enclave.feature.chat.CacPrSheetUiState
import com.browntowndev.enclave.feature.chat.CacPrStateKindUi
import com.browntowndev.enclave.feature.chat.CacSessionBannerUi
import com.browntowndev.enclave.feature.chat.CacSessionPhaseUi
import com.browntowndev.enclave.feature.chat.CacSessionUiState
import com.browntowndev.enclave.feature.chat.CacStepKindUi
import com.browntowndev.enclave.feature.chat.CacStepRowUi
import com.browntowndev.enclave.feature.chat.CacStepsSheetUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One dock fetch cycle identity (ENC-1425): re-emissions with the same signature dedupe. */
private data class CacDockSignature(
    val chatId: String,
    val sessionId: String,
    val updatedAtEpochMs: Long,
    val phase: CacSessionPhaseUi,
)

/** Immutable dock key (ENC-1425): counts and rows belong to one (chat, session) pair. */
private data class CacDockKey(
    val chatId: String,
    val sessionId: String,
)

/**
 * Retained session-dock state (ENC-1425), keyed by [key]. One holder replaces
 * the parallel mutable fields the coordinator carried before ENC-1445, so the
 * key, branch, counts, rows, signature, generation, and the ENC-1492
 * checkpoint-stop overlay cannot drift apart.
 * Presentation-only: the pure banner derivation stays the phase source and
 * these counts merge into the published banner copy. The daemon folded state
 * carries no branch, so the branch is the preferred PR head branch once the
 * PR list loads.
 */
private data class CacSessionDockState(
    val key: CacDockKey? = null,
    val branch: String? = null,
    // Retained rows: one store per source, fed by the same fetch as its pill;
    // pill totals derive from these rows. Change rows null means never
    // loaded; empty means a successful clean diff (pill "0").
    val changeRows: List<CacChangeRowUi>? = null,
    // Todos captured at the last branch change (ENC-1425 correction): while
    // fetched todos still equal this snapshot they belong to the previous
    // branch, so the Steps pill stays hidden. A differing set clears the
    // snapshot and shows.
    val stepsSnapshot: List<CacTodoItem>? = null,
    // Set when a branch change lands in a cycle whose state fetch failed
    // (ENC-1426 correction): the next successful state apply snapshots
    // that set instead of showing it as the new branch's steps.
    val stepsSnapshotPending: Boolean = false,
    // The single retained steps store, fed by the same fetch as the pill.
    // Emptied whenever the snapshot rule hides the pill; pill counts derive
    // from these rows.
    val stepRows: List<CacStepRowUi> = emptyList(),
    val pullRequests: CacDockPullRequestsUi? = null,
    // Retained PR rows (ENC-1428): null means never loaded. Failure keeps
    // the last rows.
    val prRows: List<CacPrRowUi>? = null,
    val signature: CacDockSignature? = null,
    val generation: Int = 0,
    // Checkpoint-stop overlay (ENC-1492): owned here with counts so the
    // session key and stop state cannot drift; merged in withDockCounts.
    val stopState: CacDockStopStateUi = CacDockStopStateUi.Idle,
    val stopStateSessionId: String? = null,
) {
    val changes: CacDockChangesUi?
        get() =
            changeRows?.let { rows ->
                CacDockChangesUi(
                    additions = rows.sumOf { it.additions },
                    deletions = rows.sumOf { it.deletions },
                )
            }

    val steps: CacDockStepsUi?
        get() =
            stepRows.takeIf { it.isNotEmpty() }?.let { rows ->
                CacDockStepsUi(done = rows.count { it.kind == CacStepKindUi.DONE }, total = rows.size)
            }

    /** Branch-scoped count reset: the key, signature, and generation survive. */
    fun clearedCounts(): CacSessionDockState =
        copy(
            branch = null,
            changeRows = null,
            stepsSnapshot = null,
            stepsSnapshotPending = false,
            stepRows = emptyList(),
            pullRequests = null,
            prRows = null,
            stopState = CacDockStopStateUi.Idle,
            stopStateSessionId = null,
        )
}

/** Coordinator-owned callbacks the dock controller needs without holding shared state. */
internal class CacSessionDockHooks(
    val bindingProvider: () -> CacChatBinding?,
    val derivedBannerProvider: () -> CacSessionBannerUi?,
    val onDockedBanner: (CacSessionBannerUi) -> Unit,
)

/**
 * Session dock owned by [CacSessionCoordinator] (ENC-1425/ENC-1445): the
 * retained dock holder, branch reset, snapshot rule, and count derivation for
 * the dock pills and their sheets, mirroring [CacSessionChooserLoader]. The
 * concurrent three-source fetch and preferred-branch derivation live in the
 * application-layer [GetCacSessionDockUseCase] (ENC-1448); this controller
 * keeps only cross-cycle retained UI state, which no per-cycle read model
 * can hold equivalently. The coordinator forwards binding events only;
 * published dock state still flows through the one CAC session UI state, so
 * chips read counts from that state and never fetch on their own (ENC-1425
 * gate 3). Steps and PR sheet rows stay owned by that same UI-state
 * derivation (ENC-1426/ENC-1428 gates): this controller only syncs the
 * retained rows into it.
 */
internal class CacSessionDockController(
    private val uiState: MutableStateFlow<CacSessionUiState>,
    private val hooks: CacSessionDockHooks,
    private val getCacSessionDockUseCase: GetCacSessionDockUseCase,
    private val actionRunner: CacActionRunner,
) {
    private var dockState = CacSessionDockState()
    private var dockJob: Job? = null
    private var boundScope: CoroutineScope? = null

    /** Binds the long-lived scope once at coordinator start; refreshes launch on it. */
    fun bindScope(scope: CoroutineScope) {
        boundScope = scope
    }

    /** Retained PR rows for the PRs pill tap (ENC-1428); null means never loaded. */
    val prRows: List<CacPrRowUi>?
        get() = dockState.prRows

    /**
     * Binding-event entry point: a null binding resets the dock and the
     * sheets; a (chat, session) key change clears the counts and sheets and
     * rekeys the holder. Same-key re-emissions keep retained counts.
     */
    fun onBinding(binding: CacChatBinding?) {
        if (binding == null) {
            resetDock()
            uiState.update { it.resetCacSheets() }
        } else if (dockState.key != CacDockKey(binding.chatId, binding.sessionId)) {
            dockState = dockState.clearedCounts()
            uiState.update { it.resetCacSheets() }
            dockState = dockState.copy(key = CacDockKey(binding.chatId, binding.sessionId))
        }
    }

    /** Full dock reset: holder, signature, and generation, plus job cancellation. */
    fun resetDock() {
        dockState = CacSessionDockState(generation = dockState.generation + 1)
        dockJob?.cancel()
        dockJob = null
    }

    /** Merges retained counts into [banner] when its binding owns the dock key. */
    fun withDockCounts(
        banner: CacSessionBannerUi,
        binding: CacChatBinding?,
    ): CacSessionBannerUi =
        if (binding != null && dockState.key == CacDockKey(binding.chatId, binding.sessionId)) {
            banner.copy(
                branch = dockState.branch,
                changes = dockState.changes,
                steps = dockState.steps,
                pullRequests = dockState.pullRequests,
                stopState =
                    if (dockState.stopStateSessionId == binding.sessionId ||
                        dockState.stopState == CacDockStopStateUi.Idle
                    ) {
                        dockState.stopState
                    } else {
                        banner.stopState
                    },
            )
        } else {
            banner
        }

    /**
     * Records the checkpoint-stop overlay for [sessionId] (ENC-1492).
     * A stale stop finishing after a newer session owns the overlay is
     * ignored (returns false) so its Idle/Failed write cannot clear the
     * live session's state. Idle clears the owning session; an Idle write
     * with a null [sessionId] is the authoritative chat-switch clear.
     */
    fun setStopState(
        sessionId: String?,
        next: CacDockStopStateUi,
    ): Boolean {
        val owner = dockState.stopStateSessionId
        val authoritativeClear = next == CacDockStopStateUi.Idle && sessionId == null
        if (!authoritativeClear && owner != null && owner != sessionId) return false
        dockState =
            dockState.copy(
                stopState = next,
                stopStateSessionId = if (next == CacDockStopStateUi.Idle) null else sessionId,
            )
        return true
    }

    /** Dock-sheet open (ENC-1426/1427/1428): clears the dedupe signature, then refreshes. */
    fun forceRefresh(
        binding: CacChatBinding?,
        phase: CacSessionPhaseUi?,
    ) {
        dockState = dockState.copy(signature = null)
        binding?.let { triggerRefresh(it, phase) }
    }

    /**
     * Dock refresh (ENC-1425): one fetch cycle per distinct binding
     * signature (chat, session, updatedAt, phase). Progress polling
     * refreshes the binding about every 15s while active, which drives
     * the cadence; identical re-emissions dedupe here. Failures keep
     * the last good counts and never surface in the dock.
     */
    fun triggerRefresh(
        binding: CacChatBinding,
        phase: CacSessionPhaseUi?,
    ) {
        if (uiState.value.access != CacAccessUi.Live) return
        if (phase == null) return
        val signature =
            CacDockSignature(
                chatId = binding.chatId,
                sessionId = binding.sessionId,
                updatedAtEpochMs = binding.updatedAtEpochMs,
                phase = phase,
            )
        if (signature == dockState.signature) return
        // The signature is recorded before the bound-scope check on purpose:
        // this order intentionally matches pre-refactor behavior, where a
        // null scope consumed the signature without launching a fetch.
        dockState = dockState.copy(signature = signature)
        val launchScope = boundScope ?: return
        val generation = dockState.generation
        dockJob?.cancel()
        dockJob = launchScope.launch { refreshDock(binding, generation, signature) }
    }

    private suspend fun refreshDock(
        binding: CacChatBinding,
        generation: Int,
        signature: CacDockSignature,
    ) {
        val chatId = binding.chatId
        val outcomes =
            try {
                getCacSessionDockUseCase(chatId)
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
                if (generation == dockState.generation && dockState.signature == signature) {
                    dockState = dockState.copy(signature = null)
                }
                return
            }
        if (generation != dockState.generation) return
        if (dockState.key != CacDockKey(binding.chatId, binding.sessionId)) return
        applyDockOutcomes(outcomes)
        val anySuccess =
            outcomes.state is CacSessionStateResult.Success ||
                outcomes.pullRequests is GitHubPrResult.Success ||
                outcomes.diff is CacWorkingDiffResult.Success
        if (!anySuccess && generation == dockState.generation && dockState.signature == signature) {
            dockState = dockState.copy(signature = null)
        }
    }

    private fun applyDockOutcomes(outcomes: CacSessionDockOutcome) {
        val state = (outcomes.state as? CacSessionStateResult.Success)?.value
        val pullRequests = (outcomes.pullRequests as? GitHubPrResult.Success)?.value
        val diff = (outcomes.diff as? CacWorkingDiffResult.Success)?.value

        val newBranch = outcomes.preferredBranch
        // First discovery (no previous branch) is not a change: nothing
        // stale renders yet, and the snapshot must not hide fresh steps.
        val branchChanged = newBranch != null && dockState.branch != null && newBranch != dockState.branch

        // Compute the next values in locals and assign dockState exactly
        // once. A branch change starts from the cleared holder (ENC-1425):
        // counts from the previous branch must not render against the new
        // one, and this cycle's fresh values below repopulate what loaded.
        val base = if (branchChanged) dockState.clearedCounts() else dockState
        var nextBranch = base.branch
        var nextChangeRows = base.changeRows
        var nextStepsSnapshot = base.stepsSnapshot
        var nextStepsSnapshotPending = base.stepsSnapshotPending
        var nextStepRows = base.stepRows
        var nextPullRequests = base.pullRequests
        var nextPrRows = base.prRows
        if (branchChanged && state == null) {
            // The state fetch failed this cycle, so no snapshot could be
            // captured: flag the next successful apply to snapshot its
            // set instead of showing the previous branch's todos.
            nextStepsSnapshotPending = true
        }
        if (pullRequests != null) {
            // A successful empty list clears the branch label too; a
            // failed fetch retains the last good branch and rows.
            nextBranch = newBranch
            nextPullRequests =
                CacDockPullRequestsUi(
                    total = pullRequests.size,
                    open = pullRequests.count { it.state == GitHubPullRequestState.OPEN },
                )
            nextPrRows = pullRequests.map { it.toPrRowUi() }
        }
        if (state != null) {
            val todos = state.todos
            if (branchChanged || nextStepsSnapshotPending) {
                // Snapshot the set that arrived with (or first succeeds) the
                // branch change: it is (or may still be) the previous
                // branch's todos, so pill and rows stay hidden until a
                // differing set is fetched. Counts derive from the rows.
                nextStepsSnapshotPending = false
                nextStepsSnapshot = todos
                nextStepRows = emptyList()
            } else if (nextStepsSnapshot != null && todos == nextStepsSnapshot) {
                nextStepRows = emptyList()
            } else {
                nextStepsSnapshot = null
                nextStepRows = todos.map { it.toStepRowUi() }
            }
        }
        if (diff != null) {
            nextChangeRows = diff.files.map { it.toChangeRowUi() }
        }

        dockState =
            dockState.copy(
                branch = nextBranch,
                changeRows = nextChangeRows,
                stepsSnapshot = nextStepsSnapshot,
                stepsSnapshotPending = nextStepsSnapshotPending,
                stepRows = nextStepRows,
                pullRequests = nextPullRequests,
                prRows = nextPrRows,
            )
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
            hooks.bindingProvider()?.let { binding ->
                hooks.derivedBannerProvider()?.let { withDockCounts(it, binding) }
            }
        if (docked != null) {
            hooks.onDockedBanner(docked)
        }
        uiState.update { state ->
            var next =
                state.copy(
                    stepsSheet = state.stepsSheet.copy(branch = dockState.branch, rows = dockState.stepRows),
                    changesSheet =
                        state.changesSheet.copy(
                            rows = dockState.changeRows ?: emptyList(),
                            clean = dockState.changeRows?.isEmpty() == true,
                        ),
                    prSheet = state.prSheet.copy(rows = dockState.prRows ?: emptyList()),
                )
            if (docked != null && state.access == CacAccessUi.Live && state.banner != null) {
                next = next.copy(banner = docked)
            }
            next
        }
    }

}

/** Full dock-sheet reset (ENC-1428): every sheet hidden with no retained rows. */
internal fun CacSessionUiState.resetCacSheets(): CacSessionUiState =
    copy(
        stepsSheet = CacStepsSheetUiState(),
        changesSheet = CacChangesSheetUiState(),
        prSheet = CacPrSheetUiState(),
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
