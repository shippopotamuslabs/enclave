package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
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
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwipeToDeleteRow
import com.browntowndev.enclave.core.ui.component.enclave.rememberHideAndNavigate
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaProvidersBottomSheet(
    uiState: SettingsUiState,
    onDismiss: () -> Unit,
    onNavigateToMediaConfigure: () -> Unit,
    onStartCreateMediaProviderAsset: () -> Unit,
    onSelectMediaProviderAsset: (MediaProviderAssetUi?) -> Unit,
    onDeleteMediaProviderAsset: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var pendingDeleteTarget by remember { mutableStateOf<MediaProviderAssetUi?>(null) }

    val hideAndNavigate = rememberHideAndNavigate(sheetState, onDismiss)

    EnclaveModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        MediaProvidersSheetContent(
            assets = uiState.mediaProvidersSheet.assets,
            onDismiss = onDismiss,
            onSelectAsset = { asset ->
                onSelectMediaProviderAsset(asset)
                hideAndNavigate(onNavigateToMediaConfigure)
            },
            onAddAsset = {
                onStartCreateMediaProviderAsset()
                hideAndNavigate(onNavigateToMediaConfigure)
            },
            onDeleteAssetRequest = { asset -> pendingDeleteTarget = asset },
        )

        pendingDeleteTarget?.let { asset ->
            DeleteConfirmationDialog(
                title = "Delete Provider?",
                message = "Delete ${asset.displayName}? This media provider will be removed.",
                confirmLabel = "Delete",
                onConfirm = {
                    onDeleteMediaProviderAsset(asset.id)
                    pendingDeleteTarget = null
                },
                onDismiss = { pendingDeleteTarget = null },
            )
        }
    }
}

/**
 * Sheet body extracted so the screenshot harness can stage it (ENC-435,
 * ENC-445/434 precedent; a live modal sheet records blank). Renders from
 * the spec unchanged: [EnclaveSheetHeader] chrome, spec-typed
 * [SettingsProviderCard] rows on the panel shape, with
 * swipe-to-delete owned by `EnclaveSwipeToDeleteRow` (ENC-793).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MediaProvidersSheetContent(
    assets: List<MediaProviderAssetUi>,
    onDismiss: () -> Unit,
    onSelectAsset: (MediaProviderAssetUi) -> Unit,
    onAddAsset: () -> Unit,
    onDeleteAssetRequest: (MediaProviderAssetUi) -> Unit,
) {
    EnclaveSheetHeader(
        title = "Media Generation Models",
        subtitle = "Manage your Image and Video generation APIs.",
        onDismiss = onDismiss,
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        LazyColumn(
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
        ) {
            items(assets, key = { it.id }, contentType = { "media_provider_asset" }) { asset ->
                EnclaveSwipeToDeleteRow(onDelete = { onDeleteAssetRequest(asset) }) {
                    SettingsProviderCard(
                        title = asset.displayName,
                        subtitle =
                            "${asset.provider.displayName} • ${asset.capability.toDomain().displayName} • ${asset.modelName}",
                        onClick = { onSelectAsset(asset) },
                    )
                }
            }

            if (assets.isEmpty()) {
                item {
                    Text(
                        text = "No media providers configured.",
                        style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                        color = EnclaveThemeAccessor.colors.textMuted,
                        modifier = Modifier.padding(vertical = ShippopotamusSpacing.s16),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
        EnclavePrimaryButton(
            text = "Add Media Provider",
            icon = Icons.Default.Add,
            onClick = onAddAsset,
        )
    }
}

@Preview(showBackground = true, name = "Media Providers Sheet")
@Composable
fun PreviewMediaProvidersBottomSheet() {
    EnclaveTheme {
        MediaProvidersBottomSheet(
            uiState = MockSettingsData.baseUiState,
            onDismiss = {},
            onNavigateToMediaConfigure = {},
            onStartCreateMediaProviderAsset = {},
            onSelectMediaProviderAsset = {},
            onDeleteMediaProviderAsset = {},
        )
    }
}
