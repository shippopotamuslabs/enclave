package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveStepper

/** Both-family screenshot goldens for Stepper (ENC-41). */
@PreviewTest
@Preview(name = "Stepper Tonal Light", showBackground = true)
@Composable
fun StepperTonalLightPreview() {
    ThemedSample(darkTheme = false) { StepperSample() }
}

@PreviewTest
@Preview(name = "Stepper Tonal Dark", showBackground = true)
@Composable
fun StepperTonalDarkPreview() {
    ThemedSample(darkTheme = true) { StepperSample() }
}

@Composable
private fun StepperSample() {
    EnclaveStepper(
        value = 3,
        onValueChange = {},
        modifier = Modifier.padding(16.dp),
    )
}
