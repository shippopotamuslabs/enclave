package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDropdownField
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/** Both-family screenshot goldens for the ENC-793 shared dropdown field. */
@PreviewTest
@Preview(name = "DropdownField Tonal Light", showBackground = true)
@Composable
fun DropdownFieldTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        Column(modifier = Modifier.padding(16.dp)) {
            EnclaveDropdownField(
                label = "API Provider",
                selectedOption = "OpenAI",
                options = listOf("OpenAI", "xAI", "Google"),
                onOptionSelected = {},
                optionLabel = { it },
            )
        }
    }
}

@PreviewTest
@Preview(name = "DropdownField Tonal Dark", showBackground = true)
@Composable
fun DropdownFieldTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        Column(modifier = Modifier.padding(16.dp)) {
            EnclaveDropdownField(
                label = "API Provider",
                selectedOption = "OpenAI",
                options = listOf("OpenAI", "xAI", "Google"),
                onOptionSelected = {},
                optionLabel = { it },
            )
        }
    }
}

@PreviewTest
@Preview(name = "DropdownField Neo Light", showBackground = true)
@Composable
fun DropdownFieldNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        Column(modifier = Modifier.padding(16.dp)) {
            EnclaveDropdownField(
                label = "API Provider",
                selectedOption = "OpenAI",
                options = listOf("OpenAI", "xAI", "Google"),
                onOptionSelected = {},
                optionLabel = { it },
            )
        }
    }
}

@PreviewTest
@Preview(name = "DropdownField Neo Dark", showBackground = true)
@Composable
fun DropdownFieldNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        Column(modifier = Modifier.padding(16.dp)) {
            EnclaveDropdownField(
                label = "API Provider",
                selectedOption = "OpenAI",
                options = listOf("OpenAI", "xAI", "Google"),
                onOptionSelected = {},
                optionLabel = { it },
            )
        }
    }
}
