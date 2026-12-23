package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwipeToDeleteRow
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.domain.util.formatBytes

@Composable
internal fun LocalModelAssetListView(
    modelPacks: List<ModelPackUi>,
    localModels: List<LocalModelAssetUi>,
    availableToDownloadModels: List<LocalModelAssetUi>,
    reDownloadStates: Map<String, ReDownloadProgressUi>,
    packReDownloadStates: Map<String, ReDownloadProgressUi>,
    onDismiss: () -> Unit,
    onSelectAsset: (LocalModelAssetUi) -> Unit,
    onRequestDeleteAsset: (LocalModelAssetUi) -> Unit,
    onReDownloadModel: (String) -> Unit,
    onDownloadModelPack: (String) -> Unit,
    onRequestDeleteModelPack: (ModelPackUi) -> Unit,
) {
    val displayedLocalModels =
        remember(localModels) {
            localModels.filter { !it.isImageGenerationCapable }
        }
    val displayedAvailableToDownloadModels =
        remember(availableToDownloadModels) {
            availableToDownloadModels.filter { !it.isImageGenerationCapable }
        }

    Column(modifier = Modifier.fillMaxWidth()) {
        EnclaveSheetHeader(
            title = "Local AI Models",
            subtitle = "Manage your model packs, local models, and tuning presets.",
            onDismiss = onDismiss,
        )

        LazyColumn(
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
        ) {
            modelPacksSection(
                modelPacks = modelPacks,
                packReDownloadStates = packReDownloadStates,
                onDownloadModelPack = onDownloadModelPack,
                onRequestDeleteModelPack = onRequestDeleteModelPack,
            )

            localModelsSection(
                displayedLocalModels = displayedLocalModels,
                reDownloadStates = reDownloadStates,
                onSelectAsset = onSelectAsset,
                onRequestDeleteAsset = onRequestDeleteAsset,
                onReDownloadModel = onReDownloadModel,
            )

            availableDownloadsSection(
                displayedAvailableToDownloadModels = displayedAvailableToDownloadModels,
                reDownloadStates = reDownloadStates,
                onReDownloadModel = onReDownloadModel,
            )

            if (isLocalModelListEmpty(modelPacks, displayedLocalModels, displayedAvailableToDownloadModels)) {
                item {
                    Text(
                        text = "No local models or packs yet.",
                        style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                        modifier = Modifier.padding(bottom = 16.dp),
                    )
                }
            }
        }
    }
}

private fun isLocalModelListEmpty(
    modelPacks: List<ModelPackUi>,
    displayedLocalModels: List<LocalModelAssetUi>,
    displayedAvailableToDownloadModels: List<LocalModelAssetUi>,
): Boolean =
    modelPacks.isEmpty() && displayedLocalModels.isEmpty() && displayedAvailableToDownloadModels.isEmpty()

private fun LazyListScope.localModelsSection(
    displayedLocalModels: List<LocalModelAssetUi>,
    reDownloadStates: Map<String, ReDownloadProgressUi>,
    onSelectAsset: (LocalModelAssetUi) -> Unit,
    onRequestDeleteAsset: (LocalModelAssetUi) -> Unit,
    onReDownloadModel: (String) -> Unit,
) {
    if (displayedLocalModels.isEmpty()) return
    item {
        EnclaveSectionHeader(text = "Models")
    }
    items(displayedLocalModels, key = { it.metadataId }, contentType = { "local_model_asset" }) { asset ->
        LocalModelAssetCard(
            localModelAssetCardArgs = LocalModelAssetCardArgs(
                asset = asset,
                reDownloadProgress = reDownloadStates[asset.metadataId],
                showPresets = true,
                isSwipeable = true,
                onSelectAsset = {
                // Registered-but-absent models open their presets so they
                // stay editable/deletable; only soft-deleted rows download
                // on tap. The download icon remains the primary action.
                if (asset.isSoftDeleted) {
                    onReDownloadModel(asset.metadataId)
                } else {
                    onSelectAsset(asset)
                }
            },
                onRequestDeleteAsset = onRequestDeleteAsset,
                onReDownloadClick = { onReDownloadModel(asset.metadataId) },
            ),
        )
    }
}

