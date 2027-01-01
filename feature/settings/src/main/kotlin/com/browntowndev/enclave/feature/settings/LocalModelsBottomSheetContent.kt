package com.browntowndev.enclave.feature.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.enclave.rememberHideAndNavigate
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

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

// ENC-1438 (LongParameterList, 16 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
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
    onConfirmDeletionWithReassignment: (ReassignmentIds) -> Unit,
    onDismissDeletionSafety: () -> Unit,
    onReDownloadModel: (String) -> Unit,
    onDownloadModelPack: (String) -> Unit,
    onDeleteModelPack: (String) -> Unit,
    packReDownloadStates: Map<String, ReDownloadProgressUi> = emptyMap(),
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var pendingDeleteTarget by remember { mutableStateOf<LocalDeleteTarget?>(null) }

    val hideAndNavigate = rememberHideAndNavigate(sheetState, onDismiss)

    EnclaveModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            val viewState = remember(uiState) { sheetViewFor(uiState) }

            LocalModelsSheetAnimatedContent(
                localModelsSheetAnimatedContentArgs =
                    LocalModelsSheetAnimatedContentArgs(
                        viewState = viewState,
                        uiState = uiState,
                        reDownloadStates = reDownloadStates,
                        packReDownloadStates = packReDownloadStates,
                        onDismiss = onDismiss,
                        onNavigateToLocalModelConfigure = onNavigateToLocalModelConfigure,
                        onSelectLocalModelAsset = onSelectLocalModelAsset,
                        onSelectLocalModelConfig = onSelectLocalModelConfig,
                        onConfirmDeletionWithReassignment = onConfirmDeletionWithReassignment,
                        onDismissDeletionSafety = onDismissDeletionSafety,
                        onReDownloadModel = onReDownloadModel,
                        onDownloadModelPack = onDownloadModelPack,
                        hideAndNavigate = hideAndNavigate,
                        onRequestDeleteTarget = { target -> pendingDeleteTarget = target },
                    ),
            )
        }

        if (uiState.deletion.showLastModelAlert) {
            LastModelAlertDialog(onDismiss = onDismissDeletionSafety)
        }

        pendingDeleteTarget?.let { deleteTarget ->
            LocalDeleteConfirmationDialog(
                target = deleteTarget,
                onConfirmDelete = { target ->
                    confirmLocalDelete(
                        target = target,
                        onDeleteLocalModelAsset = onDeleteLocalModelAsset,
                        onDeleteLocalModelConfig = onDeleteLocalModelConfig,
                        onDeleteModelPack = onDeleteModelPack,
                    )
                    pendingDeleteTarget = null
                },
                onDismiss = { pendingDeleteTarget = null },
            )
        }
    }
}

private fun sheetViewFor(uiState: SettingsUiState): LocalModelsSheetView =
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

private data class LocalModelsSheetAnimatedContentArgs(
    val viewState: LocalModelsSheetView,
    val uiState: SettingsUiState,
    val reDownloadStates: Map<String, ReDownloadProgressUi>,
    val packReDownloadStates: Map<String, ReDownloadProgressUi>,
    val onDismiss: () -> Unit,
    val onNavigateToLocalModelConfigure: () -> Unit,
    val onSelectLocalModelAsset: (LocalModelAssetUi?) -> Unit,
    val onSelectLocalModelConfig: (LocalModelConfigUi?) -> Unit,
    val onConfirmDeletionWithReassignment: (ReassignmentIds) -> Unit,
    val onDismissDeletionSafety: () -> Unit,
    val onReDownloadModel: (String) -> Unit,
    val onDownloadModelPack: (String) -> Unit,
    val hideAndNavigate: ((() -> Unit) -> Unit),
    val onRequestDeleteTarget: (LocalDeleteTarget) -> Unit,
)

