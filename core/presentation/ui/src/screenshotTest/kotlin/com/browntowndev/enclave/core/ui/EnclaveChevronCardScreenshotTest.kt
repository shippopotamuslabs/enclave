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
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChevronCard
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/** Both-family screenshot goldens for ChevronCard (ENC-41, ENC-1142). */
@PreviewTest
@Preview(name = "ChevronCard Tonal Light", showBackground = true)
@Composable
fun ChevronCardTonalLightPreview() {
    ThemedSample(darkTheme = false) { ChevronCardSample() }
}

@PreviewTest
@Preview(name = "ChevronCard Tonal Dark", showBackground = true)
@Composable
fun ChevronCardTonalDarkPreview() {
    ThemedSample(darkTheme = true) { ChevronCardSample() }
}

@Composable
private fun ChevronCardSample() {
    Surface(color = EnclaveThemeAccessor.colors.surfaceRaised) {
        Column(
            modifier = Modifier.width(320.dp).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            EnclaveChevronCard(
                title = "GPT-4o",
                onClick = {},
                subtitle = "Vision capable",
                footer = "Cloud provider",
                isMultimodal = true,
                isSelected = true,
            )
            EnclaveChevronCard(
                title = "Claude Sonnet 4.5",
                onClick = {},
                subtitle = "Vision capable",
                footer = "Cloud provider",
                isMultimodal = true,
                isSelected = false,
            )
        }
    }
}
