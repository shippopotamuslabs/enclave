package com.browntowndev.enclave.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import com.browntowndev.enclave.feature.studio.LibraryDetailScreen
import com.browntowndev.enclave.feature.studio.LibraryDocumentViewerCallbacks
import com.browntowndev.enclave.feature.studio.LibraryDocumentViewerDestination
import com.browntowndev.enclave.feature.studio.LibraryDocumentViewerViewModel
import com.browntowndev.enclave.feature.studio.LibraryRoute
import com.browntowndev.enclave.feature.studio.LibraryViewModel
import com.browntowndev.enclave.feature.studio.MultimodalViewModel
import com.browntowndev.enclave.feature.studio.MediaRehydrateRequest
import com.browntowndev.enclave.feature.studio.deleteMedia
import com.browntowndev.enclave.feature.studio.onAnimateMedia
import com.browntowndev.enclave.feature.studio.shareSingleMedia
import com.browntowndev.enclave.feature.studio.StudioDetailScreen
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.feature.studio.FullscreenMediaSaveRoute
import com.browntowndev.enclave.feature.studio.StudioRoute
import com.browntowndev.enclave.feature.studio.StudioRouteArguments
import kotlinx.serialization.json.Json

fun NavGraphBuilder.studioNavGraph(
    navController: NavHostController,
    actions: StudioNavActions,
) {
    studioDestination(actions)
    libraryDestination(actions)
    libraryDetailDestination(navController = navController, actions = actions)
    studioDetailDestination(navController = navController, actions = actions)
}

private fun NavGraphBuilder.studioDestination(actions: StudioNavActions) {
    composable(
        route = Routes.STUDIO_WITH_ARGS,
        arguments = studioWithArgsNavArguments(),
        deepLinks =
            listOf(
                navDeepLink {
                    uriPattern = Routes.STUDIO_DEEP_LINK_PATTERN
                },
            ),
        enterTransition = { hierarchicalEnterTransition() },
        exitTransition = { hierarchicalExitTransition() },
        popEnterTransition = { hierarchicalPopEnterTransition() },
        popExitTransition = { hierarchicalPopExitTransition() },
    ) { backStackEntry ->
        EnclaveGlassHost {
            StudioRoute(
                onNavigateToHistory = actions.onNavigateToHistory,
                onNavigateToLibrary = actions.onNavigateToLibrary,
                onMediaClick = actions.onNavigateToStudioDetail,
                onShowSnackbar = actions.onShowSnackbar,
                onNavigateToSettings = actions.onNavigateToSettings,
                arguments =
                    StudioRouteArguments(
                        editAssetId = backStackEntry.arguments?.getString("editAssetId"),
                        animateAssetId = backStackEntry.arguments?.getString("animateAssetId"),
                        animatePrompt = backStackEntry.arguments?.getString("animatePrompt"),
                        autoAnimate = backStackEntry.arguments?.getBoolean("autoAnimate") ?: false,
                        rehydrateIds =
                            backStackEntry.arguments?.getString("rehydrateIds")
                                ?.let { Json.decodeFromString<List<String>>(it) },
                        rehydrateUris =
                            backStackEntry.arguments?.getString("rehydrateUris")
                                ?.let { Json.decodeFromString<List<String>>(it) },
                        rehydrateTypes =
                            backStackEntry.arguments?.getString("rehydrateTypes")
                                ?.let { Json.decodeFromString<List<String>>(it) },
                        rehydratePrompts =
                            backStackEntry.arguments?.getString("rehydratePrompts")
                                ?.let { Json.decodeFromString<List<String>>(it) },
                    ),
            )
        }
    }
}

private fun NavGraphBuilder.libraryDestination(actions: StudioNavActions) {
    composable(
        route = Routes.LIBRARY,
        enterTransition = { hierarchicalEnterTransition() },
        exitTransition = { hierarchicalExitTransition() },
        popEnterTransition = { hierarchicalPopEnterTransition() },
        popExitTransition = { hierarchicalPopExitTransition() },
    ) {
        EnclaveGlassHost {
            LibraryRoute(
                onNavigateBack = actions.onNavigateBack,
                onNavigateToDetail = actions.onNavigateToLibraryDetail,
            )
        }
    }
}

