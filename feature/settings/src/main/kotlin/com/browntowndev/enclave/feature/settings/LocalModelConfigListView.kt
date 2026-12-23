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
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwipeToDeleteRow
import com.browntowndev.enclave.core.ui.component.enclave.enclaveMenuSurface
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.domain.util.formatFixed

// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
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
                LocalModelConfigTrailingMenu(
                    asset = asset,
                    menuExpanded = menuExpanded,
                    onMenuExpandedChange = { menuExpanded = it },
                    onRequestDeleteAsset = onRequestDeleteAsset,
                )
            },
        )

        LazyColumn(
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
        ) {
            items(asset.configurations, key = { it.id }, contentType = { "local_model_config" }) { config ->
                EnclaveSwipeToDeleteRow(
                    onDelete = { onRequestDeleteConfig(config) },
                    gesturesEnabled = isPresetSwipeDeletionEnabled(asset.configurations.size),
                ) {
                    SettingsProviderCard(
                        title = config.displayName,
                        subtitle = "Temp: ${config.temperature.formatFixed(2)} | Max: ${config.maxTokens}",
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
private fun LocalModelConfigTrailingMenu(
    asset: LocalModelAssetUi,
    menuExpanded: Boolean,
    onMenuExpandedChange: (Boolean) -> Unit,
    onRequestDeleteAsset: (LocalModelAssetUi) -> Unit,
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
