package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwipeToDeleteRow
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
internal fun ModelPackCard(
    pack: ModelPackUi,
    reDownloadProgress: ReDownloadProgressUi?,
    onDownload: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    val showDownload = pack.showDownloadAction && pack.isEligible
    EnclaveSwipeToDeleteRow(
        onDelete = onRequestDelete,
        deleteContentDescription = "Delete pack",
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

            ModelPackTextColumn(
                pack = pack,
                effectiveStatusLabel = effectiveStatusLabel,
                statusColor = statusColor,
            )
            if (showDownload || reDownloadProgress != null) {
                ReDownloadProgressIndicator(
                    reDownloadProgressIndicatorArgs =
                        ReDownloadProgressIndicatorArgs(
                            reDownloadProgress = reDownloadProgress,
                            onDownloadClick = onDownload,
                            downloadContentDescription = "Download ${pack.displayName}",
                            completeContentDescription = "Download complete",
                            failedContentDescription = "Download failed",
                            reofferDownloadOnFailed = showDownload,
                        ),
                )
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.ModelPackTextColumn(
    pack: ModelPackUi,
    effectiveStatusLabel: String?,
    statusColor: androidx.compose.ui.graphics.Color,
) {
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
            PackProgressCategory.NONE -> noneCategoryLabel(pack)
        }
    val color =
        when {
            isFailedDisplay(category, pack) -> EnclaveThemeAccessor.colors.error
            isCompleteDisplay(category, pack) -> EnclaveThemeAccessor.colors.success
            else -> EnclaveThemeAccessor.colors.textMuted
        }
    return label to color
}

private fun noneCategoryLabel(pack: ModelPackUi): String? = if (suppressUnchosenDisabled(pack)) null else pack.statusLabel

private fun suppressUnchosenDisabled(pack: ModelPackUi): Boolean =
    !pack.disabledReason.isNullOrBlank() && pack.status == OptionalPackStatusUi.NOT_CHOSEN

private fun isFailedDisplay(
    category: PackProgressCategory,
    pack: ModelPackUi,
): Boolean =
    category == PackProgressCategory.FAILED ||
        (category == PackProgressCategory.NONE && pack.status == OptionalPackStatusUi.FAILED)

private fun isCompleteDisplay(
    category: PackProgressCategory,
    pack: ModelPackUi,
): Boolean =
    category == PackProgressCategory.COMPLETE ||
        (category == PackProgressCategory.NONE && pack.status == OptionalPackStatusUi.DOWNLOADED)
