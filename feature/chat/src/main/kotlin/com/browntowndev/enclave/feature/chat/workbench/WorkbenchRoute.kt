package com.browntowndev.enclave.feature.chat.workbench

import android.content.res.Resources
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.cac.CacComputeOptionUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentFormErrorUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewActions
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewCard
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewUiState
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewCopy
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentReviewStatusUi
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentSetupForm
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentSetupFormActions
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentSetupFormCopy
import com.browntowndev.enclave.core.ui.cac.CacWorkbenchActions
import com.browntowndev.enclave.core.ui.cac.CacWorkbenchActionsCard
import com.browntowndev.enclave.core.ui.cac.CacWorkbenchActionsCopy
import com.browntowndev.enclave.core.ui.cac.CacWorkbenchActionsUiState
import com.browntowndev.enclave.core.ui.cac.GITHUB_INSTALLATIONS_URL
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPicker
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerActions
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerCopy
import com.browntowndev.enclave.core.ui.cac.openGitHubUrl
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBackScreenHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.chat.CacAccessGate
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.R
import com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi

/**
 * Workbench route (ENC-814): hosts the environment setup flow. The agent
 * path hands the selected repository to chat via [onNavigateToChat]; the
 * review step is also the deep-link target for the in-chat approval
 * prompt ([reviewEnvironmentName]).
 */
@Composable
fun WorkbenchRoute(
    onNavigateBack: () -> Unit,
    onNavigateToChat: (repoSlug: String) -> Unit,
    reviewEnvironmentName: String? = null,
    viewModel: WorkbenchViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    WorkbenchRouteEffects(
        workbenchRouteEffectsArgs = WorkbenchRouteEffectsArgs(
            viewModel = viewModel,
            reviewEnvironmentName = reviewEnvironmentName,
            signedOut = uiState.signedOut,
            access = uiState.access,
            onNavigateBack = onNavigateBack,
            onNavigateToChat = onNavigateToChat,
        ),
    )

    CacAccessGate(
        access = uiState.access,
        title = stringResource(R.string.workbench_title),
        onBack = onNavigateBack,
    ) {
        WorkbenchScreen(
            uiState = uiState,
            onNavigateBack =
                workbenchBackAction(
                    viewModel = viewModel,
                    getStep = { uiState.step },
                    onNavigateBack = onNavigateBack,
                ),
            repoPickerActions = workbenchRepoPickerActions(viewModel, context),
            onSetupWithAgent = viewModel::onSetupWithAgent,
            onManualConfigure = viewModel::onManualConfigure,
            formActions =
                CacEnvironmentSetupFormActions(
                    onNameChange = viewModel::onNameChange,
                    onSetupScriptChange = viewModel::onSetupScriptChange,
                    onComputeOptionSelected = viewModel::onComputeOptionSelected,
                    onCustomVcpuChange = viewModel::onCustomVcpuChange,
                    onCustomRamGbChange = viewModel::onCustomRamGbChange,
                    onSave = viewModel::onSave,
                ),
            onApprove = viewModel::onApprove,
            onPublish = viewModel::onPublish,
            onSubmitLocalDraft = viewModel::onSubmitLocalDraft,
            onEnvironmentSelected = viewModel::openReview,
        )
    }
}

@Composable
fun WorkbenchScreen(
    uiState: WorkbenchUiState,
    onNavigateBack: () -> Unit,
    repoPickerActions: GitHubRepoPickerActions,
    onSetupWithAgent: () -> Unit,
    onManualConfigure: () -> Unit,
    formActions: CacEnvironmentSetupFormActions,
    onApprove: () -> Unit,
    onPublish: () -> Unit = {},
    onSubmitLocalDraft: () -> Unit = {},
    onEnvironmentSelected: (String) -> Unit = {},
) {
    val resources = LocalResources.current
    Scaffold(
        topBar = {
            EnclaveBackScreenHeader(
                title = stringResource(R.string.workbench_title),
                onBackClick = onNavigateBack,
            )
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(ShippopotamusSpacing.s16),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
        ) {
            when (val step = uiState.step) {
                is WorkbenchStepUi.Setup ->
                    WorkbenchSetupStep(
                        workbenchSetupStepArgs = WorkbenchSetupStepArgs(
                            step = step,
                            resources = resources,
                            repoPickerActions = repoPickerActions,
                            onSetupWithAgent = onSetupWithAgent,
                            onManualConfigure = onManualConfigure,
                            onEnvironmentSelected = onEnvironmentSelected,
                        ),
                    )
                is WorkbenchStepUi.ManualForm ->
                    WorkbenchManualFormStep(
                        step = step,
                        resources = resources,
                        formActions = formActions,
                    )
                is WorkbenchStepUi.Review ->
                    WorkbenchReviewStep(
                        step = step,
                        resources = resources,
                        onApprove = onApprove,
                        onPublish = onPublish,
                        onSubmitLocalDraft = onSubmitLocalDraft,
                    )
                is WorkbenchStepUi.ReviewFailed -> {
                    Text(
                        text = resources.WorkbenchMessageText(step.message),
                        style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                        color = EnclaveThemeAccessor.colors.error,
                    )
                }
            }
        }
    }
}

private data class WorkbenchRouteEffectsArgs(
    val viewModel: WorkbenchViewModel,
    val reviewEnvironmentName: String?,
    val signedOut: Boolean,
    val access: CacAccessUi,
    val onNavigateBack: () -> Unit,
    val onNavigateToChat: (String) -> Unit,
)

