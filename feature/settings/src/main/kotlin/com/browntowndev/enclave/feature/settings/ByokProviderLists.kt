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
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwipeToDeleteRow
import com.browntowndev.enclave.core.ui.component.enclave.enclaveMenuSurface
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

internal data class ByokAssetListCallbacks(
    val onDismiss: () -> Unit,
    val onSelectAsset: (ApiModelAssetUi) -> Unit,
    val onEditAsset: (ApiModelAssetUi) -> Unit,
    val onRequestDeleteAsset: (ApiModelAssetUi) -> Unit,
    val onAddAsset: () -> Unit,
)

@Composable
internal fun ByokAssetListView(
    apiModels: List<ApiModelAssetUi>,
    callbacks: ByokAssetListCallbacks,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        EnclaveSheetHeader(
            title = "API AI Models",
            subtitle = "Manage your own API keys and model configurations.",
            onDismiss = callbacks.onDismiss,
        )

        LazyColumn(
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
        ) {
            items(apiModels, key = { it.credentialsId }, contentType = { "byok_provider_asset" }) { asset ->
                EnclaveSwipeToDeleteRow(onDelete = { callbacks.onRequestDeleteAsset(asset) }) {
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
                        onClick = { callbacks.onSelectAsset(asset) },
                        trailingContent = {
                            ByokProviderOverflowMenu(
                                contentDescription = "Provider options",
                                onEditAsset = { callbacks.onEditAsset(asset) },
                                onRequestDeleteAsset = { callbacks.onRequestDeleteAsset(asset) },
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
            onClick = callbacks.onAddAsset,
        )
    }
}

internal data class ByokConfigListCallbacks(
    val onDismiss: () -> Unit,
    val onBack: () -> Unit,
    val onEditAsset: () -> Unit,
    val onRequestDeleteAsset: (ApiModelAssetUi) -> Unit,
    val onEditConfig: (ApiModelConfigUi) -> Unit,
    val onRequestDeleteConfig: (ApiModelConfigUi) -> Unit,
    val onAddConfig: () -> Unit,
)

@Composable
internal fun ByokConfigListView(
    asset: ApiModelAssetUi,
    callbacks: ByokConfigListCallbacks,
) {
    val presetSubtitle = byokPresetSubtitle(asset)

    Column(modifier = Modifier.fillMaxWidth()) {
        EnclaveSheetHeader(
            title = asset.displayName,
            subtitle = presetSubtitle,
            onDismiss = callbacks.onDismiss,
            onBackClick = callbacks.onBack,
            trailingContent = {
                ByokProviderOverflowMenu(
                    contentDescription = "Options",
                    onEditAsset = callbacks.onEditAsset,
                    onRequestDeleteAsset = { callbacks.onRequestDeleteAsset(asset) },
                )
            },
        )

        LazyColumn(
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
        ) {
            byokConfigListItems(
                asset = asset,
                onEditConfig = callbacks.onEditConfig,
                onRequestDeleteConfig = callbacks.onRequestDeleteConfig,
                onAddConfig = callbacks.onAddConfig,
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
    contentDescription: String,
    onEditAsset: () -> Unit,
    onRequestDeleteAsset: () -> Unit,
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
                    onRequestDeleteAsset()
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
