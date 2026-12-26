package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionCard
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/** Both-family screenshot goldens for SelectionCard (ENC-41, ENC-1142). */
@PreviewTest
@Preview(name = "SelectionCard Tonal Light", showBackground = true)
@Composable
fun SelectionCardTonalLightPreview() {
    ThemedSample(darkTheme = false) { SelectionCardSample() }
}

@PreviewTest
@Preview(name = "SelectionCard Tonal Dark", showBackground = true)
@Composable
fun SelectionCardTonalDarkPreview() {
    ThemedSample(darkTheme = true) { SelectionCardSample() }
}

@Composable
private fun SelectionCardSample() {
    Surface(color = EnclaveThemeAccessor.colors.surfaceRaised) {
        Column(
            modifier = Modifier.width(280.dp).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EnclaveSelectionCard(
                title = "On-device model",
                subtitle = "Runs locally on this device",
                onClick = {},
                isSelected = true,
            )
            EnclaveSelectionCard(title = "Cloud model", onClick = {}, isSelected = false)
        }
    }
}