private fun NavGraphBuilder.libraryDetailDestination(
    navController: NavHostController,
    actions: StudioNavActions,
) {
    composable(
        route = Routes.LIBRARY_DETAIL,
        arguments =
            listOf(
                navArgument("albumId") { type = NavType.StringType },
                navArgument("assetId") { type = NavType.StringType },
            ),
        enterTransition = { hierarchicalEnterTransition() },
        exitTransition = { hierarchicalExitTransition() },
        popEnterTransition = { hierarchicalPopEnterTransition() },
        popExitTransition = { hierarchicalPopExitTransition() },
    ) { backStackEntry ->
        EnclaveGlassHost {
            LibraryDetailRoute(
                navController = navController,
                backStackEntry = backStackEntry,
                actions = actions,
            )
        }
    }
}

private fun NavGraphBuilder.studioDetailDestination(
    navController: NavHostController,
    actions: StudioNavActions,
) {
    composable(
        route = Routes.STUDIO_DETAIL,
        arguments = studioDetailNavArguments(),
        enterTransition = { hierarchicalEnterTransition() },
        exitTransition = { hierarchicalExitTransition() },
        popEnterTransition = { hierarchicalPopEnterTransition() },
        popExitTransition = { hierarchicalPopExitTransition() },
    ) { backStackEntry ->
        EnclaveGlassHost {
            StudioDetailRoute(
                navController = navController,
                backStackEntry = backStackEntry,
                onNavigateBack = actions.onNavigateBack,
                actions = actions,
            )
        }
    }
}

private fun studioWithArgsNavArguments() =
    listOf(
        navArgument("editAssetId") {
            type = NavType.StringType
            nullable = true
            defaultValue = null
        },
        navArgument("animateAssetId") {
            type = NavType.StringType
            nullable = true
            defaultValue = null
        },
        navArgument("animatePrompt") {
            type = NavType.StringType
            nullable = true
            defaultValue = null
        },
        navArgument("autoAnimate") {
            type = NavType.BoolType
            defaultValue = false
        },
        navArgument("rehydrateIds") {
            type = NavType.StringType
            nullable = true
            defaultValue = null
        },
        navArgument("rehydrateUris") {
            type = NavType.StringType
            nullable = true
            defaultValue = null
        },
        navArgument("rehydrateTypes") {
            type = NavType.StringType
            nullable = true
            defaultValue = null
        },
        navArgument("rehydratePrompts") {
            type = NavType.StringType
            nullable = true
            defaultValue = null
        },
    )

private fun studioDetailNavArguments() =
    listOf(
        navArgument("assetId") { type = NavType.StringType },
        navArgument("animatePrompt") {
            type = NavType.StringType
            nullable = true
            defaultValue = null
        },
        navArgument("autoAnimate") {
            type = NavType.BoolType
            defaultValue = false
        },
    )

