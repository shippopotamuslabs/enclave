package com.browntowndev.enclave.feature.settings

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

@Composable
internal fun PreviewEnabledModelsPickerHost(state: EnabledModelsUiState) {
    PreviewEnabledModelsHost(state = state, overlay = {
        EnabledProviderPickerContent(
            selection =
                ProviderLabSelection(
                    labs = state.labs,
                    selectedLabs = state.selectedLabs,
                    onToggleLab = {},
                    onSelectAllLabs = {},
                ),
            onDismiss = {},
        )
    })
}

@Composable
internal fun PreviewEnabledModelsSortHost(state: EnabledModelsUiState) {
    PreviewEnabledModelsHost(state = state, overlay = {
        EnabledModelsSortContent(
            sortOption = state.sortOption,
            sourceTab = state.sourceTab,
            onOptionSelected = {},
            onDismiss = {},
        )
    })
}

@Preview(showBackground = true, name = "Enabled Models - Sort Open (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Enabled Models - Sort Open (Dark)")
@Composable
private fun PreviewEnabledModelsSortOpen() {
    EnclaveTheme { PreviewEnabledModelsSortHost(previewSortNameDescendingState) }
}

@Preview(showBackground = true, name = "Enabled Models - Provider Picker Open (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Enabled Models - Provider Picker Open (Dark)")
@Composable
private fun PreviewEnabledModelsPickerOpen() {
    EnclaveTheme { PreviewEnabledModelsPickerHost(previewPickerModelsState) }
}
