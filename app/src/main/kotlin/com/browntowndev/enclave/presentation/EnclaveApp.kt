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
import com.browntowndev.enclave.domain.model.entitlement.EntitlementGateDisposition
import com.browntowndev.enclave.feature.download.DownloadPlanRefresher
import com.browntowndev.enclave.presentation.navigation.EnclaveNavGraph
import com.browntowndev.enclave.presentation.navigation.Routes
import com.browntowndev.enclave.presentation.navigation.postOnboardingTargetRoute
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

// ENC-943 (LongParameterList, 11 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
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
    hasProvidedDefault: Boolean = false,
) {
    val appUiState by viewModel.uiState.collectAsStateWithLifecycle()
    val themeUiState = appUiState.theme
    val snackbarHostState = remember { SnackbarHostState() }

    ErrorSnackbarEffect(errorHandler = viewModel.errorHandler, snackbarHostState = snackbarHostState)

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
    ) {
        val navController = rememberNavController()
        val scope = rememberCoroutineScope()

        SharedChatDeepLinkEffect(
            navController = navController,
            navigationIntent = navigationIntent,
            initialRoute = initialRoute,
        )

        val effectiveInitialRoute =
            effectiveInitialRoute(
                onboardingCompleted = appUiState.onboardingCompleted,
                initialRoute = initialRoute,
                modelsResult = modelsResult,
                errorMessage = errorMessage,
                hasProvidedDefault = hasProvidedDefault,
            )

        Box(Modifier.fillMaxSize()) {
            EntitlementGateContent(
                gate = appUiState.entitlementGate,
                navController = navController,
                args =
                    GateNavArgs(
                        startDestination = effectiveInitialRoute,
                        isSharedChatImportAllowed = Routes.isSharedChatDeepLinkAllowed(effectiveInitialRoute),
                        modelsResult = modelsResult,
                        errorMessage = errorMessage,
                        hasProvidedDefault = hasProvidedDefault,
                        refreshDownloadPlan = refreshDownloadPlan,
                    ),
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

@Composable
private fun SharedChatDeepLinkEffect(
    navController: androidx.navigation.NavHostController,
    navigationIntent: Intent?,
    initialRoute: String,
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

private fun effectiveInitialRoute(
    onboardingCompleted: Boolean,
    initialRoute: String,
    modelsResult: DownloadModelsResult?,
    errorMessage: String?,
    hasProvidedDefault: Boolean,
): String =
    if (onboardingCompleted && initialRoute == Routes.ONBOARDING) {
        postOnboardingTargetRoute(
            modelsResult = modelsResult,
            errorMessage = errorMessage,
            hasProvidedDefaultProvider = { hasProvidedDefault },
        )
    } else {
        initialRoute
    }

@Composable
private fun ErrorSnackbarEffect(
    errorHandler: com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler,
    snackbarHostState: SnackbarHostState,
) {
    LaunchedEffect(errorHandler) {
        errorHandler.errorEvents.collect { message ->
            launch { snackbarHostState.showSnackbar(message) }
        }
    }
}

private class GateNavArgs(
    val startDestination: String,
    val isSharedChatImportAllowed: Boolean,
    val modelsResult: DownloadModelsResult?,
    val errorMessage: String?,
    val hasProvidedDefault: Boolean,
    val refreshDownloadPlan: DownloadPlanRefresher?,
)

@Composable
private fun EntitlementGateContent(
    gate: EntitlementGateDisposition,
    navController: androidx.navigation.NavHostController,
    args: GateNavArgs,
    onShowSnackbar: (message: String, actionLabel: String?, onActionClick: (() -> Unit)?) -> Unit,
) {
    when (gate) {
        EntitlementGateDisposition.Loading -> EntitlementLoadingScreen()
        EntitlementGateDisposition.Paywall -> PaywallRoute()
        EntitlementGateDisposition.Bypass,
        EntitlementGateDisposition.Admit,
        -> EnclaveNavGraph(
            navController = navController,
            startDestination = args.startDestination,
            isSharedChatImportAllowed = args.isSharedChatImportAllowed,
            modelsResult = args.modelsResult,
            errorMessage = args.errorMessage,
            hasProvidedDefault = args.hasProvidedDefault,
            refreshDownloadPlan = args.refreshDownloadPlan,
            onShowSnackbar = onShowSnackbar,
        )
    }
}
