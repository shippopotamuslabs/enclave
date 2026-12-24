package com.browntowndev.enclave.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.ProvidersDownChip
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

/** Screenshot goldens for [ProvidersDownChip] across theme families (ENC-1077). */
@PreviewTest
@Preview(name = "ProvidersDownChip Tonal Light", showBackground = true)
@Composable
fun ProvidersDownChipTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ProvidersDownChip()
    }
}

@PreviewTest
@Preview(name = "ProvidersDownChip Tonal Dark", showBackground = true)
@Composable
fun ProvidersDownChipTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ProvidersDownChip()
    }
}
