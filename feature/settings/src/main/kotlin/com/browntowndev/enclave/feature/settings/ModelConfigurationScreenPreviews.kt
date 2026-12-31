package com.browntowndev.enclave.feature.settings

import android.content.res.Configuration
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelectionContent
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

@Composable
private fun PreviewModelConfigurationHost(enabledModels: EnabledModelsUiState) {
    EnclaveTheme {
        ModelConfigurationScreen(
            uiState = SettingsUiState(enabledModels = enabledModels),
            onNavigateBack = {},
            onSetDefaultModel = { _, _ -> },
            onShowAssignmentDialog = { _, _ -> },
        )
    }
}

@Preview(showBackground = true, name = "Model Role Assignments - Failed (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Model Role Assignments - Failed (Dark)")
@Composable
private fun PreviewModelConfigurationFailed() {
    PreviewModelConfigurationHost(previewFailedModelsState)
}

@Preview(showBackground = true, name = "Model Role Assignments - Populated (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Model Role Assignments - Populated (Dark)")
@Composable
private fun PreviewModelConfigurationPopulated() {
    PreviewModelConfigurationHost(previewEnabledModelsState)
}

@Preview(showBackground = true, name = "Model Role Assignments - Loading (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Model Role Assignments - Loading (Dark)")
@Composable
private fun PreviewModelConfigurationLoading() {
    PreviewModelConfigurationHost(previewLoadingModelsState)
}

@Preview(showBackground = true, name = "Model Role Assignments - Empty Search (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Model Role Assignments - Empty Search (Dark)")
@Composable
private fun PreviewModelConfigurationEmpty() {
    PreviewModelConfigurationHost(previewEmptySearchState)
}

@Preview(showBackground = true, name = "Model Role Assignments - Available Only (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Model Role Assignments - Available Only (Dark)")
@Composable
private fun PreviewModelConfigurationAvailableOnly() {
    PreviewModelConfigurationHost(previewAvailableOnlyModelsState)
}

@Preview(showBackground = true, name = "Model Role Assignments - Sort Descending (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Model Role Assignments - Sort Descending (Dark)")
@Composable
private fun PreviewModelConfigurationSortDescending() {
    PreviewModelConfigurationHost(previewSortNameDescendingState)
}

@Preview(showBackground = true, name = "Model Role Assignments Screen")
@Composable
fun PreviewModelConfigurationScreen() {
    EnclaveTheme {
        ModelConfigurationScreen(
            uiState = MockSettingsData.baseUiState,
            onNavigateBack = {},
            onSetDefaultModel = { _, _ -> },
            onShowAssignmentDialog = { _, _ -> },
        )
    }
}

@Preview(showBackground = true, name = "Assignment Selection Content")
@Composable
fun PreviewAssignmentSelectionContent() {
    EnclaveTheme {
        AssignmentSelectionContent(
            modifier = Modifier.padding(bottom = 32.dp),
            slotLabel = "Main",
            localAssets = MockSettingsData.localModels,
            apiAssets = MockSettingsData.apiModels,
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            onDismiss = {},
            onSelect = {},
        )
    }
}

@Preview(showBackground = true, name = "Model Role Assignments - Signed Out (Light)")
@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES, name = "Model Role Assignments - Signed Out (Dark)")
@Composable
private fun PreviewModelConfigurationSignedOut() {
    PreviewModelConfigurationHost(previewSignedOutModelsState)
}
