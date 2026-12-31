package com.browntowndev.enclave.feature.chat.workbench

import com.browntowndev.enclave.application.usecase.cac.CacEnvironmentResult
import com.browntowndev.enclave.application.usecase.cac.SaveCacEnvironmentDraftUseCase
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Review step lifecycle for the workbench (ENC-1377): loading a review
 * (including the deep-link entry), applying fetched summaries, and the
 * approve/publish/submit-draft actions guarded by the shared operation
 * lock and the pending revision token in [WorkbenchSharedState].
 */
internal class WorkbenchReviewCoordinator(
    private val environmentDeps: WorkbenchEnvironmentDeps,
    private val saveEnvironmentDraft: SaveCacEnvironmentDraftUseCase,
    private val sharedState: WorkbenchSharedState,
    private val pollingCoordinator: WorkbenchPollingCoordinator,
    private val scope: CoroutineScope,
) {
    private var reviewJob: Job? = null

    /** Deep-link entry: load the review surface for [environmentName]. */
    fun openReview(environmentName: String) {
        if (!sharedState.isLive()) return
        // Review loads share the single operation guard; a new load
        // cancels the in-flight one instead of racing it.
        if (sharedState.activeOperation != null && sharedState.activeOperation != WorkbenchOperation.LoadingReview) return
        reviewJob?.cancel()
        sharedState.activeOperation = WorkbenchOperation.LoadingReview
        reviewJob =
            scope.launch {
                try {
                    loadReview(environmentName, message = null)
                } finally {
                    sharedState.endOperation(WorkbenchOperation.LoadingReview)
                }
            }
    }

    internal suspend fun loadReview(
        environmentName: String,
        message: WorkbenchMessageUi?,
    ) {
        pollingCoordinator.stopPolling()
        when (val result = environmentDeps.getEnvironmentForApproval(environmentName)) {
            is CacEnvironmentResult.Success -> applyReview(result.value, message = message)
            CacEnvironmentResult.NotFound ->
                sharedState._uiState.update {
                    it.copy(
                        step =
                            WorkbenchStepUi.ReviewFailed(
                                message = message ?: WorkbenchMessageUi.ReviewNotFound,
                            ),
                    )
                }
            is CacEnvironmentResult.RemoteFailure -> {
                sharedState.reportRemoteFailure(
                    WORKBENCH_REVIEW_LOAD_OPERATION,
                    "Workbench review load failed",
                    result.error,
                )
                sharedState._uiState.update {
                    it.copy(
                        step =
                            WorkbenchStepUi.ReviewFailed(
                                message = message ?: WorkbenchMessageUi.ReviewLoadFailed,
                            ),
                    )
                }
            }
            else ->
                sharedState._uiState.update {
                    it.copy(
                        step =
                            WorkbenchStepUi.ReviewFailed(
                                message = message ?: WorkbenchMessageUi.ReviewLoadFailed,
                            ),
                    )
                }
        }
    }

    internal fun applyReview(
        summary: CacEnvironmentApprovalSummary,
        message: WorkbenchMessageUi? = null,
        fallback: WorkbenchReviewUi? = null,
    ) {
        val preserved = if (fallback != null) summary.preservingBlankFields(fallback) else summary
        sharedState.pendingRevisionToken =
            (preserved as? CacEnvironmentApprovalSummary.Daemon)?.revisionToken?.takeIf { it.isNotBlank() }
        sharedState._uiState.update {
            it.copy(step = WorkbenchStepUi.Review(review = preserved.toReviewUi(), message = message))
        }
        pollingCoordinator.stopPolling()
        pollingCoordinator.maybeStartPolling()
    }

    fun onApprove() {
        val step = sharedState._uiState.value.step as? WorkbenchStepUi.Review ?: return
        val review = step.review
        val token = sharedState.pendingRevisionToken ?: return
        if (!sharedState.beginOperation(WorkbenchOperation.Approving)) return
        sharedState._uiState.update {
            it.copy(step = step.copy(review = review.copy(isApproving = true), message = null))
        }
        scope.launch {
            try {
                when (val result = environmentDeps.approveEnvironment(review.name, token)) {
                    is CacEnvironmentResult.Success -> applyReview(result.value, fallback = review)
                    CacEnvironmentResult.RevisionMismatch -> {
                        // Reload the current revision, then re-apply the
                        // warning so it survives the reload.
                        sharedState.endOperation(WorkbenchOperation.Approving)
                        loadReview(review.name, message = WorkbenchMessageUi.RevisionChanged)
                    }
                    is CacEnvironmentResult.RemoteFailure -> {
                        sharedState.reportRemoteFailure(
                            WORKBENCH_APPROVE_OPERATION,
                            "Workbench approve failed",
                            result.error,
                        )
                        sharedState._uiState.update { state ->
                            val current = state.step as? WorkbenchStepUi.Review ?: return@update state
                            state.copy(
                                step =
                                    current.copy(
                                        review = current.review.copy(isApproving = false),
                                        message = WorkbenchMessageUi.ApproveFailed,
                                    ),
                            )
                        }
                    }
                    else ->
                        sharedState._uiState.update { state ->
                            val current = state.step as? WorkbenchStepUi.Review ?: return@update state
                            state.copy(
                                step =
                                    current.copy(
                                        review = current.review.copy(isApproving = false),
                                        message = WorkbenchMessageUi.ApproveFailed,
                                    ),
                            )
                        }
                }
            } finally {
                sharedState.endOperation(WorkbenchOperation.Approving)
            }
        }
    }

    fun onPublish() {
        val step = sharedState._uiState.value.step as? WorkbenchStepUi.Review ?: return
        val review = step.review
        val token = sharedState.pendingRevisionToken ?: return
        if (review.status != CacEnvironmentReviewStatusUi.Approved) return
        if (!sharedState.beginOperation(WorkbenchOperation.Publishing)) return
        sharedState._uiState.update {
            it.copy(step = step.copy(review = review.copy(isPublishing = true), message = null))
        }
        scope.launch {
            try {
                when (val result = environmentDeps.publishEnvironment(review.name, token)) {
                    is CacEnvironmentResult.Success -> applyReview(result.value, fallback = review)
                    CacEnvironmentResult.RevisionMismatch -> {
                        sharedState.endOperation(WorkbenchOperation.Publishing)
                        loadReview(review.name, message = WorkbenchMessageUi.RevisionChanged)
                    }
                    is CacEnvironmentResult.RemoteFailure -> {
                        sharedState.reportRemoteFailure(
                            WORKBENCH_PUBLISH_OPERATION,
                            "Workbench publish failed",
                            result.error,
                        )
                        sharedState._uiState.update { state ->
                            val current = state.step as? WorkbenchStepUi.Review ?: return@update state
                            state.copy(
                                step =
                                    current.copy(
                                        review = current.review.copy(isPublishing = false),
                                        message = WorkbenchMessageUi.PublishFailed,
                                    ),
                            )
                        }
                    }
                    else ->
                        sharedState._uiState.update { state ->
                            val current = state.step as? WorkbenchStepUi.Review ?: return@update state
                            state.copy(
                                step =
                                    current.copy(
                                        review = current.review.copy(isPublishing = false),
                                        message = WorkbenchMessageUi.PublishFailed,
                                    ),
                            )
                        }
                }
            } finally {
                sharedState.endOperation(WorkbenchOperation.Publishing)
            }
        }
    }

    fun onSubmitLocalDraft() {
        val step = sharedState._uiState.value.step as? WorkbenchStepUi.Review ?: return
        val review = step.review
        if (sharedState.pendingRevisionToken != null) return
        if (review.status != CacEnvironmentReviewStatusUi.Draft) return
        val computeSpec =
            review.toComputeSpecOrNull() ?: run {
                sharedState._uiState.update { state ->
                    val current = state.step as? WorkbenchStepUi.Review ?: return@update state
                    state.copy(step = current.copy(message = WorkbenchMessageUi.SaveFailed))
                }
                return
            }
        if (!sharedState.beginOperation(WorkbenchOperation.SubmittingDraft)) return
        sharedState._uiState.update {
            it.copy(step = step.copy(review = review.copy(isSubmittingDraft = true), message = null))
        }
        scope.launch {
            try {
                val draft =
                    CacEnvironmentDraft(
                        name = review.name,
                        repoSlug = review.repoSlug,
                        computeSpec = computeSpec,
                        setupScript = review.setupScript,
                    )
                when (val result = saveEnvironmentDraft(draft)) {
                    is CacEnvironmentResult.Success -> applyReview(result.value)
                    is CacEnvironmentResult.RemoteFailure -> {
                        sharedState.reportRemoteFailure(WORKBENCH_SAVE_OPERATION, "Workbench save failed", result.error)
                        sharedState._uiState.update { state ->
                            val current = state.step as? WorkbenchStepUi.Review ?: return@update state
                            state.copy(
                                step =
                                    current.copy(
                                        review = current.review.copy(isSubmittingDraft = false),
                                        message = WorkbenchMessageUi.SaveFailed,
                                    ),
                            )
                        }
                    }
                    else ->
                        sharedState._uiState.update { state ->
                            val current = state.step as? WorkbenchStepUi.Review ?: return@update state
                            state.copy(
                                step =
                                    current.copy(
                                        review = current.review.copy(isSubmittingDraft = false),
                                        message = WorkbenchMessageUi.SaveFailed,
                                    ),
                            )
                        }
                }
            } finally {
                sharedState.endOperation(WorkbenchOperation.SubmittingDraft)
            }
        }
    }
}
