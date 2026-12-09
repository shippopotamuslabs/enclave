package com.browntowndev.enclave.core.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/**
 * ENC-138 glass pair: the app bar chrome over colorful stacked content.
 * Tonal glass (state supplied) vs Tonal solid (no state), plus Neo with a
 * state supplied (glass gate off, bar stays opaque). The JVM screenshot
 * renderer may not execute real blur — goldens show what actually
 * rendered; style values are pinned by unit tests instead.
 */
@PreviewTest
@Preview(name = "AppBarChrome Tonal Glass Light", showBackground = true)
@Composable
fun AppBarChromeTonalGlassLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        GlassBarScene(useHost = true, useScaffold = false, barTextColor = MaterialTheme.colorScheme.onSurface)
    }
}

@PreviewTest
@Preview(name = "AppBarChrome Tonal Glass Dark", showBackground = true)
@Composable
fun AppBarChromeTonalGlassDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        GlassBarScene(useHost = true, useScaffold = false, barTextColor = MaterialTheme.colorScheme.onSurface)
    }
}

@PreviewTest
@Preview(name = "AppBarChrome Tonal Solid Light", showBackground = true)
@Composable
fun AppBarChromeTonalSolidLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        GlassBarScene(useHost = false, useScaffold = false, barTextColor = MaterialTheme.colorScheme.onSurface)
    }
}

@PreviewTest
@Preview(name = "AppBarChrome Tonal Solid Dark", showBackground = true)
@Composable
fun AppBarChromeTonalSolidDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        GlassBarScene(useHost = false, useScaffold = false, barTextColor = MaterialTheme.colorScheme.onSurface)
    }
}

@PreviewTest
@Preview(name = "AppBarChrome Neo Light", showBackground = true)
@Composable
fun AppBarChromeNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        GlassBarScene(useHost = true, useScaffold = false, barTextColor = MaterialTheme.colorScheme.onSurface)
    }
}

@PreviewTest
@Preview(name = "AppBarChrome Neo Dark", showBackground = true)
@Composable
fun AppBarChromeNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        GlassBarScene(useHost = true, useScaffold = false, barTextColor = MaterialTheme.colorScheme.onSurface)
    }
}

