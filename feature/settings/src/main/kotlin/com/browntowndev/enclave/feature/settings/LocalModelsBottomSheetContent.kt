package com.browntowndev.enclave.feature.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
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
