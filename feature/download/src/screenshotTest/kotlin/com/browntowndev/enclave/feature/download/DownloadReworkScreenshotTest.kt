package com.browntowndev.enclave.feature.download

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.feature.download.DownloadViewModel.FileProgressUiModel

@PreviewTest
@Preview(name = "DownloadRework Tonal Light", showBackground = true)
@Composable
fun DownloadReworkTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        DownloadReworkSample()
    }
}

@PreviewTest
@Preview(name = "DownloadRework Tonal Dark", showBackground = true)
@Composable
fun DownloadReworkTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        DownloadReworkSample()
    }
}

@PreviewTest
@Preview(name = "DownloadRework Neo Light", showBackground = true)
@Composable
fun DownloadReworkNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DownloadReworkSample()
    }
}

@PreviewTest
@Preview(name = "DownloadRework Neo Dark", showBackground = true)
@Composable
fun DownloadReworkNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DownloadReworkSample()
    }
}

@PreviewTest
@Preview(name = "SkipOptionalSheet Tonal Light", showBackground = true)
@Composable
fun SkipOptionalSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SkipOptionalSheetSample()
    }
}

@PreviewTest
@Preview(name = "SkipOptionalSheet Tonal Dark", showBackground = true)
@Composable
fun SkipOptionalSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SkipOptionalSheetSample()
    }
}

@PreviewTest
@Preview(name = "SkipOptionalSheet Neo Light", showBackground = true)
@Composable
fun SkipOptionalSheetNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SkipOptionalSheetSample()
    }
}

@PreviewTest
@Preview(name = "SkipOptionalSheet Neo Dark", showBackground = true)
@Composable
fun SkipOptionalSheetNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SkipOptionalSheetSample()
    }
}

@Composable
private fun DownloadReworkSample() {
    EnclaveGlassHost {
        Box(modifier = Modifier.width(360.dp).height(760.dp)) {
            DownloadScreenContent(
                uiState =
                    DownloadUiState(
                        status = DownloadStatusUi.READY,
                        overallProgress = 1f,
                        modelsTotal = 2,
                        modelsComplete = 2,
                        canContinue = true,
                        wifiOnly = true,
                        files =
                            listOf(
                                FileProgressUiModel(
                                    filename = "ggml-base.en.bin",
                                    sha256 = "whisper-sha",
                                    displayName = "Speech Recognition",
                                    bytesDownloaded = 147_964_211L,
                                    totalBytes = 147_964_211L,
                                    status = FileStatusUi.COMPLETE,
                                ),
                            ),
                        optionalPacks =
                            listOf(
                                OptionalPackUiModel(
                                    packId = "sdxl-t2i",
                                    displayName = "Stable Diffusion XL (NPU)",
                                    totalBytes = 3_504_486_107L,
                                    status = OptionalPackStatusUi.IDLE,
                                ),
                                OptionalPackUiModel(
                                    packId = "juggernaut-xl-t2i",
                                    displayName = "Juggernaut XL (NPU)",
                                    totalBytes = 3_747_687_306L,
                                    bytesDownloaded = 1_500_000_000L,
                                    progress = 0.40f,
                                    speedMBs = 14.2,
                                    status = OptionalPackStatusUi.DOWNLOADING,
                                ),
                                OptionalPackUiModel(
                                    packId = "asset:gemma.litertlm",
                                    displayName = "Gemma 4 E4B",
                                    totalBytes = 3_486_040_064L,
                                    status = OptionalPackStatusUi.FAILED,
                                    errorMessage = "Hash mismatch on verification",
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

@Composable
private fun SkipOptionalSheetSample() {
    Surface(color = EnclaveThemeAccessor.colors.surfaceRaised) {
        Box(modifier = Modifier.padding(16.dp)) {
            SkipOptionalPackSheetContent(
                sheet =
                    SkipOptionalPackSheetUi(
                        packId = "sdxl-t2i",
                        displayName = "Stable Diffusion XL (NPU)",
                        isDownloading = false,
                        rememberDecision = true,
                    ),
                onRememberChange = {},
                onConfirm = {},
                onDismiss = {},
            )
        }
    }
}
