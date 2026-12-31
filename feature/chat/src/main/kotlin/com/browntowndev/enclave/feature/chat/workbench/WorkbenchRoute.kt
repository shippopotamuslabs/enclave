package com.browntowndev.enclave.feature.chat.workbench

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentSetupForm
import com.browntowndev.enclave.core.ui.cac.CacEnvironmentSetupFormActions
import com.browntowndev.enclave.core.ui.cac.CacWorkbenchActions
import com.browntowndev.enclave.core.ui.cac.CacWorkbenchActionsCard
import com.browntowndev.enclave.core.ui.cac.CacWorkbenchActionsCopy
import com.browntowndev.enclave.core.ui.cac.CacWorkbenchActionsUiState
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPicker
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerActions
import com.browntowndev.enclave.core.ui.cac.openGitHubUrl
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBackScreenHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.chat.CacAccessGate
import com.browntowndev.enclave.feature.chat.CacAccessUi
import com.browntowndev.enclave.feature.chat.R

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
            onSetupWithAgent = viewModel.setupCoordinator::onSetupWithAgent,
            onManualConfigure = viewModel.setupCoordinator::onManualConfigure,
            formActions =
                CacEnvironmentSetupFormActions(
                    onNameChange = viewModel.formCoordinator::onNameChange,
                    onSetupScriptChange = viewModel.formCoordinator::onSetupScriptChange,
                    onComputeOptionSelected = viewModel.formCoordinator::onComputeOptionSelected,
                    onCustomVcpuChange = viewModel.formCoordinator::onCustomVcpuChange,
                    onCustomRamGbChange = viewModel.formCoordinator::onCustomRamGbChange,
                    onSave = viewModel.formCoordinator::onSave,
                ),
            onApprove = viewModel.reviewCoordinator::onApprove,
            onPublish = viewModel.reviewCoordinator::onPublish,
            onSubmitLocalDraft = viewModel.reviewCoordinator::onSubmitLocalDraft,
            onEnvironmentSelected = viewModel.reviewCoordinator::openReview,
        )
    }
}

// ENC-943 (LongParameterList, 10 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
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
                        text = resources.workbenchMessageText(step.message),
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
        workbenchRouteEffectsArgs.reviewEnvironmentName?.takeIf { it.isNotBlank() }
            ?.let(workbenchRouteEffectsArgs.viewModel.reviewCoordinator::openReview)
    }
    LaunchedEffect(workbenchRouteEffectsArgs.signedOut) {
        if (workbenchRouteEffectsArgs.signedOut) workbenchRouteEffectsArgs.onNavigateBack()
    }
    LaunchedEffect(workbenchRouteEffectsArgs.access) {
        if (workbenchRouteEffectsArgs.access == CacAccessUi.Live) {
            workbenchRouteEffectsArgs.viewModel.connectionCoordinator.loadRepositories()
        }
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
        viewModel.setupCoordinator.onBackToSetup()
    }
}

private fun workbenchRepoPickerActions(
    viewModel: WorkbenchViewModel,
    context: android.content.Context,
): GitHubRepoPickerActions =
    GitHubRepoPickerActions(
        onRepositorySelected = viewModel.setupCoordinator::onRepositorySelected,
        onRetry = viewModel.connectionCoordinator::loadRepositories,
        onConnect = {
            viewModel.connectionCoordinator.onConnectGitHub { url ->
                openGitHubUrl(context = context, url = url, onFail = viewModel.connectionCoordinator::onBrowserOpenFailed)
            }
        },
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
                saveErrorMessage = step.message?.let { resources.workbenchMessageText(it) },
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
