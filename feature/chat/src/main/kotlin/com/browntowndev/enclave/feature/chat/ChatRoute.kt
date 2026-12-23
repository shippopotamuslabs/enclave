package com.browntowndev.enclave.feature.chat

import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.cac.GITHUB_INSTALLATIONS_URL
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerActions
import com.browntowndev.enclave.core.ui.cac.ProviderAuthCard
import com.browntowndev.enclave.core.ui.cac.ProviderAuthCardActions
import com.browntowndev.enclave.core.ui.cac.ProviderAuthCardCopy
import com.browntowndev.enclave.core.ui.cac.openGitHubUrl
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackActions
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.feature.chat.artifactexport.ArtifactExportWizardContent
import com.browntowndev.enclave.feature.chat.stats.ChatStatsBottomSheet
import com.browntowndev.enclave.feature.chat.stats.ResponseStatsBottomSheet
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatRoute(
    onNavigateToHistory: () -> Unit,
    onShowSnackbar: (message: String, actionLabel: String?, onActionClick: (() -> Unit)?) -> Unit,
    onNewChat: () -> Unit,
    onNavigateToStudio: (ids: List<String>, uris: List<String>, types: List<String>, prompts: List<String>) -> Unit,
    onNavigateToSettings: () -> Unit = {},
    onNavigateToWorkbench: () -> Unit = {},
    onNavigateToWorkbenchReview: (String) -> Unit = {},
    onNavigateToWorkingDiff: (String) -> Unit = {},
    onNavigateToPullRequest: (String) -> Unit = {},
    navigationChatId: String? = null,
    onNavigateToImportedChat: (String) -> Unit = {},
    onSharedChatImportCancelled: () -> Unit = {},
    viewModel: ChatViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val shareChooserTitle = stringResource(R.string.chat_share_chooser_title)
    val chatIdFromNavigation = navigationChatId?.let { ChatId(it) } ?: viewModel.initialChatId

    LaunchedEffect(chatIdFromNavigation) {
        chatIdFromNavigation?.let(viewModel::onNavigationChatIdChanged)
    }

    ChatRouteEffects(
        viewModel = viewModel,
        shareChooserTitle = shareChooserTitle,
        onShowSnackbar = onShowSnackbar,
        onNavigateToImportedChat = onNavigateToImportedChat,
    )

    ChatCacDialogsHost(viewModel = viewModel, uiState = uiState)

    ChatProviderAuthHost(viewModel = viewModel, uiState = uiState, context = context)

    ChatPendingDialogsHost(
        viewModel = viewModel,
        uiState = uiState,
        onSharedChatImportCancelled = onSharedChatImportCancelled,
    )

    ChatSheetsHost(
        viewModel = viewModel,
        uiState = uiState,
        sheet = uiState.artifactExportSheet as? ArtifactExportSheetState.Visible,
    )

    ChatScreenRouteContent(
        viewModel = viewModel,
        uiState = uiState,
        context = context,
        nav =
            chatRouteNavCallbacks(
                chatRouteNavCallbacksArgs = ChatRouteNavCallbacksArgs(
                    onNavigateToHistory = onNavigateToHistory,
                    onShowSnackbar = onShowSnackbar,
                    onNewChat = onNewChat,
                    onNavigateToStudio = onNavigateToStudio,
                    onNavigateToSettings = onNavigateToSettings,
                    onNavigateToWorkbench = onNavigateToWorkbench,
                    onNavigateToWorkbenchReview = onNavigateToWorkbenchReview,
                    onNavigateToWorkingDiff = onNavigateToWorkingDiff,
                    onNavigateToPullRequest = onNavigateToPullRequest,
                ),
            ),
    )
}

private data class ChatRouteNavCallbacksArgs(
    val onNavigateToHistory: () -> Unit,
    val onShowSnackbar: (message: String, actionLabel: String?, onActionClick: (() -> Unit)?) -> Unit,
    val onNewChat: () -> Unit,
    val onNavigateToStudio: (ids: List<String>, uris: List<String>, types: List<String>, prompts: List<String>) -> Unit,
    val onNavigateToSettings: () -> Unit,
    val onNavigateToWorkbench: () -> Unit,
    val onNavigateToWorkbenchReview: (String) -> Unit,
    val onNavigateToWorkingDiff: (String) -> Unit,
    val onNavigateToPullRequest: (String) -> Unit,
)

