package com.browntowndev.enclave.presentation.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.domain.model.chat.ChatNavArgs
import com.browntowndev.enclave.feature.chat.githubpr.GitHubPrViewerRoute

/** In-app pull-request viewer destination (ENC-1069); the switcher returns to the chat PR sheet (ENC-1428). */
fun NavGraphBuilder.gitHubPrGraph(navController: NavController) {
    composable(
        route = Routes.GITHUB_PR,
        arguments =
            listOf(
                navArgument(ChatNavArgs.CHAT_ID) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument(ChatNavArgs.PR_NUMBER) {
                    type = NavType.IntType
                    nullable = true
                    defaultValue = null
                },
            ),
        enterTransition = { slideInFromEndTransition() },
        exitTransition = { slideOutToStartTransition() },
    ) { backStackEntry ->
        EnclaveGlassHost {
            GitHubPrViewerRoute(
                chatId = backStackEntry.arguments?.getString(ChatNavArgs.CHAT_ID),
                prNumber =
                    backStackEntry.arguments
                        ?.getInt(ChatNavArgs.PR_NUMBER)
                        ?.takeIf { number -> number > 0 },
                onNavigateBack = { navController.popBackStack() },
                onOpenPrSwitcher = {
                    // Minimal saved-state result (ENC-1428): flag the chat
                    // entry, then pop; the chat destination observes the
                    // flag, clears it, and opens the PR sheet.
                    navController.previousBackStackEntry
                        ?.savedStateHandle
                        ?.set(Routes.OPEN_PR_SHEET_RESULT, true)
                    navController.popBackStack()
                },
            )
        }
    }
}
