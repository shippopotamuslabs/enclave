package com.browntowndev.enclave.feature.chat.workbench

import android.content.res.Resources
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewActions
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewCard
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewUiState
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerCopy
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.chat.R
import com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi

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
internal fun WorkbenchEnvironmentListSection(
    state: WorkbenchEnvironmentListUiState,
    onRetry: () -> Unit,
    onEnvironmentSelected: (String) -> Unit,
) {
    val resources = LocalResources.current
    EnclavePanel(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(ShippopotamusSpacing.s16)) {
            Text(
                text = stringResource(R.string.workbench_env_list_title),
                style = EnclaveThemeAccessor.spec.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
            when (state) {
                WorkbenchEnvironmentListUiState.Loading -> {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        EnclaveCircularProgressIndicator(modifier = Modifier.size(16.dp))
                        Text(
                            text = stringResource(R.string.workbench_env_list_loading),
                            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                            color = EnclaveThemeAccessor.colors.textMuted,
                        )
                    }
                }
                is WorkbenchEnvironmentListUiState.Failed -> {
                    Text(
                        text = stringResource(R.string.workbench_env_list_failed),
                        style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                        color = EnclaveThemeAccessor.colors.error,
                    )
                    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
                    EnclaveTextButton(
                        text = stringResource(R.string.workbench_env_list_retry),
                        onClick = onRetry,
                    )
                }
                is WorkbenchEnvironmentListUiState.Ready -> {
                    if (state.rows.isEmpty()) {
                        Text(
                            text = stringResource(R.string.workbench_env_list_empty),
                            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                            color = EnclaveThemeAccessor.colors.textMuted,
                        )
                    } else {
                        state.rows.forEach { row ->
                            WorkbenchEnvironmentRow(
                                row = row,
                                statusText = resources.workbenchStatusText(row.status),
                                onClick = { onEnvironmentSelected(row.name) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun WorkbenchEnvironmentRow(
    row: WorkbenchEnvironmentRowUi,
    statusText: String,
    onClick: () -> Unit,
) {
    val resources = LocalResources.current
    val details =
        buildList {
            if (row.isLocalDraft) {
                add(resources.getString(R.string.workbench_env_list_local_draft))
            }
            addAll(resources.environmentVersionCheckpointSegments(row.version, row.checkpointRef))
        }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = ShippopotamusSpacing.s8),
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = row.name,
                modifier = Modifier.weight(1f),
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
            Text(
                text = statusText,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
        Text(
            text = row.repoSlug,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        if (details.isNotEmpty()) {
            Text(
                text = details.joinToString(" · "),
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
        if (!row.publishError.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s4))
            Text(
                text = row.publishError,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.error,
            )
        }
    }
}

/** Shared version/checkpoint detail segments for environment rows: version label plus 12-char checkpoint truncation. */
internal fun Resources.environmentVersionCheckpointSegments(
    version: Int?,
    checkpointRef: String?,
): List<String> =
    buildList {
        if (version != null && version > 0) {
            add(getString(R.string.workbench_env_version, version))
        }
        if (!checkpointRef.isNullOrBlank()) {
            add(if (checkpointRef.length > 12) "${checkpointRef.take(12)}…" else checkpointRef)
        }
    }

@Composable
internal fun WorkbenchRepoPickerCopy(): GitHubRepoPickerCopy =
    GitHubRepoPickerCopy(
        loading = stringResource(R.string.workbench_repo_loading),
        failed = stringResource(R.string.workbench_repo_failed),
        connectPrompt = stringResource(R.string.workbench_repo_connect),
        connectAction = stringResource(R.string.workbench_repo_connect_action),
        empty = stringResource(R.string.workbench_repo_empty),
        manageApp = stringResource(R.string.workbench_repo_manage),
        retry = stringResource(R.string.workbench_repo_retry),
        choosePrompt = stringResource(R.string.workbench_repo_choose),
        showLoadingSpinner = true,
    )
