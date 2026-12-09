package com.browntowndev.enclave.feature.download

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

/**
 * Seed goldens proving the :feature:download harness (ENC-447).
 * ModelDownloadScreen's only public composable requires a Hilt ViewModel
 * and its leaf composables are file-private, so this seed is a themed
 * sample surface until the download screen ticket adds previews.
 */
@PreviewTest
@Preview(name = "DownloadSeed Tonal Light", showBackground = true)
@Composable
fun DownloadSeedTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        DownloadSeedSurface()
    }
}

@PreviewTest
@Preview(name = "DownloadSeed Tonal Dark", showBackground = true)
@Composable
fun DownloadSeedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        DownloadSeedSurface()
    }
}

@PreviewTest
@Preview(name = "DownloadSeed Neo Light", showBackground = true)
@Composable
fun DownloadSeedNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DownloadSeedSurface()
    }
}

@PreviewTest
@Preview(name = "DownloadSeed Neo Dark", showBackground = true)
@Composable
fun DownloadSeedNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DownloadSeedSurface()
    }
}

@Composable
private fun DownloadSeedSurface() {
    EnclavePanel {
        Text(text = "Download models", modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurface)
        EnclavePrimaryButton(text = "Continue", onClick = {})
    }
}
