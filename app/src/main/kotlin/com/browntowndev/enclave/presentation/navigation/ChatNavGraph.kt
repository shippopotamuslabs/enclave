package com.browntowndev.enclave.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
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
        HostedChatRoute(
            hostedChatRouteArgs = HostedChatRouteArgs(
                actions = actions,
                onNewChat = actions.onNewChatFromChat,
                navigationChatId = navigationChatId?.value,
            ),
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
                onNavigateBack = historyActions.onNavigateBack,
                onNavigateToChat = historyActions.onNavigateToChat,
                onNavigateToStudio = historyActions.onNavigateToStudio,
                onNavigateToGallery = historyActions.onNavigateToGallery,
                onNavigateToSettings = historyActions.onNavigateToSettings,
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
                navArgument("key") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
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
            decryptionKey = backStackEntry.arguments?.getString("key"),
            actions = actions,
            isImportAllowed = isSharedChatImportAllowed,
        )
    }
}

@Composable
private fun SharedChatRoute(
    shareId: String?,
    decryptionKey: String?,
    actions: ChatNavActions,
    isImportAllowed: Boolean = false,
) {
    val chatViewModel = hiltViewModel<ChatViewModel>()

    LaunchedEffect(shareId, decryptionKey, isImportAllowed) {
        if (shareId != null && isImportAllowed) {
            chatViewModel.onLoadSharedChat(shareId, decryptionKey)
        }
    }

    HostedChatRoute(
        hostedChatRouteArgs = HostedChatRouteArgs(
            actions = actions,
            onNewChat = actions.onNewChatFromShared,
            onNavigateToImportedChat = { chatIdValue -> actions.onNavigateToImportedChat(ChatId(chatIdValue)) },
            onSharedChatImportCancelled = actions.onNewChatFromShared,
        ),
        viewModel = chatViewModel,
    )
}

private data class HostedChatRouteArgs(
    val actions: ChatNavActions,
    val onNewChat: () -> Unit,
    val navigationChatId: String? = null,
    val onNavigateToImportedChat: (String) -> Unit = {},
    val onSharedChatImportCancelled: () -> Unit = {},
)

// Glass host for the chat route (ENC-423, ENC-421 Studio precedent):
// one shared HazeState for the glazed top bar and glass input dock;
// the Neo family ignores it (glass disabled in spec).
@Composable
private fun HostedChatRoute(
    hostedChatRouteArgs: HostedChatRouteArgs,
    viewModel: ChatViewModel = hiltViewModel(),
) {
    EnclaveGlassHost {
        ChatRoute(
            onNavigateToHistory = hostedChatRouteArgs.actions.onNavigateToHistory,
            onNewChat = hostedChatRouteArgs.onNewChat,
            onNavigateToStudio = hostedChatRouteArgs.actions.onNavigateToStudio,
            onNavigateToSettings = hostedChatRouteArgs.actions.onNavigateToSettings,
            onNavigateToWorkbench = hostedChatRouteArgs.actions.onNavigateToWorkbench,
            onNavigateToWorkbenchReview = hostedChatRouteArgs.actions.onNavigateToWorkbenchReview,
            onNavigateToWorkingDiff = hostedChatRouteArgs.actions.onNavigateToWorkingDiff,
            onNavigateToPullRequest = hostedChatRouteArgs.actions.onNavigateToPullRequest,
            onShowSnackbar = hostedChatRouteArgs.actions.onShowSnackbar,
            navigationChatId = hostedChatRouteArgs.navigationChatId,
            onNavigateToImportedChat = hostedChatRouteArgs.onNavigateToImportedChat,
            onSharedChatImportCancelled = hostedChatRouteArgs.onSharedChatImportCancelled,
            viewModel = viewModel,
        )
    }
}
