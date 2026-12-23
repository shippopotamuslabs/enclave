package com.browntowndev.enclave.feature.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.freshApiPresetDraft
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwipeToDeleteRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveMenuSurface
import com.browntowndev.enclave.core.ui.component.enclave.rememberHideAndNavigate
import com.browntowndev.enclave.core.ui.component.enclave.rememberHideSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ByokBottomSheet(
    uiState: SettingsUiState,
    onDismiss: () -> Unit,
    onNavigateToByokConfigure: () -> Unit,
    onStartCreateApiModelAsset: () -> Unit,
    onSelectApiModelAsset: (ApiModelAssetUi?) -> Unit,
    onSelectApiModelConfig: (ApiModelConfigUi?) -> Unit,
    onDeleteApiModelAsset: (String, () -> Unit) -> Unit,
    onDeleteApiModelConfig: (String, () -> Unit) -> Unit,
    onDeleteVaultCredential: (String, String, () -> Unit) -> Unit = { _, _, _ -> },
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
                byokSheetAnimatedContentArgs = ByokSheetAnimatedContentArgs(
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
                byokDeleteConfirmationDialogArgs = ByokDeleteConfirmationDialogArgs(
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
private fun ByokSheetAnimatedContent(
    byokSheetAnimatedContentArgs: ByokSheetAnimatedContentArgs,
) {
    val callbacks =
        ByokSheetCallbacks(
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
        )
    AnimatedContent(targetState = byokSheetAnimatedContentArgs.viewState, label = "ByokSheetTransition") { state ->
        when (state) {
            is ByokSheetView.ConfigList -> ByokConfigBranch(state = state, callbacks = callbacks)
            is ByokSheetView.AssetList -> ByokAssetBranch(uiState = byokSheetAnimatedContentArgs.uiState, callbacks = callbacks)
            is ByokSheetView.Reassignment -> ByokReassignmentBranch(state = state, callbacks = callbacks)
        }
    }
}

private class ByokSheetCallbacks(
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
            callbacks.onRequestDeleteTarget(
                ByokDeleteTarget.Asset(asset.credentialsId, asset.displayName, asset.byokVaultCredentialId),
            )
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
        onRequestDeleteAsset = { asset ->
            callbacks.onRequestDeleteTarget(
                ByokDeleteTarget.Asset(asset.credentialsId, asset.displayName, asset.byokVaultCredentialId),
            )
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

private fun byokDeleteTitle(target: ByokDeleteTarget): String =
    if (target is ByokDeleteTarget.Asset) "Delete Provider?" else "Delete Preset?"

private fun byokDeleteMessage(target: ByokDeleteTarget): String =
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

private fun confirmByokDelete(
    target: ByokDeleteTarget,
    hideSheet: () -> Unit,
    onDeleteApiModelAsset: (String, () -> Unit) -> Unit,
    onDeleteApiModelConfig: (String, () -> Unit) -> Unit,
    onDeleteVaultCredential: (String, String, () -> Unit) -> Unit,
) {
    when (target) {
        is ByokDeleteTarget.Asset -> confirmAssetDelete(target, hideSheet, onDeleteApiModelAsset, onDeleteVaultCredential)
        is ByokDeleteTarget.Config -> onDeleteApiModelConfig(target.id, hideSheet)
    }
}

private fun confirmAssetDelete(
    target: ByokDeleteTarget.Asset,
    hideSheet: () -> Unit,
    onDeleteApiModelAsset: (String, () -> Unit) -> Unit,
    onDeleteVaultCredential: (String, String, () -> Unit) -> Unit,
) {
    if (target.vaultCredentialId != null) {
        onDeleteVaultCredential(target.id, target.vaultCredentialId, hideSheet)
    } else {
        onDeleteApiModelAsset(target.id, hideSheet)
    }
}

private data class ByokDeleteConfirmationDialogArgs(
    val target: ByokDeleteTarget,
    val onDeleteApiModelAsset: (String, () -> Unit) -> Unit,
    val onDeleteApiModelConfig: (String, () -> Unit) -> Unit,
    val onDeleteVaultCredential: (String, String, () -> Unit) -> Unit,
    val hideSheet: () -> Unit,
    val onDismiss: () -> Unit,
)

@Composable
private fun ByokDeleteConfirmationDialog(
    byokDeleteConfirmationDialogArgs: ByokDeleteConfirmationDialogArgs,
) {
    DeleteConfirmationDialog(
        title = byokDeleteTitle(byokDeleteConfirmationDialogArgs.target),
        message = byokDeleteMessage(byokDeleteConfirmationDialogArgs.target),
        confirmLabel = "Delete",
        onConfirm = {
            byokDeleteConfirmationDialogArgs.onDismiss()
            confirmByokDelete(
                target = byokDeleteConfirmationDialogArgs.target,
                hideSheet = byokDeleteConfirmationDialogArgs.hideSheet,
                onDeleteApiModelAsset = byokDeleteConfirmationDialogArgs.onDeleteApiModelAsset,
                onDeleteApiModelConfig = byokDeleteConfirmationDialogArgs.onDeleteApiModelConfig,
                onDeleteVaultCredential = byokDeleteConfirmationDialogArgs.onDeleteVaultCredential,
            )
        },
        onDismiss = byokDeleteConfirmationDialogArgs.onDismiss,
    )
}

@Composable
internal fun ByokAssetListView(
    apiModels: List<ApiModelAssetUi>,
    onDismiss: () -> Unit,
    onSelectAsset: (ApiModelAssetUi) -> Unit,
    onRequestDeleteAsset: (ApiModelAssetUi) -> Unit,
    onAddAsset: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        EnclaveSheetHeader(
            title = "API AI Models",
            subtitle = "Manage your own API keys and model configurations.",
            onDismiss = onDismiss,
        )

        LazyColumn(
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
        ) {
            items(apiModels, key = { it.credentialsId }, contentType = { "byok_provider_asset" }) { asset ->
                EnclaveSwipeToDeleteRow(onDelete = { onRequestDeleteAsset(asset) }) {
                    val subtitle =
                        buildString {
                            append(asset.provider.displayName)
                            append(" • ")
                            append("${asset.configurations.size} Preset(s)")
                            if (asset.configurations.any { it.isMultimodal }) {
                                append(" • Vision")
                            }
                            if (asset.byokVaultCredentialId != null) {
                                append(" • Vault")
                            }
                        }
                    SettingsProviderCard(
                        title = asset.displayName,
                        subtitle = subtitle,
                        onClick = { onSelectAsset(asset) },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        EnclavePrimaryButton(
            text = "Add API Provider",
            icon = Icons.Default.Add,
            onClick = onAddAsset,
        )
    }
}

@Composable
internal fun ByokConfigListView(
    asset: ApiModelAssetUi,
    onDismiss: () -> Unit,
    onBack: () -> Unit,
    onEditAsset: () -> Unit,
    onRequestDeleteAsset: (ApiModelAssetUi) -> Unit,
    onEditConfig: (ApiModelConfigUi) -> Unit,
    onRequestDeleteConfig: (ApiModelConfigUi) -> Unit,
    onAddConfig: () -> Unit,
) {
    val presetSubtitle = byokPresetSubtitle(asset)

    var menuExpanded by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        EnclaveSheetHeader(
            title = asset.displayName,
            subtitle = presetSubtitle,
            onDismiss = onDismiss,
            onBackClick = onBack,
            trailingContent = {
                ByokConfigTrailingMenu(
                    asset = asset,
                    menuExpanded = menuExpanded,
                    onMenuExpandedChange = { menuExpanded = it },
                    onEditAsset = onEditAsset,
                    onRequestDeleteAsset = onRequestDeleteAsset,
                )
            },
        )

        LazyColumn(
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
        ) {
            byokConfigListItems(
                asset = asset,
                onEditConfig = onEditConfig,
                onRequestDeleteConfig = onRequestDeleteConfig,
                onAddConfig = onAddConfig,
            )
        }
    }
}

private fun byokPresetSubtitle(asset: ApiModelAssetUi): String =
    buildString {
        append(if (asset.configurations.any { it.isMultimodal }) "Presets • Vision" else "Presets")
        if (asset.byokVaultCredentialId != null) {
            append(" • Vault")
        }
    }

@Composable
private fun ByokConfigTrailingMenu(
    asset: ApiModelAssetUi,
    menuExpanded: Boolean,
    onMenuExpandedChange: (Boolean) -> Unit,
    onEditAsset: () -> Unit,
    onRequestDeleteAsset: (ApiModelAssetUi) -> Unit,
) {
    Box {
        EnclaveIconButton(
            onClick = { onMenuExpandedChange(true) },
            icon = Icons.Default.MoreVert,
            contentDescription = "Options",
        )
        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { onMenuExpandedChange(false) },
            modifier = Modifier.enclaveMenuSurface(),
        ) {
            DropdownMenuItem(
                text = { Text("Edit") },
                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                onClick = {
                    onMenuExpandedChange(false)
                    onEditAsset()
                },
            )
            DropdownMenuItem(
                text = { Text("Delete") },
                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                onClick = {
                    onMenuExpandedChange(false)
                    onRequestDeleteAsset(asset)
                },
            )
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.byokConfigListItems(
    asset: ApiModelAssetUi,
    onEditConfig: (ApiModelConfigUi) -> Unit,
    onRequestDeleteConfig: (ApiModelConfigUi) -> Unit,
    onAddConfig: () -> Unit,
) {
    items(asset.configurations, key = { it.id }, contentType = { "byok_preset_config" }) { config ->
        val isSwipeEnabled = isPresetSwipeDeletionEnabled(asset.configurations.size)
        EnclaveSwipeToDeleteRow(onDelete = { onRequestDeleteConfig(config) }, gesturesEnabled = isSwipeEnabled) {
            val configSubtitle =
                if (config.modelId.isNotBlank()) {
                    config.modelId
                } else {
                    config.displayName
                }
            SettingsProviderCard(
                title = config.displayName,
                subtitle = configSubtitle,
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

private sealed interface ByokDeleteTarget {
    val displayName: String

    data class Asset(
        val id: String,
        override val displayName: String,
        val vaultCredentialId: String? = null,
    ) : ByokDeleteTarget

    data class Config(
        val id: String,
        override val displayName: String,
    ) : ByokDeleteTarget
}

internal fun isPresetSwipeDeletionEnabled(configurationCount: Int): Boolean = configurationCount > 1

// ==================== PREVIEWS ====================

@Preview(showBackground = true, name = "BYOK Bottom Sheet - Assets List")
@Composable
fun PreviewByokBottomSheetAssets() {
    EnclaveTheme {
        ByokBottomSheet(
            uiState = MockSettingsData.baseUiState,
            onDismiss = {},
            onNavigateToByokConfigure = {},
            onStartCreateApiModelAsset = {},
            onSelectApiModelAsset = {},
            onSelectApiModelConfig = {},
            onDeleteApiModelAsset = { _, _ -> },
            onDeleteApiModelConfig = { _, _ -> },
            onDismissDeletionSafety = {},
            onConfirmDeletionWithReassignment = { _ -> },
        )
    }
}

@Preview(showBackground = true, name = "BYOK Bottom Sheet - Config List")
@Composable
fun PreviewByokBottomSheetContext() {
    EnclaveTheme {
        ByokBottomSheet(
            uiState =
                MockSettingsData.baseUiState.copy(
                    apiProvidersSheet =
                        MockSettingsData.baseUiState.apiProvidersSheet.copy(
                            selectedAsset = MockSettingsData.apiModels[0],
                        ),
                ),
            onDismiss = {},
            onNavigateToByokConfigure = {},
            onStartCreateApiModelAsset = {},
            onSelectApiModelAsset = {},
            onSelectApiModelConfig = {},
            onDeleteApiModelAsset = { _, _ -> },
            onDeleteApiModelConfig = { _, _ -> },
            onDismissDeletionSafety = {},
            onConfirmDeletionWithReassignment = { _ -> },
        )
    }
}