@Composable
private fun LibraryDetailRoute(
    navController: NavHostController,
    backStackEntry: NavBackStackEntry,
    actions: StudioNavActions,
) {
    val albumId = backStackEntry.arguments?.getString("albumId").orEmpty()
    val assetId = backStackEntry.arguments?.getString("assetId").orEmpty()
    // Scope to the parent LIBRARY entry (mirroring StudioDetailRoute) so
    // viewModelScope survives popping this detail destination; a detail-scoped
    // ViewModel would cancel an in-flight move/delete on navigate-back.
    // Chat deep-links (ENC-1089) arrive without a LIBRARY entry on the stack:
    // fall back to this destination entry instead of throwing.
    val libraryBackStackEntry =
        remember(backStackEntry) {
            runCatching { navController.getBackStackEntry(Routes.LIBRARY) }.getOrElse { backStackEntry }
        }
    val libraryViewModel = hiltViewModel<LibraryViewModel>(libraryBackStackEntry)
    val libraryUiState by libraryViewModel.uiState.collectAsStateWithLifecycle()
    val documentViewerViewModel = hiltViewModel<LibraryDocumentViewerViewModel>(libraryBackStackEntry)
    val documentViewerState by documentViewerViewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(assetId) {
        libraryViewModel.loadDetailPreview(assetId)
        documentViewerViewModel.load(assetId)
    }

    // Document destination (ENC-1088): the route chooses the fullscreen
    // viewer here so the media pager screen keeps its own contract.
    val shownAsDocument =
        LibraryDocumentViewerDestination(
            state = documentViewerState,
            preview = libraryUiState.detailPreview,
            callbacks =
                LibraryDocumentViewerCallbacks().apply {
                    onNavigateBack = actions.onNavigateBack
                    onOpenInLibrary = {
                        navController.navigate(Routes.LIBRARY) { popUpTo(Routes.LIBRARY) { inclusive = false }; launchSingleTop = true }
                    }
                    onShare = documentViewerViewModel::shareDocument
                    onDelete = { libraryViewModel.deleteMedia(setOf(assetId)); actions.onNavigateBack() }
                    onTogglePinnedToHistory = documentViewerViewModel::togglePinnedToHistory
                    onStateChanged = documentViewerViewModel::onInteractiveStateChanged
                    onPdfPageRequested = documentViewerViewModel::onPdfPageRequested
                    onConsumeSnackbar = documentViewerViewModel::consumeSnackbar
                },
        )
    if (shownAsDocument) return

    FullscreenMediaSaveRoute(
        onShowSnackbar = { msg, act -> actions.onShowSnackbar(msg, act, null) },
    ) { onSaveMedia ->
        LibraryDetailScreen(
            albumId = albumId,
            assetId = assetId,
            albums = libraryUiState.albums,
            hasImageToVideoModel = libraryUiState.hasImageToVideoModel,
            documentPreview = libraryUiState.detailPreview,
            onNavigateBack = actions.onNavigateBack,
            onShareMedia = libraryViewModel::shareSingleMedia,
            onSendToStudio = actions.onSendToStudioFromLibrary,
            onDeleteMedia = { id ->
                libraryViewModel.deleteMedia(setOf(id))
                actions.onNavigateBack()
            },
            onMoveMedia = { id, targetAlbumId ->
                libraryViewModel.moveMediaToAlbum(setOf(id), targetAlbumId)
                actions.onNavigateBack()
            },
            onAddAlbum = libraryViewModel::addAlbum,
            onSaveMedia = onSaveMedia,
        )
    }
}

@Composable
private fun StudioDetailRoute(
    navController: NavHostController,
    backStackEntry: NavBackStackEntry,
    onNavigateBack: () -> Unit,
    actions: StudioNavActions,
) {
    val assetId = backStackEntry.arguments?.getString("assetId").orEmpty()
    val animatePrompt = backStackEntry.arguments?.getString("animatePrompt")
    val autoAnimate = backStackEntry.arguments?.getBoolean("autoAnimate") ?: false

    val studioBackStackEntry =
        remember(backStackEntry) {
            navController.getBackStackEntry(Routes.STUDIO_WITH_ARGS)
        }
    val studioViewModel = hiltViewModel<MultimodalViewModel>(studioBackStackEntry)
    val studioUiState by studioViewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(assetId, animatePrompt, autoAnimate) {
        if (autoAnimate) {
            studioViewModel.onAnimateMedia(
                assetId = assetId,
                autoAnimate = true,
                customPrompt = animatePrompt,
            )
        }
    }

    FullscreenMediaSaveRoute(
        onShowSnackbar = { msg, act -> actions.onShowSnackbar(msg, act, null) },
    ) { onSaveMedia ->
        StudioDetailScreen(
            assetId = assetId,
            assets = studioUiState.gallery,
            onNavigateBack = onNavigateBack,
            onEditMedia = { id ->
                studioViewModel.onEditMedia(
                    MediaRehydrateRequest(
                        assetId = id,
                        fromUserAction = true,
                    ),
                )
            },
            onAnimateMedia = { assetId, autoAnimate, customPrompt ->
                studioViewModel.onAnimateMedia(
                    assetId = assetId,
                    autoAnimate = autoAnimate,
                    customPrompt = customPrompt,
                )
            },
            onShareMedia = studioViewModel::shareSingleMedia,
            onDeleteMedia = studioViewModel::deleteMedia,
            onSaveMedia = onSaveMedia,
            videoGenerationState = studioUiState.videoGenerationState,
            hasImageToVideoModel = studioUiState.hasImageToVideoModel,
        )
    }
}
