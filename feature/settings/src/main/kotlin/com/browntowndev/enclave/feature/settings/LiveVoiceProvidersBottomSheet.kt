package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveVoiceProvidersBottomSheet(
    uiState: SettingsUiState,
    onDismiss: () -> Unit,
    onNavigateToLiveVoiceConfigure: () -> Unit,
    onStartCreateLiveVoiceProviderAsset: () -> Unit,
    onSelectLiveVoiceProviderAsset: (LiveVoiceProviderAssetUi?) -> Unit,
    onDeleteLiveVoiceProviderAsset: (LiveVoiceProviderId) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var pendingDeleteTarget by remember { mutableStateOf<LiveVoiceProviderAssetUi?>(null) }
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
                    onDeleteLiveVoiceProviderAsset(LiveVoiceProviderId(asset.id))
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
 * [SettingsProviderCard] rows on the panel shape, and the sanctioned
 * bridge-fed `errorContainer` swipe background (same pair ENC-431 left
 * in `ByokBottomSheet`).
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
            items(assets, key = { it.id }) { asset ->
                val dismissState =
                    rememberSwipeToDismissBoxState(
                        confirmValueChange = { value ->
                            if (value == SwipeToDismissBoxValue.EndToStart) {
                                onDeleteAssetRequest(asset)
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
                ) {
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
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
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
