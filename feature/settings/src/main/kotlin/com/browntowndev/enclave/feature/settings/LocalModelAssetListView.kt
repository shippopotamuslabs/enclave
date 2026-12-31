package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

// ENC-943 (LongParameterList, 13 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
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
                        modifier = Modifier.padding(bottom = ShippopotamusSpacing.s16),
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
): Boolean = modelPacks.isEmpty() && displayedLocalModels.isEmpty() && displayedAvailableToDownloadModels.isEmpty()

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
            localModelAssetCardArgs =
                LocalModelAssetCardArgs(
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
            localModelAssetCardArgs =
                LocalModelAssetCardArgs(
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
