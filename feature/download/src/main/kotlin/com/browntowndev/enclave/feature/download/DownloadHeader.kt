package com.browntowndev.enclave.feature.download

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.util.formatDownloadSpeed

private fun downloadHeaderTitle(status: DownloadStatusUi): String =
    when (status) {
        DownloadStatusUi.CHECKING -> "Checking for models..."
        DownloadStatusUi.WIFI_BLOCKED -> "Waiting for Wi-Fi..."
        DownloadStatusUi.DOWNLOADING -> "Downloading Models"
        DownloadStatusUi.FINALIZING -> "Extracting model files..."
        DownloadStatusUi.PAUSED -> "Downloads Paused"
        DownloadStatusUi.ERROR -> "Download Error"
        DownloadStatusUi.IDLE -> "Models Ready"
        DownloadStatusUi.READY -> "Models Ready"
    }

private fun downloadHeaderProgress(
    status: DownloadStatusUi,
    progress: Float,
    postProcessProgress: Float?,
): Float =
    if (status == DownloadStatusUi.FINALIZING) {
        postProcessProgress ?: progress
    } else {
        progress
    }

/** Download progress values shown by [DownloadHeader] (ENC-1439 grouping). */
internal data class DownloadHeaderProgress(
    val progress: Float,
    val postProcessProgress: Float?,
    val speedMBs: Double?,
    val eta: String?,
)

/** Downloaded-models counts shown by [DownloadHeader] (ENC-1439 grouping). */
internal data class DownloadModelCounts(
    val complete: Int,
    val total: Int,
)

@Composable
internal fun DownloadHeader(
    status: DownloadStatusUi,
    progress: DownloadHeaderProgress,
    models: DownloadModelCounts,
) {
    val headerProgress = downloadHeaderProgress(status, progress.progress, progress.postProcessProgress)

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
            text = downloadHeaderTitle(status),
            style = EnclaveThemeAccessor.spec.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )

        Spacer(modifier = Modifier.height(8.dp))

        DownloadHeaderProgressBar(status = status, headerProgress = headerProgress)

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
                text = "${models.complete} of ${models.total} models",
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

        DownloadHeaderSpeedRow(status = status, speedMBs = progress.speedMBs, eta = progress.eta)
    }
}

@Composable
private fun DownloadHeaderProgressBar(
    status: DownloadStatusUi,
    headerProgress: Float,
) {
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
        DownloadProgressBar(
            progress = headerProgress,
            modifier = Modifier.height(12.dp),
            animationLabel = "progress",
        )
    }
}

@Composable
private fun DownloadHeaderSpeedRow(
    status: DownloadStatusUi,
    speedMBs: Double?,
    eta: String?,
) {
    if (status == DownloadStatusUi.DOWNLOADING && (speedMBs != null || eta != null)) {
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
        ) {
            speedMBs?.let {
                Text(
                    text = formatDownloadSpeed(it),
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
            if (speedMBs != null && eta != null) {
                Text(
                    text = " \u2022 ",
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
