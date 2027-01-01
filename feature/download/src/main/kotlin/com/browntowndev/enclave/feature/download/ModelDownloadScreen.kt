package com.browntowndev.enclave.feature.download
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold

/**
 * Full-screen model download status page (pure UI, ENC-891): receives
 * state + callbacks from [ModelDownloadRoute], which owns the
 * [DownloadViewModel] binding.
 * Automatically shown when models need to be downloaded.
 * Handles POST_NOTIFICATIONS permission for Android 13+ to ensure
 * foreground service notifications appear during background downloads.
 */
@Composable
fun ModelDownloadScreen(
    uiState: DownloadUiState,
    actions: DownloadActions,
) {
    val onSchedulePendingDownloadCheck = actions.onSchedulePendingDownloadCheck
    val onReady = actions.onReady
    val onSetRememberSkipDecision = actions.onSetRememberSkipDecision
    val onConfirmSkipOptionalPack = actions.onConfirmSkipOptionalPack
    val onDismissSkipOptionalPackSheet = actions.onDismissSkipOptionalPackSheet
    val context = LocalContext.current

    // Permission state for POST_NOTIFICATIONS (Android 13+)
    var hasNotificationPermission by remember { mutableStateOf(downloadHasNotificationPermission(context)) }

    // Track if we should show rationale (user denied once, but can be shown again)
    var showRationale by remember { mutableStateOf(false) }

    // Permission launcher using native AndroidX API
    val permissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) { isGranted ->
            hasNotificationPermission = isGranted
            handleNotificationPermissionResult(
                isGranted = isGranted,
                context = context,
                onGranted = onSchedulePendingDownloadCheck,
                onRationaleChange = { showRationale = it },
            )
        }

    // Request permission on first screen appearance (Android 13+)
    NotificationPermissionRequestEffect(
        hasNotificationPermission = hasNotificationPermission,
        context = context,
        onShowRationale = { showRationale = true },
        onRequestPermission = { permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
    )

    // Navigate automatically only when no optional packs remain to be offered.
    DownloadAutoNavigateEffect(autoNavigateOnReady = uiState.autoNavigateOnReady, onReady = onReady)

    DownloadSkipSheetHost(
        sheet = uiState.skipSheet,
        onRememberChange = onSetRememberSkipDecision,
        onConfirm = onConfirmSkipOptionalPack,
        onDismiss = onDismissSkipOptionalPackSheet,
    )
    DownloadPermissionRationaleHost(
        showRationale = showRationale,
        onRequestPermission = {
            showRationale = false
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        },
        onDismiss = {
            showRationale = false
            // User dismissed - still try to download but notifications won't show
            onSchedulePendingDownloadCheck()
        },
    )

    DownloadScreenContent(
        uiState = uiState,
        hasPermission = hasNotificationPermission,
        actions = actions,
    )
}

/**
 * Stateless screen body (ENC-441): the progress header, file list, error
 * banner, and background notice over the glass bottom controls bar.
 *
 * Glass-host route (ENC-441, ENC-421 seam): with an `EnclaveGlassHost`
 * above (DownloadNavGraph) and the Tonal family, the content column is the
 * shared haze source and [DownloadControls] glazes over the list scrolling
 * beneath it (`overlayBottomBar`, measured `chrome.bottom` clearance);
 * without a host (previews) or under Neo the seam stays inactive and the
 * controls render solid in-flow. The scaffold owns the 16.dp horizontal
 * screen padding, replacing the old content inset. This screen applies
 * `statusBarsPadding()` itself because the scaffold pins zero window insets
 * and there is no top bar.
 */
@Composable
internal fun DownloadScreenContent(
    uiState: DownloadUiState,
    hasPermission: Boolean,
    actions: DownloadActions,
) {
    val onPause = actions.onPauseDownloads
    val onResume = actions.onResumeDownloads
    val onCancel = actions.onCancelDownloads
    val onRetry = actions.onRetryFailed
    val onWifiOnlyChange = actions.onWifiOnlyChange
    val onDownloadOnMobileData = actions.onDownloadOnMobileData
    val onDownloadOptionalPack = actions.onDownloadOptionalPack
    val onRetryOptionalPack = actions.onRetryOptionalPack
    val onSkipOptionalPack = actions.onSkipOptionalPack
    val onContinue = actions.onReady
    EnclaveTabScaffold(
        horizontalPadding = 16.dp,
        overlayBottomBar = true,
        bottomBar = {
            DownloadControls(
                status = uiState.status,
                wifiOnly = uiState.wifiOnly,
                canContinue = uiState.canContinue,
                onWifiOnlyChange = onWifiOnlyChange,
                callbacks =
                    DownloadControlCallbacks(
                        onPause = onPause,
                        onResume = onResume,
                        onCancel = onCancel,
                        onRetry = onRetry,
                        onDownloadOnMobileData = onDownloadOnMobileData,
                        onContinue = onContinue,
                    ),
            )
        },
    ) { chrome ->
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 16.dp, bottom = chrome.bottom + 16.dp),
        ) {
            DownloadScreenColumnContent(
                downloadScreenColumnContentArgs = DownloadScreenColumnContentArgs(
                    uiState = uiState,
                    hasPermission = hasPermission,
                    onDownloadOptionalPack = onDownloadOptionalPack,
                    onRetryOptionalPack = onRetryOptionalPack,
                    onSkipOptionalPack = onSkipOptionalPack,
                    onRetry = onRetry,
                ),
            )
        }
    }
}

