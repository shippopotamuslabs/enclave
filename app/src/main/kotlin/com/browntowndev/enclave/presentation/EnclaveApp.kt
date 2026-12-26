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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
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

        EntitlementRouteEffect(
            viewModel = viewModel,
            gate = appUiState.entitlementGate,
            onNavigateToSignIn = { navController.navigate(Routes.ONBOARDING) { launchSingleTop = true } },
        )

        val paywallViewModel: PaywallViewModel = hiltViewModel()
        val onShowSnackbar: (String, String?, (() -> Unit)?) -> Unit =
            { message, actionLabel, onActionClick -> showEnclaveSnackbar(scope, snackbarHostState, message, actionLabel, onActionClick) }

        EntitlementGateBox(
            gate = appUiState.entitlementGate,
            onRetryClick = viewModel::onRetryEntitlementClick,
            onSignOutClick = paywallViewModel::onSignOutClick,
            snackbarHostState = snackbarHostState,
        ) {
            Box(Modifier.fillMaxSize()) {
                EnclaveNavGraph(
                    navController = navController,
                    startDestination = initialRoute,
                    isSharedChatImportAllowed = Routes.isSharedChatDeepLinkAllowed(initialRoute),
                    modelsResult = modelsResult,
                    errorMessage = errorMessage,
                    hasProvidedDefault = hasProvidedDefault,
                    refreshDownloadPlan = refreshDownloadPlan,
                    onShowSnackbar = onShowSnackbar,
                )
                SharedChatDeepLinkEffect(
                    navigationIntent = navigationIntent,
                    route = initialRoute,
                    handlers =
                        DeepLinkHandlers(
                            onNavigate = { navController.navigate(it) },
                            onHandleDeepLink = { navController.handleDeepLink(it) },
                            isHandled = viewModel::isDeepLinkHandled,
                            markHandled = viewModel::markDeepLinkHandled,
                        ),
                )
            }
        }
    }
}

private class DeepLinkHandlers(
    val onNavigate: (String) -> Unit,
    val onHandleDeepLink: (Intent) -> Unit,
    val isHandled: (Intent) -> Boolean,
    val markHandled: (Intent) -> Unit,
)

@Composable
private fun SharedChatDeepLinkEffect(
    navigationIntent: Intent?,
    route: String,
    handlers: DeepLinkHandlers,
) {
    LaunchedEffect(navigationIntent, route) {
        val intent = navigationIntent ?: return@LaunchedEffect
        if (intent.action != Intent.ACTION_VIEW) return@LaunchedEffect
        val intentData = intent.data ?: return@LaunchedEffect
        if (handlers.isHandled(intent)) return@LaunchedEffect
        val sharedRoute = Routes.parseSharedChatDeepLinkRoute(intentData.toString())
        if (sharedRoute != null) {
            if (Routes.isSharedChatDeepLinkAllowed(route)) {
                handlers.markHandled(intent)
                handlers.onNavigate(sharedRoute)
            }
        } else {
            handlers.markHandled(intent)
            handlers.onHandleDeepLink(intent)
        }
    }
}

@Composable
private fun EntitlementRouteEffect(
    viewModel: EnclaveAppViewModel,
    gate: EntitlementGatePresentation,
    onNavigateToSignIn: () -> Unit,
) {
    var pendingSignInNavigation by remember { mutableStateOf(false) }
    val currentOnNavigateToSignIn by rememberUpdatedState(onNavigateToSignIn)
    LaunchedEffect(Unit) {
        viewModel.entitlementRouteEvents.collect { target ->
            if (target == EntitlementRouteEvent.SignIn) {
                pendingSignInNavigation = true
            }
        }
    }
    LaunchedEffect(gate, pendingSignInNavigation) {
        val navHostAttached =
            gate == EntitlementGatePresentation.Bypass || gate == EntitlementGatePresentation.Admit
        if (pendingSignInNavigation && navHostAttached) {
            pendingSignInNavigation = false
            currentOnNavigateToSignIn()
        }
    }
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

@Composable
private fun EntitlementGateBox(
    gate: EntitlementGatePresentation,
    onRetryClick: () -> Unit,
    onSignOutClick: () -> Unit,
    snackbarHostState: SnackbarHostState,
    navGraphContent: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        when (gate) {
            EntitlementGatePresentation.Loading -> EntitlementLoadingScreen(onSignOutClick = onSignOutClick)
            EntitlementGatePresentation.Error ->
                EntitlementErrorScreen(
                    onRetryClick = onRetryClick,
                    onSignOutClick = onSignOutClick,
                )
            EntitlementGatePresentation.Paywall -> PaywallRoute()
            EntitlementGatePresentation.Bypass,
            EntitlementGatePresentation.Admit,
            -> navGraphContent()
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding(),
        )
    }
}
