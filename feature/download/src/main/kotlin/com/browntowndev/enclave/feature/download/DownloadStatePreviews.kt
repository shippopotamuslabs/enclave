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
                    progress =
                        DownloadHeaderProgress(
                            progress = 0.35f,
                            postProcessProgress = null,
                            speedMBs = null,
                            eta = null,
                        ),
                    models =
                        DownloadModelCounts(complete = 0, total = 3),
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
                    progress =
                        DownloadHeaderProgress(
                            progress = 1f,
                            postProcessProgress = 1f,
                            speedMBs = null,
                            eta = null,
                        ),
                    models =
                        DownloadModelCounts(complete = 3, total = 3),
                )
                Spacer(modifier = Modifier.height(24.dp))
                FileProgressList(
                    fileProgressListArgs =
                        FileProgressListArgs(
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
                    progress =
                        DownloadHeaderProgress(
                            progress = 0.15f,
                            postProcessProgress = null,
                            speedMBs = 2.3,
                            eta = "1.8 hours",
                        ),
                    models =
                        DownloadModelCounts(complete = 0, total = 5),
                )
            }
        }
    }
}
