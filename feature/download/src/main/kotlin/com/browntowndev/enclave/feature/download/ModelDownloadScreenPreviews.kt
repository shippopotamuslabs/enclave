package com.browntowndev.enclave.feature.download

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveScaffold
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.download.DownloadViewModel.FileProgressUiModel

internal const val PREVIEW_PARTIAL_BYTES = 150_000_000L

internal const val PREVIEW_TOKENIZER_TOTAL_BYTES = 500_000_000L

internal const val PREVIEW_LARGE_MODEL_TOTAL_BYTES = 8_000_000_000L

internal const val PREVIEW_QWEN_DOWNLOADED_BYTES = 2_500_000_000L

internal const val PREVIEW_QWEN_TOTAL_BYTES = 5_000_000_000L

internal const val PREVIEW_QWEN_SPEED_MBS = 12.4

internal const val PREVIEW_EMBEDDINGS_BYTES = 2_000_000_000L

internal const val PREVIEW_VISION_DOWNLOADED_BYTES = 400_000_000L

internal const val PREVIEW_VISION_TOTAL_BYTES = 1_200_000_000L

internal const val PREVIEW_DOWNLOADING_PROGRESS = 0.5f

internal const val PREVIEW_FAILED_PROGRESS = 0.3f

internal const val PREVIEW_PAUSED_PROGRESS = 0.33f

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

internal val fakeFilesMixedStates =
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

internal val fakeFilesAllComplete =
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
                    progress =
                        DownloadHeaderProgress(
                            progress = 0.65f,
                            postProcessProgress = null,
                            speedMBs = 12.4,
                            eta = "5 min",
                        ),
                    models =
                        DownloadModelCounts(complete = 1, total = 3),
                )
                Spacer(modifier = Modifier.height(24.dp))
                FileProgressList(
                    fileProgressListArgs =
                        FileProgressListArgs(
                            files = fakeFilesAllDownloading,
                            downloadStatus = DownloadStatusUi.DOWNLOADING,
                            postProcessProgress = null,
                        ),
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
                    progress =
                        DownloadHeaderProgress(
                            progress = 0.72f,
                            postProcessProgress = null,
                            speedMBs = 15.7,
                            eta = "3 min",
                        ),
                    models =
                        DownloadModelCounts(complete = 1, total = 4),
                )
                Spacer(modifier = Modifier.height(24.dp))
                FileProgressList(
                    fileProgressListArgs =
                        FileProgressListArgs(
                            files = fakeFilesMixedStates,
                            downloadStatus = DownloadStatusUi.DOWNLOADING,
                            postProcessProgress = null,
                        ),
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
                    progress =
                        DownloadHeaderProgress(
                            progress = 0f,
                            postProcessProgress = null,
                            speedMBs = null,
                            eta = null,
                        ),
                    models =
                        DownloadModelCounts(complete = 0, total = 3),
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
                    progress =
                        DownloadHeaderProgress(
                            progress = 0.42f,
                            postProcessProgress = null,
                            speedMBs = null,
                            eta = null,
                        ),
                    models =
                        DownloadModelCounts(complete = 1, total = 3),
                )
                Spacer(modifier = Modifier.height(24.dp))
                FileProgressList(
                    fileProgressListArgs =
                        FileProgressListArgs(
                            files = fakeFilesMixedStates,
                            downloadStatus = DownloadStatusUi.DOWNLOADING,
                            postProcessProgress = null,
                        ),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
