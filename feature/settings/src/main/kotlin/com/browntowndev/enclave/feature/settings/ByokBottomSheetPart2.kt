package com.browntowndev.enclave.feature.settings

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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwipeToDeleteRow
import com.browntowndev.enclave.core.ui.component.enclave.enclaveMenuSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId

private fun confirmByokDelete(
    target: ByokDeleteTarget,
    hideSheet: () -> Unit,
    onDeleteApiModelAsset: (String, () -> Unit) -> Unit,
    onDeleteApiModelConfig: (String, () -> Unit) -> Unit,
    onDeleteVaultCredential: (VaultDeleteRequest, () -> Unit) -> Unit,
) {
    when (target) {
        is ByokDeleteTarget.Asset ->
            confirmAssetDelete(target, hideSheet, onDeleteApiModelAsset, onDeleteVaultCredential)
        is ByokDeleteTarget.Config -> onDeleteApiModelConfig(target.id, hideSheet)
    }
}

private fun confirmAssetDelete(
    target: ByokDeleteTarget.Asset,
    hideSheet: () -> Unit,
    onDeleteApiModelAsset: (String, () -> Unit) -> Unit,
    onDeleteVaultCredential: (VaultDeleteRequest, () -> Unit) -> Unit,
) {
    if (target.vaultCredentialId != null) {
        onDeleteVaultCredential(
            VaultDeleteRequest(
                credentialsId = ApiCredentialsId(target.id),
                vaultCredentialId = target.vaultCredentialId,
                provider = target.provider,
            ),
            hideSheet,
        )
    } else {
        onDeleteApiModelAsset(target.id, hideSheet)
    }
}

@Composable
internal fun ByokDeleteConfirmationDialog(byokDeleteConfirmationDialogArgs: ByokDeleteConfirmationDialogArgs) {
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

// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
internal fun ByokAssetListView(
    apiModels: List<ApiModelAssetUi>,
    onDismiss: () -> Unit,
    onSelectAsset: (ApiModelAssetUi) -> Unit,
    onEditAsset: (ApiModelAssetUi) -> Unit,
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
                        trailingContent = {
                            ByokProviderOverflowMenu(
                                asset = asset,
                                contentDescription = "Provider options",
                                onEditAsset = { onEditAsset(asset) },
                                onRequestDeleteAsset = onRequestDeleteAsset,
                            )
                        },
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

// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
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

    Column(modifier = Modifier.fillMaxWidth()) {
        EnclaveSheetHeader(
            title = asset.displayName,
            subtitle = presetSubtitle,
            onDismiss = onDismiss,
            onBackClick = onBack,
            trailingContent = {
                ByokProviderOverflowMenu(
                    asset = asset,
                    contentDescription = "Options",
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
private fun ByokProviderOverflowMenu(
    asset: ApiModelAssetUi,
    contentDescription: String,
    onEditAsset: () -> Unit,
    onRequestDeleteAsset: (ApiModelAssetUi) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Box {
        EnclaveIconButton(
            onClick = { menuExpanded = true },
            icon = Icons.Default.MoreVert,
            contentDescription = contentDescription,
        )
        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            modifier = Modifier.enclaveMenuSurface(),
        ) {
            DropdownMenuItem(
                text = { Text("Edit") },
                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                onClick = {
                    menuExpanded = false
                    onEditAsset()
                },
            )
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
