// ENC-1428 (TooManyFunctions): one cohesive chat-route surface (route entry, sheets/dialog hosts, CAC action wiring); splitting would scatter one route's sections.
@file:Suppress("TooManyFunctions")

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

// ENC-1437 (LongParameterList, kept): ChatRoute navigation/state hoisting surface wired by the nav graph and previews; a holder would scatter callbacks every caller must unpack.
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
    onNavigateToPullRequest: (chatId: String, prNumber: Int?) -> Unit = { _, _ -> },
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
        chatIdFromNavigation?.let(viewModel.chatGenerationActions::onNavigationChatIdChanged)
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
) {
    ResponseStatsBottomSheet(
        state = uiState.responseStatsSheet,
        onDismiss = viewModel.chatStatsActions::dismissResponseStatsSheet,
    )
    ChatStatsBottomSheet(
        state = uiState.chatStatsSheet,
        onDismiss = viewModel.chatStatsActions::dismissChatStatsSheet,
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
        onResume = viewModel.providerAuthActions::onProviderAuthResume,
    )
    ProviderAuthDialogIfPresent(
        authCard = uiState.cacSession.providerAuthCard,
        copy = providerAuthCopy(),
        actions = chatProviderAuthActions(viewModel, context),
        onDismissRequest = viewModel.providerAuthActions::onProviderAuthDismiss,
    )
}

// ENC-1437 (LongParameterList, kept): already-grouped nav-callback holder; its 9 navigation lambdas are the distinct destinations ChatRoute dispatches.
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
    val onNavigateToPullRequest: (chatId: String, prNumber: Int?) -> Unit,
)

@Composable
private fun ChatScreenRouteContent(
    viewModel: ChatViewModel,
    uiState: ChatUiState,
    context: android.content.Context,
    nav: ChatRouteNavCallbacks,
) {
    ChatScreenContent(viewModel, uiState, context, nav)
}