private fun chatRouteNavCallbacks(
    chatRouteNavCallbacksArgs: ChatRouteNavCallbacksArgs,
): ChatRouteNavCallbacks {
    return ChatRouteNavCallbacks(
        onNavigateToHistory = chatRouteNavCallbacksArgs.onNavigateToHistory,
        onShowSnackbar = chatRouteNavCallbacksArgs.onShowSnackbar,
        onNewChat = chatRouteNavCallbacksArgs.onNewChat,
        onNavigateToStudio = chatRouteNavCallbacksArgs.onNavigateToStudio,
        onNavigateToSettings = chatRouteNavCallbacksArgs.onNavigateToSettings,
        onNavigateToWorkbench = chatRouteNavCallbacksArgs.onNavigateToWorkbench,
        onNavigateToWorkbenchReview = chatRouteNavCallbacksArgs.onNavigateToWorkbenchReview,
        onNavigateToWorkingDiff = chatRouteNavCallbacksArgs.onNavigateToWorkingDiff,
        onNavigateToPullRequest = chatRouteNavCallbacksArgs.onNavigateToPullRequest,
    )
}

@Composable
private fun ChatSheetsHost(
    viewModel: ChatViewModel,
    uiState: ChatUiState,
    sheet: ArtifactExportSheetState.Visible?,
) {
    ResponseStatsBottomSheet(
        state = uiState.responseStatsSheet,
        onDismiss = viewModel::dismissResponseStatsSheet,
    )
    ChatStatsBottomSheet(
        state = uiState.chatStatsSheet,
        onDismiss = viewModel::dismissChatStatsSheet,
    )
    ArtifactExportSheetIfVisible(
        artifactExportSheetIfVisibleArgs = ArtifactExportSheetIfVisibleArgs(
            sheet = sheet,
            onDismiss = viewModel::dismissArtifactExportSheet,
            onSelectFormat = viewModel::onArtifactExportSelectFormat,
            onSelectDestination = viewModel::onArtifactExportSelectDestination,
            onBack = viewModel::onArtifactExportWizardBack,
            onNext = viewModel::onArtifactExportWizardNext,
            onConfirmExport = viewModel::onConfirmArtifactExport,
        ),
    )
}

@Composable
private fun ChatProviderAuthHost(
    viewModel: ChatViewModel,
    uiState: ChatUiState,
    context: android.content.Context,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val hasProviderAuthCard = uiState.cacSession.providerAuthCard != null
    ChatProviderAuthResumeEffect(
        lifecycleOwner = lifecycleOwner,
        hasProviderAuthCard = hasProviderAuthCard,
        onResume = viewModel::onProviderAuthResume,
    )
    ProviderAuthDialogIfPresent(
        authCard = uiState.cacSession.providerAuthCard,
        copy = providerAuthCopy(),
        actions = chatProviderAuthActions(viewModel, context),
        onDismissRequest = viewModel::onProviderAuthDismiss,
    )
}

private class ChatRouteNavCallbacks(
    val onNavigateToHistory: () -> Unit,
    val onShowSnackbar: (message: String, actionLabel: String?, onActionClick: (() -> Unit)?) -> Unit,
    val onNewChat: () -> Unit,
    val onNavigateToStudio: (ids: List<String>, uris: List<String>, types: List<String>, prompts: List<String>) -> Unit,
    val onNavigateToSettings: () -> Unit,
    val onNavigateToWorkbench: () -> Unit,
    val onNavigateToWorkbenchReview: (String) -> Unit,
    val onNavigateToWorkingDiff: (String) -> Unit,
    val onNavigateToPullRequest: (String) -> Unit,
)

