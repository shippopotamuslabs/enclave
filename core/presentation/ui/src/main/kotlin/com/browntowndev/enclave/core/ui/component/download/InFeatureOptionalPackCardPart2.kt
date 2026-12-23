package com.browntowndev.enclave.core.ui.component.download

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

@Preview(name = "Tonal Light", showBackground = true)
@Composable
private fun InFeatureOptionalPackCardTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        InFeatureOptionalPackCardPreviewSample()
    }
}

@Preview(name = "Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117)
@Composable
private fun InFeatureOptionalPackCardTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        InFeatureOptionalPackCardPreviewSample()
    }
}

@Preview(name = "Neo Light", showBackground = true)
@Composable
private fun InFeatureOptionalPackCardNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        InFeatureOptionalPackCardPreviewSample()
    }
}

@Preview(name = "Neo Dark", showBackground = true, backgroundColor = 0xFF141118)
@Composable
private fun InFeatureOptionalPackCardNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        InFeatureOptionalPackCardPreviewSample()
    }
}
