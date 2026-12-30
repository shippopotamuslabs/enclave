package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.feature.studio.components.StudioOptionsSheetContent

/** Seed goldens for :feature:studio — options sheet leaf, music state (ENC-447). */
@PreviewTest
@Preview(name = "StudioSeed Tonal Light", showBackground = true)
@Composable
fun StudioSeedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        StudioSeedContent()
    }
}

@PreviewTest
@Preview(name = "StudioSeed Tonal Dark", showBackground = true)
@Composable
fun StudioSeedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        StudioSeedContent()
    }
}

// ENC-1052: segmented-control rows in the image/video settings sections
// had no golden; stage the control directly (ENC-1069: PillSelector
// inlined away; preview names kept so the goldens stay mapped).
@PreviewTest
@Preview(name = "StudioPillSelector Tonal Light", showBackground = true)
@Composable
fun StudioPillSelectorTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        PillSelectorSample()
    }
}

@PreviewTest
@Preview(name = "StudioPillSelector Tonal Dark", showBackground = true)
@Composable
fun StudioPillSelectorTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        PillSelectorSample()
    }
}

@Composable
private fun PillSelectorSample() {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(modifier = Modifier.padding(16.dp).width(320.dp)) {
            EnclaveSegmentedControl(
                options = listOf("720p", "1080p", "4K"),
                selectedIndex = 1,
                onOptionSelected = {},
            )
        }
    }
}

@Composable
private fun StudioSeedContent() {
    Surface(color = MaterialTheme.colorScheme.surface) {
        StudioOptionsSheetContent(
            state =
                StudioUiState(
                    mediaType = StudioMediaTypeUi.MUSIC,
                    activeModelDisplayName = "Lyria Music",
                    hasModelPicker = true,
                    resolvedModelTypeLabel = "Music Generation",
                ),
            onDismiss = {},
            onUpdateSettings = {},
            onContinualModeChange = {},
            onMediaTypeChange = {},
            onTemplateSelected = {},
            onOpenModelPicker = {},
            onStageModelSelection = {},
            onConfirmModelSelection = {},
            onCancelModelPicker = {},
        )
    }
}
