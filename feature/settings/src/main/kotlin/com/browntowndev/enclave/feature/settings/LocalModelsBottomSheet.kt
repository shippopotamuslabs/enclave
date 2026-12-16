package com.browntowndev.enclave.feature.settings

import androidx.compose.animation.AnimatedContent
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveMenuSurface
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import kotlinx.coroutines.launch

private sealed interface LocalModelsSheetView {
    data object AssetList : LocalModelsSheetView

    data class ConfigList(
        val asset: LocalModelAssetUi,
    ) : LocalModelsSheetView

    data class Reassignment(
        val modelTypes: List<ModelTypeUi>,
        val options: List<ReassignmentOptionUi>,
    ) : LocalModelsSheetView
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalModelsBottomSheet(
    uiState: SettingsUiState,
    onDismiss: () -> Unit,
    onNavigateToLocalModelConfigure: () -> Unit,
    onSelectLocalModelAsset: (LocalModelAssetUi?) -> Unit,
    onSelectLocalModelConfig: (LocalModelConfigUi?) -> Unit,
    onDeleteLocalModelAsset: (String) -> Unit,
    onDeleteLocalModelConfig: (String) -> Unit,
    onConfirmDeletionWithReassignment: (String?, String?, String?) -> Unit,
    onDismissDeletionSafety: () -> Unit,
    onDeleteModelPack: (String) -> Unit,
    reDownloadViewModel: ModelReDownloadViewModel = hiltViewModel(),
) {
    val reDownloadUiState by reDownloadViewModel.uiState.collectAsStateWithLifecycle()
    val reDownloadStates = reDownloadUiState.modelStates
    val packReDownloadStates = reDownloadUiState.packStates

    LocalModelsBottomSheetContent(
        uiState = uiState,
        reDownloadStates = reDownloadStates,
        onDismiss = onDismiss,
        onNavigateToLocalModelConfigure = onNavigateToLocalModelConfigure,
        onSelectLocalModelAsset = onSelectLocalModelAsset,
        onSelectLocalModelConfig = onSelectLocalModelConfig,
        onDeleteLocalModelAsset = onDeleteLocalModelAsset,
        onDeleteLocalModelConfig = onDeleteLocalModelConfig,
        onConfirmDeletionWithReassignment = onConfirmDeletionWithReassignment,
        onDismissDeletionSafety = onDismissDeletionSafety,
        onReDownloadModel = { modelId -> reDownloadViewModel.reDownloadModel(modelId) },
        onDownloadModelPack = { packId -> reDownloadViewModel.reDownloadPack(packId) },
        onDeleteModelPack = onDeleteModelPack,
        packReDownloadStates = packReDownloadStates,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalModelsBottomSheetContent(
    uiState: SettingsUiState,
    reDownloadStates: Map<String, ReDownloadProgressUi>,
    onDismiss: () -> Unit,
    onNavigateToLocalModelConfigure: () -> Unit,
    onSelectLocalModelAsset: (LocalModelAssetUi?) -> Unit,
    onSelectLocalModelConfig: (LocalModelConfigUi?) -> Unit,
    onDeleteLocalModelAsset: (String) -> Unit,
    onDeleteLocalModelConfig: (String) -> Unit,
    onConfirmDeletionWithReassignment: (String?, String?, String?) -> Unit,
    onDismissDeletionSafety: () -> Unit,
    onReDownloadModel: (String) -> Unit,
    onDownloadModelPack: (String) -> Unit,
    onDeleteModelPack: (String) -> Unit,
    packReDownloadStates: Map<String, ReDownloadProgressUi> = emptyMap(),
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var pendingDeleteTarget by remember { mutableStateOf<LocalDeleteTarget?>(null) }
    val scope = rememberCoroutineScope()

    val hideAndNavigate: (() -> Unit) -> Unit = { onNavigate ->
        scope.launch {
            sheetState.hide()
            onNavigate()
            onDismiss()
        }
    }

    EnclaveModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            val viewState =
                remember(uiState) {
                    when {
                        uiState.deletion.modelTypesNeedingReassignment.isNotEmpty() ->
                            LocalModelsSheetView.Reassignment(
                                modelTypes = uiState.deletion.modelTypesNeedingReassignment,
                                options = uiState.deletion.reassignmentOptions,
                            )
                        uiState.localModelsSheet.selectedAsset != null ->
                            LocalModelsSheetView.ConfigList(uiState.localModelsSheet.selectedAsset)
                        else ->
                            LocalModelsSheetView.AssetList
                    }
                }

            AnimatedContent(targetState = viewState, label = "LocalModelsSheetTransition") { state ->
                when (state) {
                    is LocalModelsSheetView.ConfigList -> {
                        LocalModelConfigListView(
                            asset = state.asset,
                            onDismiss = onDismiss,
                            onBack = { onSelectLocalModelAsset(null) },
                            onEditConfig = { config ->
                                onSelectLocalModelConfig(config)
                                hideAndNavigate(onNavigateToLocalModelConfigure)
                            },
                            onRequestDeleteAsset = { asset ->
                                pendingDeleteTarget = LocalDeleteTarget.Asset(asset.metadataId, asset.friendlyName)
                            },
                            onRequestDeleteConfig = { config ->
                                pendingDeleteTarget = LocalDeleteTarget.Config(config.id, config.displayName)
                            },
                            onAddConfig = {
                                onSelectLocalModelConfig(LocalModelConfigUi(localModelId = state.asset.metadataId))
                                hideAndNavigate(onNavigateToLocalModelConfigure)
                            },
                        )
                    }
                    is LocalModelsSheetView.AssetList -> {
                        LocalModelAssetListView(
                            modelPacks = uiState.localModelsSheet.modelPacks,
                            localModels = uiState.localModelsSheet.models,
                            availableToDownloadModels = uiState.localModelsSheet.availableDownloads,
                            reDownloadStates = reDownloadStates,
                            packReDownloadStates = packReDownloadStates,
                            onDismiss = onDismiss,
                            onSelectAsset = { asset -> onSelectLocalModelAsset(asset) },
                            onRequestDeleteAsset = { asset ->
                                pendingDeleteTarget = LocalDeleteTarget.Asset(asset.metadataId, asset.friendlyName)
                            },
                            onReDownloadModel = onReDownloadModel,
                            onDownloadModelPack = onDownloadModelPack,
                            onRequestDeleteModelPack = { pack ->
                                pendingDeleteTarget = LocalDeleteTarget.Pack(pack.packId, pack.displayName)
                            },
                        )
                    }
                    is LocalModelsSheetView.Reassignment -> {
                        ReassignmentView(
                            modelTypes = state.modelTypes,
                            reassignmentOptions = state.options,
                            onConfirm = onConfirmDeletionWithReassignment,
                            onDismiss = onDismissDeletionSafety,
                        )
                    }
                }
            }
        }

        if (uiState.deletion.showLastModelAlert) {
            EnclaveAlertDialog(
                onDismissRequest = onDismissDeletionSafety,
                title = { Text("Cannot Delete Model") },
                text = { Text("At least one local or API model must remain. You cannot delete the last available model.") },
                confirmButton = {
                    EnclaveTextButton(text = "OK", onClick = onDismissDeletionSafety)
                },
            )
        }

        pendingDeleteTarget?.let { deleteTarget ->
            DeleteConfirmationDialog(
                title =
                    when (deleteTarget) {
                        is LocalDeleteTarget.Asset -> "Delete Model?"
                        is LocalDeleteTarget.Config -> "Delete Preset?"
                        is LocalDeleteTarget.Pack -> "Delete Model Pack?"
                    },
                message =
                    when (deleteTarget) {
                        is LocalDeleteTarget.Asset ->
                            "Delete ${deleteTarget.displayName}? This removes the model and all of its presets."
                        is LocalDeleteTarget.Config ->
                            "Delete ${deleteTarget.displayName}? This preset will be removed."
                        is LocalDeleteTarget.Pack ->
                            "Delete ${deleteTarget.displayName}? All pack files will be removed from this device."
                    },
                confirmLabel = "Delete",
                onConfirm = {
                    when (deleteTarget) {
                        is LocalDeleteTarget.Asset -> onDeleteLocalModelAsset(deleteTarget.id)
                        is LocalDeleteTarget.Config -> onDeleteLocalModelConfig(deleteTarget.id)
                        is LocalDeleteTarget.Pack -> onDeleteModelPack(deleteTarget.packId)
                    }
                    pendingDeleteTarget = null
                },
                onDismiss = { pendingDeleteTarget = null },
            )
        }
    }
}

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

@Composable
internal fun LocalModelConfigListView(
    asset: LocalModelAssetUi,
    onDismiss: () -> Unit,
    onBack: () -> Unit,
    onEditConfig: (LocalModelConfigUi) -> Unit,
    onRequestDeleteAsset: (LocalModelAssetUi) -> Unit,
    onRequestDeleteConfig: (LocalModelConfigUi) -> Unit,
    onAddConfig: () -> Unit,
) {
    val presetSubtitle =
        if (asset.isMultimodal) {
            "Presets • Vision"
        } else {
            "Presets"
        }

    var menuExpanded by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        EnclaveSheetHeader(
            title = asset.friendlyName,
            subtitle = presetSubtitle,
            onDismiss = onDismiss,
            onBackClick = onBack,
            trailingContent = {
                Box {
                    EnclaveIconButton(
                        onClick = { menuExpanded = true },
                        icon = Icons.Default.MoreVert,
                        contentDescription = "Options",
                    )
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        modifier = Modifier.enclaveMenuSurface(),
                    ) {
                        DropdownMenuItem(
                            text = { Text("Delete") },
                            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onRequestDeleteAsset(asset)
                            },
                        )
                    }
                }
            },
        )

        LazyColumn(
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
        ) {
            items(asset.configurations, key = { it.id }) { config ->
                val isSwipeEnabled = isPresetSwipeDeletionEnabled(asset.configurations.size)
                val dismissState =
                    rememberSwipeToDismissBoxState(
                        confirmValueChange = { value ->
                            if (value == SwipeToDismissBoxValue.EndToStart) {
                                onRequestDeleteConfig(config)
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
                    gesturesEnabled = isSwipeEnabled,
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
                ) {
                    SettingsProviderCard(
                        title = config.displayName,
                        subtitle = "Temp: ${config.temperature.format(2)} | Max: ${config.maxTokens}",
                        onClick = { onEditConfig(config) },
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(16.dp))

                EnclavePrimaryButton(
                    text = "Add Preset",
                    icon = Icons.Default.Add,
                    onClick = onAddConfig,
                )
            }
        }
    }
}

@Composable
private fun ModelPackCard(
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

private sealed interface LocalDeleteTarget {
    val displayName: String

    data class Asset(
        val id: String,
        override val displayName: String,
    ) : LocalDeleteTarget

    data class Config(
        val id: String,
        override val displayName: String,
    ) : LocalDeleteTarget

    data class Pack(
        val packId: String,
        override val displayName: String,
    ) : LocalDeleteTarget
}

private fun Double.format(digits: Int) = "%.${digits}f".format(this)

internal fun isLocalModelAssetSwipeable(onRequestDeleteAsset: ((LocalModelAssetUi) -> Unit)?): Boolean = onRequestDeleteAsset != null

// ==================== PREVIEWS ====================

@Preview(showBackground = true, name = "Local Models Sheet - Assets List")
@Composable
fun PreviewLocalModelsBottomSheetAssets() {
    EnclaveTheme {
        LocalModelsBottomSheetContent(
            uiState = MockSettingsData.baseUiState,
            reDownloadStates = emptyMap(),
            onDismiss = {},
            onNavigateToLocalModelConfigure = {},
            onSelectLocalModelAsset = {},
            onSelectLocalModelConfig = {},
            onDeleteLocalModelAsset = {},
            onDeleteLocalModelConfig = {},
            onConfirmDeletionWithReassignment = { _, _, _ -> },
            onDismissDeletionSafety = {},
            onReDownloadModel = {},
            onDownloadModelPack = {},
            onDeleteModelPack = {},
            packReDownloadStates = emptyMap(),
        )
    }
}

@Preview(showBackground = true, name = "Local Models Sheet - Config List")
@Composable
fun PreviewLocalModelsBottomSheetContext() {
    EnclaveTheme {
        LocalModelsBottomSheetContent(
            uiState =
                MockSettingsData.baseUiState.copy(
                    localModelsSheet =
                        MockSettingsData.baseUiState.localModelsSheet.copy(
                            selectedAsset = MockSettingsData.localModels[0],
                        ),
                ),
            reDownloadStates = emptyMap(),
            onDismiss = {},
            onNavigateToLocalModelConfigure = {},
            onSelectLocalModelAsset = {},
            onSelectLocalModelConfig = {},
            onDeleteLocalModelAsset = {},
            onDeleteLocalModelConfig = {},
            onConfirmDeletionWithReassignment = { _, _, _ -> },
            onDismissDeletionSafety = {},
            onReDownloadModel = {},
            onDownloadModelPack = {},
            onDeleteModelPack = {},
            packReDownloadStates = emptyMap(),
        )
    }
}
