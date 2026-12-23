package com.browntowndev.enclave.feature.chat.workbench

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentFormErrorUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewCopy
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentSetupFormCopy
import com.browntowndev.enclave.feature.chat.R

@Composable
internal fun WorkbenchFormCopy(): CacEnvironmentSetupFormCopy {
    val resources = LocalResources.current
    return CacEnvironmentSetupFormCopy(
        title = stringResource(R.string.workbench_form_title),
        nameLabel = stringResource(R.string.workbench_form_name),
        setupScriptLabel = stringResource(R.string.workbench_form_script),
        setupScriptPlaceholder = stringResource(R.string.workbench_form_script_placeholder),
        computeLabel = stringResource(R.string.workbench_form_compute),
        computeOptionLabel = { option -> resources.WorkbenchComputeLabel(option) },
        customVcpuLabel = stringResource(R.string.workbench_form_vcpu),
        customRamLabel = stringResource(R.string.workbench_form_ram),
        saveAction = stringResource(R.string.workbench_form_save),
        errorText = { error ->
            resources.getString(
                when (error) {
                    CacEnvironmentFormErrorUi.BlankName -> R.string.workbench_error_blank_name
                    CacEnvironmentFormErrorUi.InvalidRepository -> R.string.workbench_error_invalid_repo
                    CacEnvironmentFormErrorUi.BlankSetupScript -> R.string.workbench_error_blank_script
                    CacEnvironmentFormErrorUi.InvalidCustomCompute -> R.string.workbench_error_invalid_custom
                },
            )
        },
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
        statusText = { status -> resources.WorkbenchStatusText(status) },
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
