package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerActions
import com.browntowndev.enclave.core.ui.cac.openGitHubUrl

/**
 * CAC session action wiring for the chat route (ENC-1428): binds the
 * ViewModel delegates to the screen holder, including the dock PRs pill
 * (coordinator routes sheet vs detail) and PR-sheet row taps (dismiss,
 * then navigate to the numbered detail).
 */
internal data class ChatCacSessionActionsArgs(
    val viewModel: ChatViewModel,
    val context: android.content.Context,
    val getChatId: () -> String?,
    val onNavigateToWorkingDiff: (String) -> Unit,
    val onNavigateToPullRequest: (chatId: String, prNumber: Int?) -> Unit,
    val onNavigateToWorkbench: () -> Unit,
    val onNavigateToWorkbenchReview: (String) -> Unit,
)

private fun prsClick(args: ChatCacSessionActionsArgs): () -> Unit =
    { args.viewModel.cacSessionActions.onCacPrsClick(args.getChatId(), args.onNavigateToPullRequest) }

private fun prSheetRowClick(args: ChatCacSessionActionsArgs): (Int) -> Unit =
    { number ->
        args.viewModel.cacSessionActions.onCacPrSheetRowClick(
            number,
            args.getChatId(),
            args.onNavigateToPullRequest,
        )
    }

private fun drillDownActions(args: ChatCacSessionActionsArgs): CacChooserDrillDownActions =
    CacChooserDrillDownActions(
        onEnvironmentDrillDown = args.viewModel.cacChooserActions::onCacChooserEnvironmentDrillDown,
        onDrillDownBack = args.viewModel.cacChooserActions::onCacChooserDrillDownBack,
        onModeSelected = args.viewModel.cacChooserActions::onCacChooserModeSelected,
        onBranchSelected = args.viewModel.cacChooserActions::onCacChooserBranchSelected,
        onCheckpointSelected = args.viewModel.cacChooserActions::onCacChooserCheckpointSelected,
        onRetryBranchesLoad = args.viewModel.cacChooserActions::onCacChooserRetryBranchesLoad,
        onRetryCheckpointsLoad = args.viewModel.cacChooserActions::onCacChooserRetryCheckpointsLoad,
        onRetryRestore = args.viewModel.cacChooserActions::onCacChooserRetryRestore,
    )

internal fun chatCacSessionActions(
    chatCacSessionActionsArgs: ChatCacSessionActionsArgs,
): CacSessionActions {
    return CacSessionActions(
        onRemoteSessionClick = chatCacSessionActionsArgs.viewModel.cacChooserActions::onCacRemoteSessionClick,
        onSessionStopClick = chatCacSessionActionsArgs.viewModel.cacSessionActions::onCacSessionStopClick,
        onSessionBannerDismiss = chatCacSessionActionsArgs.viewModel.cacSessionActions::onCacSessionBannerDismiss,
        onChangesClick = chatCacSessionActionsArgs.viewModel.cacSessionActions::onCacChangesClick,
        onChangesSheetDismiss = chatCacSessionActionsArgs.viewModel.cacSessionActions::onCacChangesSheetDismiss,
        onChangesSheetFileClick = {
            chatCacSessionActionsArgs.viewModel.cacSessionActions.onCacChangesSheetFileClick(
                chatCacSessionActionsArgs.getChatId(),
                chatCacSessionActionsArgs.onNavigateToWorkingDiff,
            )
        },
        onPrsClick = prsClick(chatCacSessionActionsArgs),
        onPrSheetRowClick = prSheetRowClick(chatCacSessionActionsArgs),
        onPrSheetDismiss = chatCacSessionActionsArgs.viewModel.cacSessionActions::onCacPrSheetDismiss,
        onPrSheetTabSelected = chatCacSessionActionsArgs.viewModel.cacSessionActions::onCacPrSheetTabSelected,
        onStepsClick = chatCacSessionActionsArgs.viewModel.cacSessionActions::onCacStepsClick,
        onStepsSheetDismiss = chatCacSessionActionsArgs.viewModel.cacSessionActions::onCacStepsSheetDismiss,
        onChooserEnvironmentSelected = chatCacSessionActionsArgs.viewModel.cacChooserActions::onCacChooserEnvironmentSelected,
        onChooserSearchQueryChange = chatCacSessionActionsArgs.viewModel.cacChooserActions::onCacChooserSearchQueryChange,
        onFromGitHubClick = chatCacSessionActionsArgs.viewModel.cacChooserActions::onCacFromGitHubClick,
        onRepoPickerBack = chatCacSessionActionsArgs.viewModel.cacRepoPickerActions::onCacRepoPickerBack,
        onRepoPickerContinueClick = chatCacSessionActionsArgs.viewModel.cacRepoPickerActions::onCacRepoPickerContinueClick,
        onManualEnvironmentClick = {
            chatCacSessionActionsArgs.viewModel.cacChooserActions.onCacChooserDismiss()
            chatCacSessionActionsArgs.viewModel.cacSessionActions.onCacWorkbenchClick(chatCacSessionActionsArgs.onNavigateToWorkbench)
        },
        repoPickerActions =
            GitHubRepoPickerActions(
                onRepositorySelected = chatCacSessionActionsArgs.viewModel.cacRepoPickerActions::onCacChooserRepositorySelected,
                onRetry = chatCacSessionActionsArgs.viewModel.cacRepoPickerActions::onCacChooserRepoRetry,
                onConnect = {
                    chatCacSessionActionsArgs.viewModel.cacRepoPickerActions.onCacRepoConnectClick { url ->
                        openGitHubUrl(chatCacSessionActionsArgs.context, url, chatCacSessionActionsArgs
                            .viewModel.cacRepoPickerActions::onCacRepoBrowserOpenFailed)
                    }
                },
            ),
        onChooserStartClick = chatCacSessionActionsArgs.viewModel.cacSessionActions::onCacStartSessionClick,
        onChooserDismiss = chatCacSessionActionsArgs.viewModel.cacChooserActions::onCacChooserDismiss,
        onChooserResume = chatCacSessionActionsArgs.viewModel.cacChooserActions::onCacChooserResume,
        onChooserRetryEnvironmentsLoad = chatCacSessionActionsArgs.viewModel.cacChooserActions::onCacChooserRetryEnvironmentsLoad,
        onEnvironmentApprovalClick = { environmentName ->
            chatCacSessionActionsArgs.viewModel.cacSessionActions.onCacEnvironmentApprovalHandled()
            chatCacSessionActionsArgs.onNavigateToWorkbenchReview(environmentName)
        },
        drillDownActions = drillDownActions(chatCacSessionActionsArgs),
    )
}