@Composable
private fun ChatScreenContent(
    viewModel: ChatViewModel,
    uiState: ChatUiState,
    context: android.content.Context,
    nav: ChatRouteNavCallbacks,
) {
    with(viewModel) {
        val assignment = chatModelAssignment
        val optionalPack = chatOptionalPackActions
        Box(modifier = Modifier.fillMaxSize()) {
            ChatScreen(
                uiState = uiState,
                onNavigateToHistory = nav.onNavigateToHistory,
                onNewChat = { chatGenerationActions.createNewChat(); nav.onNewChat() },
                onSendMessage = { chatGenerationActions.onSendMessage() },
                onStopGenerating = chatGenerationActions::stopGeneration, onQueuedSteerClick = chatSteerEditor::beginSteerEdit,
                onSteerEditTextChange = chatSteerEditor::onSteerEditTextChange, onSaveSteerEdit = chatSteerEditor::saveSteerEdit,
                onCancelSteerEdit = chatSteerEditor::cancelSteerEdit, onRemoveSteerFromQueue = chatSteerEditor::removeSteerFromQueue,
                onModeChange = chatInputActions::onModeChange,
                onOtherClick = assignment::onOtherClick, onDismissModelOverrideSheet = assignment::onDismissModelOverrideSheet,
                onModelOverrideSelected = assignment::onModelOverrideSelected, onInputChange = chatInputActions::onInputChange,
                onCouncilSeatClick = assignment::onCouncilSeatClick, onDismissCouncilSeatPicker = assignment::onDismissCouncilSeatPicker,
                onCouncilSeatSelected = assignment::onCouncilSeatSelected,
                onConfirmSeatDefault = assignment::onConfirmSeatDefault, onDismissSeatDefault = assignment::onDismissSeatDefault,
                onConfirmSwapDefault = assignment::onConfirmSwapDefault,
                onDismissSwapDefault = assignment::onDismissSwapDefault,
                onUndoDictationCleanup = chatInputActions::onUndoDictationCleanup, onEditMessage = chatInputActions::onEditMessage,
                onPlayAudio = chatVoiceActions::onPlayTts, onPauseAudio = chatVoiceActions::onPauseTts,
                onImagesSelected = chatInputActions::onImagesSelected, onRemoveImage = chatInputActions::removeImage,
                onFileSelected = chatInputActions::onFileSelected, onClearFile = chatInputActions::clearSelectedFile,
                onShieldTap = shieldTapHandler(uiState.isGlobalInferenceBlocked, nav.onShowSnackbar),
                onMicClick = chatVoiceActions::onMicClick, onStartLiveVoice = chatVoiceActions::onStartLiveVoice,
                onEndLiveVoice = chatVoiceActions::onEndLiveVoice, onToggleLiveVoiceMute = chatVoiceActions::onToggleMute,
                onArtifactCardClick = artifactCardClickHandler(nav = nav),
                onNavigateToStudio = nav.onNavigateToStudio,
                onShareClick = { chatShareActions.onShareClick(MessageId(it)) },
                onShareTurn = chatShareActions::onShareTurn, onShareFullChat = chatShareActions::onShareFullChat,
                onDismissShareSheet = chatShareActions::onDismissShareSheet,
                onStatsClick = { chatStatsActions.onResponseStatsClick(MessageId(it)) },
                onViewChatStatsClick = chatStatsActions::onChatStatsClick, onNavigateToSettings = nav.onNavigateToSettings,
                onTurnErrorAction = { noticeId, action -> handleTurnErrorAction(viewModel, nav, noticeId, action) },
                onTurnErrorDismiss = chatNoticeActions::dismissChatNoticeCard,
                onNavigateToWorkbench = { cacSessionActions.onCacWorkbenchClick(nav.onNavigateToWorkbench) },
                optionalPackActions = InFeatureOptionalPackActions(
                        onDownload = optionalPack::onDownloadOptionalPack, onDecline = optionalPack::onDeclineOptionalPack,
                        onRepair = optionalPack::onRepairOptionalPack, onUnassign = optionalPack::onUnassignBrokenOptionalPack,
                    ),
                cacSessionActions = chatCacSessionActions(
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
}

private fun shieldTapHandler(
    isGlobalInferenceBlocked: Boolean,
    onShowSnackbar: (message: String, actionLabel: String?, onActionClick: (() -> Unit)?) -> Unit,
): () -> Unit = {
    showShieldMessageIfBlocked(isGlobalInferenceBlocked) { message ->
        onShowSnackbar(message, null, null)
    }
}

// ENC-1089: a Library-linked card deep-links to its Library item.
private fun artifactCardClickHandler(
    nav: ChatRouteNavCallbacks,
): (String, ArtifactCardUiModel) -> Unit =
    { _, card ->
        card.libraryItemId?.let { nav.onNavigateToLibraryItem(it) }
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
            viewModel.chatNoticeActions.dismissChatNotice(noticeId)
            nav.onNavigateToSettings()
        }
        ChatTurnErrorAction.PICK_ANOTHER_MODEL -> {
            viewModel.chatNoticeActions.dismissChatNotice(noticeId)
            viewModel.chatModelAssignment.onOtherClick()
        }
        ChatTurnErrorAction.RETRY -> viewModel.chatNoticeActions.retryChatNotice(noticeId)
    }
}

private data class ChatCacSessionActionsArgs(
    val viewModel: ChatViewModel,
    val context: android.content.Context,
    val getChatId: () -> String?,
    val onNavigateToWorkingDiff: (String) -> Unit,
    val onNavigateToPullRequest: (chatId: String, prNumber: Int?) -> Unit,
    val onNavigateToWorkbench: () -> Unit,
    val onNavigateToWorkbenchReview: (String) -> Unit,
)

/** Dock pill (null) routes via the coordinator; a sheet row (number) dismisses then navigates (ENC-1428). */
private fun pullRequestClickHandler(
    args: ChatCacSessionActionsArgs,
): (Int?) -> Unit = { number ->
    if (number == null) {
        args.viewModel.cacSessionActions.onCacPrsClick(args.getChatId(), args.onNavigateToPullRequest)
    } else {
        args.viewModel.cacSessionActions.onCacPrSheetRowClick(number, args.getChatId(), args.onNavigateToPullRequest)
    }
}

private fun chatCacSessionActions(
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
        onPullRequestClick = pullRequestClickHandler(chatCacSessionActionsArgs),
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
            onConfirmed = { viewModel.cacSessionActions.onCacStartConfirmed() },
            onDismissed = { viewModel.cacSessionActions.onCacStartDismissed() },
        )
    }
    if (uiState.cacSession.pendingPaywall) {
        CacPaywallDialog(onDismiss = { viewModel.cacSessionActions.onCacPaywallDismissed() })
    }
}
