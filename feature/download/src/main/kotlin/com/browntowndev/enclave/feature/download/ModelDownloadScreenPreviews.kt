package com.browntowndev.enclave.feature.download

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveScaffold
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.download.DownloadViewModel.FileProgressUiModel

private const val PREVIEW_PARTIAL_BYTES = 150_000_000L

private const val PREVIEW_TOKENIZER_TOTAL_BYTES = 500_000_000L

private const val PREVIEW_LARGE_MODEL_TOTAL_BYTES = 8_000_000_000L

private const val PREVIEW_QWEN_DOWNLOADED_BYTES = 2_500_000_000L

private const val PREVIEW_QWEN_TOTAL_BYTES = 5_000_000_000L

private const val PREVIEW_QWEN_SPEED_MBS = 12.4

private const val PREVIEW_EMBEDDINGS_BYTES = 2_000_000_000L

private const val PREVIEW_VISION_DOWNLOADED_BYTES = 400_000_000L

private const val PREVIEW_VISION_TOTAL_BYTES = 1_200_000_000L

private const val PREVIEW_DOWNLOADING_PROGRESS = 0.5f

private const val PREVIEW_FAILED_PROGRESS = 0.3f

private const val PREVIEW_PAUSED_PROGRESS = 0.33f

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
                    progress = 0.65f,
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
                    progress = 0.72f,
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
                    progress = 0f,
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
                    progress = 0.42f,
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
                    progress = 0.35f,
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
                    progress = 1f,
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

private fun previewFileProgressModel(
    sha256: String,
    displayName: String,
    bytesDownloaded: Long,
    totalBytes: Long,
    status: FileStatusUi,
    speedMBs: Double?,
): FileProgressUiModel =
    FileProgressUiModel(
        filename = "model.gguf",
        sha256 = sha256,
        displayName = displayName,
        bytesDownloaded = bytesDownloaded,
        totalBytes = totalBytes,
        status = status,
        speedMBs = speedMBs,
    )

@Composable
private fun PreviewFileProgressEntry(
    file: FileProgressUiModel,
    progress: Float,
    downloadStatus: DownloadStatusUi,
) {
    FileProgressItem(file = file, progress = progress, downloadStatus = downloadStatus, postProcessProgress = null)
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
            PreviewFileProgressEntry(
                file =
                    previewFileProgressModel(
                        "sha256-1", "Qwen 3 8B", PREVIEW_QWEN_DOWNLOADED_BYTES, PREVIEW_QWEN_TOTAL_BYTES,
                        FileStatusUi.DOWNLOADING, PREVIEW_QWEN_SPEED_MBS,
                    ),
                progress = PREVIEW_DOWNLOADING_PROGRESS,
                downloadStatus = DownloadStatusUi.DOWNLOADING,
            )
            Text("Complete", style = EnclaveThemeAccessor.spec.typography.titleMedium, fontWeight = FontWeight.Bold)
            PreviewFileProgressEntry(
                file =
                    previewFileProgressModel(
                        "sha256-2", "Embeddings", PREVIEW_EMBEDDINGS_BYTES, PREVIEW_EMBEDDINGS_BYTES,
                        FileStatusUi.COMPLETE, null,
                    ),
                progress = 1f,
                downloadStatus = DownloadStatusUi.READY,
            )
            PreviewFileProgressEntry(
                file =
                    previewFileProgressModel(
                        "sha256-3", "Tokenizer", PREVIEW_PARTIAL_BYTES, PREVIEW_TOKENIZER_TOTAL_BYTES, FileStatusUi.FAILED, null,
                    ),
                progress = PREVIEW_FAILED_PROGRESS,
                downloadStatus = DownloadStatusUi.DOWNLOADING,
            )
            PreviewFileProgressEntry(
                file =
                    previewFileProgressModel(
                        "sha256-4", "Vision Encoder", PREVIEW_VISION_DOWNLOADED_BYTES, PREVIEW_VISION_TOTAL_BYTES,
                        FileStatusUi.PAUSED, null,
                    ),
                progress = PREVIEW_PAUSED_PROGRESS,
                downloadStatus = DownloadStatusUi.DOWNLOADING,
            )
            PreviewFileProgressEntry(
                file = previewFileProgressModel("sha256-5", "Large Model", 0L, PREVIEW_LARGE_MODEL_TOTAL_BYTES, FileStatusUi.QUEUED, null),
                progress = 0f,
                downloadStatus = DownloadStatusUi.DOWNLOADING,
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
                    progress = 0.15f,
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
