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
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.freshApiPresetDraft
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.enclave.rememberHideAndNavigate
import com.browntowndev.enclave.core.ui.component.enclave.rememberHideSheet
import com.browntowndev.enclave.domain.model.inference.ApiProvider

private sealed interface ByokSheetView {
    data object AssetList : ByokSheetView

    data class ConfigList(
        val asset: ApiModelAssetUi,
    ) : ByokSheetView

    data class Reassignment(
        val modelTypes: List<ModelTypeUi>,
        val options: List<ReassignmentOptionUi>,
    ) : ByokSheetView
}

// ENC-943 (LongParameterList, 13 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ByokBottomSheet(
    uiState: SettingsUiState,
    onDismiss: () -> Unit,
    onNavigateToByokConfigure: () -> Unit,
    onStartCreateApiModelAsset: () -> Unit,
    onSelectApiModelAsset: (ApiModelAssetUi?) -> Unit,
    onSelectApiModelConfig: (ApiModelConfigUi?) -> Unit,
    onDeleteApiModelAsset: (String, () -> Unit) -> Unit,
    onDeleteApiModelConfig: (String, () -> Unit) -> Unit,
    onDeleteVaultCredential: (VaultDeleteRequest, () -> Unit) -> Unit = { _, _ -> },
    onConfirmDeletionWithReassignment: (ReassignmentIds) -> Unit,
    onDismissDeletionSafety: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var pendingDeleteTarget by remember { mutableStateOf<ByokDeleteTarget?>(null) }

    val hideAndNavigate = rememberHideAndNavigate(sheetState, onDismiss)
    val hideSheet = rememberHideSheet(sheetState, onDismiss)

    EnclaveModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            val viewState = remember(uiState) { byokSheetViewFor(uiState) }

            ByokSheetAnimatedContent(
                byokSheetAnimatedContentArgs =
                    ByokSheetAnimatedContentArgs(
                        viewState = viewState,
                        uiState = uiState,
                        onDismiss = onDismiss,
                        onNavigateToByokConfigure = onNavigateToByokConfigure,
                        onStartCreateApiModelAsset = onStartCreateApiModelAsset,
                        onSelectApiModelAsset = onSelectApiModelAsset,
                        onSelectApiModelConfig = onSelectApiModelConfig,
                        onConfirmDeletionWithReassignment = onConfirmDeletionWithReassignment,
                        onDismissDeletionSafety = onDismissDeletionSafety,
                        hideAndNavigate = hideAndNavigate,
                        hideSheet = hideSheet,
                        onRequestDeleteTarget = { target -> pendingDeleteTarget = target },
                    ),
            )
        }

        if (uiState.deletion.showLastModelAlert) {
            ByokLastModelAlertDialog(onDismiss = onDismissDeletionSafety)
        }

        pendingDeleteTarget?.let { deleteTarget ->
            ByokDeleteConfirmationDialog(
                byokDeleteConfirmationDialogArgs =
                    ByokDeleteConfirmationDialogArgs(
                        target = deleteTarget,
                        onDeleteApiModelAsset = onDeleteApiModelAsset,
                        onDeleteApiModelConfig = onDeleteApiModelConfig,
                        onDeleteVaultCredential = onDeleteVaultCredential,
                        hideSheet = hideSheet,
                        onDismiss = { pendingDeleteTarget = null },
                    ),
            )
        }
    }
}

private fun byokSheetViewFor(uiState: SettingsUiState): ByokSheetView =
    when {
        uiState.deletion.modelTypesNeedingReassignment.isNotEmpty() ->
            ByokSheetView.Reassignment(
                modelTypes = uiState.deletion.modelTypesNeedingReassignment,
                options = uiState.deletion.reassignmentOptions,
            )
        uiState.apiProvidersSheet.selectedAsset != null ->
            ByokSheetView.ConfigList(uiState.apiProvidersSheet.selectedAsset)
        else ->
            ByokSheetView.AssetList
    }

