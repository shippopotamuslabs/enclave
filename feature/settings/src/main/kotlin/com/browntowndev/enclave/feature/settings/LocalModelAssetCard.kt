package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwipeToDeleteRow
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.domain.util.formatBytes

@Composable
internal fun LocalModelAssetCard(localModelAssetCardArgs: LocalModelAssetCardArgs) {
    if (localModelAssetCardArgs.isSwipeable) {
        EnclaveSwipeToDeleteRow(onDelete = { localModelAssetCardArgs.onRequestDeleteAsset?.invoke(localModelAssetCardArgs.asset) }) {
            LocalModelAssetCardContent(
                asset = localModelAssetCardArgs.asset,
                reDownloadProgress = localModelAssetCardArgs.reDownloadProgress,
                showPresets = localModelAssetCardArgs.showPresets,
                onSelectAsset = localModelAssetCardArgs.onSelectAsset,
                onReDownloadClick = localModelAssetCardArgs.onReDownloadClick,
            )
        }
    } else {
        LocalModelAssetCardContent(
            asset = localModelAssetCardArgs.asset,
            reDownloadProgress = localModelAssetCardArgs.reDownloadProgress,
            showPresets = localModelAssetCardArgs.showPresets,
            onSelectAsset = localModelAssetCardArgs.onSelectAsset,
            onReDownloadClick = localModelAssetCardArgs.onReDownloadClick,
        )
    }
}

@Composable
private fun LocalModelAssetCardContent(
    asset: LocalModelAssetUi,
    reDownloadProgress: ReDownloadProgressUi?,
    showPresets: Boolean,
    onSelectAsset: (LocalModelAssetUi) -> Unit,
    onReDownloadClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                    borderColor = enclaveBorderColor(),
                    withShadow = false,
                ).clickable { onSelectAsset(asset) }
                .padding(ShippopotamusSpacing.s16),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            LocalModelAssetTitleRow(asset)
            Text(
                text = "${asset.providerName} • ${asset.format}",
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
                modifier = Modifier.padding(top = 2.dp),
            )
            Text(
                text = formatBytes(asset.sizeInBytes),
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
                modifier = Modifier.padding(top = 2.dp),
            )
            DownloadOnlyStatusText(asset)
            if (showPresets) {
                Text(
                    text = "${asset.configurations.size} Preset(s)",
                    style = EnclaveThemeAccessor.spec.typography.labelSmall,
                    color = EnclaveThemeAccessor.colors.accent,
                    modifier = Modifier.padding(top = ShippopotamusSpacing.s4),
                )
            }
        }

        AssetTrailingAction(
            asset = asset,
            reDownloadProgress = reDownloadProgress,
            showPresets = showPresets,
            onReDownloadClick = onReDownloadClick,
        )
    }
}

@Composable
private fun LocalModelAssetTitleRow(asset: LocalModelAssetUi) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = asset.friendlyName,
            style = EnclaveThemeAccessor.spec.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
        if (asset.isMultimodal) {
            Spacer(modifier = Modifier.width(ShippopotamusSpacing.s4))
            Icon(
                imageVector = Icons.Default.Visibility,
                contentDescription = "Vision capable",
                modifier = Modifier.size(16.dp),
                tint = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    }
}

@Composable
private fun DownloadOnlyStatusText(asset: LocalModelAssetUi) {
    if (!asset.isDownloadOnly || asset.isSoftDeleted) return
    Text(
        text =
            if (asset.hasFailedDownload) {
                ModelPackUiMapper.LABEL_FAILED
            } else {
                ModelPackUiMapper.LABEL_NOT_CHOSEN
            },
        style = EnclaveThemeAccessor.spec.typography.labelSmall,
        color =
            if (asset.hasFailedDownload) {
                EnclaveThemeAccessor.colors.error
            } else {
                EnclaveThemeAccessor.colors.textMuted
            },
        modifier = Modifier.padding(top = ShippopotamusSpacing.s4),
    )
}

@Composable
private fun AssetTrailingAction(
    asset: LocalModelAssetUi,
    reDownloadProgress: ReDownloadProgressUi?,
    showPresets: Boolean,
    onReDownloadClick: () -> Unit,
) {
    if (showsDownloadIndicator(asset, reDownloadProgress, showPresets)) {
        ReDownloadProgressIndicator(
            reDownloadProgressIndicatorArgs =
                ReDownloadProgressIndicatorArgs(
                    reDownloadProgress = reDownloadProgress,
                    onDownloadClick = onReDownloadClick,
                    downloadContentDescription = "Download Model ${asset.friendlyName}",
                    completeContentDescription = "Download Complete",
                    failedContentDescription = failedDownloadDescription(reDownloadProgress),
                    reofferDownloadOnFailed = false,
                ),
        )
    }
    if (showsDetailsChevron(asset, reDownloadProgress, showPresets)) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = "View details",
            modifier = Modifier.padding(start = ShippopotamusSpacing.s4),
        )
    }
}

internal fun showsDownloadIndicator(
    asset: LocalModelAssetUi,
    reDownloadProgress: ReDownloadProgressUi?,
    showPresets: Boolean,
): Boolean = !showPresets || reDownloadProgress != null || asset.isDownloadOnly

internal fun showsDetailsChevron(
    asset: LocalModelAssetUi,
    reDownloadProgress: ReDownloadProgressUi?,
    showPresets: Boolean,
): Boolean = reDownloadProgress == null && showPresets && !asset.isDownloadOnly

internal fun failedDownloadDescription(reDownloadProgress: ReDownloadProgressUi?): String =
    if (reDownloadProgress is ReDownloadProgressUi.Failed) {
        "Download Failed: ${reDownloadProgress.error}"
    } else {
        "Download Failed"
    }

internal fun isLocalModelAssetSwipeable(onRequestDeleteAsset: ((LocalModelAssetUi) -> Unit)?): Boolean = onRequestDeleteAsset != null
