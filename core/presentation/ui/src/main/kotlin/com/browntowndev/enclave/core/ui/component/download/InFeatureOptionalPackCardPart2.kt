package com.browntowndev.enclave.core.ui.component.download

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

@Preview(name = "Tonal Light", showBackground = true)
@Composable
private fun InFeatureOptionalPackCardTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        InFeatureOptionalPackCardPreviewSample()
    }
}

@Preview(name = "Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117)
@Composable
private fun InFeatureOptionalPackCardTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        InFeatureOptionalPackCardPreviewSample()
    }
}

