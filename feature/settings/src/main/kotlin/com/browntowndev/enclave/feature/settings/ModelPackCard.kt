package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
internal fun ModelPackCard(
    pack: ModelPackUi,
    reDownloadProgress: ReDownloadProgressUi?,
    onDownload: () -> Unit,
    onReDownload: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    val showDownload = pack.showDownloadAction && pack.isEligible
    val dismissState =
        rememberSwipeToDismissBoxState(
            confirmValueChange = { value ->
                if (value == SwipeToDismissBoxValue.EndToStart) {
                    onRequestDelete()
                    false
                } else {
                    true
                }
            },
        )
    SwipeToDismissBox(
        state = dismissState,
        modifier = Modifier.clip(EnclaveThemeAccessor.shapes.panel),
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.errorContainer),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Delete pack",
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(end = 16.dp),
                )
            }
        },
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .enclaveSurface(
                        backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                        borderColor = enclaveBorderColor(),
                        withShadow = false,
                    ).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val (effectiveStatusLabel, statusColor) = resolvePackStatusDisplay(pack, reDownloadProgress)

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pack.displayName,
                    style = EnclaveThemeAccessor.spec.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = EnclaveThemeAccessor.colors.textPrimary,
                )
                Text(
                    text = "Pack • ${pack.completenessLabel} files",
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                    modifier = Modifier.padding(top = 2.dp),
                )
                effectiveStatusLabel?.takeIf { it.isNotBlank() }?.let { label ->
                    Text(
                        text = label,
                        style = EnclaveThemeAccessor.spec.typography.labelSmall,
                        color = statusColor,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                pack.disabledReason?.takeIf { it.isNotBlank() }?.let { reason ->
                    Text(
                        text = reason,
                        style = EnclaveThemeAccessor.spec.typography.bodySmall,
                        color = EnclaveThemeAccessor.colors.error,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            if (showDownload || reDownloadProgress != null) {
                ModelPackActionIndicator(
                    pack = pack,
                    reDownloadProgress = reDownloadProgress,
                    showDownload = showDownload,
                    onDownload = onDownload,
                    onReDownload = onReDownload,
                )
            }
        }
    }
}

private enum class PackProgressCategory {
    NONE,
    PREPARING_OR_DOWNLOADING,
    FINALIZING,
    COMPLETE,
    FAILED,
}

private fun classifyPackProgress(reDownloadProgress: ReDownloadProgressUi?): PackProgressCategory =
    when (reDownloadProgress) {
        null, ReDownloadProgressUi.Idle, ReDownloadProgressUi.Queued -> PackProgressCategory.NONE
        ReDownloadProgressUi.Preparing,
        is ReDownloadProgressUi.Downloading,
        -> PackProgressCategory.PREPARING_OR_DOWNLOADING
        is ReDownloadProgressUi.Finalizing -> PackProgressCategory.FINALIZING
        ReDownloadProgressUi.Complete -> PackProgressCategory.COMPLETE
        is ReDownloadProgressUi.Failed -> PackProgressCategory.FAILED
    }

@Composable
private fun resolvePackStatusDisplay(
    pack: ModelPackUi,
    reDownloadProgress: ReDownloadProgressUi?,
): Pair<String?, androidx.compose.ui.graphics.Color> {
    val category = classifyPackProgress(reDownloadProgress)
    val label =
        when (category) {
            PackProgressCategory.FAILED -> ModelPackUiMapper.LABEL_FAILED
            PackProgressCategory.PREPARING_OR_DOWNLOADING -> ModelPackUiMapper.LABEL_DOWNLOADING
            PackProgressCategory.FINALIZING -> ModelPackUiMapper.LABEL_FINALIZING
            PackProgressCategory.COMPLETE -> ModelPackUiMapper.LABEL_DOWNLOADED
            PackProgressCategory.NONE -> {
                val suppressUnchosenDisabled =
                    !pack.disabledReason.isNullOrBlank() && pack.status == OptionalPackStatusUi.NOT_CHOSEN
                if (suppressUnchosenDisabled) null else pack.statusLabel
            }
        }
    val color =
        when {
            category == PackProgressCategory.FAILED ||
                (category == PackProgressCategory.NONE && pack.status == OptionalPackStatusUi.FAILED) ->
                EnclaveThemeAccessor.colors.error
            category == PackProgressCategory.COMPLETE ||
                (category == PackProgressCategory.NONE && pack.status == OptionalPackStatusUi.DOWNLOADED) ->
                EnclaveThemeAccessor.colors.success
            else -> EnclaveThemeAccessor.colors.textMuted
        }
    return label to color
}

@Composable
private fun PackDownloadIconButton(
    displayName: String,
    onClick: () -> Unit,
) {
    EnclaveIconButton(
        onClick = onClick,
        icon = Icons.Default.Download,
        contentDescription = "Download $displayName",
        modifier = Modifier.size(24.dp),
        size = 24.dp,
        withShadow = false,
    )
}

@Composable
private fun ModelPackActionIndicator(
    pack: ModelPackUi,
    reDownloadProgress: ReDownloadProgressUi?,
    showDownload: Boolean,
    onDownload: () -> Unit,
    onReDownload: () -> Unit,
) {
    val downloadAction = if (pack.isDiffusionSoftDeleted) onReDownload else onDownload
    Box(
        modifier = Modifier.size(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        when (reDownloadProgress) {
            null, ReDownloadProgressUi.Idle, ReDownloadProgressUi.Queued -> {
                PackDownloadIconButton(
                    displayName = pack.displayName,
                    onClick = downloadAction,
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
                    contentDescription = "Download complete",
                    tint = EnclaveThemeAccessor.colors.success,
                    modifier = Modifier.size(20.dp),
                )
            }
            is ReDownloadProgressUi.Failed -> {
                if (showDownload) {
                    PackDownloadIconButton(
                        displayName = pack.displayName,
                        onClick = downloadAction,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Error,
                        contentDescription = "Download failed",
                        tint = EnclaveThemeAccessor.colors.error,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
