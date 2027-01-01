package com.browntowndev.enclave.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatNavArgs
import com.browntowndev.enclave.feature.chat.ChatRoute
import com.browntowndev.enclave.feature.chat.ChatViewModel
import com.browntowndev.enclave.feature.history.HistoryRoute
import com.browntowndev.enclave.feature.history.HistoryRouteNavCallbacks

fun NavGraphBuilder.chatNavGraph(
    actions: ChatNavActions,
    historyActions: HistoryNavActions,
    isSharedChatImportAllowed: Boolean = false,
) {
    chatDestination(actions)
    historyDestination(historyActions)
    sharedChatDestination(actions = actions, isSharedChatImportAllowed = isSharedChatImportAllowed)
}

private fun NavGraphBuilder.chatDestination(actions: ChatNavActions) {
    composable(
        route = Routes.CHAT_WITH_ID,
        arguments =
            listOf(
                navArgument(ChatNavArgs.CHAT_ID) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        deepLinks =
            listOf(
                navDeepLink {
                    uriPattern = Routes.CHAT_DEEP_LINK_PATTERN
                },
            ),
        enterTransition = { hierarchicalEnterTransition() },
        exitTransition = { hierarchicalExitTransition() },
        popEnterTransition = { hierarchicalPopEnterTransition() },
        popExitTransition = { hierarchicalPopExitTransition() },
    ) { backStackEntry ->
        val navigationChatId =
            backStackEntry.arguments
                ?.getString(ChatNavArgs.CHAT_ID)
                ?.let { chatIdValue -> ChatId(chatIdValue) }
        val chatViewModel = hiltViewModel<ChatViewModel>()
        OpenPrSheetResultEffect(
            savedStateHandle = backStackEntry.savedStateHandle,
            onOpenPrSheet = { chatViewModel.onPrSheetOpenRequested() },
        )
        HostedChatRoute(
            actions = actions,
            onNewChat = actions.onNewChatFromChat,
            state = HostedChatRouteState(navigationChatId = navigationChatId?.value),
            viewModel = chatViewModel,
        )
    }
}

private fun NavGraphBuilder.historyDestination(historyActions: HistoryNavActions) {
    composable(
        route = Routes.HISTORY,
        enterTransition = { hierarchicalEnterTransition() },
        exitTransition = { hierarchicalExitTransition() },
        popEnterTransition = { hierarchicalPopEnterTransition() },
        popExitTransition = { hierarchicalPopExitTransition() },
    ) {
        // Glass host for the history route (ENC-425, ENC-423 precedent): one
        // shared HazeState for the glazed top bar (search field included);
        // the Neo family ignores it (glass disabled in spec).
        EnclaveGlassHost {
            HistoryRoute(
                callbacks =
                    HistoryRouteNavCallbacks(
                        onNavigateBack = historyActions.onNavigateBack,
                        onNavigateToChat = historyActions.onNavigateToChat,
                        onNavigateToStudio = historyActions.onNavigateToStudio,
                        onNavigateToLibrary = historyActions.onNavigateToLibrary,
                        onNavigateToSettings = historyActions.onNavigateToSettings,
                        onNavigateToDocumentItem = historyActions.onNavigateToDocumentItem,
                    ),
            )
        }
    }
}

private fun NavGraphBuilder.sharedChatDestination(
    actions: ChatNavActions,
    isSharedChatImportAllowed: Boolean,
) {
    composable(
        route = Routes.SHARED_CHAT,
        arguments =
            listOf(
                navArgument("shareId") { type = NavType.StringType },
            ),
        deepLinks =
            listOf(
                navDeepLink {
                    uriPattern = Routes.SHARED_CHAT_DEEP_LINK_PATTERN
                },
            ),
    ) { backStackEntry ->
        SharedChatRoute(
            shareId = backStackEntry.arguments?.getString("shareId"),
            actions = actions,
            isImportAllowed = isSharedChatImportAllowed,
        )
    }
}

/**
 * PR-detail switcher return (ENC-1428): the detail sets
 * [Routes.OPEN_PR_SHEET_RESULT] on this entry and pops; observe, clear,
 * and open the sheet on the chat ViewModel.
 */
@Composable
private fun OpenPrSheetResultEffect(
    savedStateHandle: SavedStateHandle,
    onOpenPrSheet: () -> Unit,
) {
    val openPrSheet by savedStateHandle
        .getStateFlow<Boolean?>(Routes.OPEN_PR_SHEET_RESULT, null)
        .collectAsStateWithLifecycle()
    LaunchedEffect(openPrSheet) {
        if (openPrSheet == true) {
            savedStateHandle[Routes.OPEN_PR_SHEET_RESULT] = null
            onOpenPrSheet()
        }
    }
}

@Composable
private fun SharedChatRoute(
    shareId: String?,
    actions: ChatNavActions,
    isImportAllowed: Boolean = false,
) {
    val chatViewModel = hiltViewModel<ChatViewModel>()

    LaunchedEffect(shareId, isImportAllowed) {
        if (shareId != null && isImportAllowed) {
            chatViewModel.onLoadSharedChat(shareId)
        }
    }

    HostedChatRoute(
        actions = actions,
        onNewChat = actions.onNewChatFromShared,
        state =
            HostedChatRouteState(
                onNavigateToImportedChat = { chatIdValue -> actions.onNavigateToImportedChat(ChatId(chatIdValue)) },
                onSharedChatImportCancelled = actions.onNewChatFromShared,
            ),
        viewModel = chatViewModel,
    )
}

/** Per-destination chat state for [HostedChatRoute], grouped from the nav destinations (ENC-1436). */
private class HostedChatRouteState(
    val navigationChatId: String? = null,
    val onNavigateToImportedChat: (String) -> Unit = {},
    val onSharedChatImportCancelled: () -> Unit = {},
)

// Glass host for the chat route (ENC-423, ENC-421 Studio precedent):
// one shared HazeState for the glazed top bar and glass input dock;
// the Neo family ignores it (glass disabled in spec).
@Composable
private fun HostedChatRoute(
    actions: ChatNavActions,
    onNewChat: () -> Unit,
    state: HostedChatRouteState = HostedChatRouteState(),
    viewModel: ChatViewModel = hiltViewModel(),
) {
    EnclaveGlassHost {
        ChatRoute(
            onNavigateToHistory = actions.onNavigateToHistory,
            onNewChat = onNewChat,
            onNavigateToStudio = actions.onNavigateToStudio,
            onNavigateToLibraryItem = actions.onNavigateToLibraryItem,
            onNavigateToSettings = actions.onNavigateToSettings,
            onNavigateToWorkbench = actions.onNavigateToWorkbench,
            onNavigateToWorkbenchReview = actions.onNavigateToWorkbenchReview,
            onNavigateToWorkingDiff = actions.onNavigateToWorkingDiff,
            onNavigateToPullRequest = actions.onNavigateToPullRequest,
            onShowSnackbar = actions.onShowSnackbar,
            navigationChatId = state.navigationChatId,
            onNavigateToImportedChat = state.onNavigateToImportedChat,
            onSharedChatImportCancelled = state.onSharedChatImportCancelled,
            viewModel = viewModel,
        )
    }
}