private data class ByokSheetAnimatedContentArgs(
    val viewState: ByokSheetView,
    val uiState: SettingsUiState,
    val onDismiss: () -> Unit,
    val onNavigateToByokConfigure: () -> Unit,
    val onStartCreateApiModelAsset: () -> Unit,
    val onSelectApiModelAsset: (ApiModelAssetUi?) -> Unit,
    val onSelectApiModelConfig: (ApiModelConfigUi?) -> Unit,
    val onConfirmDeletionWithReassignment: (ReassignmentIds) -> Unit,
    val onDismissDeletionSafety: () -> Unit,
    val hideAndNavigate: (() -> Unit) -> Unit,
    val hideSheet: () -> Unit,
    val onRequestDeleteTarget: (ByokDeleteTarget) -> Unit,
)

@Composable
private fun ByokSheetAnimatedContent(byokSheetAnimatedContentArgs: ByokSheetAnimatedContentArgs) {
    val callbacks =
        ByokSheetCallbacks(
            uiState = byokSheetAnimatedContentArgs.uiState,
            onDismiss = byokSheetAnimatedContentArgs.onDismiss,
            onNavigateToByokConfigure = byokSheetAnimatedContentArgs.onNavigateToByokConfigure,
            onStartCreateApiModelAsset = byokSheetAnimatedContentArgs.onStartCreateApiModelAsset,
            onSelectApiModelAsset = byokSheetAnimatedContentArgs.onSelectApiModelAsset,
            onSelectApiModelConfig = byokSheetAnimatedContentArgs.onSelectApiModelConfig,
            onConfirmDeletionWithReassignment = byokSheetAnimatedContentArgs.onConfirmDeletionWithReassignment,
            onDismissDeletionSafety = byokSheetAnimatedContentArgs.onDismissDeletionSafety,
            hideAndNavigate = byokSheetAnimatedContentArgs.hideAndNavigate,
            hideSheet = byokSheetAnimatedContentArgs.hideSheet,
            onRequestDeleteTarget = byokSheetAnimatedContentArgs.onRequestDeleteTarget,
            onShowByokSheet = {},
            onDeleteApiModelAsset = { _, _ -> },
            onDeleteApiModelConfig = { _, _ -> },
            onDeleteVaultCredential = { _, _ -> },
        )
    AnimatedContent(targetState = byokSheetAnimatedContentArgs.viewState, label = "ByokSheetTransition") { state ->
        when (state) {
            is ByokSheetView.ConfigList -> ByokConfigBranch(state = state, callbacks = callbacks)
            is ByokSheetView.AssetList -> ByokAssetBranch(uiState = byokSheetAnimatedContentArgs.uiState, callbacks = callbacks)
            is ByokSheetView.Reassignment -> ByokReassignmentBranch(state = state, callbacks = callbacks)
        }
    }
}

@Composable
private fun ByokConfigBranch(
    state: ByokSheetView.ConfigList,
    callbacks: ByokSheetCallbacks,
) {
    ByokConfigListView(
        asset = state.asset,
        onDismiss = callbacks.onDismiss,
        onBack = { callbacks.onSelectApiModelAsset(null) },
        onEditAsset = {
            callbacks.hideAndNavigate {
                callbacks.onSelectApiModelConfig(null)
                callbacks.onNavigateToByokConfigure()
            }
        },
        onRequestDeleteAsset = { asset ->
            callbacks.onRequestDeleteTarget(ByokDeleteTarget.Asset.fromUiAsset(asset))
        },
        onEditConfig = { config ->
            callbacks.hideAndNavigate {
                callbacks.onSelectApiModelConfig(config)
                callbacks.onNavigateToByokConfigure()
            }
        },
        onRequestDeleteConfig = { config ->
            callbacks.onRequestDeleteTarget(ByokDeleteTarget.Config(config.id, config.displayName))
        },
        onAddConfig = {
            callbacks.hideAndNavigate {
                callbacks.onSelectApiModelConfig(
                    freshApiPresetDraft(
                        state.asset.provider
                            .toDomain()
                            .toAssignmentUi(),
                    ),
                )
                callbacks.onNavigateToByokConfigure()
            }
        },
    )
}

