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
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TtsProvidersBottomSheet(
    uiState: SettingsUiState,
    onDismiss: () -> Unit,
    onNavigateToTtsConfigure: () -> Unit,
    onStartCreateTtsProviderAsset: () -> Unit,
    onSelectTtsProviderAsset: (TtsProviderAssetUi?) -> Unit,
    onDeleteTtsProviderAsset: (TtsProviderId) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
        TtsProvidersSheetContent(
            assets = uiState.ttsProvidersSheet.assets,
            onDismiss = onDismiss,
            onSelectAsset = { asset ->
                onSelectTtsProviderAsset(asset)
                hideAndNavigate(onNavigateToTtsConfigure)
            },
            onAddProvider = {
                onStartCreateTtsProviderAsset()
                hideAndNavigate(onNavigateToTtsConfigure)
            },
            onDeleteAsset = onDeleteTtsProviderAsset,
        )
    }
}

/**
 * Sheet body extracted from the modal wrapper (ENC-433, ENC-431
 * `ByokAssetListView` precedent) so the screenshot suite renders the
 * production rows. Provider rows are the spec-sourced
 * `SettingsProviderCard`. The swipe-to-delete background keeps the
 * bridged MaterialTheme error container every sibling sheet uses
 * (ENC-431 precedent): saturated spec `error` behind the rounded card
 * corners fringe-antialiased pink in the goldens.
 */
@Composable
internal fun TtsProvidersSheetContent(
    assets: List<TtsProviderAssetUi>,
    onDismiss: () -> Unit,
    onSelectAsset: (TtsProviderAssetUi) -> Unit,
    onAddProvider: () -> Unit,
    onDeleteAsset: (TtsProviderId) -> Unit,
) {
    var pendingDeleteTarget by remember { mutableStateOf<TtsProviderAssetUi?>(null) }

    Column(modifier = Modifier.fillMaxWidth()) {
        EnclaveSheetHeader(
            title = "Text to Speech Models",
            subtitle = "Manage your TTS voices and API keys.",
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
                                    pendingDeleteTarget = asset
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
                            text = "No TTS providers configured.",
                            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                            color = EnclaveThemeAccessor.colors.textMuted,
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            EnclavePrimaryButton(
                text = "Add TTS Provider",
                icon = Icons.Default.Add,
                onClick = onAddProvider,
            )
        }

        pendingDeleteTarget?.let { asset ->
            DeleteConfirmationDialog(
                title = "Delete Provider?",
                message = "Delete ${asset.displayName}? This TTS provider will be removed.",
                confirmLabel = "Delete",
                onConfirm = {
                    onDeleteAsset(TtsProviderId(asset.id))
                    pendingDeleteTarget = null
                },
                onDismiss = { pendingDeleteTarget = null },
            )
        }
    }
}

// ==================== PREVIEWS ====================

@Preview(showBackground = true, name = "TTS Providers Sheet")
@Composable
fun PreviewTtsProvidersBottomSheet() {
    EnclaveTheme {
        TtsProvidersBottomSheet(
            uiState = MockSettingsData.baseUiState,
            onDismiss = {},
            onNavigateToTtsConfigure = {},
            onStartCreateTtsProviderAsset = {},
            onSelectTtsProviderAsset = {},
            onDeleteTtsProviderAsset = {},
        )
    }
}
