package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

@Preview(showBackground = true, name = "Data Controls — Light")
@Composable
fun PreviewDataControlsBottomSheetLight() {
    EnclaveTheme(darkTheme = false) {
        DataControlsBottomSheet(
            uiState =
                MockSettingsData.baseUiState.copy(
                    home = MockSettingsData.baseUiState.home.copy(isDataControlsSheetOpen = true),
                    dataControls =
                        DataControlsUiState(
                            isSheetOpen = true,
                        ),
                ),
            actions =
                DataControlsActions(
                    onDismiss = {},
                    onAutomaticErrorTrackingChange = {},
                    onRequestDeleteAllChats = {},
                    onConfirmDeleteAllChats = {},
                    onRequestDeleteAllMedia = {},
                    onConfirmDeleteAllMedia = {},
                    onRequestDeleteAllMemories = {},
                    onConfirmDeleteAllMemories = {},
                    onRequestDeleteAllArtifacts = {},
                    onConfirmDeleteAllArtifacts = {},
                    onRequestDeleteAccount = {},
                    onConfirmDeleteAccount = {},
                    onDismissConfirmation = {},
                ),
        )
    }
}

@Preview(showBackground = true, name = "Data Controls — Dark")
@Composable
fun PreviewDataControlsBottomSheetDark() {
    EnclaveTheme(darkTheme = true) {
        DataControlsBottomSheet(
            uiState =
                MockSettingsData.baseUiState.copy(
                    home = MockSettingsData.baseUiState.home.copy(isDataControlsSheetOpen = true),
                    dataControls = DataControlsUiState(isSheetOpen = true),
                ),
            actions =
                DataControlsActions(
                    onDismiss = {},
                    onAutomaticErrorTrackingChange = {},
                    onRequestDeleteAllChats = {},
                    onConfirmDeleteAllChats = {},
                    onRequestDeleteAllMedia = {},
                    onConfirmDeleteAllMedia = {},
                    onRequestDeleteAllMemories = {},
                    onConfirmDeleteAllMemories = {},
                    onRequestDeleteAllArtifacts = {},
                    onConfirmDeleteAllArtifacts = {},
                    onRequestDeleteAccount = {},
                    onConfirmDeleteAccount = {},
                    onDismissConfirmation = {},
                ),
        )
    }
}