@Composable
private fun ChatScreenRouteContent(
    viewModel: ChatViewModel,
    uiState: ChatUiState,
    context: android.content.Context,
    nav: ChatRouteNavCallbacks,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        ChatScreen(
            uiState = uiState,
            onNavigateToHistory = nav.onNavigateToHistory,
            onNewChat = {
                viewModel.createNewChat()
                nav.onNewChat()
            },
            onSendMessage = { viewModel.onSendMessage() },
            onStopGenerating = viewModel::stopGeneration, onModeChange = viewModel::onModeChange,
            onOtherClick = viewModel::onOtherClick, onDismissModelOverrideSheet = viewModel::onDismissModelOverrideSheet,
            onModelOverrideSelected = viewModel::onModelOverrideSelected, onInputChange = viewModel::onInputChange,
            onUndoDictationCleanup = viewModel::onUndoDictationCleanup, onEditMessage = viewModel::onEditMessage,
            onPlayAudio = viewModel::onPlayTts, onPauseAudio = viewModel::onPauseTts,
            onImagesSelected = viewModel::onImagesSelected, onRemoveImage = viewModel::removeImage,
            onFileSelected = viewModel::onFileSelected, onClearFile = viewModel::clearSelectedFile,
            onShieldTap = {
                showShieldMessageIfBlocked(uiState.isGlobalInferenceBlocked) { message ->
                    nav.onShowSnackbar(message, null, null)
                }
            },
            onMicClick = viewModel::onMicClick, onStartLiveVoice = viewModel::onStartLiveVoice,
            onEndLiveVoice = viewModel::onEndLiveVoice, onToggleLiveVoiceMute = viewModel::onToggleMute,
            onArtifactCardClick = { id, card -> viewModel.onArtifactCardClick(MessageId(id), card) },
            onNavigateToStudio = nav.onNavigateToStudio,
            onShareClick = { viewModel.onShareClick(MessageId(it)) },
            onShareTurn = viewModel::onShareTurn, onShareFullChat = viewModel::onShareFullChat,
            onDismissShareSheet = viewModel::onDismissShareSheet,
            onStatsClick = { viewModel.onResponseStatsClick(MessageId(it)) },
            onViewChatStatsClick = viewModel::onChatStatsClick, onNavigateToSettings = nav.onNavigateToSettings,
            onNavigateToWorkbench = { viewModel.onCacWorkbenchClick(nav.onNavigateToWorkbench) },
            optionalPackActions =
                InFeatureOptionalPackActions(
                    onDownload = viewModel::onDownloadOptionalPack, onDecline = viewModel::onDeclineOptionalPack,
                    onRepair = viewModel::onRepairOptionalPack, onUnassign = viewModel::onUnassignBrokenOptionalPack,
                ),
            cacSessionActions =
                chatCacSessionActions(
                    chatCacSessionActionsArgs = ChatCacSessionActionsArgs(
                        viewModel = viewModel,
                        context = context,
                        getChatId = { uiState.chatId },
                        onNavigateToWorkingDiff = nav.onNavigateToWorkingDiff,
                        onNavigateToPullRequest = nav.onNavigateToPullRequest,
                        onNavigateToWorkbench = nav.onNavigateToWorkbench,
                        onNavigateToWorkbenchReview = nav.onNavigateToWorkbenchReview,
                    ),
                ),
        )
    }
}

private data class ChatCacSessionActionsArgs(
    val viewModel: ChatViewModel,
    val context: android.content.Context,
    val getChatId: () -> String?,
    val onNavigateToWorkingDiff: (String) -> Unit,
    val onNavigateToPullRequest: (String) -> Unit,
    val onNavigateToWorkbench: () -> Unit,
    val onNavigateToWorkbenchReview: (String) -> Unit,
)

