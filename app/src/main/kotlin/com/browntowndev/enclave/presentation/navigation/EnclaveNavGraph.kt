package com.browntowndev.enclave.presentation.navigation

import android.annotation.SuppressLint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import com.browntowndev.enclave.domain.model.chat.ChatNavArgs
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.feature.download.DownloadPlanRefresher

@Composable
fun EnclaveNavGraph(
    navController: NavHostController,
    onShowSnackbar: (message: String, actionLabel: String?, onActionClick: (() -> Unit)?) -> Unit,
    args: EnclaveNavGraphArgs,
) {
    // rememberUpdatedState so the once-built NavHost graph reads the current
    // flag at navigate time instead of the onboarding-time capture (ENC-588).
    val hasProvidedDefaultState = rememberUpdatedState(args.hasProvidedDefault)
    val chatActions = chatNavActions(navController = navController, onShowSnackbar = onShowSnackbar)
    val historyActions = historyNavActions(navController)
    val studioActions = studioNavActions(navController = navController, onShowSnackbar = onShowSnackbar)

    NavHost(
        navController = navController,
        startDestination = args.startDestination,
        predictivePopEnterTransition = { swipeEdge -> predictivePopEnterTransition(swipeEdge) },
        predictivePopExitTransition = { swipeEdge -> predictivePopExitTransition(swipeEdge) },
    ) {
        enclaveNavHostGraph(
            navController = navController,
            chatActions = chatActions,
            historyActions = historyActions,
            studioActions = studioActions,
            args =
                EnclaveNavHostArgs(
                    modelsResult = args.modelsResult,
                    errorMessage = args.errorMessage,
                    hasProvidedDefaultProvider = { hasProvidedDefaultState.value },
                    refreshDownloadPlan = args.refreshDownloadPlan,
                    isSharedChatImportAllowed = args.isSharedChatImportAllowed,
                ),
        )
    }
}

/** Destination and download inputs for [EnclaveNavGraph], grouped from the app shell state (ENC-1436). */
class EnclaveNavGraphArgs(
    val startDestination: String,
    val modelsResult: DownloadModelsResult?,
    val errorMessage: String? = null,
    val hasProvidedDefault: Boolean = false,
    val refreshDownloadPlan: DownloadPlanRefresher? = null,
    val isSharedChatImportAllowed: Boolean = false,
)

private class EnclaveNavHostArgs(
    val modelsResult: DownloadModelsResult?,
    val errorMessage: String?,
    val hasProvidedDefaultProvider: () -> Boolean,
    val refreshDownloadPlan: DownloadPlanRefresher?,
    val isSharedChatImportAllowed: Boolean,
)

private fun chatNavActions(
    navController: NavHostController,
    onShowSnackbar: (message: String, actionLabel: String?, onActionClick: (() -> Unit)?) -> Unit,
): ChatNavActions =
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
        onNavigateToLibraryItem = { itemId -> navigateToLibraryItem(navController, itemId) },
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

private fun historyNavActions(navController: NavHostController): HistoryNavActions =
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
        onNavigateToLibrary = { navController.navigate(Routes.LIBRARY) },
        onNavigateToSettings = { navController.navigate(Routes.SETTINGS_GRAPH) },
        onNavigateToDocumentItem = { itemId -> navigateToLibraryItem(navController, itemId) },
    )

/**
 * Lands LIBRARY first, then the detail, so detail work survives pop (ENC-1089/ENC-1095).
 * This helper needs a synchronous back-stack read; Navigation 2.10.2 restricts
 * `getCurrentBackStack` to the library group and the public `currentBackStackEntryFlow`
 * is async-only, so the suppression is deliberate (same justified pattern as ENC-1430 in
 * MapDocumentSnapshotFactory).
 */
@SuppressLint("RestrictedApi")
private fun navigateToLibraryItem(
    navController: NavHostController,
    itemId: String,
) {
    val libraryOnStack =
        navController.currentBackStack.value.any { entry -> entry.destination.route == Routes.LIBRARY }
    if (!libraryOnStack) {
        navController.navigate(Routes.LIBRARY) { launchSingleTop = true }
    }
    navController.navigate(Routes.libraryDetail(albumId = null, assetId = itemId))
}

private fun studioNavActions(
    navController: NavHostController,
    onShowSnackbar: (message: String, actionLabel: String?, onActionClick: (() -> Unit)?) -> Unit,
): StudioNavActions =
    StudioNavActions(
        onNavigateToHistory = { navController.navigate(Routes.HISTORY) },
        onNavigateToLibrary = { navController.navigate(Routes.LIBRARY) },
        onNavigateBack = { navController.popBackStack() },
        onNavigateToStudioDetail = { assetId ->
            navController.navigate(Routes.STUDIO_DETAIL.replace("{assetId}", assetId))
        },
        onNavigateToLibraryDetail = { albumId, assetId ->
            navController.navigate(Routes.libraryDetail(albumId = albumId, assetId = assetId))
        },
        onSendToStudioFromLibrary = { id, mode, prompt ->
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

private fun androidx.navigation.NavGraphBuilder.enclaveNavHostGraph(
    navController: NavHostController,
    chatActions: ChatNavActions,
    historyActions: HistoryNavActions,
    studioActions: StudioNavActions,
    args: EnclaveNavHostArgs,
) {
    onboardingNavGraph(
        onOnboardingComplete = {
            val targetRoute =
                postOnboardingTargetRoute(
                    modelsResult = args.modelsResult,
                    errorMessage = args.errorMessage,
                    hasProvidedDefaultProvider = args.hasProvidedDefaultProvider,
                )
            navController.navigate(targetRoute) {
                popUpTo(Routes.ONBOARDING) { inclusive = true }
            }
        },
    )
    downloadGraph(
        modelsResultProvider = { args.modelsResult },
        errorMessage = args.errorMessage,
        onReady = {
            navController.navigate(Routes.CHAT) {
                popUpTo(Routes.MODEL_DOWNLOAD) { inclusive = true }
            }
        },
        refreshDownloadPlan = args.refreshDownloadPlan,
    )
    chatNavGraph(
        actions = chatActions,
        historyActions = historyActions,
        isSharedChatImportAllowed = args.isSharedChatImportAllowed,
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
