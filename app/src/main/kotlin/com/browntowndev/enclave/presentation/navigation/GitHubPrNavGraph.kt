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
                    // IntType does not allow nullable values; 0 means absent
                    // (the reader maps values <= 0 to a null PR number).
                    defaultValue = 0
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
                    // Minimal saved-state result (ENC-1428): pop this
                    // destination by route so a repeat tap during the exit
                    // transition is a no-op, then flag the chat entry; the
                    // chat destination observes the flag, clears it, and
                    // opens the PR sheet.
                    if (navController.popBackStack(Routes.GITHUB_PR, false)) {
                        navController.previousBackStackEntry
                            ?.savedStateHandle
                            ?.set(Routes.OPEN_PR_SHEET_RESULT, true)
                    }
                },
            )
        }
    }
}
