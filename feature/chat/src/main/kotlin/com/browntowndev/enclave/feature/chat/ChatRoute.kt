package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerActions
import com.browntowndev.enclave.core.ui.cac.openGitHubUrl
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackActions
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.feature.chat.mapping.ChatTurnErrorAction
import com.browntowndev.enclave.feature.chat.stats.ChatStatsBottomSheet
import com.browntowndev.enclave.feature.chat.stats.ResponseStatsBottomSheet

// ENC-943 (LongParameterList, 13 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatRoute(
    onNavigateToHistory: () -> Unit,
    onShowSnackbar: (message: String, actionLabel: String?, onActionClick: (() -> Unit)?) -> Unit,
    onNewChat: () -> Unit,
    onNavigateToStudio: (ids: List<String>, uris: List<String>, types: List<String>, prompts: List<String>) -> Unit,
    onNavigateToLibraryItem: (String) -> Unit = {},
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
            ChatRouteNavCallbacks(
                onNavigateToHistory = onNavigateToHistory,
                onShowSnackbar = onShowSnackbar,
                onNewChat = onNewChat,
                onNavigateToStudio = onNavigateToStudio,
                onNavigateToLibraryItem = onNavigateToLibraryItem,
                onNavigateToSettings = onNavigateToSettings,
                onNavigateToWorkbench = onNavigateToWorkbench,
                onNavigateToWorkbenchReview = onNavigateToWorkbenchReview,
                onNavigateToWorkingDiff = onNavigateToWorkingDiff,
                onNavigateToPullRequest = onNavigateToPullRequest,
            ),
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

// ENC-943 (LongParameterList, 9 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
private class ChatRouteNavCallbacks(
    val onNavigateToHistory: () -> Unit,
    val onShowSnackbar: (message: String, actionLabel: String?, onActionClick: (() -> Unit)?) -> Unit,
    val onNewChat: () -> Unit,
    val onNavigateToStudio: (ids: List<String>, uris: List<String>, types: List<String>, prompts: List<String>) -> Unit,
    val onNavigateToLibraryItem: (String) -> Unit,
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
            onStopGenerating = viewModel::stopGeneration, onQueuedSteerClick = viewModel::beginSteerEdit,
            onSteerEditTextChange = viewModel::onSteerEditTextChange, onSaveSteerEdit = viewModel::saveSteerEdit,
            onCancelSteerEdit = viewModel::cancelSteerEdit, onRemoveSteerFromQueue = viewModel::removeSteerFromQueue,
            onModeChange = viewModel::onModeChange,
            onOtherClick = viewModel::onOtherClick, onDismissModelOverrideSheet = viewModel::onDismissModelOverrideSheet,
            onModelOverrideSelected = viewModel::onModelOverrideSelected, onInputChange = viewModel::onInputChange,
            onCouncilSeatClick = viewModel::onCouncilSeatClick, onDismissCouncilSeatPicker = viewModel::onDismissCouncilSeatPicker,
            onCouncilSeatSelected = viewModel::onCouncilSeatSelected,
            onConfirmSeatDefault = viewModel::onConfirmSeatDefault, onDismissSeatDefault = viewModel::onDismissSeatDefault,
            onConfirmSwapDefault = viewModel::onConfirmSwapDefault,
            onDismissSwapDefault = viewModel::onDismissSwapDefault,
            onUndoDictationCleanup = viewModel::onUndoDictationCleanup, onEditMessage = viewModel::onEditMessage,
            onPlayAudio = viewModel::onPlayTts, onPauseAudio = viewModel::onPauseTts,
            onImagesSelected = viewModel::onImagesSelected, onRemoveImage = viewModel::removeImage,
            onFileSelected = viewModel::onFileSelected, onClearFile = viewModel::clearSelectedFile,
            onShieldTap = shieldTapHandler(uiState.isGlobalInferenceBlocked, nav.onShowSnackbar),
            onMicClick = viewModel::onMicClick, onStartLiveVoice = viewModel::onStartLiveVoice,
            onEndLiveVoice = viewModel::onEndLiveVoice, onToggleLiveVoiceMute = viewModel::onToggleMute,
            onArtifactCardClick = artifactCardClickHandler(nav = nav, viewModel = viewModel),
            onNavigateToStudio = nav.onNavigateToStudio,
            onShareClick = { viewModel.onShareClick(MessageId(it)) },
            onShareTurn = viewModel::onShareTurn, onShareFullChat = viewModel::onShareFullChat,
            onDismissShareSheet = viewModel::onDismissShareSheet, onStatsClick = { viewModel.onResponseStatsClick(MessageId(it)) },
            onViewChatStatsClick = viewModel::onChatStatsClick, onNavigateToSettings = nav.onNavigateToSettings,
            onTurnErrorAction = { noticeId, action -> handleTurnErrorAction(viewModel, nav, noticeId, action) },
            onTurnErrorDismiss = viewModel::dismissChatNoticeCard,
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

private fun shieldTapHandler(
    isGlobalInferenceBlocked: Boolean,
    onShowSnackbar: (message: String, actionLabel: String?, onActionClick: (() -> Unit)?) -> Unit,
): () -> Unit = {
    showShieldMessageIfBlocked(isGlobalInferenceBlocked) { message ->
        onShowSnackbar(message, null, null)
    }
}

// ENC-1089: a Library-linked card deep-links to its Library item; unlinked
// artifacts keep the export wizard flow.
private fun artifactCardClickHandler(
    nav: ChatRouteNavCallbacks,
    viewModel: ChatViewModel,
): (String, ArtifactCardUiModel) -> Unit =
    { id, card ->
        val libraryItemId = card.libraryItemId
        if (libraryItemId != null) {
            nav.onNavigateToLibraryItem(libraryItemId)
        } else {
            viewModel.onArtifactCardClick(MessageId(id), card)
        }
    }

private fun handleTurnErrorAction(
    viewModel: ChatViewModel,
    nav: ChatRouteNavCallbacks,
    noticeId: Long,
    action: ChatTurnErrorAction,
) {
    when (action) {
        ChatTurnErrorAction.OPEN_SETTINGS,
        ChatTurnErrorAction.UPGRADE,
        -> {
            viewModel.dismissChatNotice(noticeId)
            nav.onNavigateToSettings()
        }
        ChatTurnErrorAction.PICK_ANOTHER_MODEL -> {
            viewModel.dismissChatNotice(noticeId)
            viewModel.onOtherClick()
        }
        ChatTurnErrorAction.RETRY -> viewModel.retryChatNotice(noticeId)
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