private fun chatCacSessionActions(
    chatCacSessionActionsArgs: ChatCacSessionActionsArgs,
): CacSessionActions {
    return CacSessionActions(
        onRemoteSessionClick = chatCacSessionActionsArgs.viewModel::onCacRemoteSessionClick,
        onSessionStopClick = chatCacSessionActionsArgs.viewModel::onCacSessionStopClick,
        onSessionBannerDismiss = chatCacSessionActionsArgs.viewModel::onCacSessionBannerDismiss,
        onWorkingDiffClick = {
            chatCacSessionActionsArgs.viewModel.onCacWorkingDiffClick(chatCacSessionActionsArgs.getChatId(), chatCacSessionActionsArgs
                .onNavigateToWorkingDiff)
        },
        onPullRequestClick = {
            chatCacSessionActionsArgs.getChatId()?.let(chatCacSessionActionsArgs.onNavigateToPullRequest)
        },
        onChooserEnvironmentSelected = chatCacSessionActionsArgs.viewModel::onCacChooserEnvironmentSelected,
        onChooserSearchQueryChange = chatCacSessionActionsArgs.viewModel::onCacChooserSearchQueryChange,
        onFromGitHubClick = chatCacSessionActionsArgs.viewModel::onCacFromGitHubClick,
        onRepoPickerBack = chatCacSessionActionsArgs.viewModel::onCacRepoPickerBack,
        onRepoPickerContinueClick = chatCacSessionActionsArgs.viewModel::onCacRepoPickerContinueClick,
        onManualEnvironmentClick = {
            chatCacSessionActionsArgs.viewModel.onCacChooserDismiss()
            chatCacSessionActionsArgs.viewModel.onCacWorkbenchClick(chatCacSessionActionsArgs.onNavigateToWorkbench)
        },
        repoPickerActions =
            GitHubRepoPickerActions(
                onRepositorySelected = chatCacSessionActionsArgs.viewModel::onCacChooserRepositorySelected,
                onRetry = chatCacSessionActionsArgs.viewModel::onCacChooserRepoRetry,
                onConnect = {
                    chatCacSessionActionsArgs.viewModel.onCacRepoConnectClick { url ->
                        openGitHubUrl(chatCacSessionActionsArgs.context, url, chatCacSessionActionsArgs
                            .viewModel::onCacRepoBrowserOpenFailed)
                    }
                },
                onOpenInstallations = { openGitHubUrl(chatCacSessionActionsArgs.context, GITHUB_INSTALLATIONS_URL) },
            ),
        onChooserStartClick = chatCacSessionActionsArgs.viewModel::onCacStartSessionClick,
        onChooserDismiss = chatCacSessionActionsArgs.viewModel::onCacChooserDismiss,
        onChooserResume = chatCacSessionActionsArgs.viewModel::onCacChooserResume,
        onChooserRetryEnvironmentsLoad = chatCacSessionActionsArgs.viewModel::onCacChooserRetryEnvironmentsLoad,
        onEnvironmentApprovalClick = { environmentName ->
            chatCacSessionActionsArgs.viewModel.onCacEnvironmentApprovalHandled()
            chatCacSessionActionsArgs.onNavigateToWorkbenchReview(environmentName)
        },
    )
}

@Composable
private fun ChatCacDialogsHost(
    viewModel: ChatViewModel,
    uiState: ChatUiState,
) {
    uiState.cacSession.pendingStartConfirm?.let { confirm ->
        CacStartConfirmDialog(
            confirm = confirm,
            onConfirmed = { viewModel.onCacStartConfirmed() },
            onDismissed = { viewModel.onCacStartDismissed() },
        )
    }
    if (uiState.cacSession.pendingPaywall) {
        CacPaywallDialog(onDismiss = { viewModel.onCacPaywallDismissed() })
    }
}

@Composable
private fun ChatPendingDialogsHost(
    viewModel: ChatViewModel,
    uiState: ChatUiState,
    onSharedChatImportCancelled: () -> Unit,
) {
    uiState.pendingOutboundToolConfirmation?.let { pending ->
        OutboundToolConfirmationDialog(
            pending = pending,
            onApprove = { viewModel.onApproveOutboundToolConfirmation(it) },
            onDeny = { viewModel.onDenyOutboundToolConfirmation(it) },
        )
    }
    (uiState.shareState as? ShareState.PendingImportConfirmation)?.let { pendingImport ->
        SharedChatImportDialog(
            pendingImport = pendingImport,
            onConfirm = { viewModel.onConfirmSharedChatImport() },
            onCancel = {
                viewModel.onCancelSharedChatImport()
                onSharedChatImportCancelled()
            },
        )
    }
}