@Composable
private fun WorkbenchRouteEffects(
    workbenchRouteEffectsArgs: WorkbenchRouteEffectsArgs,
) {
    LaunchedEffect(workbenchRouteEffectsArgs.reviewEnvironmentName) {
        workbenchRouteEffectsArgs.reviewEnvironmentName?.takeIf { it.isNotBlank() }?.let(workbenchRouteEffectsArgs.viewModel::openReview)
    }
    LaunchedEffect(workbenchRouteEffectsArgs.signedOut) {
        if (workbenchRouteEffectsArgs.signedOut) workbenchRouteEffectsArgs.onNavigateBack()
    }
    LaunchedEffect(workbenchRouteEffectsArgs.access) {
        if (workbenchRouteEffectsArgs.access == CacAccessUi.Live) workbenchRouteEffectsArgs.viewModel.loadRepositories()
    }
    LaunchedEffect(Unit) {
        workbenchRouteEffectsArgs.viewModel.events.collect { event ->
            when (event) {
                is WorkbenchEvent.NavigateToChat -> workbenchRouteEffectsArgs.onNavigateToChat(event.repoSlug)
            }
        }
    }
}

private fun workbenchBackAction(
    viewModel: WorkbenchViewModel,
    getStep: () -> WorkbenchStepUi,
    onNavigateBack: () -> Unit,
): () -> Unit = {
    if (getStep() is WorkbenchStepUi.Setup) {
        onNavigateBack()
    } else {
        viewModel.onBackToSetup()
    }
}

private fun workbenchRepoPickerActions(
    viewModel: WorkbenchViewModel,
    context: android.content.Context,
): GitHubRepoPickerActions =
    GitHubRepoPickerActions(
        onRepositorySelected = viewModel::onRepositorySelected,
        onRetry = viewModel::loadRepositories,
        onConnect = {
            viewModel.onConnectGitHub { url ->
                openGitHubUrl(context, url) { }
            }
        },
        onOpenInstallations = { openGitHubUrl(context, GITHUB_INSTALLATIONS_URL) },
    )

@Composable
private fun WorkbenchManualFormStep(
    step: WorkbenchStepUi.ManualForm,
    resources: Resources,
    formActions: CacEnvironmentSetupFormActions,
) {
    CacEnvironmentSetupForm(
        state =
            step.form.copy(
                saveErrorMessage = step.message?.let { resources.WorkbenchMessageText(it) },
            ),
        copy = WorkbenchFormCopy(),
        actions = formActions,
    )
}

private data class WorkbenchSetupStepArgs(
    val step: WorkbenchStepUi.Setup,
    val resources: Resources,
    val repoPickerActions: GitHubRepoPickerActions,
    val onSetupWithAgent: () -> Unit,
    val onManualConfigure: () -> Unit,
    val onEnvironmentSelected: (String) -> Unit,
)

@Composable
private fun WorkbenchSetupStep(
    workbenchSetupStepArgs: WorkbenchSetupStepArgs,
) {
    GitHubRepoPicker(
        state = workbenchSetupStepArgs.step.repoPicker,
        selectedRepository = workbenchSetupStepArgs.step.selectedRepository.orEmpty(),
        actions = workbenchSetupStepArgs.repoPickerActions,
        copy = WorkbenchRepoPickerCopy(),
    )
    WorkbenchEnvironmentListSection(
        state = workbenchSetupStepArgs.step.environments,
        onRetry = workbenchSetupStepArgs.repoPickerActions.onRetry,
        onEnvironmentSelected = workbenchSetupStepArgs.onEnvironmentSelected,
    )
    CacWorkbenchActionsCard(
        state = CacWorkbenchActionsUiState(selectedRepository = workbenchSetupStepArgs.step.selectedRepository),
        copy =
            CacWorkbenchActionsCopy(
                title = stringResource(R.string.workbench_actions_title),
                noRepositoryBody = stringResource(R.string.workbench_actions_no_repo),
                repositoryBody = { repo ->
                    workbenchSetupStepArgs.resources.getString(R.string.workbench_actions_repo, repo)
                },
                setupWithAgentAction = stringResource(R.string.workbench_setup_with_agent),
                manualConfigureAction = stringResource(R.string.workbench_manual_configure),
            ),
        actions =
            CacWorkbenchActions(
                onSetupWithAgent = workbenchSetupStepArgs.onSetupWithAgent,
                onManualConfigure = workbenchSetupStepArgs.onManualConfigure,
            ),
    )
}

@Composable
private fun WorkbenchReviewStep(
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
                    review.computeOption?.let { resources.WorkbenchComputeLabel(it) }.orEmpty(),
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
                errorMessage = step.message?.let { resources.WorkbenchMessageText(it) },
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
private fun WorkbenchEnvironmentListSection(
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
                                statusText = resources.WorkbenchStatusText(row.status),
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
private fun WorkbenchEnvironmentRow(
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

/** Resolves a [WorkbenchMessageUi] to its string resource (ENC-814). */
fun Resources.WorkbenchMessageText(message: WorkbenchMessageUi): String =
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
fun Resources.WorkbenchStatusText(status: CacEnvironmentReviewStatusUi): String =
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
fun Resources.WorkbenchComputeLabel(option: CacComputeOptionUi): String =
    getString(
        when (option) {
            CacComputeOptionUi.Small -> R.string.workbench_compute_small
            CacComputeOptionUi.Medium -> R.string.workbench_compute_medium
            CacComputeOptionUi.Large -> R.string.workbench_compute_large
            CacComputeOptionUi.Custom -> R.string.workbench_compute_custom
        },
    )

@Composable
private fun WorkbenchRepoPickerCopy(): GitHubRepoPickerCopy =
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

@Composable
private fun WorkbenchFormCopy(): CacEnvironmentSetupFormCopy {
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
private fun WorkbenchReviewCopy(): CacEnvironmentReviewCopy {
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
