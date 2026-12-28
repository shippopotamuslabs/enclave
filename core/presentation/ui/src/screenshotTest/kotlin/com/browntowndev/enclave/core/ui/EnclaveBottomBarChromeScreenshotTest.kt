package com.browntowndev.enclave.core.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

/**
 * ENC-1167 bottom chrome pair: the shared bottom bar over colorful stacked
 * content, mirroring the EnclaveAppBarChrome goldens. Tonal glass (state
 * supplied) vs Tonal solid (no state). The JVM screenshot renderer may not
 * execute real blur — goldens show what actually rendered; style values are
 * pinned by unit tests instead.
 */
@PreviewTest
@Preview(name = "BottomBarChrome Tonal Glass Light", showBackground = true)
@Composable
fun BottomBarChromeTonalGlassLightPreview() {
    EnclaveTheme(darkTheme = false) {
        GlassBarScene(
            useHost = true,
            useScaffold = false,
            barTextColor = MaterialTheme.colorScheme.onSurface,
            bottomBar = true,
        )
    }
}

@PreviewTest
@Preview(name = "BottomBarChrome Tonal Glass Dark", showBackground = true)
@Composable
fun BottomBarChromeTonalGlassDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        GlassBarScene(
            useHost = true,
            useScaffold = false,
            barTextColor = MaterialTheme.colorScheme.onSurface,
            bottomBar = true,
        )
    }
}

@PreviewTest
@Preview(name = "BottomBarChrome Tonal Solid Light", showBackground = true)
@Composable
fun BottomBarChromeTonalSolidLightPreview() {
    EnclaveTheme(darkTheme = false) {
        GlassBarScene(
            useHost = false,
            useScaffold = false,
            barTextColor = MaterialTheme.colorScheme.onSurface,
            bottomBar = true,
        )
    }
}

@PreviewTest
@Preview(name = "BottomBarChrome Tonal Solid Dark", showBackground = true)
@Composable
fun BottomBarChromeTonalSolidDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        GlassBarScene(
            useHost = false,
            useScaffold = false,
            barTextColor = MaterialTheme.colorScheme.onSurface,
            bottomBar = true,
        )
    }
}
