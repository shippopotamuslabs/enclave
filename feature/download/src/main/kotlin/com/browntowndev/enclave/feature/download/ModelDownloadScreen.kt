package com.browntowndev.enclave.feature.download
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SignalWifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.ShimmerText
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveScaffold
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwitch
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveGlassBarColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveGlassEffect
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.util.FeatureFlags
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.domain.util.formatBytes
import com.browntowndev.enclave.feature.download.DownloadViewModel.FileProgressUiModel
import java.util.Locale

/**
 * Full-screen model download status page.
 * Automatically shown when models need to be downloaded.
 * Handles POST_NOTIFICATIONS permission for Android 13+ to ensure
 * foreground service notifications appear during background downloads.
 */
@Composable
fun ModelDownloadScreen(
    modelsResult: DownloadModelsResultUi?,
    errorMessage: String? = null,
    onReady: () -> Unit = {},
    refreshDownloadPlan: DownloadPlanRefresher? = null,
    viewModel: DownloadViewModel =
        hiltViewModel<DownloadViewModel, DownloadViewModel.Factory>(
            key = (modelsResult?.modelsToDownload ?: emptyList()).hashCode().toString(),
            creationCallback = { factory ->
                val safeModelsResult = modelsResult?.toDomain() ?: fallbackDownloadModelsResult()
                factory.create(
                    safeModelsResult,
                    errorMessage,
                    autoStartDownloads = true,
                    refreshDownloadPlan = refreshDownloadPlan,
                )
            },
        ),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // Track lifecycle for foreground state to prevent race condition with WorkManager foreground service
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> viewModel.onAppForegrounded()
                    Lifecycle.Event.ON_PAUSE -> viewModel.onAppBackgrounded()
                    else -> {}
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState == Lifecycle.State.RESUMED) {
            viewModel.onAppForegrounded()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Permission state for POST_NOTIFICATIONS (Android 13+)
    var hasNotificationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED,
        )
    }

    // Track if we should show rationale (user denied once, but can be shown again)
    var showRationale by remember { mutableStateOf(false) }

    // Permission launcher using native AndroidX API
    val permissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) { isGranted ->
            hasNotificationPermission = isGranted
            if (isGranted) {
                // Permission granted - trigger model check and download
                viewModel.schedulePendingDownloadCheck()
            } else {
                // Permission denied - check if we should show rationale
                val activity = context.findActivity()
                if (activity != null) {
                    showRationale = activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }

    // Request permission on first screen appearance (Android 13+)
    LaunchedEffect(Unit) {
        if (!hasNotificationPermission) {
            val activity = context.findActivity()
            if (activity != null) {
                // Check if we should show rationale first
                if (activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                    showRationale = true
                } else {
                    // First time request - launch directly
                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
        // Downloads are auto-started by ViewModel init when autoStartDownloads=true.
        // No need to manually call checkModels() here — the downloadsStarted
        // guard in the ViewModel prevents duplicate enqueuing.
    }

    // Navigate automatically only when no optional packs remain to be offered.
    LaunchedEffect(uiState.autoNavigateOnReady) {
        if (uiState.autoNavigateOnReady) {
            onReady()
        }
    }

    uiState.skipSheet?.let { sheet ->
        SkipOptionalPackBottomSheet(
            sheet = sheet,
            onRememberChange = viewModel::setRememberSkipDecision,
            onConfirm = viewModel::confirmSkipOptionalPack,
            onDismiss = viewModel::dismissSkipOptionalPackSheet,
        )
    }

    // Permission rationale dialog
    if (showRationale) {
        NotificationPermissionRationaleDialog(
            onRequestPermission = {
                showRationale = false
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            },
            onDismiss = {
                showRationale = false
                // User dismissed - still try to download but notifications won't show
                viewModel.schedulePendingDownloadCheck()
            },
        )
    }

    DownloadScreenContent(
        uiState = uiState,
        wifiOnly = uiState.wifiOnly,
        files = uiState.files,
        hasPermission = hasNotificationPermission,
        onPause = { viewModel.pauseDownloads() },
        onResume = { viewModel.resumeDownloads() },
        onCancel = { viewModel.cancelDownloads() },
        onRetry = { viewModel.retryFailed() },
        onWifiOnlyChange = { viewModel.setWifiOnly(it) },
        onDownloadOnMobileData = { viewModel.downloadOnMobileData() },
        onDownloadOptionalPack = viewModel::downloadOptionalPack,
        onRetryOptionalPack = viewModel::retryOptionalPack,
        onSkipOptionalPack = viewModel::requestSkipOptionalPack,
        onContinue = onReady,
    )
}

/** Empty scan result used when no models-result argument was supplied (ENC-781). */
private fun fallbackDownloadModelsResult(): DownloadModelsResult =
    DownloadModelsResult(
        allModels = emptyMap(),
        modelsToDownload = emptyList(),
        scanResult =
            ModelScanResult(
                missingModels = emptyList(),
                partialDownloads = emptyMap(),
                allValid = true,
            ),
    )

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
    wifiOnly: Boolean,
    files: List<FileProgressUiModel>,
    hasPermission: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onWifiOnlyChange: (Boolean) -> Unit,
    onDownloadOnMobileData: () -> Unit = {},
    onDownloadOptionalPack: (String) -> Unit = {},
    onRetryOptionalPack: (String) -> Unit = {},
    onSkipOptionalPack: (String) -> Unit = {},
    onContinue: () -> Unit = {},
) {
    EnclaveTabScaffold(
        horizontalPadding = 16.dp,
        overlayBottomBar = true,
        bottomBar = {
            DownloadControls(
                status = uiState.status,
                wifiOnly = wifiOnly,
                canContinue = uiState.canContinue,
                onPause = onPause,
                onResume = onResume,
                onCancel = onCancel,
                onRetry = onRetry,
                onWifiOnlyChange = onWifiOnlyChange,
                onDownloadOnMobileData = onDownloadOnMobileData,
                onContinue = onContinue,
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
            // Header
            DownloadHeader(
                status = uiState.status,
                progress = { uiState.overallProgress },
                postProcessProgress = uiState.postProcessProgress,
                modelsComplete = uiState.modelsComplete,
                modelsTotal = uiState.modelsTotal,
                speedMBs = uiState.currentSpeedMBs,
                eta = uiState.estimatedTimeRemaining,
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Essentials & optional packs list
            FileProgressList(
                files = files,
                optionalPacks = uiState.optionalPacks,
                downloadStatus = uiState.status,
                postProcessProgress = uiState.postProcessProgress,
                onDownloadOptionalPack = onDownloadOptionalPack,
                onRetryOptionalPack = onRetryOptionalPack,
                onSkipOptionalPack = onSkipOptionalPack,
                modifier = Modifier.weight(1f),
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Error message
            uiState.errorMessage?.let { error ->
                ErrorBanner(
                    message = error,
                    onRetry = onRetry,
                )
            }

            // Background download notice
            BackgroundNotice(hasPermission = hasPermission)
        }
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

@Composable
internal fun DownloadHeader(
    status: DownloadStatusUi,
    progress: () -> Float,
    postProcessProgress: Float?,
    modelsComplete: Int,
    modelsTotal: Int,
    speedMBs: Double?,
    eta: String?,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Icon
        Icon(
            imageVector = Icons.Default.CloudDownload,
            contentDescription = "Download status",
            modifier = Modifier.size(64.dp),
            tint = EnclaveThemeAccessor.colors.accent,
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Title
        Text(
            text =
                when (status) {
                    DownloadStatusUi.CHECKING -> "Checking for models..."
                    DownloadStatusUi.WIFI_BLOCKED -> "Waiting for Wi-Fi..."
                    DownloadStatusUi.DOWNLOADING -> "Downloading Models"
                    DownloadStatusUi.FINALIZING -> "Extracting model files..."
                    DownloadStatusUi.PAUSED -> "Downloads Paused"
                    DownloadStatusUi.ERROR -> "Download Error"
                    DownloadStatusUi.IDLE -> "Models Ready"
                    DownloadStatusUi.READY -> "Models Ready"
                },
            style = EnclaveThemeAccessor.spec.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )

        Spacer(modifier = Modifier.height(8.dp))

        val headerProgress =
            if (status == DownloadStatusUi.FINALIZING) {
                postProcessProgress ?: progress()
            } else {
                progress()
            }

        // Progress
        if (status == DownloadStatusUi.CHECKING || status == DownloadStatusUi.WIFI_BLOCKED) {
            LinearProgressIndicator(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(12.dp)
                        .clip(EnclaveThemeAccessor.shapes.pillShape),
                trackColor = EnclaveThemeAccessor.colors.surfaceSunken,
            )
        } else {
            val animatedProgress by animateFloatAsState(
                targetValue = headerProgress,
                animationSpec = tween(durationMillis = 200, easing = LinearEasing),
                label = "progress",
            )

            LinearProgressIndicator(
                progress = { animatedProgress },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(12.dp)
                        .clip(EnclaveThemeAccessor.shapes.pillShape),
                trackColor = EnclaveThemeAccessor.colors.surfaceSunken,
                strokeCap = StrokeCap.Butt,
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Stats row
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "$modelsComplete of $modelsTotal models",
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )

            Text(
                text = "${(headerProgress * 100).toInt()}%",
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = EnclaveThemeAccessor.colors.accent,
            )
        }

        // Speed and ETA
        if (status == DownloadStatusUi.DOWNLOADING && (speedMBs != null || eta != null)) {
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
            ) {
                speedMBs?.let {
                    Text(
                        text = String.format(Locale.US, "%.1f MB/s", it),
                        style = EnclaveThemeAccessor.spec.typography.bodySmall,
                        color = EnclaveThemeAccessor.colors.textMuted,
                    )
                }
                if (speedMBs != null && eta != null) {
                    Text(
                        text = " • ",
                        style = EnclaveThemeAccessor.spec.typography.bodySmall,
                        color = EnclaveThemeAccessor.colors.textMuted,
                    )
                }
                eta?.let {
                    Text(
                        text = "ETA: $it",
                        style = EnclaveThemeAccessor.spec.typography.bodySmall,
                        color = EnclaveThemeAccessor.colors.textMuted,
                    )
                }
            }
        }
    }
}

@Stable
@Composable
private fun FileProgressList(
    files: List<FileProgressUiModel>,
    optionalPacks: List<OptionalPackUiModel> = emptyList(),
    downloadStatus: DownloadStatusUi,
    postProcessProgress: Float?,
    onDownloadOptionalPack: (String) -> Unit = {},
    onRetryOptionalPack: (String) -> Unit = {},
    onSkipOptionalPack: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (files.isEmpty() && optionalPacks.isEmpty()) {
        Box(
            modifier = modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "Waiting for model configuration...",
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
                textAlign = TextAlign.Center,
            )
        }
    } else {
        LazyColumn(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (files.isNotEmpty()) {
                if (optionalPacks.isNotEmpty()) {
                    item(key = "essentials-header") {
                        DownloadSectionHeader(
                            title = "Essentials",
                            subtitle = "Required for core app features",
                        )
                    }
                }
                items(
                    items = files,
                    key = { it.sha256 },
                ) { file ->
                    FileProgressItem(
                        file = file,
                        progress = { file.progress },
                        downloadStatus = downloadStatus,
                        postProcessProgress = postProcessProgress,
                    )
                }
            }
            if (optionalPacks.isNotEmpty()) {
                item(key = "optionals-header") {
                    DownloadSectionHeader(
                        title = "Optional models",
                        subtitle = "Download only what you want; you can continue anytime once essentials finish",
                    )
                }
                items(
                    items = optionalPacks,
                    key = { "optional-${it.packId}" },
                ) { pack ->
                    OptionalPackCard(
                        pack = pack,
                        onDownload = { onDownloadOptionalPack(pack.packId) },
                        onRetry = { onRetryOptionalPack(pack.packId) },
                        onSkip = { onSkipOptionalPack(pack.packId) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun FileProgressItem(
    file: FileProgressUiModel,
    progress: () -> Float,
    downloadStatus: DownloadStatusUi,
    postProcessProgress: Float?,
) {
    val isPostProcessing =
        downloadStatus == DownloadStatusUi.FINALIZING &&
            file.filename.endsWith(".zip", ignoreCase = true)
    val statusColor by animateColorAsState(
        targetValue = fileProgressStatusColor(file.status),
        label = "statusColor",
    )

    EnclavePanel(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
        ) {
            FileProgressItemHeader(
                file = file,
                isPostProcessing = isPostProcessing,
                statusColor = statusColor,
            )
            if (isPostProcessing) {
                FileProgressPostProcessingSection(
                    file = file,
                    postProcessProgress = postProcessProgress,
                )
            } else {
                FileProgressDownloadSection(
                    file = file,
                    progress = progress,
                )
            }
        }
    }
}

@Composable
private fun FileProgressItemHeader(
    file: FileProgressUiModel,
    isPostProcessing: Boolean,
    statusColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = fileProgressIcon(file.status, isPostProcessing),
            contentDescription = fileProgressContentDescription(file.status, isPostProcessing),
            tint =
                if (isPostProcessing) {
                    EnclaveThemeAccessor.colors.accent
                } else {
                    statusColor
                },
            modifier = Modifier.size(24.dp),
        )

        Spacer(modifier = Modifier.width(12.dp))

        Text(
            text = file.displayName,
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        if (isPostProcessing) {
            ShimmerText(
                text = "Processing...",
                baseColor = EnclaveThemeAccessor.colors.accent,
                highlightColor = EnclaveThemeAccessor.colors.accent.copy(alpha = 0.35f),
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
            )
        } else {
            Text(
                text = fileProgressHeaderLabel(file),
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = statusColor,
            )
        }
    }
}

@Composable
private fun FileProgressPostProcessingSection(
    file: FileProgressUiModel,
    postProcessProgress: Float?,
) {
    Spacer(modifier = Modifier.height(8.dp))
    ShimmerText(
        text = "Unzipping...",
        baseColor = EnclaveThemeAccessor.colors.textMuted,
        highlightColor = EnclaveThemeAccessor.colors.textMuted.copy(alpha = 0.35f),
        style = EnclaveThemeAccessor.spec.typography.bodySmall,
    )
    postProcessProgress?.let { extractedProgress ->
        Spacer(modifier = Modifier.height(8.dp))
        val animatedExtractProgress by animateFloatAsState(
            targetValue = extractedProgress,
            animationSpec = tween(durationMillis = 200, easing = LinearEasing),
            label = "extractProgress",
        )
        LinearProgressIndicator(
            progress = { animatedExtractProgress },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(EnclaveThemeAccessor.shapes.pillShape),
            trackColor = EnclaveThemeAccessor.colors.surfaceSunken,
            strokeCap = StrokeCap.Butt,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text =
                "${formatBytes((file.totalBytes * extractedProgress).toLong())} / ${formatBytes(file.totalBytes)}",
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

@Composable
private fun FileProgressDownloadSection(
    file: FileProgressUiModel,
    progress: () -> Float,
) {
    if (file.status != FileStatusUi.DOWNLOADING &&
        file.status != FileStatusUi.PAUSED &&
        file.status != FileStatusUi.FAILED
    ) {
        return
    }

    if (file.status == FileStatusUi.FAILED) {
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Download failed. Use Retry below or check your connection.",
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.error,
        )
    }

    if (file.status != FileStatusUi.FAILED) {
        Spacer(modifier = Modifier.height(8.dp))

        val animatedProgress by animateFloatAsState(
            targetValue = progress(),
            animationSpec = tween(durationMillis = 200, easing = LinearEasing),
            label = "fileProgress",
        )

        LinearProgressIndicator(
            progress = { animatedProgress },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(EnclaveThemeAccessor.shapes.pillShape),
            trackColor = EnclaveThemeAccessor.colors.surfaceSunken,
            strokeCap = StrokeCap.Butt,
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = "${formatBytes(file.bytesDownloaded)} / ${formatBytes(file.totalBytes)}",
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

@Composable
private fun fileProgressStatusColor(status: FileStatusUi): Color =
    when (status) {
        FileStatusUi.COMPLETE -> EnclaveThemeAccessor.colors.accent
        FileStatusUi.FAILED -> EnclaveThemeAccessor.colors.error
        FileStatusUi.DOWNLOADING -> EnclaveThemeAccessor.colors.accent
        FileStatusUi.PAUSED -> EnclaveThemeAccessor.colors.surfaceSunken
        FileStatusUi.QUEUED -> EnclaveThemeAccessor.colors.borderSubtle
    }

private fun fileProgressIcon(
    status: FileStatusUi,
    isPostProcessing: Boolean,
): ImageVector =
    when {
        isPostProcessing -> Icons.Default.CloudDownload
        status == FileStatusUi.COMPLETE -> Icons.Default.CheckCircle
        status == FileStatusUi.FAILED -> Icons.Default.Error
        status == FileStatusUi.DOWNLOADING -> Icons.Default.CloudDownload
        status == FileStatusUi.PAUSED -> Icons.Default.Pause
        else -> Icons.Default.CloudDownload
    }

private fun fileProgressContentDescription(
    status: FileStatusUi,
    isPostProcessing: Boolean,
): String =
    when {
        isPostProcessing -> "Unzipping model pack"
        status == FileStatusUi.COMPLETE -> "Download complete"
        status == FileStatusUi.FAILED -> "Download failed"
        status == FileStatusUi.DOWNLOADING -> "Currently downloading"
        status == FileStatusUi.PAUSED -> "Download paused"
        else -> "Queued for download"
    }

private fun fileProgressHeaderLabel(file: FileProgressUiModel): String =
    when (file.status) {
        FileStatusUi.COMPLETE -> "Complete"
        FileStatusUi.FAILED -> "Failed"
        FileStatusUi.DOWNLOADING ->
            file.speedMBs?.let { String.format(Locale.US, "%.1f MB/s", it) } ?: "Downloading..."
        FileStatusUi.PAUSED -> "Paused"
        FileStatusUi.QUEUED -> "Waiting..."
    }

@Composable
internal fun DownloadControls(
    status: DownloadStatusUi,
    wifiOnly: Boolean,
    canContinue: Boolean = false,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onWifiOnlyChange: (Boolean) -> Unit,
    onDownloadOnMobileData: () -> Unit = {},
    onContinue: () -> Unit = {},
) {
    val allowCancel = FeatureFlags.ALLOW_CANCEL_DOWNLOAD
    val spec = EnclaveThemeAccessor.spec

    // Glass bottom chrome (ENC-441, Glass Bars Gospel §8.7 bottom-bar
    // style): under an active glass host + Tonal the bar blurs the content
    // scrolling beneath it (spec bottomBar: 20.dp blur, surfaceRaised @75%,
    // noise 0.5); solid `surfaceRaised` otherwise (Neo carve-out, no host).
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .enclaveGlassEffect(spec.glass.bottomBar)
                .background(enclaveGlassBarColor(spec.colors.surfaceRaised))
                .navigationBarsPadding() // Ensure controls sit above system navigation bar in edge-to-edge mode
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // WiFi-only toggle (Always visible) - Full row is clickable with 48dp min touch target
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = wifiOnly,
                        onValueChange = onWifiOnlyChange,
                        role = Role.Switch,
                    ).padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "Download on Wi-Fi only",
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            )
            Spacer(modifier = Modifier.width(8.dp))
            EnclaveSwitch(
                checked = wifiOnly,
                onCheckedChange = null, // Handled by parent toggleable
            )
        }

        // Action buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                canContinue -> {
                    EnclavePrimaryButton(
                        text = "Continue",
                        onClick = onContinue,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                status == DownloadStatusUi.DOWNLOADING ||
                    status == DownloadStatusUi.FINALIZING
                -> {
                    if (allowCancel) {
                        EnclaveSecondaryButton(
                            text = "Cancel",
                            onClick = onCancel,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    EnclavePrimaryButton(
                        text = "Pause",
                        onClick = onPause,
                        modifier = Modifier.weight(1f),
                        icon = Icons.Default.Pause,
                    )
                }
                status == DownloadStatusUi.PAUSED -> {
                    if (allowCancel) {
                        EnclaveSecondaryButton(
                            text = "Cancel",
                            onClick = onCancel,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    EnclavePrimaryButton(
                        text = "Resume",
                        onClick = onResume,
                        modifier = Modifier.weight(1f),
                        icon = Icons.Default.PlayArrow,
                    )
                }
                status == DownloadStatusUi.WIFI_BLOCKED -> {
                    if (allowCancel) {
                        EnclaveSecondaryButton(
                            text = "Cancel",
                            onClick = onCancel,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    EnclavePrimaryButton(
                        text = "Use Mobile Data",
                        onClick = onDownloadOnMobileData,
                        modifier = Modifier.weight(1f),
                        icon = Icons.Default.SignalWifiOff,
                    )
                }
                status == DownloadStatusUi.ERROR -> {
                    EnclavePrimaryButton(
                        text = "Retry All",
                        onClick = onRetry,
                        modifier = Modifier.fillMaxWidth(),
                        icon = Icons.Default.Refresh,
                    )
                }
                else -> {
                    if (status != DownloadStatusUi.READY &&
                        status != DownloadStatusUi.FINALIZING &&
                        allowCancel
                    ) {
                        EnclaveSecondaryButton(
                            text = "Cancel",
                            onClick = onCancel,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ErrorBanner(
    message: String,
    onRetry: () -> Unit,
) {
    EnclavePanel(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.Error,
                contentDescription = "Error",
                tint = EnclaveThemeAccessor.colors.error,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = message,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.error,
                modifier = Modifier.weight(1f),
            )
            EnclaveTextButton(text = "Retry", onClick = onRetry)
        }
    }
}

@Composable
internal fun BackgroundNotice(hasPermission: Boolean) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Default.CloudDownload,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint =
                if (hasPermission) {
                    EnclaveThemeAccessor.colors.textMuted
                } else {
                    EnclaveThemeAccessor.colors.error
                },
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text =
                if (hasPermission) {
                    "Downloads continue in background via notification"
                } else {
                    "Enable notifications for background download progress"
                },
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color =
                if (hasPermission) {
                    EnclaveThemeAccessor.colors.textMuted
                } else {
                    EnclaveThemeAccessor.colors.error
                },
        )
    }
}

/**
 * Dialog shown when user has previously denied notification permission.
 * Explains why the permission is needed for background download progress.
 */
@Composable
internal fun NotificationPermissionRationaleDialog(
    onRequestPermission: () -> Unit,
    onDismiss: () -> Unit,
) {
    EnclaveAlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.CloudDownload,
                contentDescription = "Notifications",
                tint = EnclaveThemeAccessor.colors.accent,
            )
        },
        title = {
            Text("Enable Download Notifications")
        },
        text = {
            Text(
                "Enclave needs notification permission to show download progress when the app is " +
                    "in the background. This allows you to monitor AI model downloads even when you switch " +
                    "to other apps.\n\nYour notification will show real-time progress, speed, and ETA for the download.",
            )
        },
        confirmButton = {
            EnclavePrimaryButton(text = "Enable Notifications", onClick = onRequestPermission)
        },
        dismissButton = {
            EnclaveTextButton(text = "Not Now", onClick = onDismiss)
        },
    )
}
// ==================== PREVIEWS ====================

private val fakeFilesAllDownloading =
    listOf(
        FileProgressUiModel(
            filename = "model-qwen3-8b.gguf",
            sha256 = "sha256-qwen3-8b",
            displayName = "Qwen 3 8B",
            bytesDownloaded = 2_500_000_000L,
            totalBytes = 5_000_000_000L,
            status = FileStatusUi.DOWNLOADING,
            speedMBs = 12.4,
        ),
        FileProgressUiModel(
            filename = "model-embeddings.gguf",
            sha256 = "sha256-embeddings",
            displayName = "Embeddings",
            bytesDownloaded = 800_000_000L,
            totalBytes = 2_000_000_000L,
            status = FileStatusUi.DOWNLOADING,
            speedMBs = 8.2,
        ),
        FileProgressUiModel(
            filename = "model-tokenizer.gguf",
            sha256 = "sha256-tokenizer",
            displayName = "Tokenizer",
            bytesDownloaded = 0L,
            totalBytes = 500_000_000L,
            status = FileStatusUi.QUEUED,
            speedMBs = null,
        ),
    )

private val fakeFilesMixedStates =
    listOf(
        FileProgressUiModel(
            filename = "model-qwen3-8b.gguf",
            sha256 = "sha256-qwen3-8b",
            displayName = "Qwen 3 8B",
            bytesDownloaded = 5_000_000_000L,
            totalBytes = 5_000_000_000L,
            status = FileStatusUi.COMPLETE,
            speedMBs = null,
        ),
        FileProgressUiModel(
            filename = "model-embeddings.gguf",
            sha256 = "sha256-embeddings",
            displayName = "Embeddings",
            bytesDownloaded = 1_500_000_000L,
            totalBytes = 2_000_000_000L,
            status = FileStatusUi.DOWNLOADING,
            speedMBs = 15.7,
        ),
        FileProgressUiModel(
            filename = "model-tokenizer.gguf",
            sha256 = "sha256-tokenizer",
            displayName = "Tokenizer",
            bytesDownloaded = 0L,
            totalBytes = 500_000_000L,
            status = FileStatusUi.FAILED,
            speedMBs = null,
        ),
        FileProgressUiModel(
            filename = "model-vision.gguf",
            sha256 = "sha256-vision",
            displayName = "Vision Encoder",
            bytesDownloaded = 400_000_000L,
            totalBytes = 1_200_000_000L,
            status = FileStatusUi.PAUSED,
            speedMBs = null,
        ),
    )

private val fakeFilesAllComplete =
    listOf(
        FileProgressUiModel(
            filename = "model-qwen3-8b.gguf",
            sha256 = "sha256-qwen3-8b",
            displayName = "Qwen 3 8B",
            bytesDownloaded = 5_000_000_000L,
            totalBytes = 5_000_000_000L,
            status = FileStatusUi.COMPLETE,
            speedMBs = null,
        ),
        FileProgressUiModel(
            filename = "model-embeddings.gguf",
            sha256 = "sha256-embeddings",
            displayName = "Embeddings",
            bytesDownloaded = 2_000_000_000L,
            totalBytes = 2_000_000_000L,
            status = FileStatusUi.COMPLETE,
            speedMBs = null,
        ),
        FileProgressUiModel(
            filename = "model-tokenizer.gguf",
            sha256 = "sha256-tokenizer",
            displayName = "Tokenizer",
            bytesDownloaded = 500_000_000L,
            totalBytes = 500_000_000L,
            status = FileStatusUi.COMPLETE,
            speedMBs = null,
        ),
    )

@Preview(name = "Downloading - Multiple Files")
@Composable
private fun PreviewDownloadHeaderDownloading() {
    EnclaveTheme {
        EnclaveScaffold { padding ->
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(16.dp),
            ) {
                DownloadHeader(
                    status = DownloadStatusUi.DOWNLOADING,
                    progress = { 0.65f },
                    postProcessProgress = null,
                    modelsComplete = 1,
                    modelsTotal = 3,
                    speedMBs = 12.4,
                    eta = "5 min",
                )
                Spacer(modifier = Modifier.height(24.dp))
                FileProgressList(
                    files = fakeFilesAllDownloading,
                    downloadStatus = DownloadStatusUi.DOWNLOADING,
                    postProcessProgress = null,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Preview(name = "Mixed States")
@Composable
private fun PreviewDownloadMixedStates() {
    EnclaveTheme {
        EnclaveScaffold { padding ->
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(16.dp),
            ) {
                DownloadHeader(
                    status = DownloadStatusUi.DOWNLOADING,
                    progress = { 0.72f },
                    postProcessProgress = null,
                    modelsComplete = 1,
                    modelsTotal = 4,
                    speedMBs = 15.7,
                    eta = "3 min",
                )
                Spacer(modifier = Modifier.height(24.dp))
                FileProgressList(
                    files = fakeFilesMixedStates,
                    downloadStatus = DownloadStatusUi.DOWNLOADING,
                    postProcessProgress = null,
                    modifier = Modifier.weight(1f),
                )
                ErrorBanner(
                    message = "Failed to download Tokenizer: Network timeout",
                    onRetry = {},
                )
            }
        }
    }
}

@Preview(name = "Checking Status")
@Composable
private fun PreviewDownloadChecking() {
    EnclaveTheme {
        EnclaveScaffold { padding ->
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(16.dp),
            ) {
                DownloadHeader(
                    status = DownloadStatusUi.CHECKING,
                    progress = { 0f },
                    postProcessProgress = null,
                    modelsComplete = 0,
                    modelsTotal = 3,
                    speedMBs = null,
                    eta = null,
                )
            }
        }
    }
}

@Preview(name = "Paused")
@Composable
private fun PreviewDownloadPaused() {
    EnclaveTheme {
        EnclaveScaffold { padding ->
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(16.dp),
            ) {
                DownloadHeader(
                    status = DownloadStatusUi.PAUSED,
                    progress = { 0.42f },
                    postProcessProgress = null,
                    modelsComplete = 1,
                    modelsTotal = 3,
                    speedMBs = null,
                    eta = null,
                )
                Spacer(modifier = Modifier.height(24.dp))
                FileProgressList(
                    files = fakeFilesMixedStates,
                    downloadStatus = DownloadStatusUi.DOWNLOADING,
                    postProcessProgress = null,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Preview(name = "Error State")
@Composable
private fun PreviewDownloadError() {
    EnclaveTheme {
        EnclaveScaffold { padding ->
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(16.dp),
            ) {
                DownloadHeader(
                    status = DownloadStatusUi.ERROR,
                    progress = { 0.35f },
                    postProcessProgress = null,
                    modelsComplete = 0,
                    modelsTotal = 3,
                    speedMBs = null,
                    eta = null,
                )
                Spacer(modifier = Modifier.height(24.dp))
                FileProgressList(
                    files = fakeFilesMixedStates,
                    downloadStatus = DownloadStatusUi.DOWNLOADING,
                    postProcessProgress = null,
                    modifier = Modifier.weight(1f),
                )
                ErrorBanner(
                    message = "Connection lost: Please check your internet connection",
                    onRetry = {},
                )
            }
        }
    }
}

@Preview(name = "Complete")
@Composable
private fun PreviewDownloadComplete() {
    EnclaveTheme {
        EnclaveScaffold { padding ->
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(16.dp),
            ) {
                DownloadHeader(
                    status = DownloadStatusUi.READY,
                    progress = { 1f },
                    postProcessProgress = 1f,
                    modelsComplete = 3,
                    modelsTotal = 3,
                    speedMBs = null,
                    eta = null,
                )
                Spacer(modifier = Modifier.height(24.dp))
                FileProgressList(
                    files = fakeFilesAllComplete,
                    downloadStatus = DownloadStatusUi.READY,
                    postProcessProgress = 1f,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Preview(name = "File States")
@Composable
private fun PreviewFileProgressItems() {
    EnclaveTheme {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Downloading", style = EnclaveThemeAccessor.spec.typography.titleMedium, fontWeight = FontWeight.Bold)
            FileProgressItem(
                file =
                    FileProgressUiModel(
                        filename = "model.gguf",
                        sha256 = "sha256-1",
                        displayName = "Qwen 3 8B",
                        bytesDownloaded = 2_500_000_000L,
                        totalBytes = 5_000_000_000L,
                        status = FileStatusUi.DOWNLOADING,
                        speedMBs = 12.4,
                    ),
                progress = { 0.5f },
                downloadStatus = DownloadStatusUi.DOWNLOADING,
                postProcessProgress = null,
            )

            Text("Complete", style = EnclaveThemeAccessor.spec.typography.titleMedium, fontWeight = FontWeight.Bold)
            FileProgressItem(
                file =
                    FileProgressUiModel(
                        filename = "model.gguf",
                        sha256 = "sha256-2",
                        displayName = "Embeddings",
                        bytesDownloaded = 2_000_000_000L,
                        totalBytes = 2_000_000_000L,
                        status = FileStatusUi.COMPLETE,
                        speedMBs = null,
                    ),
                progress = { 1f },
                downloadStatus = DownloadStatusUi.READY,
                postProcessProgress = null,
            )
            FileProgressItem(
                file = FileProgressUiModel("model.gguf", "sha256-3", "Tokenizer", 150_000_000L, 500_000_000L, FileStatusUi.FAILED, null),
                progress = { 0.3f },
                downloadStatus = DownloadStatusUi.DOWNLOADING,
                postProcessProgress = null,
            )
            FileProgressItem(
                file =
                    FileProgressUiModel(
                        filename = "model.gguf",
                        sha256 = "sha256-4",
                        displayName = "Vision Encoder",
                        bytesDownloaded = 400_000_000L,
                        totalBytes = 1_200_000_000L,
                        status = FileStatusUi.PAUSED,
                        speedMBs = null,
                    ),
                progress = { 0.33f },
                downloadStatus = DownloadStatusUi.DOWNLOADING,
                postProcessProgress = null,
            )
            FileProgressItem(
                file = FileProgressUiModel("model.gguf", "sha256-5", "Large Model", 0L, 8_000_000_000L, FileStatusUi.QUEUED, null),
                progress = { 0f },
                downloadStatus = DownloadStatusUi.DOWNLOADING,
                postProcessProgress = null,
            )
        }
    }
}

@Preview(name = "Long ETA")
@Composable
private fun PreviewDownloadLongETA() {
    EnclaveTheme {
        EnclaveScaffold { padding ->
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(16.dp),
            ) {
                DownloadHeader(
                    status = DownloadStatusUi.DOWNLOADING,
                    progress = { 0.15f },
                    postProcessProgress = null,
                    modelsComplete = 0,
                    modelsTotal = 5,
                    speedMBs = 2.3,
                    eta = "1.8 hours",
                )
            }
        }
    }
}

@Preview(name = "Background Notice")
@Composable
private fun PreviewBackgroundNotice() {
    EnclaveTheme {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("With Permission", style = EnclaveThemeAccessor.spec.typography.titleMedium)
            BackgroundNotice(hasPermission = true)
            EnclaveDivider()
            Text("Without Permission", style = EnclaveThemeAccessor.spec.typography.titleMedium)
            BackgroundNotice(hasPermission = false)
        }
    }
}

@Preview(name = "Notification Permission Dialog")
@Composable
private fun PreviewNotificationPermissionDialog() {
    EnclaveTheme {
        NotificationPermissionRationaleDialog(onRequestPermission = {}, onDismiss = {})
    }
}
