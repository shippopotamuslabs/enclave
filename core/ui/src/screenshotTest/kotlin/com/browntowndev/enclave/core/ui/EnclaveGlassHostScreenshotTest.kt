package com.browntowndev.enclave.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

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
        GlassBarScene(useHost = true, useScaffold = true, barTextColor = EnclaveThemeAccessor.colors.textPrimary)
    }
}

@PreviewTest
@Preview(name = "GlassHost Tonal Glass Dark", showBackground = true)
@Composable
fun GlassHostTonalGlassDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        GlassBarScene(useHost = true, useScaffold = true, barTextColor = EnclaveThemeAccessor.colors.textPrimary)
    }
}

@PreviewTest
@Preview(name = "GlassHost Tonal Solid Light", showBackground = true)
@Composable
fun GlassHostTonalSolidLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        GlassBarScene(useHost = false, useScaffold = true, barTextColor = EnclaveThemeAccessor.colors.textPrimary)
    }
}

@PreviewTest
@Preview(name = "GlassHost Tonal Solid Dark", showBackground = true)
@Composable
fun GlassHostTonalSolidDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        GlassBarScene(useHost = false, useScaffold = true, barTextColor = EnclaveThemeAccessor.colors.textPrimary)
    }
}

@PreviewTest
@Preview(name = "GlassHost Neo Light", showBackground = true)
@Composable
fun GlassHostNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        GlassBarScene(useHost = true, useScaffold = true, barTextColor = EnclaveThemeAccessor.colors.textPrimary)
    }
}

@PreviewTest
@Preview(name = "GlassHost Neo Dark", showBackground = true)
@Composable
fun GlassHostNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        GlassBarScene(useHost = true, useScaffold = true, barTextColor = EnclaveThemeAccessor.colors.textPrimary)
    }
}

