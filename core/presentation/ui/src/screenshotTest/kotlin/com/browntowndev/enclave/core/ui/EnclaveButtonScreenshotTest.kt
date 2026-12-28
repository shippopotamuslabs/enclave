package com.browntowndev.enclave.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

/** Both-family screenshot goldens for a shared component (ENC-19). */
@PreviewTest
@Preview(name = "PrimaryButton Tonal Light", showBackground = true)
@Composable
fun EnclavePrimaryButtonTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclavePrimaryButton(text = "Continue", onClick = {})
    }
}

@PreviewTest
@Preview(name = "PrimaryButton Tonal Dark", showBackground = true)
@Composable
fun EnclavePrimaryButtonTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclavePrimaryButton(text = "Continue", onClick = {})
    }
}

@PreviewTest
@Preview(name = "PrimaryButton Disabled Tonal Light", showBackground = true)
@Composable
fun EnclavePrimaryButtonDisabledTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclavePrimaryButton(text = "Continue", onClick = {}, enabled = false)
    }
}

@PreviewTest
@Preview(name = "PrimaryButton Disabled Tonal Dark", showBackground = true)
@Composable
fun EnclavePrimaryButtonDisabledTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclavePrimaryButton(text = "Continue", onClick = {}, enabled = false)
    }
}

@PreviewTest
@Preview(name = "SecondaryButton Tonal Light", showBackground = true)
@Composable
fun EnclaveSecondaryButtonTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveSecondaryButton(text = "Cancel", onClick = {})
    }
}

@PreviewTest
@Preview(name = "SecondaryButton Tonal Dark", showBackground = true)
@Composable
fun EnclaveSecondaryButtonTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveSecondaryButton(text = "Cancel", onClick = {})
    }
}

