package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/** Both-family screenshot goldens for the ENC-39 surface/border policy. */
@PreviewTest
@Preview(name = "SurfacePanel Tonal Light", showBackground = true)
@Composable
fun SurfacePanelTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SurfacePanelSample(outlined = false)
    }
}

@PreviewTest
@Preview(name = "SurfacePanel Tonal Dark", showBackground = true)
@Composable
fun SurfacePanelTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SurfacePanelSample(outlined = false)
    }
}

@PreviewTest
@Preview(name = "SurfacePanel Neo Light", showBackground = true)
@Composable
fun SurfacePanelNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SurfacePanelSample(outlined = false)
    }
}

@PreviewTest
@Preview(name = "SurfacePanel Neo Dark", showBackground = true)
@Composable
fun SurfacePanelNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        SurfacePanelSample(outlined = false)
    }
}

@PreviewTest
@Preview(name = "SurfacePanel Tonal Outlined Light", showBackground = true)
@Composable
fun SurfacePanelTonalOutlinedLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        SurfacePanelSample(outlined = true)
    }
}

@PreviewTest
@Preview(name = "SurfacePanel Tonal Outlined Dark", showBackground = true)
@Composable
fun SurfacePanelTonalOutlinedDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        SurfacePanelSample(outlined = true)
    }
}

@Composable
private fun SurfacePanelSample(outlined: Boolean) {
    Column(
        modifier = Modifier.width(280.dp).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        EnclaveSurface(modifier = Modifier.fillMaxWidth(), outlined = outlined) {
            Text(
                text = "EnclaveSurface",
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(16.dp),
            )
        }
        EnclavePanel(outlined = outlined) {
            Text(
                text = "EnclavePanel",
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}