private fun LazyListScope.availableDownloadsSection(
    displayedAvailableToDownloadModels: List<LocalModelAssetUi>,
    reDownloadStates: Map<String, ReDownloadProgressUi>,
    onReDownloadModel: (String) -> Unit,
) {
    if (displayedAvailableToDownloadModels.isEmpty()) return
    item {
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
        EnclaveSectionHeader(text = "Removed")
    }
    items(displayedAvailableToDownloadModels, key = { "dl_${it.metadataId}" }, contentType = { "local_model_asset" }) { asset ->
        LocalModelAssetCard(
            localModelAssetCardArgs = LocalModelAssetCardArgs(
                asset = asset,
                reDownloadProgress = reDownloadStates[asset.metadataId],
                showPresets = false,
                isSwipeable = false,
                onSelectAsset = { onReDownloadModel(asset.metadataId) },
                onRequestDeleteAsset = null,
                onReDownloadClick = { onReDownloadModel(asset.metadataId) },
            ),
        )
    }
}

private fun LazyListScope.modelPacksSection(
    modelPacks: List<ModelPackUi>,
    packReDownloadStates: Map<String, ReDownloadProgressUi>,
    onDownloadModelPack: (String) -> Unit,
    onRequestDeleteModelPack: (ModelPackUi) -> Unit,
) {
    if (modelPacks.isEmpty()) {
        return
    }
    item(key = "model_packs_header") {
        EnclaveSectionHeader(text = "Model packs")
    }
    items(modelPacks, key = { it.packId }, contentType = { "model_pack_card" }) { pack ->
        ModelPackCard(
            pack = pack,
            reDownloadProgress = packReDownloadStates[pack.packId],
            onDownload = { onDownloadModelPack(pack.packId) },
            onRequestDelete = { onRequestDeleteModelPack(pack) },
        )
    }
}

private data class LocalModelAssetCardArgs(
    val asset: LocalModelAssetUi,
    val reDownloadProgress: ReDownloadProgressUi?,
    val showPresets: Boolean,
    val isSwipeable: Boolean,
    val onSelectAsset: (LocalModelAssetUi) -> Unit,
    val onRequestDeleteAsset: ((LocalModelAssetUi) -> Unit)?,
    val onReDownloadClick: () -> Unit,
)

@Composable
private fun LocalModelAssetCard(
    localModelAssetCardArgs: LocalModelAssetCardArgs,
) {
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
                .padding(16.dp),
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
                    modifier = Modifier.padding(top = 4.dp),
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
            Spacer(modifier = Modifier.width(4.dp))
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
        modifier = Modifier.padding(top = 4.dp),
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
            reDownloadProgressIndicatorArgs = ReDownloadProgressIndicatorArgs(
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
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

private fun showsDownloadIndicator(
    asset: LocalModelAssetUi,
    reDownloadProgress: ReDownloadProgressUi?,
    showPresets: Boolean,
): Boolean = !showPresets || reDownloadProgress != null || asset.isDownloadOnly

private fun showsDetailsChevron(
    asset: LocalModelAssetUi,
    reDownloadProgress: ReDownloadProgressUi?,
    showPresets: Boolean,
): Boolean = reDownloadProgress == null && showPresets && !asset.isDownloadOnly

private fun failedDownloadDescription(reDownloadProgress: ReDownloadProgressUi?): String =
    if (reDownloadProgress is ReDownloadProgressUi.Failed) {
        "Download Failed: ${reDownloadProgress.error}"
    } else {
        "Download Failed"
    }

internal fun isLocalModelAssetSwipeable(onRequestDeleteAsset: ((LocalModelAssetUi) -> Unit)?): Boolean = onRequestDeleteAsset != null
