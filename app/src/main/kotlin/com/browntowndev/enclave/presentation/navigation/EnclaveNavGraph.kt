package com.browntowndev.enclave.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import com.browntowndev.enclave.domain.model.chat.ChatNavArgs
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.feature.download.DownloadPlanRefresher

@Composable
fun EnclaveNavGraph(
    navController: NavHostController,
    onShowSnackbar: (message: String, actionLabel: String?, onActionClick: (() -> Unit)?) -> Unit,
    startDestination: String,
    modelsResult: DownloadModelsResult?,
    errorMessage: String? = null,
    refreshDownloadPlan: DownloadPlanRefresher? = null,
    isSharedChatImportAllowed: Boolean = false,
) {
    val chatActions =
        ChatNavActions(
            onNavigateToHistory = { navController.navigate(Routes.HISTORY) },
            onNewChatFromChat = {
                navController.navigate(Routes.CHAT) {
                    popUpTo(Routes.CHAT_WITH_ID) { inclusive = true }
                }
            },
            onNewChatFromShared = {
                navController.navigate(Routes.CHAT) {
                    popUpTo(Routes.SHARED_CHAT) { inclusive = true }
                }
            },
            onNavigateToStudio = { ids, uris, types, prompts ->
                navController.navigate(Routes.studioWithRehydration(ids, uris, types, prompts))
            },
            onShowSnackbar = onShowSnackbar,
            onNavigateToImportedChat = { chatId ->
                navController.navigate(
                    Routes.CHAT_WITH_ID.replace("{${ChatNavArgs.CHAT_ID}}", chatId.value),
                ) {
                    popUpTo(Routes.SHARED_CHAT) { inclusive = true }
                }
            },
            onNavigateToSettings = { navController.navigate(Routes.SETTINGS_GRAPH) },
            onNavigateToWorkbench = { navController.navigate(Routes.WORKBENCH) },
            onNavigateToWorkbenchReview = { environmentName ->
                navController.navigate(
                    Routes.WORKBENCH_WITH_ARGS.replace(
                        "{environmentName}",
                        android.net.Uri.encode(environmentName),
                    ),
                )
            },
            onNavigateToWorkingDiff = { chatId ->
                navController.navigate(
                    Routes.WORKING_DIFF.replace("{${ChatNavArgs.CHAT_ID}}", android.net.Uri.encode(chatId)),
                )
            },
            onNavigateToPullRequest = { chatId ->
                navController.navigate(
                    Routes.GITHUB_PR.replace("{${ChatNavArgs.CHAT_ID}}", android.net.Uri.encode(chatId)),
                )
            },
        )

    val historyActions =
        HistoryNavActions(
            onNavigateBack = { navController.popBackStack() },
            onNavigateToChat = { id ->
                if (id != null) {
                    navController.navigate(Routes.CHAT_WITH_ID.replace("{${ChatNavArgs.CHAT_ID}}", id)) {
                        openChatFromHistory()
                    }
                } else {
                    navController.navigate(Routes.CHAT)
                }
            },
            onNavigateToStudio = { navController.navigate(Routes.STUDIO) },
            onNavigateToGallery = { navController.navigate(Routes.GALLERY) },
            onNavigateToSettings = { navController.navigate(Routes.SETTINGS_GRAPH) },
        )

    val studioActions =
        StudioNavActions(
            onNavigateToHistory = { navController.navigate(Routes.HISTORY) },
            onNavigateToGallery = { navController.navigate(Routes.GALLERY) },
            onNavigateBack = { navController.popBackStack() },
            onNavigateToStudioDetail = { assetId ->
                navController.navigate(Routes.STUDIO_DETAIL.replace("{assetId}", assetId))
            },
            onNavigateToGalleryDetail = { albumId, assetId ->
                navController.navigate(
                    Routes.GALLERY_DETAIL
                        .replace("{albumId}", albumId)
                        .replace("{assetId}", assetId),
                )
            },
            onSendToStudioFromGallery = { id, mode, prompt ->
                val targetRoute =
                    when (mode) {
                        "edit" -> Routes.studioWithEditAsset(id)
                        "animate" -> Routes.studioDetailWithAnimateAsset(id, autoAnimate = prompt != null, prompt = prompt)
                        "quick_animate" -> Routes.studioDetailWithAnimateAsset(id, autoAnimate = true)
                        else -> Routes.studioWithEditAsset(id)
                    }
                navController.navigate(targetRoute) {
                    popUpTo(Routes.STUDIO) { inclusive = true }
                }
            },
            onShowSnackbar = onShowSnackbar,
            onNavigateToSettings = { navController.navigate(Routes.SETTINGS_GRAPH) },
        )

    NavHost(
        navController = navController,
        startDestination = startDestination,
        predictivePopEnterTransition = { swipeEdge -> predictivePopEnterTransition(swipeEdge) },
        predictivePopExitTransition = { swipeEdge -> predictivePopExitTransition(swipeEdge) },
    ) {
        onboardingNavGraph(
            onOnboardingComplete = {
                val targetRoute =
                    if (modelsResult.requiresDownloadScreen(errorMessage)) {
                        Routes.MODEL_DOWNLOAD
                    } else {
                        Routes.CHAT
                    }
                navController.navigate(targetRoute) {
                    popUpTo(Routes.ONBOARDING) { inclusive = true }
                }
            },
        )
        downloadGraph(
            modelsResultProvider = { modelsResult },
            errorMessage = errorMessage,
            onReady = {
                navController.navigate(Routes.CHAT) {
                    popUpTo(Routes.MODEL_DOWNLOAD) { inclusive = true }
                }
            },
            refreshDownloadPlan = refreshDownloadPlan,
        )
        chatNavGraph(
            actions = chatActions,
            historyActions = historyActions,
            isSharedChatImportAllowed = isSharedChatImportAllowed,
        )
        studioNavGraph(
            navController = navController,
            actions = studioActions,
        )
        workbenchGraph(
            onNavigateBack = { navController.popBackStack() },
            onNavigateToChat = {
                navController.navigate(Routes.CHAT) {
                    popUpTo(Routes.WORKBENCH_WITH_ARGS) { inclusive = true }
                }
            },
        )
        workingDiffGraph(
            onNavigateBack = { navController.popBackStack() },
        )
        gitHubPrGraph(
            onNavigateBack = { navController.popBackStack() },
        )
        settingsNavGraph(navController)
        profileBuilderNavGraph(navController)
    }
}
