package com.browntowndev.enclave.feature.download

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.ShimmerText
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.util.formatBytesPair
import com.browntowndev.enclave.domain.util.formatDownloadSpeed
import com.browntowndev.enclave.feature.download.DownloadViewModel.FileProgressUiModel

@Stable
@Composable
internal fun FileProgressList(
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
        FileProgressEmpty(modifier = modifier.fillMaxWidth())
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
                    contentType = { "download_file" },
                ) { file ->
                    FileProgressItem(
                        file = file,
                        progress = file.progress,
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
                    contentType = { "optional_pack" },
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
private fun FileProgressEmpty(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "Waiting for model configuration...",
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun FileProgressItem(
    file: FileProgressUiModel,
    progress: Float,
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
        DownloadProgressBar(
            progress = extractedProgress,
            animationLabel = "extractProgress",
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text =
                formatBytesPair((file.totalBytes * extractedProgress).toLong(), file.totalBytes),
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

@Composable
private fun FileProgressDownloadSection(
    file: FileProgressUiModel,
    progress: Float,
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

        DownloadProgressBar(
            progress = progress,
            animationLabel = "fileProgress",
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = formatBytesPair(file.bytesDownloaded, file.totalBytes),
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
            file.speedMBs?.let { formatDownloadSpeed(it) } ?: "Downloading..."
        FileStatusUi.PAUSED -> "Paused"
        FileStatusUi.QUEUED -> "Waiting..."
    }
