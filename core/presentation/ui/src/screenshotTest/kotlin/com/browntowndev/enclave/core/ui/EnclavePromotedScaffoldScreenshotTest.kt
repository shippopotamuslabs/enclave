package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveProviderConfigureScaffold
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveWizardStepBar

/** Both-family screenshot goldens for the ENC-793 promoted scaffold + wizard step bar. */
@Composable
private fun PromotedScaffoldSample(isSaving: Boolean = false) {
    EnclaveProviderConfigureScaffold(
        title = "Configure Provider",
        saveText = "Save",
        saveEnabled = true,
        onNavigateBack = {},
        onSave = {},
        isSaving = isSaving,
    ) {
        EnclaveWizardStepBar(currentStep = 1, totalSteps = 4)
        Box(modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Text("Form field")
        }
    }
}

@PreviewTest
@Preview(name = "PromotedScaffold Tonal Light", showBackground = true)
@Composable
fun PromotedScaffoldTonalLightPreview() {
    ThemedSample(darkTheme = false) { PromotedScaffoldSample() }
}

@PreviewTest
@Preview(name = "PromotedScaffold Tonal Dark", showBackground = true)
@Composable
fun PromotedScaffoldTonalDarkPreview() {
    ThemedSample(darkTheme = true) { PromotedScaffoldSample() }
}

@PreviewTest
@Preview(name = "PromotedScaffold Saving Tonal Light", showBackground = true)
@Composable
fun PromotedScaffoldSavingTonalLightPreview() {
    ThemedSample(darkTheme = false) { PromotedScaffoldSample(isSaving = true) }
}

@PreviewTest
@Preview(name = "PromotedScaffold Saving Tonal Dark", showBackground = true)
@Composable
fun PromotedScaffoldSavingTonalDarkPreview() {
    ThemedSample(darkTheme = true) { PromotedScaffoldSample(isSaving = true) }
}

