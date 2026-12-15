package com.browntowndev.enclave.feature.download

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.ShimmerText
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCheckbox
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.util.formatBytes
import java.util.Locale

@Composable
internal fun DownloadSectionHeader(
    title: String,
    subtitle: String,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 4.dp),
    ) {
        Text(
            text = title,
            style = EnclaveThemeAccessor.spec.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
        Text(
            text = subtitle,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

@Composable
internal fun OptionalPackCard(
    pack: OptionalPackUiModel,
    onDownload: () -> Unit,
    onRetry: () -> Unit,
    onSkip: () -> Unit,
) {
    EnclavePanel(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OptionalPackHeader(pack = pack)
            OptionalPackBody(pack = pack)
            OptionalPackActions(
                pack = pack,
                onDownload = onDownload,
                onRetry = onRetry,
                onSkip = onSkip,
            )
        }
    }
}

@Composable
private fun OptionalPackHeader(pack: OptionalPackUiModel) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val tint =
            when (pack.status) {
                OptionalPackStatusUi.COMPLETE,
                OptionalPackStatusUi.DOWNLOADING,
                OptionalPackStatusUi.FINALIZING,
                -> EnclaveThemeAccessor.colors.accent
                OptionalPackStatusUi.FAILED -> EnclaveThemeAccessor.colors.error
                OptionalPackStatusUi.IDLE,
                OptionalPackStatusUi.QUEUED,
                -> EnclaveThemeAccessor.colors.textMuted
            }
        val icon =
            when (pack.status) {
                OptionalPackStatusUi.COMPLETE -> Icons.Default.CheckCircle
                OptionalPackStatusUi.FAILED -> Icons.Default.Error
                else -> Icons.Default.CloudDownload
            }
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(24.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = pack.displayName,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = formatBytes(pack.totalBytes),
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
        val statusLabel =
            when (pack.status) {
                OptionalPackStatusUi.IDLE -> "Optional"
                OptionalPackStatusUi.QUEUED -> "Queued"
                OptionalPackStatusUi.DOWNLOADING ->
                    pack.speedMBs?.let { String.format(Locale.US, "%.1f MB/s", it) } ?: "Downloading..."
                OptionalPackStatusUi.FINALIZING -> "Installing..."
                OptionalPackStatusUi.COMPLETE -> "Ready"
                OptionalPackStatusUi.FAILED -> "Failed"
            }
        Text(
            text = statusLabel,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = tint,
        )
    }
}

@Composable
private fun OptionalPackBody(pack: OptionalPackUiModel) {
    when (pack.status) {
        OptionalPackStatusUi.DOWNLOADING -> {
            val animatedProgress by animateFloatAsState(
                targetValue = pack.progress,
                animationSpec = tween(durationMillis = 200, easing = LinearEasing),
                label = "optionalPackProgress",
            )
            LinearProgressIndicator(
                progress = { animatedProgress },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(EnclaveThemeAccessor.shapes.pillShape),
                trackColor = EnclaveThemeAccessor.colors.surfaceSunken,
                strokeCap = StrokeCap.Butt,
            )
            Text(
                text = "${formatBytes(pack.bytesDownloaded)} / ${formatBytes(pack.totalBytes)}",
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
        OptionalPackStatusUi.FINALIZING -> {
            ShimmerText(
                text = "Unzipping...",
                baseColor = EnclaveThemeAccessor.colors.textMuted,
                highlightColor = EnclaveThemeAccessor.colors.textMuted.copy(alpha = 0.35f),
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
            )
            val extractProgress = pack.postProcessProgress ?: pack.progress
            LinearProgressIndicator(
                progress = { extractProgress },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(EnclaveThemeAccessor.shapes.pillShape),
                trackColor = EnclaveThemeAccessor.colors.surfaceSunken,
                strokeCap = StrokeCap.Butt,
            )
        }
        OptionalPackStatusUi.FAILED -> {
            Text(
                text = pack.errorMessage ?: "Download failed. Retry or skip for now.",
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.error,
            )
        }
        else -> Unit
    }
}

@Composable
private fun OptionalPackActions(
    pack: OptionalPackUiModel,
    onDownload: () -> Unit,
    onRetry: () -> Unit,
    onSkip: () -> Unit,
) {
    when (pack.status) {
        OptionalPackStatusUi.COMPLETE -> Unit
        OptionalPackStatusUi.IDLE -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EnclaveTextButton(text = "Skip", onClick = onSkip)
                EnclavePrimaryButton(
                    text = "Download",
                    onClick = onDownload,
                    icon = Icons.Default.CloudDownload,
                )
            }
        }
        OptionalPackStatusUi.QUEUED,
        OptionalPackStatusUi.DOWNLOADING,
        OptionalPackStatusUi.FINALIZING,
        -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                EnclaveTextButton(text = "Skip", onClick = onSkip)
            }
        }
        OptionalPackStatusUi.FAILED -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EnclaveTextButton(text = "Skip", onClick = onSkip)
                EnclavePrimaryButton(
                    text = "Retry",
                    onClick = onRetry,
                    icon = Icons.Default.Refresh,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SkipOptionalPackBottomSheet(
    sheet: SkipOptionalPackSheetUi,
    onRememberChange: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    EnclaveModalBottomSheet(
        onDismissRequest = onDismiss,
    ) {
        SkipOptionalPackSheetContent(
            sheet = sheet,
            onRememberChange = onRememberChange,
            onConfirm = onConfirm,
            onDismiss = onDismiss,
        )
    }
}

@Composable
internal fun SkipOptionalPackSheetContent(
    sheet: SkipOptionalPackSheetUi,
    onRememberChange: (Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Skip file?",
            style = EnclaveThemeAccessor.spec.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
        Text(
            text =
                if (sheet.isDownloading) {
                    "Cancel downloading ${sheet.displayName}? You can download it later in Settings."
                } else {
                    "Skip downloading ${sheet.displayName}? You can always download it later in Settings."
                },
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = sheet.rememberDecision,
                        onValueChange = onRememberChange,
                        role = Role.Checkbox,
                    ).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EnclaveCheckbox(
                checked = sheet.rememberDecision,
                onCheckedChange = null,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Remember my decision",
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EnclaveSecondaryButton(
                text = "Cancel",
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
            EnclavePrimaryButton(
                text = "Skip",
                onClick = onConfirm,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