// ENC-943 (LongMethod, 77 lines): Compose sheet body: declarative layout in reading order; grouping rejected: extracting would fragment the declarative reading order.
@Suppress("LongMethod")
@Composable
private fun LocalModelsSheetAnimatedContent(localModelsSheetAnimatedContentArgs: LocalModelsSheetAnimatedContentArgs) {
    AnimatedContent(targetState = localModelsSheetAnimatedContentArgs.viewState, label = "LocalModelsSheetTransition") { state ->
        when (state) {
            is LocalModelsSheetView.ConfigList -> {
                LocalModelConfigListView(
                    asset = state.asset,
                    callbacks =
                        LocalModelConfigListCallbacks(
                            onDismiss = localModelsSheetAnimatedContentArgs.onDismiss,
                            onBack = { localModelsSheetAnimatedContentArgs.onSelectLocalModelAsset(null) },
                            onEditConfig = { config ->
                                localModelsSheetAnimatedContentArgs.onSelectLocalModelConfig(config)
                                localModelsSheetAnimatedContentArgs.hideAndNavigate(
                                    localModelsSheetAnimatedContentArgs
                                        .onNavigateToLocalModelConfigure,
                                )
                            },
                            onRequestDeleteAsset = { asset ->
                                localModelsSheetAnimatedContentArgs.onRequestDeleteTarget(
                                    LocalDeleteTarget.Asset(
                                        asset.metadataId,
                                        asset
                                            .friendlyName,
                                    ),
                                )
                            },
                            onRequestDeleteConfig = { config ->
                                localModelsSheetAnimatedContentArgs.onRequestDeleteTarget(
                                    LocalDeleteTarget.Config(config.id, config.displayName),
                                )
                            },
                            onAddConfig = {
                                localModelsSheetAnimatedContentArgs.onSelectLocalModelConfig(
                                    LocalModelConfigUi(
                                        localModelId =
                                            state.asset.metadataId,
                                    ),
                                )
                                localModelsSheetAnimatedContentArgs.hideAndNavigate(
                                    localModelsSheetAnimatedContentArgs
                                        .onNavigateToLocalModelConfigure,
                                )
                            },
                        ),
                )
            }
            is LocalModelsSheetView.AssetList -> {
                LocalModelAssetListView(
                    lists =
                        LocalModelAssetLists(
                            modelPacks = localModelsSheetAnimatedContentArgs.uiState.localModelsSheet.modelPacks,
                            localModels = localModelsSheetAnimatedContentArgs.uiState.localModelsSheet.models,
                            availableToDownloadModels = localModelsSheetAnimatedContentArgs.uiState.localModelsSheet.availableDownloads,
                        ),
                    reDownloadProgress =
                        ReDownloadProgressStates(
                            reDownloadStates = localModelsSheetAnimatedContentArgs.reDownloadStates,
                            packReDownloadStates = localModelsSheetAnimatedContentArgs.packReDownloadStates,
                        ),
                    callbacks =
                        LocalModelAssetListCallbacks(
                            onDismiss = localModelsSheetAnimatedContentArgs.onDismiss,
                            onSelectAsset = { asset -> localModelsSheetAnimatedContentArgs.onSelectLocalModelAsset(asset) },
                            onRequestDeleteAsset = { asset ->
                                localModelsSheetAnimatedContentArgs.onRequestDeleteTarget(
                                    LocalDeleteTarget.Asset(
                                        asset.metadataId,
                                        asset
                                            .friendlyName,
                                    ),
                                )
                            },
                            onReDownloadModel = localModelsSheetAnimatedContentArgs.onReDownloadModel,
                            onDownloadModelPack = localModelsSheetAnimatedContentArgs.onDownloadModelPack,
                            onRequestDeleteModelPack = { pack ->
                                localModelsSheetAnimatedContentArgs.onRequestDeleteTarget(
                                    LocalDeleteTarget.Pack(pack.packId, pack.displayName),
                                )
                            },
                        ),
                )
            }
            is LocalModelsSheetView.Reassignment -> {
                ReassignmentView(
                    modelTypes = state.modelTypes,
                    reassignmentOptions = state.options,
                    onConfirm = localModelsSheetAnimatedContentArgs.onConfirmDeletionWithReassignment,
                    onDismiss = localModelsSheetAnimatedContentArgs.onDismissDeletionSafety,
                )
            }
        }
    }
}

@Composable
private fun LastModelAlertDialog(onDismiss: () -> Unit) {
    EnclaveAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cannot Delete Model") },
        text = { Text("At least one local or API model must remain. You cannot delete the last available model.") },
        confirmButton = {
            EnclaveTextButton(text = "OK", onClick = onDismiss)
        },
    )
}

private fun localDeleteTitle(target: LocalDeleteTarget): String =
    when (target) {
        is LocalDeleteTarget.Asset -> "Delete Model?"
        is LocalDeleteTarget.Config -> "Delete Preset?"
        is LocalDeleteTarget.Pack -> "Delete Model Pack?"
    }

private fun localDeleteMessage(target: LocalDeleteTarget): String =
    when (target) {
        is LocalDeleteTarget.Asset ->
            "Delete ${target.displayName}? This removes the model and all of its presets."
        is LocalDeleteTarget.Config ->
            "Delete ${target.displayName}? This preset will be removed."
        is LocalDeleteTarget.Pack ->
            "Delete ${target.displayName}? All pack files will be removed from this device."
    }

private fun confirmLocalDelete(
    target: LocalDeleteTarget,
    onDeleteLocalModelAsset: (String) -> Unit,
    onDeleteLocalModelConfig: (String) -> Unit,
    onDeleteModelPack: (String) -> Unit,
) {
    when (target) {
        is LocalDeleteTarget.Asset -> onDeleteLocalModelAsset(target.id)
        is LocalDeleteTarget.Config -> onDeleteLocalModelConfig(target.id)
        is LocalDeleteTarget.Pack -> onDeleteModelPack(target.packId)
    }
}

@Composable
private fun LocalDeleteConfirmationDialog(
    target: LocalDeleteTarget,
    onConfirmDelete: (LocalDeleteTarget) -> Unit,
    onDismiss: () -> Unit,
) {
    DeleteConfirmationDialog(
        title = localDeleteTitle(target),
        message = localDeleteMessage(target),
        confirmLabel = "Delete",
        onConfirm = { onConfirmDelete(target) },
        onDismiss = onDismiss,
    )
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
            onConfirmDeletionWithReassignment = { _ -> },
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
            onConfirmDeletionWithReassignment = { _ -> },
            onDismissDeletionSafety = {},
            onReDownloadModel = {},
            onDownloadModelPack = {},
            onDeleteModelPack = {},
            packReDownloadStates = emptyMap(),
        )
    }
}
