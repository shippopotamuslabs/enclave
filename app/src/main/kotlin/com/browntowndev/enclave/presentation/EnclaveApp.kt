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
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.presentation.navigation.EnclaveNavGraph
import com.browntowndev.enclave.presentation.navigation.EnclaveNavGraphArgs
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

/** App-update snackbar inputs for [EnclaveApp], grouped from the ready startup state (ENC-1436). */
class EnclaveAppUpdateNotice(
    val availableVersionName: String? = null,
    val downloadUrl: String? = null,
    val onDownloadClick: ((String) -> Unit)? = null,
    val onDismissed: (() -> Unit)? = null,
)

@Composable
fun EnclaveApp(
    navArgs: EnclaveNavGraphArgs,
    navigationIntent: Intent? = null,
    updateNotice: EnclaveAppUpdateNotice = EnclaveAppUpdateNotice(),
    viewModel: EnclaveAppViewModel = hiltViewModel(),
) {
    val initialRoute = navArgs.startDestination
    val appUiState by viewModel.uiState.collectAsStateWithLifecycle()
    val themeUiState = appUiState.theme
    val snackbarHostState = remember { SnackbarHostState() }

    ErrorSnackbarEffect(errorHandler = viewModel.errorHandler, snackbarHostState = snackbarHostState)

    UpdateAvailableSnackbarEffect(
        updateAvailableVersionName = updateNotice.availableVersionName,
        updateDownloadUrl = updateNotice.downloadUrl,
        snackbarHostState = snackbarHostState,
        onUpdateDownloadClick = updateNotice.onDownloadClick,
        onUpdateDismissed = updateNotice.onDismissed,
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
            onNavigateToSignIn = { navigateToOnboardingRoot(navController) },
        )

        val paywallViewModel: PaywallViewModel = hiltViewModel()
        val onShowSnackbar: (String, String?, (() -> Unit)?) -> Unit =
            { message, actionLabel, onActionClick -> showEnclaveSnackbar(scope, snackbarHostState, message, actionLabel, onActionClick) }

        EntitlementGateBox(
            uiState = appUiState,
            onRetryClick = viewModel::onRetryEntitlementClick,
            onSignOutClick = paywallViewModel::onSignOutClick,
            snackbarHostState = snackbarHostState,
        ) {
            Box(Modifier.fillMaxSize()) {
                EnclaveNavGraph(
                    navController = navController,
                    onShowSnackbar = onShowSnackbar,
                    args = navArgs.withGateStartDestination(appUiState.entitlementGate),
                    isOnboardingCompletionAdmitted = { appUiState.isCompletionAdmitted() },
                )
                SharedChatDeepLinkEffect(
                    navigationIntent = navigationIntent,
                    route = initialRoute,
                    gate = appUiState.entitlementGate,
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
    gate: EntitlementGatePresentation,
    handlers: DeepLinkHandlers,
) {
    // Keyed on gate so a parked intent reruns when admission settles.
    LaunchedEffect(navigationIntent, route, gate) {
        // ENC-1450 correction: handle deep links only under Admit. While
        // not admitted, return before any handled marking, so the intent
        // stays parked and can proceed after admission. Handled tracking
        // itself stays identity-based in EnclaveAppViewModel.
        if (!gate.allowsDeepLinkHandling()) return@LaunchedEffect
        val intent = navigationIntent ?: return@LaunchedEffect
        handleDeepLinkIntent(intent = intent, route = route, handlers = handlers)
    }
}

private fun handleDeepLinkIntent(
    intent: Intent,
    route: String,
    handlers: DeepLinkHandlers,
) {
    if (intent.action != Intent.ACTION_VIEW) return
    val intentData = intent.data ?: return
    if (handlers.isHandled(intent)) return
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
    // ENC-1450: the SignIn gate disposition routes to sign-in on its own,
    // without a downstream denial event.
    LaunchedEffect(gate) {
        if (gate == EntitlementGatePresentation.SignIn) {
            currentOnNavigateToSignIn()
        }
    }
    // Downstream SignIn events keep the existing hold-until-attached
    // behavior. A pending event that settles under SignIn is consumed
    // without a second navigation, since the gate effect above owns it.
    LaunchedEffect(gate, pendingSignInNavigation) {
        if (pendingSignInNavigation && gate.mountsNavGraph()) {
            pendingSignInNavigation = false
            if (gate != EntitlementGatePresentation.SignIn) {
                currentOnNavigateToSignIn()
            }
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

// ENC-1450: sign-in routing clears the back stack to the onboarding root,
// so Back cannot return to app content. Onboarding completion may navigate
// into the app only under these admitted dispositions.
private fun navigateToOnboardingRoot(navController: NavController) {
    navController.navigate(Routes.ONBOARDING) {
        launchSingleTop = true
        popUpTo(navController.graph.id) { inclusive = true }
    }
}

@Composable
private fun EntitlementGateBox(
    uiState: EnclaveAppUiState,
    onRetryClick: () -> Unit,
    onSignOutClick: () -> Unit,
    snackbarHostState: SnackbarHostState,
    navGraphContent: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        // ENC-1450 correction: mounting follows the canonical predicate.
        // SignIn mounts so the route effect can reach the onboarding
        // root; it never admits app content.
        when {
            uiState.entitlementGate.mountsNavGraph() -> navGraphContent()
            // ENC-1450: Sign out is offered only to a SignedIn presence.
            uiState.entitlementGate == EntitlementGatePresentation.Loading ->
                EntitlementLoadingScreen(onSignOutClick = if (uiState.isSignedIn) onSignOutClick else null)
            uiState.entitlementGate == EntitlementGatePresentation.Error ->
                EntitlementErrorScreen(
                    onRetryClick = onRetryClick,
                    onSignOutClick = onSignOutClick,
                )
            else -> PaywallRoute()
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
