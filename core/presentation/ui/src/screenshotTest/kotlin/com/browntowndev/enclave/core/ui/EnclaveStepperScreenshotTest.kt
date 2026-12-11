package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveStepper
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/** Both-family screenshot goldens for Stepper (ENC-41). */
@PreviewTest
@Preview(name = "Stepper Tonal Light", showBackground = true)
@Composable
fun StepperTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { StepperSample() }
}

@PreviewTest
@Preview(name = "Stepper Tonal Dark", showBackground = true)
@Composable
fun StepperTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { StepperSample() }
}

@PreviewTest
@Preview(name = "Stepper Neo Light", showBackground = true)
@Composable
fun StepperNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { StepperSample() }
}

@PreviewTest
@Preview(name = "Stepper Neo Dark", showBackground = true)
@Composable
fun StepperNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { StepperSample() }
}

@Composable
private fun StepperSample() {
    EnclaveStepper(
        value = 3,
        onValueChange = {},
        modifier = Modifier.padding(16.dp),
    )
}
