package com.browntowndev.enclave.presentation.navigation

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.domain.model.chat.ChatNavArgs
import com.browntowndev.enclave.feature.chat.workingdiff.CacWorkingDiffRoute

/** Pre-PR working-diff destination (ENC-1070). */
fun NavGraphBuilder.workingDiffGraph(onNavigateBack: () -> Unit) {
    composable(
        route = Routes.WORKING_DIFF,
        arguments =
            listOf(
                navArgument(ChatNavArgs.CHAT_ID) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        enterTransition = { slideInFromEndTransition() },
        exitTransition = { slideOutToStartTransition() },
    ) { backStackEntry ->
        EnclaveGlassHost {
            CacWorkingDiffRoute(
                chatId = backStackEntry.arguments?.getString(ChatNavArgs.CHAT_ID),
                onNavigateBack = onNavigateBack,
            )
        }
    }
}
