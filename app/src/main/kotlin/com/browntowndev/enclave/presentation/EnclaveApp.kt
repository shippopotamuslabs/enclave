package com.browntowndev.enclave.presentation

import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.rememberNavController
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.feature.download.DownloadPlanRefresher
import com.browntowndev.enclave.presentation.navigation.EnclaveNavGraph
import com.browntowndev.enclave.presentation.navigation.Routes
import kotlinx.coroutines.launch

@Composable
private fun UpdateAvailableSnackbarEffect(
    updateAvailableVersionName: String?,
    updateDownloadUrl: String?,
    snackbarHostState: SnackbarHostState,
    onUpdateDownloadClick: ((String) -> Unit)?,
    onUpdateDismissed: (() -> Unit)?,
) {
    LaunchedEffect(updateAvailableVersionName, updateDownloadUrl) {
        val versionName = updateAvailableVersionName
        val downloadUrl = updateDownloadUrl
        if (versionName == null || downloadUrl == null) {
            return@LaunchedEffect
        }
        val result =
            snackbarHostState.showSnackbar(
                message = "Enclave $versionName is available.",
                actionLabel = "Download",
                withDismissAction = true,
            )
        if (result == SnackbarResult.ActionPerformed) {
            onUpdateDownloadClick?.invoke(downloadUrl)
        } else {
            onUpdateDismissed?.invoke()
        }
    }
}

@Composable
private fun SharedChatDeepLinkEffect(
    navigationIntent: Intent?,
    initialRoute: String,
    navController: androidx.navigation.NavHostController,
) {
    LaunchedEffect(navController, navigationIntent, initialRoute) {
        val intentData = navigationIntent?.data
        if (navigationIntent?.action == Intent.ACTION_VIEW && intentData != null) {
            val sharedRoute = Routes.parseSharedChatDeepLinkRoute(intentData.toString())
            if (sharedRoute != null) {
                if (Routes.isSharedChatDeepLinkAllowed(initialRoute)) {
                    navController.navigate(sharedRoute)
                }
            } else {
                navController.handleDeepLink(navigationIntent)
            }
        }
    }
}

private fun showEnclaveSnackbar(
    scope: kotlinx.coroutines.CoroutineScope,
    snackbarHostState: SnackbarHostState,
    message: String,
    actionLabel: String?,
    onActionClick: (() -> Unit)?,
) {
    scope.launch {
        val result =
            snackbarHostState.showSnackbar(
                message = message,
                actionLabel = actionLabel,
                withDismissAction = actionLabel != null,
            )
        if (result == SnackbarResult.ActionPerformed) {
            onActionClick?.invoke()
        }
    }
}

@Composable
fun EnclaveApp(
    viewModel: EnclaveAppViewModel = hiltViewModel(),
    initialRoute: String = Routes.MODEL_DOWNLOAD,
    modelsResult: DownloadModelsResult?,
    errorMessage: String? = null,
    navigationIntent: Intent? = null,
    refreshDownloadPlan: DownloadPlanRefresher? = null,
    updateAvailableVersionName: String? = null,
    updateDownloadUrl: String? = null,
    onUpdateDownloadClick: ((String) -> Unit)? = null,
    onUpdateDismissed: (() -> Unit)? = null,
) {
    val themeUiState by viewModel.themeUiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel.errorHandler) {
        viewModel.errorHandler.errorEvents.collect { message ->
            launch {
                snackbarHostState.showSnackbar(message)
            }
        }
    }

    UpdateAvailableSnackbarEffect(
        updateAvailableVersionName = updateAvailableVersionName,
        updateDownloadUrl = updateDownloadUrl,
        snackbarHostState = snackbarHostState,
        onUpdateDownloadClick = onUpdateDownloadClick,
        onUpdateDismissed = onUpdateDismissed,
    )

    EnclaveTheme(
        darkTheme = themeUiState.darkTheme,
        dynamicColor = themeUiState.dynamicColor,
        themeFamily = themeUiState.themeFamily,
    ) {
        val navController = rememberNavController()
        val scope = rememberCoroutineScope()

        SharedChatDeepLinkEffect(
            navigationIntent = navigationIntent,
            initialRoute = initialRoute,
            navController = navController,
        )

        Box(Modifier.fillMaxSize()) {
            EnclaveNavGraph(
                navController = navController,
                startDestination = initialRoute,
                isSharedChatImportAllowed = Routes.isSharedChatDeepLinkAllowed(initialRoute),
                modelsResult = modelsResult,
                errorMessage = errorMessage,
                refreshDownloadPlan = refreshDownloadPlan,
                onShowSnackbar = { message, actionLabel, onActionClick ->
                    showEnclaveSnackbar(scope, snackbarHostState, message, actionLabel, onActionClick)
                },
            )

            SnackbarHost(
                hostState = snackbarHostState,
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding(),
            )
        }
    }
}
