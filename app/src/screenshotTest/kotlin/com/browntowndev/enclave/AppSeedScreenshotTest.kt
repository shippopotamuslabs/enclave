package com.browntowndev.enclave

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/** Seed goldens proving the :app screenshot harness (ENC-447). */
@PreviewTest
@Preview(name = "AppSeed Tonal Light", showBackground = true)
@Composable
fun AppSeedTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclavePanel {
            Text(text = "Enclave", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurface)
            EnclavePrimaryButton(text = "Continue", onClick = {})
        }
    }
}

@PreviewTest
@Preview(name = "AppSeed Tonal Dark", showBackground = true)
@Composable
fun AppSeedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclavePanel {
            Text(text = "Enclave", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurface)
            EnclavePrimaryButton(text = "Continue", onClick = {})
        }
    }
}

@PreviewTest
@Preview(name = "AppSeed Neo Light", showBackground = true)
@Composable
fun AppSeedNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclavePanel {
            Text(text = "Enclave", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurface)
            EnclavePrimaryButton(text = "Continue", onClick = {})
        }
    }
}

@PreviewTest
@Preview(name = "AppSeed Neo Dark", showBackground = true)
@Composable
fun AppSeedNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclavePanel {
            Text(text = "Enclave", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurface)
            EnclavePrimaryButton(text = "Continue", onClick = {})
        }
    }
}
