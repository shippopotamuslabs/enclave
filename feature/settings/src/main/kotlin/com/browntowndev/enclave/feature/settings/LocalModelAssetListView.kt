package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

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

            if (displayedLocalModels.isNotEmpty()) {
                item {
                    EnclaveSectionHeader(text = "Models")
                }
                items(displayedLocalModels, key = { it.metadataId }) { asset ->
                    LocalModelAssetCard(
                        asset = asset,
                        reDownloadProgress = reDownloadStates[asset.metadataId],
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
                    )
                }
            }

            if (displayedAvailableToDownloadModels.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
                    EnclaveSectionHeader(text = "Removed")
                }
                items(displayedAvailableToDownloadModels, key = { "dl_${it.metadataId}" }) { asset ->
                    LocalModelAssetCard(
                        asset = asset,
                        reDownloadProgress = reDownloadStates[asset.metadataId],
                        onSelectAsset = { onReDownloadModel(asset.metadataId) },
                        onRequestDeleteAsset = null,
                        onReDownloadClick = { onReDownloadModel(asset.metadataId) },
                    )
                }
            }

            if (modelPacks.isEmpty() && displayedLocalModels.isEmpty() && displayedAvailableToDownloadModels.isEmpty()) {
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
    items(modelPacks, key = { it.packId }) { pack ->
        ModelPackCard(
            pack = pack,
            reDownloadProgress = packReDownloadStates[pack.packId],
            onDownload = { onDownloadModelPack(pack.packId) },
            onReDownload = { onDownloadModelPack(pack.packId) },
            onRequestDelete = { onRequestDeleteModelPack(pack) },
        )
    }
}

@Composable
private fun LocalModelAssetCard(
    asset: LocalModelAssetUi,
    reDownloadProgress: ReDownloadProgressUi?,
    onSelectAsset: (LocalModelAssetUi) -> Unit,
    onRequestDeleteAsset: ((LocalModelAssetUi) -> Unit)?,
    onReDownloadClick: () -> Unit,
) {
    val card: @Composable () -> Unit = {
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
                Text(
                    text = "${asset.providerName} • ${asset.format}",
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Text(
                    text = "${(asset.sizeInBytes / (1024 * 1024 * 1024.0)).format(2)} GB",
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                    modifier = Modifier.padding(top = 2.dp),
                )
                if (asset.isDownloadOnly && !asset.isSoftDeleted) {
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
                if (onRequestDeleteAsset != null) {
                    Text(
                        text = "${asset.configurations.size} Preset(s)",
                        style = EnclaveThemeAccessor.spec.typography.labelSmall,
                        color = EnclaveThemeAccessor.colors.accent,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }

            val isDownloadOnlyAsset = asset.isDownloadOnly
            if (onRequestDeleteAsset == null || reDownloadProgress != null || isDownloadOnlyAsset) {
                Box(
                    modifier = Modifier.size(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when (reDownloadProgress) {
                        null, ReDownloadProgressUi.Idle, ReDownloadProgressUi.Queued -> {
                            EnclaveIconButton(
                                onClick = onReDownloadClick,
                                icon = Icons.Default.Download,
                                contentDescription = "Download Model ${asset.friendlyName}",
                                modifier = Modifier.size(24.dp),
                                size = 24.dp,
                                withShadow = false,
                            )
                        }
                        is ReDownloadProgressUi.Preparing -> {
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
                        is ReDownloadProgressUi.Complete -> {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Download Complete",
                                tint = EnclaveThemeAccessor.colors.success,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        is ReDownloadProgressUi.Failed -> {
                            Icon(
                                imageVector = Icons.Default.Error,
                                contentDescription = "Download Failed: ${reDownloadProgress.error}",
                                tint = EnclaveThemeAccessor.colors.error,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            val isInstalledAssetRow = !asset.isDownloadOnly
            if (reDownloadProgress == null && onRequestDeleteAsset != null && isInstalledAssetRow) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "View details",
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }
    }

    if (isLocalModelAssetSwipeable(onRequestDeleteAsset)) {
        val dismissState =
            rememberSwipeToDismissBoxState(
                confirmValueChange = { value ->
                    if (value == SwipeToDismissBoxValue.EndToStart) {
                        // isLocalModelAssetSwipeable guards this block on a non-null callback.
                        onRequestDeleteAsset?.invoke(asset)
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
                        contentDescription = "Delete",
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(end = 16.dp),
                    )
                }
            },
        ) { card() }
    } else {
        card()
    }
}


private fun Double.format(digits: Int) = "%.${digits}f".format(this)

internal fun isLocalModelAssetSwipeable(onRequestDeleteAsset: ((LocalModelAssetUi) -> Unit)?): Boolean = onRequestDeleteAsset != null
