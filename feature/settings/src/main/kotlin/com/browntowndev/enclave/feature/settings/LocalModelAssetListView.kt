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

internal data class LocalModelAssetLists(
    val modelPacks: List<ModelPackUi>,
    val localModels: List<LocalModelAssetUi>,
    val availableToDownloadModels: List<LocalModelAssetUi>,
)

internal data class ReDownloadProgressStates(
    val reDownloadStates: Map<String, ReDownloadProgressUi>,
    val packReDownloadStates: Map<String, ReDownloadProgressUi>,
)

internal data class LocalModelAssetListCallbacks(
    val onDismiss: () -> Unit,
    val onSelectAsset: (LocalModelAssetUi) -> Unit,
    val onRequestDeleteAsset: (LocalModelAssetUi) -> Unit,
    val onReDownloadModel: (String) -> Unit,
    val onDownloadModelPack: (String) -> Unit,
    val onRequestDeleteModelPack: (ModelPackUi) -> Unit,
)

@Composable
internal fun LocalModelAssetListView(
    lists: LocalModelAssetLists,
    reDownloadProgress: ReDownloadProgressStates,
    callbacks: LocalModelAssetListCallbacks,
) {
    val displayedLocalModels =
        remember(lists.localModels) {
            lists.localModels.filter { !it.isImageGenerationCapable }
        }
    val displayedAvailableToDownloadModels =
        remember(lists.availableToDownloadModels) {
            lists.availableToDownloadModels.filter { !it.isImageGenerationCapable }
        }

    Column(modifier = Modifier.fillMaxWidth()) {
        EnclaveSheetHeader(
            title = "Local AI Models",
            subtitle = "Manage your model packs, local models, and tuning presets.",
            onDismiss = callbacks.onDismiss,
        )

        LazyColumn(
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
        ) {
            modelPacksSection(
                modelPacks = lists.modelPacks,
                packReDownloadStates = reDownloadProgress.packReDownloadStates,
                onDownloadModelPack = callbacks.onDownloadModelPack,
                onRequestDeleteModelPack = callbacks.onRequestDeleteModelPack,
            )

            localModelsSection(
                displayedLocalModels = displayedLocalModels,
                reDownloadStates = reDownloadProgress.reDownloadStates,
                onSelectAsset = callbacks.onSelectAsset,
                onRequestDeleteAsset = callbacks.onRequestDeleteAsset,
                onReDownloadModel = callbacks.onReDownloadModel,
            )

            availableDownloadsSection(
                displayedAvailableToDownloadModels = displayedAvailableToDownloadModels,
                reDownloadStates = reDownloadProgress.reDownloadStates,
                onReDownloadModel = callbacks.onReDownloadModel,
            )

            if (isLocalModelListEmpty(lists.modelPacks, displayedLocalModels, displayedAvailableToDownloadModels)) {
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
