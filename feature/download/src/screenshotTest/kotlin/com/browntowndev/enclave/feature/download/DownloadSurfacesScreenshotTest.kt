package com.browntowndev.enclave.feature.download

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.domain.model.download.DownloadStatus

/**
 * Both-family goldens for migrated download surfaces (ENC-420): the header
 * (progress pill clip via the spec pillShape role; track color via
 * surfaceSunken) and the error banner (spec `colors.error` text on the spec
 * panel since ENC-441; Tonal bridge maps onErrorContainer to the same role,
 * Neo now reads the spec error role instead of the M3 default).
 */
@PreviewTest
@Preview(name = "DownloadSurfaces Tonal Light", showBackground = true)
@Composable
fun DownloadSurfacesTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        DownloadSurfacesSample()
    }
}

@PreviewTest
@Preview(name = "DownloadSurfaces Tonal Dark", showBackground = true)
@Composable
fun DownloadSurfacesTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        DownloadSurfacesSample()
    }
}

@PreviewTest
@Preview(name = "DownloadSurfaces Neo Light", showBackground = true)
@Composable
fun DownloadSurfacesNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DownloadSurfacesSample()
    }
}

@PreviewTest
@Preview(name = "DownloadSurfaces Neo Dark", showBackground = true)
@Composable
fun DownloadSurfacesNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        DownloadSurfacesSample()
    }
}

@Composable
private fun DownloadSurfacesSample() {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = EnclaveThemeAccessor.colors.surfaceBase,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            DownloadHeader(
                status = DownloadStatus.DOWNLOADING,
                progress = { 0.65f },
                postProcessProgress = null,
                modelsComplete = 1,
                modelsTotal = 3,
                speedMBs = 12.4,
                eta = "5 min",
            )
            Spacer(modifier = Modifier.height(24.dp))
            ErrorBanner(
                message = "Failed to download Tokenizer: Network timeout",
                onRetry = {},
            )
        }
    }
}