@Composable
private fun ByokAssetBranch(
    uiState: SettingsUiState,
    callbacks: ByokSheetCallbacks,
) {
    ByokAssetListView(
        apiModels = uiState.apiProvidersSheet.assets,
        onDismiss = callbacks.onDismiss,
        onSelectAsset = { asset -> callbacks.onSelectApiModelAsset(asset) },
        onEditAsset = { asset ->
            callbacks.hideAndNavigate {
                callbacks.onSelectApiModelAsset(asset)
                callbacks.onSelectApiModelConfig(null)
                callbacks.onNavigateToByokConfigure()
            }
        },
        onRequestDeleteAsset = { asset ->
            callbacks.onRequestDeleteTarget(ByokDeleteTarget.Asset.fromUiAsset(asset))
        },
        onAddAsset = {
            callbacks.hideAndNavigate {
                callbacks.onStartCreateApiModelAsset()
                callbacks.onNavigateToByokConfigure()
            }
        },
    )
}

@Composable
private fun ByokReassignmentBranch(
    state: ByokSheetView.Reassignment,
    callbacks: ByokSheetCallbacks,
) {
    ReassignmentView(
        modelTypes = state.modelTypes,
        reassignmentOptions = state.options,
        onConfirm = { ids ->
            callbacks.onConfirmDeletionWithReassignment(ids)
            callbacks.hideSheet()
        },
        onDismiss = callbacks.onDismissDeletionSafety,
    )
}

@Composable
private fun ByokLastModelAlertDialog(onDismiss: () -> Unit) {
    EnclaveAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cannot Delete Provider") },
        text = { Text("At least one local or API model must remain. You cannot delete the last available provider.") },
        confirmButton = {
            EnclaveTextButton(text = "OK", onClick = onDismiss)
        },
    )
}

internal fun byokDeleteTitle(target: ByokDeleteTarget): String =
    if (target is ByokDeleteTarget.Asset) "Delete Provider?" else "Delete Preset?"

internal fun byokDeleteMessage(target: ByokDeleteTarget): String =
    when (target) {
        is ByokDeleteTarget.Asset -> assetDeleteMessage(target)
        is ByokDeleteTarget.Config -> "Delete ${target.displayName}? This preset will be removed."
    }

private fun assetDeleteMessage(target: ByokDeleteTarget.Asset): String =
    "Delete ${target.displayName}? This removes the provider and all of its presets." +
        if (target.vaultCredentialId != null) {
            " The key in your vault will also be deleted."
        } else {
            ""
        }

internal data class ByokDeleteConfirmationDialogArgs(
    val target: ByokDeleteTarget,
    val onDeleteApiModelAsset: (String, () -> Unit) -> Unit,
    val onDeleteApiModelConfig: (String, () -> Unit) -> Unit,
    val onDeleteVaultCredential: (VaultDeleteRequest, () -> Unit) -> Unit,
    val hideSheet: () -> Unit,
    val onDismiss: () -> Unit,
)

internal sealed interface ByokDeleteTarget {
    val displayName: String

    data class Asset(
        val id: String,
        override val displayName: String,
        val vaultCredentialId: String? = null,
        val provider: ApiProvider,
    ) : ByokDeleteTarget {
        companion object {
            internal fun fromUiAsset(asset: ApiModelAssetUi): Asset =
                Asset(
                    asset.credentialsId,
                    asset.displayName,
                    asset.draftVaultValues().existingVaultCredentialId,
                    asset.provider.toDomain(),
                )
        }
    }

    data class Config(
        val id: String,
        override val displayName: String,
    ) : ByokDeleteTarget
}
