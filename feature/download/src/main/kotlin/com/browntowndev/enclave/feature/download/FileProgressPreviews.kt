package com.browntowndev.enclave.feature.download

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.download.DownloadViewModel.FileProgressUiModel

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
): FileProgressUiModel =
    FileProgressUiModel(
        filename = "model.gguf",
        sha256 = previewFileProgressModelArgs.sha256,
        displayName = previewFileProgressModelArgs.displayName,
        bytesDownloaded = previewFileProgressModelArgs.bytesDownloaded,
        totalBytes = previewFileProgressModelArgs.totalBytes,
        status = previewFileProgressModelArgs.status,
        speedMBs = previewFileProgressModelArgs.speedMBs,
    )

@Composable
private fun PreviewFileProgressEntry(
    file: FileProgressUiModel,
    progress: Float,
    downloadStatus: DownloadStatusUi,
) {
    FileProgressItem(file = file, progress = progress, downloadStatus = downloadStatus, postProcessProgress = null)
}

@Composable
private fun ColumnScope.PreviewFileProgressStateRow(
    label: String?,
    previewFileProgressModelArgs: PreviewFileProgressModelArgs,
    progress: Float,
    downloadStatus: DownloadStatusUi,
) {
    if (label != null) {
        Text(
            label,
            style = EnclaveThemeAccessor.spec.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
    }
    PreviewFileProgressEntry(
        file = previewFileProgressModel(previewFileProgressModelArgs = previewFileProgressModelArgs),
        progress = progress,
        downloadStatus = downloadStatus,
    )
}


private val previewDownloadingModelArgs =
    PreviewFileProgressModelArgs(
        sha256 = "sha256-1",
        displayName = "Qwen 3 8B",
        bytesDownloaded = PREVIEW_QWEN_DOWNLOADED_BYTES,
        totalBytes = PREVIEW_QWEN_TOTAL_BYTES,
        status = FileStatusUi.DOWNLOADING,
        speedMBs = PREVIEW_QWEN_SPEED_MBS,
    )

private val previewCompleteModelArgs =
    PreviewFileProgressModelArgs(
        sha256 = "sha256-2",
        displayName = "Embeddings",
        bytesDownloaded = PREVIEW_EMBEDDINGS_BYTES,
        totalBytes = PREVIEW_EMBEDDINGS_BYTES,
        status = FileStatusUi.COMPLETE,
        speedMBs = null,
    )

private val previewFailedModelArgs =
    PreviewFileProgressModelArgs(
        sha256 = "sha256-3",
        displayName = "Tokenizer",
        bytesDownloaded = PREVIEW_PARTIAL_BYTES,
        totalBytes = PREVIEW_TOKENIZER_TOTAL_BYTES,
        status = FileStatusUi.FAILED,
        speedMBs = null,
    )

private val previewPausedModelArgs =
    PreviewFileProgressModelArgs(
        sha256 = "sha256-4",
        displayName = "Vision Encoder",
        bytesDownloaded = PREVIEW_VISION_DOWNLOADED_BYTES,
        totalBytes = PREVIEW_VISION_TOTAL_BYTES,
        status = FileStatusUi.PAUSED,
        speedMBs = null,
    )

private val previewQueuedModelArgs =
    PreviewFileProgressModelArgs(
        sha256 = "sha256-5",
        displayName = "Large Model",
        bytesDownloaded = 0L,
        totalBytes = PREVIEW_LARGE_MODEL_TOTAL_BYTES,
        status = FileStatusUi.QUEUED,
        speedMBs = null,
    )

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
            PreviewFileProgressStateRow(
                label = "Downloading",
                previewFileProgressModelArgs =
                    previewDownloadingModelArgs,
                progress = PREVIEW_DOWNLOADING_PROGRESS,
                downloadStatus = DownloadStatusUi.DOWNLOADING,
            )
            PreviewFileProgressStateRow(
                label = "Complete",
                previewFileProgressModelArgs =
                    previewCompleteModelArgs,
                progress = 1f,
                downloadStatus = DownloadStatusUi.READY,
            )
            PreviewFileProgressStateRow(
                label = null,
                previewFileProgressModelArgs =
                    previewFailedModelArgs,
                progress = PREVIEW_FAILED_PROGRESS,
                downloadStatus = DownloadStatusUi.DOWNLOADING,
            )
            PreviewFileProgressStateRow(
                label = null,
                previewFileProgressModelArgs =
                    previewPausedModelArgs,
                progress = PREVIEW_PAUSED_PROGRESS,
                downloadStatus = DownloadStatusUi.DOWNLOADING,
            )
            PreviewFileProgressStateRow(
                label = null,
                previewFileProgressModelArgs =
                    previewQueuedModelArgs,
                progress = 0f,
                downloadStatus = DownloadStatusUi.DOWNLOADING,
            )
        }
    }
}