@Composable
private fun ChatProviderAuthResumeEffect(
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    hasProviderAuthCard: Boolean,
    onResume: () -> Unit,
) {
    DisposableEffect(lifecycleOwner, hasProviderAuthCard) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME && hasProviderAuthCard) {
                    onResume()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

private fun chatProviderAuthActions(
    viewModel: ChatViewModel,
    context: android.content.Context,
): ProviderAuthCardActions =
    ProviderAuthCardActions(
        onConnect = {
            viewModel.onProviderAuthConnectClick { url ->
                openGitHubUrl(context, url, viewModel::onProviderAuthBrowserOpenFailed)
            }
        },
        onRetry = viewModel::onProviderAuthRetry,
        onCancel = viewModel::onProviderAuthCancel,
        onContinue = viewModel::onProviderAuthContinue,
    )

private fun showShieldMessageIfBlocked(
    isBlocked: Boolean,
    onShowMessage: (String) -> Unit,
) {
    if (isBlocked) {
        onShowMessage("Procedural harm blocked – Inference is currently blocked")
    }
}

@Composable
private fun ChatRouteEffects(
    viewModel: ChatViewModel,
    shareChooserTitle: String,
    onShowSnackbar: (message: String, actionLabel: String?, onActionClick: (() -> Unit)?) -> Unit,
    onNavigateToImportedChat: (String) -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    LaunchedEffect(Unit) {
        launch {
            viewModel.shareUiEvents.collect { event ->
                handleShareUiEvent(event, context, shareChooserTitle, onNavigateToImportedChat)
            }
        }
        launch {
            viewModel.artifactExportMessages.collect { message ->
                onShowSnackbar(message, null, null)
            }
        }
        launch {
            viewModel.chatErrorMessages.collect { messageRes ->
                onShowSnackbar(resources.getString(messageRes), null, null)
            }
        }
    }
}

private fun handleShareUiEvent(
    event: ShareUiEvent,
    context: android.content.Context,
    shareChooserTitle: String,
    onNavigateToImportedChat: (String) -> Unit,
) {
    when (event) {
        is ShareUiEvent.OpenShareSheet -> {
            val intent =
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, event.shareUrl)
                }
            context.startActivity(
                Intent.createChooser(intent, shareChooserTitle),
            )
        }
        is ShareUiEvent.ImportedChat -> onNavigateToImportedChat(event.chatId)
    }
}

@Composable
private fun CacStartConfirmDialog(
    confirm: CacSessionStartConfirmUi,
    onConfirmed: () -> Unit,
    onDismissed: () -> Unit,
) {
    EnclaveAlertDialog(
        onDismissRequest = onDismissed,
        title = { Text(text = stringResource(R.string.cac_confirm_title)) },
        text = {
            Text(
                text =
                    if (confirm.project.isNotBlank()) {
                        stringResource(R.string.cac_confirm_body, confirm.environment, confirm.project)
                    } else {
                        stringResource(R.string.cac_confirm_body_no_project, confirm.environment)
                    },
            )
        },
        confirmButton = {
            EnclaveTextButton(
                text = stringResource(R.string.cac_confirm_action),
                onClick = onConfirmed,
            )
        },
        dismissButton = {
            EnclaveTextButton(
                text = stringResource(R.string.cac_confirm_cancel),
                onClick = onDismissed,
            )
        },
    )
}

@Composable
private fun providerAuthCopy(): ProviderAuthCardCopy {
    val resources = LocalResources.current
    return ProviderAuthCardCopy(
        title = stringResource(R.string.provider_auth_github_title),
        waitingBody = stringResource(R.string.provider_auth_github_waiting),
        waitingBrowserBody = stringResource(R.string.provider_auth_github_waiting_browser),
        failedBody = stringResource(R.string.provider_auth_github_failed),
        connectAction = stringResource(R.string.provider_auth_github_connect),
        retryAction = stringResource(R.string.provider_auth_github_retry),
        cancelAction = stringResource(R.string.provider_auth_github_cancel),
        continueAction = stringResource(R.string.provider_auth_github_continue),
        connectedSummary = { login, count ->
            resources.getString(R.string.provider_auth_github_connected, login, count)
        },
    )
}

