package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
internal class ChatRouteNavCallbacks(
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
        val routeActions = rememberChatRouteActions(viewModel, uiState, context, nav)
        Box(modifier = Modifier.fillMaxSize()) {
            ChatScreen(
                uiState = uiState,
                callbacks = routeActions.callbacks,
                sessionActions =
                    ChatScreenSessionActions(
                        cacSessionActions = routeActions.cacSessionActions,
                        optionalPackActions = routeActions.optionalPackActions,
                    ),
            )
        }
    }
}

private data class ChatRouteActions(
    val optionalPackActions: InFeatureOptionalPackActions,
    val cacSessionActions: CacSessionActions,
    val callbacks: ChatCallbackHolders,
)

@Composable
private fun rememberChatRouteActions(
    viewModel: ChatViewModel,
    uiState: ChatUiState,
    context: android.content.Context,
    nav: ChatRouteNavCallbacks,
): ChatRouteActions {
    val optionalPack = viewModel.chatOptionalPackActions
    val optionalPackActions =
        remember(optionalPack) {
            InFeatureOptionalPackActions(
                onDownload = optionalPack::onDownloadOptionalPack, onDecline = optionalPack::onDeclineOptionalPack,
                onRepair = optionalPack::onRepairOptionalPack, onUnassign = optionalPack::onUnassignBrokenOptionalPack,
            )
        }
    val cacSessionActions =
        remember(
            viewModel, context, uiState.chatId,
            nav.onNavigateToWorkingDiff, nav.onNavigateToPullRequest, nav.onNavigateToWorkbench,
            nav.onNavigateToWorkbenchReview,
        ) {
            chatCacSessionActions(
                chatCacSessionActionsArgs =
                    ChatCacSessionActionsArgs(
                        viewModel = viewModel,
                        context = context,
                        getChatId = { uiState.chatId },
                        onNavigateToWorkingDiff = nav.onNavigateToWorkingDiff,
                        onNavigateToPullRequest = nav.onNavigateToPullRequest,
                        onNavigateToWorkbench = nav.onNavigateToWorkbench,
                        onNavigateToWorkbenchReview = nav.onNavigateToWorkbenchReview,
                    ),
            )
        }
    val shieldTap =
        remember(uiState.isGlobalInferenceBlocked, nav.onShowSnackbar) {
            shieldTapHandler(uiState.isGlobalInferenceBlocked, nav.onShowSnackbar)
        }
    val artifactCardClick =
        remember(nav.onNavigateToLibraryItem) { artifactCardClickHandler(nav.onNavigateToLibraryItem) }
    // Callback holders are built once here at the route boundary, keyed on
    // the stable delegates and the nav lambdas they capture; ChatScreen
    // receives the holders as-is.
    val assignment = viewModel.chatModelAssignment
    val holders =
        remember(
            viewModel, cacSessionActions, optionalPackActions, shieldTap, artifactCardClick,
            nav.onNewChat, nav.onNavigateToStudio, nav.onNavigateToSettings,
            nav.onNavigateToWorkbench, nav.onNavigateToHistory,
        ) {
            ChatCallbackHolders(
                messageCallbacks = chatMessageCallbacks(viewModel, nav, assignment, artifactCardClick),
                topBarCallbacks = chatTopBarCallbacks(viewModel, nav, assignment, cacSessionActions),
                dockCallbacks = chatDockCallbacks(viewModel, shieldTap),
                overlayCallbacks = chatOverlayCallbacks(viewModel, assignment),
            )
        }
    return ChatRouteActions(
        optionalPackActions,
        cacSessionActions,
        holders,
    )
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
    onNavigateToLibraryItem: (String) -> Unit,
): (String, ArtifactCardUiModel) -> Unit =
    { _, card ->
        card.libraryItemId?.let { onNavigateToLibraryItem(it) }
    }

internal fun handleTurnErrorAction(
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
