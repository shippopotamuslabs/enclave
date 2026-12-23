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
                    fileProgressListArgs = FileProgressListArgs(
                        files = fakeFilesMixedStates,
                        downloadStatus = DownloadStatusUi.DOWNLOADING,
                        postProcessProgress = null,
                    ),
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
                    fileProgressListArgs = FileProgressListArgs(
                        files = fakeFilesAllComplete,
                        downloadStatus = DownloadStatusUi.READY,
                        postProcessProgress = 1f,
                    ),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

private data class PreviewFileProgressModelArgs(
    val sha256: String,
    val displayName: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val status: FileStatusUi,
    val speedMBs: Double?,
)

private fun previewFileProgressModel(
    previewFileProgressModelArgs: PreviewFileProgressModelArgs,
): FileProgressUiModel {
    return FileProgressUiModel(
        filename = "model.gguf",
        sha256 = previewFileProgressModelArgs.sha256,
        displayName = previewFileProgressModelArgs.displayName,
        bytesDownloaded = previewFileProgressModelArgs.bytesDownloaded,
        totalBytes = previewFileProgressModelArgs.totalBytes,
        status = previewFileProgressModelArgs.status,
        speedMBs = previewFileProgressModelArgs.speedMBs,
    )
}

@Composable
private fun PreviewFileProgressEntry(
    file: FileProgressUiModel,
    progress: Float,
    downloadStatus: DownloadStatusUi,
) {
    FileProgressItem(file = file, progress = progress, downloadStatus = downloadStatus, postProcessProgress = null)
}

// ENC-943 (LongMethod, 88 lines): Preview fixture builder: declarative sample data.; grouping rejected: extracting would fragment the declarative reading order.
@Suppress("LongMethod")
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
                        previewFileProgressModelArgs = PreviewFileProgressModelArgs(
                            sha256 = "sha256-1",
                            displayName = "Qwen 3 8B",
                            bytesDownloaded = PREVIEW_QWEN_DOWNLOADED_BYTES,
                            totalBytes = PREVIEW_QWEN_TOTAL_BYTES,
                            status = FileStatusUi.DOWNLOADING,
                            speedMBs = PREVIEW_QWEN_SPEED_MBS,
                        ),
                    ),
                progress = PREVIEW_DOWNLOADING_PROGRESS,
                downloadStatus = DownloadStatusUi.DOWNLOADING,
            )
            Text("Complete", style = EnclaveThemeAccessor.spec.typography.titleMedium, fontWeight = FontWeight.Bold)
            PreviewFileProgressEntry(
                file =
                    previewFileProgressModel(
                        previewFileProgressModelArgs = PreviewFileProgressModelArgs(
                            sha256 = "sha256-2",
                            displayName = "Embeddings",
                            bytesDownloaded = PREVIEW_EMBEDDINGS_BYTES,
                            totalBytes = PREVIEW_EMBEDDINGS_BYTES,
                            status = FileStatusUi.COMPLETE,
                            speedMBs = null,
                        ),
                    ),
                progress = 1f,
                downloadStatus = DownloadStatusUi.READY,
            )
            PreviewFileProgressEntry(
                file =
                    previewFileProgressModel(
                        previewFileProgressModelArgs = PreviewFileProgressModelArgs(
                            sha256 = "sha256-3",
                            displayName = "Tokenizer",
                            bytesDownloaded = PREVIEW_PARTIAL_BYTES,
                            totalBytes = PREVIEW_TOKENIZER_TOTAL_BYTES,
                            status = FileStatusUi.FAILED,
                            speedMBs = null,
                        ),
                    ),
                progress = PREVIEW_FAILED_PROGRESS,
                downloadStatus = DownloadStatusUi.DOWNLOADING,
            )
            PreviewFileProgressEntry(
                file =
                    previewFileProgressModel(
                        previewFileProgressModelArgs = PreviewFileProgressModelArgs(
                            sha256 = "sha256-4",
                            displayName = "Vision Encoder",
                            bytesDownloaded = PREVIEW_VISION_DOWNLOADED_BYTES,
                            totalBytes = PREVIEW_VISION_TOTAL_BYTES,
                            status = FileStatusUi.PAUSED,
                            speedMBs = null,
                        ),
                    ),
                progress = PREVIEW_PAUSED_PROGRESS,
                downloadStatus = DownloadStatusUi.DOWNLOADING,
            )
            PreviewFileProgressEntry(
                file = previewFileProgressModel(
                    previewFileProgressModelArgs = PreviewFileProgressModelArgs(
                        sha256 = "sha256-5",
                        displayName = "Large Model",
                        bytesDownloaded = 0L,
                        totalBytes = PREVIEW_LARGE_MODEL_TOTAL_BYTES,
                        status = FileStatusUi.QUEUED,
                        speedMBs = null,
                    ),
                ),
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