private data class DownloadScreenColumnContentArgs(
    val uiState: DownloadUiState,
    val hasPermission: Boolean,
    val onDownloadOptionalPack: (String) -> Unit,
    val onRetryOptionalPack: (String) -> Unit,
    val onSkipOptionalPack: (String) -> Unit,
    val onRetry: () -> Unit,
)

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.DownloadScreenColumnContent(
    downloadScreenColumnContentArgs: DownloadScreenColumnContentArgs,
) {
    // Header
    DownloadHeader(
        status = downloadScreenColumnContentArgs.uiState.status,
        progress =
            DownloadHeaderProgress(
                progress = downloadScreenColumnContentArgs.uiState.overallProgress,
                postProcessProgress = downloadScreenColumnContentArgs.uiState.postProcessProgress,
                speedMBs = downloadScreenColumnContentArgs.uiState.currentSpeedMBs,
                eta = downloadScreenColumnContentArgs.uiState.estimatedTimeRemaining,
            ),
        models =
            DownloadModelCounts(
                complete = downloadScreenColumnContentArgs.uiState.modelsComplete,
                total = downloadScreenColumnContentArgs.uiState.modelsTotal,
            ),
    )
    Spacer(modifier = Modifier.height(24.dp))
    // Essentials & optional packs list
    FileProgressList(
        fileProgressListArgs =
            FileProgressListArgs(
                files = downloadScreenColumnContentArgs.uiState.files,
                optionalPacks = downloadScreenColumnContentArgs.uiState.optionalPacks,
                downloadStatus = downloadScreenColumnContentArgs.uiState.status,
                postProcessProgress = downloadScreenColumnContentArgs.uiState.postProcessProgress,
                onDownloadOptionalPack = downloadScreenColumnContentArgs.onDownloadOptionalPack,
                onRetryOptionalPack = downloadScreenColumnContentArgs.onRetryOptionalPack,
                onSkipOptionalPack = downloadScreenColumnContentArgs.onSkipOptionalPack,
            ),
        modifier = Modifier.weight(1f),
    )
    Spacer(modifier = Modifier.height(16.dp))
    // Error message
    downloadScreenColumnContentArgs.uiState.errorMessage?.let { error ->
        ErrorBanner(
            message = error,
            onRetry = downloadScreenColumnContentArgs.onRetry,
        )
    }
    // Background download notice
    BackgroundNotice(hasPermission = downloadScreenColumnContentArgs.hasPermission)
}

@Composable
private fun DownloadSkipSheetHost(
    sheet: SkipOptionalPackSheetUi?,
    onRememberChange: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    sheet?.let { current ->
        SkipOptionalPackBottomSheet(
            sheet = current,
            onRememberChange = onRememberChange,
            onConfirm = onConfirm,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun DownloadPermissionRationaleHost(
    showRationale: Boolean,
    onRequestPermission: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (showRationale) {
        NotificationPermissionRationaleDialog(
            onRequestPermission = onRequestPermission,
            onDismiss = onDismiss,
        )
    }
}

private fun downloadHasNotificationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS,
    ) == PackageManager.PERMISSION_GRANTED

@Composable
private fun DownloadAutoNavigateEffect(
    autoNavigateOnReady: Boolean,
    onReady: () -> Unit,
) {
    LaunchedEffect(autoNavigateOnReady) {
        if (autoNavigateOnReady) {
            onReady()
        }
    }
}

private fun handleNotificationPermissionResult(
    isGranted: Boolean,
    context: Context,
    onGranted: () -> Unit,
    onRationaleChange: (Boolean) -> Unit,
) {
    if (isGranted) {
        // Permission granted - trigger model check and download
        onGranted()
    } else {
        // Permission denied - check if we should show rationale
        val activity = context.findActivity()
        if (activity != null) {
            onRationaleChange(activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))
        }
    }
}

@androidx.compose.runtime.Composable
private fun NotificationPermissionRequestEffect(
    hasNotificationPermission: Boolean,
    context: Context,
    onShowRationale: () -> Unit,
    onRequestPermission: () -> Unit,
) {
    LaunchedEffect(Unit) {
        if (!hasNotificationPermission) {
            val activity = context.findActivity()
            if (activity != null) {
                // Check if we should show rationale first
                if (activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                    onShowRationale()
                } else {
                    // First time request - launch directly
                    onRequestPermission()
                }
            }
        }
        // Downloads are auto-started by ViewModel init when autoStartDownloads=true.
        // No need to manually call checkModels() here — the downloadsStarted
        // guard in the ViewModel prevents duplicate enqueuing.
    }
}

/**
 * Extension to find the current Activity from a Context.
 * Required for shouldShowRequestPermissionRationale API.
 */
private fun Context.findActivity(): Activity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is Activity) {
            return context
        }
        context = context.baseContext
    }
    return null
}
