package com.browntowndev.enclave.feature.download

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.core.ui.theme.rememberGlassHazeState
import com.browntowndev.enclave.feature.download.DownloadViewModel.FileProgressUiModel
import dev.chrisbanes.haze.hazeSource

/**
 * ENC-441 glass bottom chrome goldens for the model download route, in
 * three scenes:
 *
 * - [DownloadControlsGlassScene]: the production `DownloadControls` over
 *   colored bands registered as the haze source (ENC-425 pattern). The
 *   Tonal solid pair has no glass host (solid bar); the TonalGlass pair
 *   wraps the scene in `EnclaveGlassHost` so the bar glazes over the
 *   bands; the Neo pair is hosted too, pinning the spec carve-out (glass
 *   disabled, bar opaque).
 * - [DownloadScreenHostedSample]: the production `DownloadScreenContent`
 *   under `EnclaveGlassHost` (the DownloadNavGraph wiring), both families
 *   x Light/Dark — Tonal exercises the bottom-overlay seam (content as
 *   haze source, measured bottom clearance), Neo renders solid in-flow.
 * - The notification-permission rationale dialog on the canonical
 *   `EnclaveAlertDialog` chrome, both families x Light/Dark.
 *
 * Robolectric goldens prove tint/translucency, not a real blur of detailed
 * content; the blur itself is exercised on device.
 */
@PreviewTest
@Preview(name = "DownloadControls Tonal Light", showBackground = true)
@Composable
fun DownloadControlsTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        DownloadControlsGlassScene(useHost = false)
    }
}

@PreviewTest
@Preview(name = "DownloadControls Tonal Dark", showBackground = true)
@Composable
fun DownloadControlsTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        DownloadControlsGlassScene(useHost = false)
    }
}

@PreviewTest
@Preview(name = "DownloadControls Neo Light", showBackground = true)
@Composable
fun DownloadControlsNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DownloadControlsGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "DownloadControls Neo Dark", showBackground = true)
@Composable
fun DownloadControlsNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DownloadControlsGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "DownloadControls Tonal Glass Light", showBackground = true)
@Composable
fun DownloadControlsTonalGlassLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        DownloadControlsGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "DownloadControls Tonal Glass Dark", showBackground = true)
@Composable
fun DownloadControlsTonalGlassDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        DownloadControlsGlassScene(useHost = true)
    }
}

@PreviewTest
@Preview(name = "DownloadScreen Tonal Light", showBackground = true)
@Composable
fun DownloadScreenTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        DownloadScreenHostedSample()
    }
}

@PreviewTest
@Preview(name = "DownloadScreen Tonal Dark", showBackground = true)
@Composable
fun DownloadScreenTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        DownloadScreenHostedSample()
    }
}

@PreviewTest
@Preview(name = "DownloadScreen Neo Light", showBackground = true)
@Composable
fun DownloadScreenNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DownloadScreenHostedSample()
    }
}

@PreviewTest
@Preview(name = "DownloadScreen Neo Dark", showBackground = true)
@Composable
fun DownloadScreenNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DownloadScreenHostedSample()
    }
}

@PreviewTest
@Preview(name = "DownloadDialog Tonal Light", showBackground = true)
@Composable
fun DownloadDialogTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        NotificationPermissionRationaleDialog(onRequestPermission = {}, onDismiss = {})
    }
}

@PreviewTest
@Preview(name = "DownloadDialog Tonal Dark", showBackground = true)
@Composable
fun DownloadDialogTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        NotificationPermissionRationaleDialog(onRequestPermission = {}, onDismiss = {})
    }
}

@PreviewTest
@Preview(name = "DownloadDialog Neo Light", showBackground = true)
@Composable
fun DownloadDialogNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        NotificationPermissionRationaleDialog(onRequestPermission = {}, onDismiss = {})
    }
}

@PreviewTest
@Preview(name = "DownloadDialog Neo Dark", showBackground = true)
@Composable
fun DownloadDialogNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        NotificationPermissionRationaleDialog(onRequestPermission = {}, onDismiss = {})
    }
}

@Composable
private fun DownloadControlsGlassScene(useHost: Boolean) {
    val content: @Composable () -> Unit = {
        Box(modifier = Modifier.width(360.dp).height(520.dp)) {
            val hazeState = if (useHost) rememberGlassHazeState() else null
            DownloadGlassBands(
                modifier =
                    Modifier.then(
                        if (hazeState != null) Modifier.hazeSource(state = hazeState) else Modifier,
                    ),
                bandHeights = listOf(174.dp, 174.dp, 172.dp),
            )
            Column(modifier = Modifier.fillMaxSize()) {
                Spacer(modifier = Modifier.weight(1f))
                // Mirror the scaffold's content-color provision in production
                // (EnclaveScaffold sets textPrimary); the bare scene would
                // otherwise leave the toggle label on the default black.
                CompositionLocalProvider(
                    LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
                ) {
                    DownloadControls(
                        status = DownloadStatusUi.DOWNLOADING,
                        wifiOnly = true,
                        onPause = {},
                        onResume = {},
                        onCancel = {},
                        onRetry = {},
                        onWifiOnlyChange = {},
                        onDownloadOnMobileData = {},
                    )
                }
            }
        }
    }
    if (useHost) {
        EnclaveGlassHost(content = content)
    } else {
        content()
    }
}

private val DownloadGlassBandColors =
    listOf(
        Color(0xFFE5484D),
        Color(0xFF3E63DD),
        Color(0xFF30A46C),
    )

@Composable
private fun DownloadGlassBands(
    modifier: Modifier = Modifier,
    bandHeights: List<androidx.compose.ui.unit.Dp>,
) {
    Column(modifier = modifier.fillMaxSize()) {
        bandHeights.forEachIndexed { index, bandHeight ->
            Box(Modifier.fillMaxWidth().height(bandHeight).background(DownloadGlassBandColors[index]))
        }
    }
}

@Composable
private fun DownloadScreenHostedSample() {
    EnclaveGlassHost {
        Box(modifier = Modifier.width(360.dp).height(640.dp)) {
            DownloadScreenContent(
                uiState = DownloadUiState(
                        status = DownloadStatusUi.DOWNLOADING,
                        overallProgress = 0.72f,
                        modelsTotal = 4,
                        modelsComplete = 1,
                        currentSpeedMBs = 15.7,
                        estimatedTimeRemaining = "3 min",
                        errorMessage = "Failed to download Tokenizer: Network timeout",
                        wifiOnly = true,
                        files =
                            listOf(
                                FileProgressUiModel(
                                    filename = "model-qwen3-8b.gguf",
                                    sha256 = "sha256-qwen3-8b",
                                    displayName = "Qwen 3 8B",
                                    bytesDownloaded = 5_000_000_000L,
                                    totalBytes = 5_000_000_000L,
                                    status = FileStatusUi.COMPLETE,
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
                                ),
                            ),
                    ),
                hasPermission = true,
                actions =
                    DownloadActions(
                        onReady = {},
                        onSchedulePendingDownloadCheck = {},
                        onPauseDownloads = {},
                        onResumeDownloads = {},
                        onCancelDownloads = {},
                        onRetryFailed = {},
                        onWifiOnlyChange = {},
                        onDownloadOnMobileData = {},
                        onDownloadOptionalPack = {},
                        onRetryOptionalPack = {},
                        onSkipOptionalPack = {},
                        onSetRememberSkipDecision = {},
                        onConfirmSkipOptionalPack = {},
                        onDismissSkipOptionalPackSheet = {},
                    ),
            )
        }
    }
}
