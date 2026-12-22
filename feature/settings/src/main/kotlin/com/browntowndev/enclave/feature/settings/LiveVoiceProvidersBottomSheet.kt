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
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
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
fun LiveVoiceProvidersBottomSheet(
    uiState: SettingsUiState,
    onDismiss: () -> Unit,
    onNavigateToLiveVoiceConfigure: () -> Unit,
    onStartCreateLiveVoiceProviderAsset: () -> Unit,
    onSelectLiveVoiceProviderAsset: (LiveVoiceProviderAssetUi?) -> Unit,
    onDeleteLiveVoiceProviderAsset: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var pendingDeleteTarget by remember { mutableStateOf<LiveVoiceProviderAssetUi?>(null) }

    val hideAndNavigate = rememberHideAndNavigate(sheetState, onDismiss)

    EnclaveModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        LiveVoiceProvidersSheetContent(
            assets = uiState.liveVoiceProvidersSheet.assets,
            onDismiss = onDismiss,
            onSelectAsset = { asset ->
                onSelectLiveVoiceProviderAsset(asset)
                hideAndNavigate(onNavigateToLiveVoiceConfigure)
            },
            onAddAsset = {
                onStartCreateLiveVoiceProviderAsset()
                hideAndNavigate(onNavigateToLiveVoiceConfigure)
            },
            onDeleteAssetRequest = { asset -> pendingDeleteTarget = asset },
        )

        pendingDeleteTarget?.let { asset ->
            DeleteConfirmationDialog(
                title = "Delete Provider?",
                message = "Delete ${asset.displayName}? This Live Voice provider will be removed.",
                confirmLabel = "Delete",
                onConfirm = {
                    onDeleteLiveVoiceProviderAsset(asset.id)
                    pendingDeleteTarget = null
                },
                onDismiss = { pendingDeleteTarget = null },
            )
        }
    }
}

/**
 * Sheet body extracted so the screenshot harness can stage it (ENC-434,
 * ENC-445 precedent; a live modal sheet records blank). Renders from the
 * spec unchanged: [EnclaveSheetHeader] chrome, spec-typed
 * [SettingsProviderCard] rows on the panel shape, with
 * swipe-to-delete owned by `EnclaveSwipeToDeleteRow` (ENC-793).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveVoiceProvidersSheetContent(
    assets: List<LiveVoiceProviderAssetUi>,
    onDismiss: () -> Unit,
    onSelectAsset: (LiveVoiceProviderAssetUi) -> Unit,
    onAddAsset: () -> Unit,
    onDeleteAssetRequest: (LiveVoiceProviderAssetUi) -> Unit,
) {
    EnclaveSheetHeader(
        title = "Live Voice Models",
        subtitle = "Manage realtime speech-to-speech providers and API keys.",
        onDismiss = onDismiss,
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        LazyColumn(
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
        ) {
            items(assets, key = { it.id }, contentType = { "live_voice_provider_asset" }) { asset ->
                EnclaveSwipeToDeleteRow(onDelete = { onDeleteAssetRequest(asset) }) {
                    SettingsProviderCard(
                        title = asset.displayName,
                        subtitle = "${asset.provider.displayName} • ${asset.voiceName}",
                        onClick = { onSelectAsset(asset) },
                    )
                }
            }

            if (assets.isEmpty()) {
                item {
                    Text(
                        text = "No Live Voice providers configured.",
                        style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                        color = EnclaveThemeAccessor.colors.textMuted,
                        modifier = Modifier.padding(vertical = ShippopotamusSpacing.s16),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
        EnclavePrimaryButton(
            text = "Add Live Voice Provider",
            icon = Icons.Default.Add,
            onClick = onAddAsset,
        )
    }
}

@Preview(showBackground = true, name = "Live Voice Providers Sheet")
@Composable
fun PreviewLiveVoiceProvidersBottomSheet() {
    EnclaveTheme {
        LiveVoiceProvidersBottomSheet(
            uiState = MockSettingsData.baseUiState,
            onDismiss = {},
            onNavigateToLiveVoiceConfigure = {},
            onStartCreateLiveVoiceProviderAsset = {},
            onSelectLiveVoiceProviderAsset = {},
            onDeleteLiveVoiceProviderAsset = {},
        )
    }
}
