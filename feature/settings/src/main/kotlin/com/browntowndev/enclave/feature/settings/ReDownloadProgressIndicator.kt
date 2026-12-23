package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
internal fun ReDownloadProgressIndicator(
    reDownloadProgress: ReDownloadProgressUi?,
    onDownloadClick: () -> Unit,
    downloadContentDescription: String,
    completeContentDescription: String,
    failedContentDescription: String,
    reofferDownloadOnFailed: Boolean,
) {
    Box(
        modifier = Modifier.size(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        when (reDownloadProgress) {
            null, ReDownloadProgressUi.Idle, ReDownloadProgressUi.Queued -> {
                ReDownloadDownloadButton(
                    onDownloadClick = onDownloadClick,
                    contentDescription = downloadContentDescription,
                )
            }
            ReDownloadProgressUi.Preparing -> {
                EnclaveCircularProgressIndicator(modifier = Modifier.size(20.dp))
            }
            is ReDownloadProgressUi.Downloading -> {
                EnclaveCircularProgressIndicator(
                    progress = { reDownloadProgress.progress },
                    modifier = Modifier.size(20.dp),
                )
            }
            is ReDownloadProgressUi.Finalizing -> {
                if (reDownloadProgress.progress != null) {
                    EnclaveCircularProgressIndicator(
                        progress = { reDownloadProgress.progress },
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    EnclaveCircularProgressIndicator(modifier = Modifier.size(20.dp))
                }
            }
            ReDownloadProgressUi.Complete -> {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = completeContentDescription,
                    tint = EnclaveThemeAccessor.colors.success,
                    modifier = Modifier.size(20.dp),
                )
            }
            is ReDownloadProgressUi.Failed -> {
                if (reofferDownloadOnFailed) {
                    ReDownloadDownloadButton(
                        onDownloadClick = onDownloadClick,
                        contentDescription = downloadContentDescription,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Error,
                        contentDescription = failedContentDescription,
                        tint = EnclaveThemeAccessor.colors.error,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ReDownloadDownloadButton(
    onDownloadClick: () -> Unit,
    contentDescription: String,
) {
    EnclaveIconButton(
        onClick = onDownloadClick,
        icon = Icons.Default.Download,
        contentDescription = contentDescription,
        modifier = Modifier.size(24.dp),
        size = 24.dp,
        withShadow = false,
    )
}