@Composable
private fun ProviderAuthDialogIfPresent(
    authCard: com.browntowndev.enclave.core.ui.cac.ProviderAuthCardUiState?,
    copy: ProviderAuthCardCopy,
    actions: ProviderAuthCardActions,
    onDismissRequest: () -> Unit,
) {
    if (authCard == null) return
    Dialog(onDismissRequest = onDismissRequest) {
        ProviderAuthCard(
            state = authCard,
            copy = copy,
            actions = actions,
        )
    }
}

@Composable
private fun OutboundToolConfirmationDialog(
    pending: OutboundToolConfirmationUi,
    onApprove: (String) -> Unit,
    onDeny: (String) -> Unit,
) {
    EnclaveAlertDialog(
        onDismissRequest = { onDeny(pending.requestId) },
        title = { Text(text = stringResource(R.string.outbound_tool_confirm_title)) },
        text = {
            Text(
                text = stringResource(R.string.outbound_tool_confirm_body, pending.toolName),
            )
        },
        confirmButton = {
            EnclaveTextButton(
                text = stringResource(R.string.outbound_tool_confirm_allow),
                onClick = { onApprove(pending.requestId) },
            )
        },
        dismissButton = {
            EnclaveTextButton(
                text = stringResource(R.string.outbound_tool_confirm_block),
                onClick = { onDeny(pending.requestId) },
            )
        },
    )
}

@Composable
private fun SharedChatImportDialog(
    pendingImport: ShareState.PendingImportConfirmation,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    EnclaveAlertDialog(
        onDismissRequest = { if (!pendingImport.isImporting) onCancel() },
        title = { Text(text = stringResource(R.string.shared_chat_import_confirm_title)) },
        text = {
            Text(
                text = stringResource(R.string.shared_chat_import_confirm_body, pendingImport.messageCount),
            )
        },
        confirmButton = {
            EnclaveTextButton(
                text = stringResource(R.string.shared_chat_import_confirm_action),
                onClick = onConfirm,
                enabled = !pendingImport.isImporting,
            )
        },
        dismissButton = {
            EnclaveTextButton(
                text = stringResource(R.string.shared_chat_import_cancel_action),
                onClick = onCancel,
                enabled = !pendingImport.isImporting,
            )
        },
    )
}

private data class ArtifactExportSheetIfVisibleArgs(
    val sheet: ArtifactExportSheetState.Visible?,
    val onDismiss: () -> Unit,
    val onSelectFormat: (WizardExportFormat) -> Unit,
    val onSelectDestination: (WizardExportDestination) -> Unit,
    val onBack: () -> Unit,
    val onNext: () -> Unit,
    val onConfirmExport: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArtifactExportSheetIfVisible(
    artifactExportSheetIfVisibleArgs: ArtifactExportSheetIfVisibleArgs,
) {
    if (artifactExportSheetIfVisibleArgs.sheet == null) return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    EnclaveModalBottomSheet(
        onDismissRequest = artifactExportSheetIfVisibleArgs.onDismiss,
        sheetState = sheetState,
    ) {
        ArtifactExportWizardContent(
            state = artifactExportSheetIfVisibleArgs.sheet,
            onDismiss = artifactExportSheetIfVisibleArgs.onDismiss,
            onSelectFormat = artifactExportSheetIfVisibleArgs.onSelectFormat,
            onSelectDestination = artifactExportSheetIfVisibleArgs.onSelectDestination,
            onBack = artifactExportSheetIfVisibleArgs.onBack,
            onNext = artifactExportSheetIfVisibleArgs.onNext,
            onConfirmExport = artifactExportSheetIfVisibleArgs.onConfirmExport,
        )
    }
}
