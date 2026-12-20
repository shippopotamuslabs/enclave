package com.browntowndev.enclave.presentation.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.feature.chat.workbench.WorkbenchRoute

/** Workbench destination (ENC-814): environment setup + approval review. */
fun NavGraphBuilder.workbenchGraph(
    onNavigateBack: () -> Unit,
    onNavigateToChat: (repoSlug: String) -> Unit,
) {
    composable(
        route = Routes.WORKBENCH_WITH_ARGS,
        arguments =
            listOf(
                navArgument("environmentName") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        enterTransition = { slideInFromEndTransition() },
        exitTransition = { slideOutToStartTransition() },
    ) { backStackEntry ->
        EnclaveGlassHost {
            WorkbenchRoute(
                onNavigateBack = onNavigateBack,
                onNavigateToChat = onNavigateToChat,
                reviewEnvironmentName = backStackEntry.arguments?.getString("environmentName"),
            )
        }
    }
}
