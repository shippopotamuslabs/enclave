package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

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
