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
import com.browntowndev.enclave.core.ui.component.enclave.DataCollectionChip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChevronCard
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/** Screenshot goldens for [DataCollectionChip] and its picker row (ENC-1306). */
@PreviewTest
@Preview(name = "DataCollectionChip Tonal Light", showBackground = true)
@Composable
fun DataCollectionChipTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        DataCollectionChip()
    }
}

@PreviewTest
@Preview(name = "DataCollectionChip Tonal Dark", showBackground = true)
@Composable
fun DataCollectionChipTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        DataCollectionChip()
    }
}

@PreviewTest
@Preview(name = "DataCollectionRow Tonal Light", showBackground = true)
@Composable
fun DataCollectionRowTonalLightPreview() {
    ThemedSample(darkTheme = false) { DataCollectionRowSample() }
}

@PreviewTest
@Preview(name = "DataCollectionRow Tonal Dark", showBackground = true)
@Composable
fun DataCollectionRowTonalDarkPreview() {
    ThemedSample(darkTheme = true) { DataCollectionRowSample() }
}

@Composable
private fun DataCollectionRowSample() {
    Surface(color = EnclaveThemeAccessor.colors.surfaceRaised) {
        Column(
            modifier = Modifier.width(360.dp).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            EnclaveChevronCard(
                title = "Nemotron 3.5 Lightning (free)",
                onClick = {},
                subtitle = "nvidia/nemotron-3.5-lightning:free",
                footer = "Enclave Cloud",
                showDataCollectionChip = true,
            )
            EnclaveChevronCard(
                title = "GPT-5",
                onClick = {},
                subtitle = "openai/gpt-5",
                footer = "Enclave Cloud",
            )
            EnclaveChevronCard(
                title = "Llama 3.3 70B Instruct",
                onClick = {},
                subtitle = "meta-llama/llama-3.3-70b-instruct",
                footer = "Enclave Cloud",
                showProvidersDownChip = true,
                showDataCollectionChip = true,
            )
        }
    }
}
