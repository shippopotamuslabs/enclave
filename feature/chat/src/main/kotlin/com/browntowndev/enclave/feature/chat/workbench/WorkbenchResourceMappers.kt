package com.browntowndev.enclave.feature.chat.workbench

import android.content.res.Resources
import com.browntowndev.enclave.core.ui.cac.CacComputeOptionUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.feature.chat.R

/** Resolves a [WorkbenchMessageUi] to its string resource (ENC-814). */
fun Resources.workbenchMessageText(message: WorkbenchMessageUi): String =
    getString(
        when (message) {
            WorkbenchMessageUi.SaveFailed -> R.string.workbench_save_failed
            WorkbenchMessageUi.ReviewLoadFailed -> R.string.workbench_review_load_failed
            WorkbenchMessageUi.ReviewNotFound -> R.string.workbench_review_not_found
            WorkbenchMessageUi.ApproveFailed -> R.string.workbench_approve_failed
            WorkbenchMessageUi.PublishFailed -> R.string.workbench_publish_failed
            WorkbenchMessageUi.RevisionChanged -> R.string.workbench_revision_changed
        },
    )

/** Resolves a review status to its label resource (ENC-814, ENC-1132). */
fun Resources.workbenchStatusText(status: CacEnvironmentReviewStatusUi): String =
    getString(
        when (status) {
            CacEnvironmentReviewStatusUi.Draft -> R.string.workbench_status_draft
            CacEnvironmentReviewStatusUi.PendingApproval -> R.string.workbench_status_pending
            CacEnvironmentReviewStatusUi.Approved -> R.string.workbench_review_approved
            CacEnvironmentReviewStatusUi.Publishing -> R.string.workbench_status_publishing
            CacEnvironmentReviewStatusUi.Published -> R.string.workbench_status_published
            CacEnvironmentReviewStatusUi.Unknown -> R.string.workbench_status_unknown
        },
    )

/** Resolves a compute option to its label resource (ENC-814). */
fun Resources.workbenchComputeLabel(option: CacComputeOptionUi): String =
    getString(
        when (option) {
            CacComputeOptionUi.Small -> R.string.workbench_compute_small
            CacComputeOptionUi.Medium -> R.string.workbench_compute_medium
            CacComputeOptionUi.Large -> R.string.workbench_compute_large
            CacComputeOptionUi.Custom -> R.string.workbench_compute_custom
        },
    )
