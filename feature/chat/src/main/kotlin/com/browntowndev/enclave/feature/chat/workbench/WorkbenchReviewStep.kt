package com.browntowndev.enclave.feature.chat.workbench

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewActions
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewCard
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewCopy
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewUiState
import com.browntowndev.enclave.feature.chat.R

@Composable
internal fun WorkbenchReviewStep(
    step: WorkbenchStepUi.Review,
    resources: Resources,
    onApprove: () -> Unit,
    onPublish: () -> Unit,
    onSubmitLocalDraft: () -> Unit,
) {
    val review = step.review
    CacEnvironmentReviewCard(
        state =
            CacEnvironmentReviewUiState(
                name = review.name,
                repoSlug = review.repoSlug,
                computeLabel =
                    review.computeOption?.let { resources.workbenchComputeLabel(it) }.orEmpty(),
                computeDetail =
                    if (review.vcpu != null && review.ramGb != null) {
                        resources.getString(
                            R.string.workbench_review_compute_detail,
                            review.vcpu,
                            review.ramGb,
                        )
                    } else {
                        ""
                    },
                setupScript = review.setupScript,
                scriptHash = review.scriptHash,
                status = review.status,
                isApproving = review.isApproving,
                errorMessage = step.message?.let { resources.workbenchMessageText(it) },
                scriptRevision = review.scriptRevision,
                version = review.version,
                checkpointRef = review.checkpointRef,
                publishError = review.publishError,
                isPublishing = review.isPublishing,
                isSubmittingDraft = review.isSubmittingDraft,
            ),
        copy = WorkbenchReviewCopy(),
        actions =
            CacEnvironmentReviewActions(
                onApprove = onApprove,
                onPublish = onPublish,
                onSubmitLocalDraft = onSubmitLocalDraft,
            ),
    )
}

@Composable
internal fun WorkbenchReviewCopy(): CacEnvironmentReviewCopy {
    val resources = LocalResources.current
    return CacEnvironmentReviewCopy(
        title = stringResource(R.string.workbench_review_title),
        nameLabel = stringResource(R.string.workbench_review_name),
        repositoryLabel = stringResource(R.string.workbench_review_repo),
        computeLabel = stringResource(R.string.workbench_review_compute),
        setupScriptLabel = stringResource(R.string.workbench_form_script),
        scriptHashLabel = stringResource(R.string.workbench_review_hash),
        statusLabel = stringResource(R.string.workbench_review_status),
        approveAction = stringResource(R.string.workbench_review_approve),
        approvedAction = stringResource(R.string.workbench_review_approved),
        statusText = { status -> resources.workbenchStatusText(status) },
        publishAction = stringResource(R.string.workbench_review_publish),
        retryPublishAction = stringResource(R.string.workbench_review_retry_publish),
        publishingAction = stringResource(R.string.workbench_review_publishing),
        publishedAction = stringResource(R.string.workbench_review_published),
        submitDraftAction = stringResource(R.string.workbench_review_submit_draft),
        revisionLabel = stringResource(R.string.workbench_review_revision),
        versionLabel = stringResource(R.string.workbench_review_version),
        checkpointLabel = stringResource(R.string.workbench_review_checkpoint),
        publishErrorLabel = stringResource(R.string.workbench_review_publish_error),
    )
}
