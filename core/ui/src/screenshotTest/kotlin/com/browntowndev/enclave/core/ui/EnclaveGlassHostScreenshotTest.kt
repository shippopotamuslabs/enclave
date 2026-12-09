package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveAppBarChrome
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.core.ui.theme.rememberGlassHazeState

/**
 * ENC-421 glass host + scaffold family: colored content bands under
 * `EnclaveAppBarChrome` hosted by `EnclaveTabScaffold`.
 * - TonalGlass: `EnclaveGlassHost` present, `overlayTopBar = true` — the bar
 *   is translucent OVER the content bands (content flows under it).
 * - TonalSolid: no host, same scaffold request — the overlay seam stays
 *   inactive, the bar is in-flow and solid.
 * - Neo: host present but glass disabled — solid bar with the neo hairline.
 *
 * Robolectric goldens prove tint/translucency/noise, not a real blur of
 * detailed content (the bands are flat); blur itself is exercised on device.
 */
@PreviewTest
@Preview(name = "GlassHost Tonal Glass Light", showBackground = true)
@Composable
fun GlassHostTonalGlassLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        GlassHostSample(withHost = true)
    }
}

@PreviewTest
@Preview(name = "GlassHost Tonal Glass Dark", showBackground = true)
@Composable
fun GlassHostTonalGlassDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        GlassHostSample(withHost = true)
    }
}

@PreviewTest
@Preview(name = "GlassHost Tonal Solid Light", showBackground = true)
@Composable
fun GlassHostTonalSolidLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        GlassHostSample(withHost = false)
    }
}

@PreviewTest
@Preview(name = "GlassHost Tonal Solid Dark", showBackground = true)
@Composable
fun GlassHostTonalSolidDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        GlassHostSample(withHost = false)
    }
}

@PreviewTest
@Preview(name = "GlassHost Neo Light", showBackground = true)
@Composable
fun GlassHostNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        GlassHostSample(withHost = true)
    }
}

@PreviewTest
@Preview(name = "GlassHost Neo Dark", showBackground = true)
@Composable
fun GlassHostNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        GlassHostSample(withHost = true)
    }
}

@Composable
private fun GlassHostSample(withHost: Boolean) {
    val content: @Composable () -> Unit = {
        Box(modifier = Modifier.width(280.dp).height(180.dp)) {
            EnclaveTabScaffold(
                topBar = {
                    EnclaveAppBarChrome(hazeState = rememberGlassHazeState()) {
                        Text(
                            text = "Glass Bar",
                            color = EnclaveThemeAccessor.colors.textPrimary,
                        )
                    }
                },
                overlayTopBar = true,
                horizontalPadding = 0.dp,
            ) {
                Box(Modifier.fillMaxWidth().height(64.dp).background(Color(0xFFE5484D)))
                Box(Modifier.fillMaxWidth().height(64.dp).background(Color(0xFF3E63DD)))
                Box(Modifier.fillMaxWidth().height(64.dp).background(Color(0xFF30A46C)))
            }
        }
    }
    if (withHost) {
        EnclaveGlassHost(content = content)
    } else {
        content()
    }
}
