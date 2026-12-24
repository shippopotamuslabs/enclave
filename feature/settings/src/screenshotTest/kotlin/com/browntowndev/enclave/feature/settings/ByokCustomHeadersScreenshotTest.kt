package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.assignment.CustomHeaderUi
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * ENC-432 goldens for the BYOK custom-headers detail screen:
 *
 * - [ByokCustomHeadersSample] hosted (the SettingsNavigationRoutes wiring):
 *   production [ByokCustomHeadersScreen] under `EnclaveGlassHost` in its two
 *   modes (empty state, populated rows), both families x Light/Dark. Tonal
 *   exercises the overlay glass seam (content column as haze source,
 *   glazed back header with the Add action); Neo renders the solid
 *   in-flow header.
 * - The populated sample UNHOSTED under Tonal (the glass pair): no glass
 *   host, so the header renders solid — hosted vs solid proves the seam.
 *
 * Robolectric goldens prove tint/translucency, not a real blur of detailed
 * content; the blur itself is exercised on device.
 */

@PreviewTest
@Preview(name = "ByokCustomHeaders Empty Tonal Light", showBackground = true)
@Composable
fun ByokCustomHeadersEmptyTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { ByokCustomHeadersSample(populated = false) }
    }
}

@PreviewTest
@Preview(name = "ByokCustomHeaders Empty Tonal Dark", showBackground = true)
@Composable
fun ByokCustomHeadersEmptyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { ByokCustomHeadersSample(populated = false) }
    }
}

@PreviewTest
@Preview(name = "ByokCustomHeaders Populated Tonal Light", showBackground = true)
@Composable
fun ByokCustomHeadersPopulatedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EnclaveGlassHost { ByokCustomHeadersSample(populated = true) }
    }
}

@PreviewTest
@Preview(name = "ByokCustomHeaders Populated Tonal Dark", showBackground = true)
@Composable
fun ByokCustomHeadersPopulatedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EnclaveGlassHost { ByokCustomHeadersSample(populated = true) }
    }
}

@PreviewTest
@Preview(name = "ByokCustomHeaders Populated Tonal Solid Light", showBackground = true)
@Composable
fun ByokCustomHeadersPopulatedTonalSolidLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ByokCustomHeadersSample(populated = true)
    }
}

@PreviewTest
@Preview(name = "ByokCustomHeaders Populated Tonal Solid Dark", showBackground = true)
@Composable
fun ByokCustomHeadersPopulatedTonalSolidDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ByokCustomHeadersSample(populated = true)
    }
}

@Composable
private fun ByokCustomHeadersSample(populated: Boolean) {
    // LocalContentColor mirrors the app root the ByokConfigure sample also
    // pins; previews have no enclosing content color.
    CompositionLocalProvider(
        LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
    ) {
        ByokCustomHeadersScreen(
            headers =
                if (populated) {
                    listOf(
                        CustomHeaderUi("X-Api-Key", "secret-value"),
                        CustomHeaderUi("X-Trace", "on"),
                    )
                } else {
                    emptyList()
                },
            onNavigateBack = {},
            onAddHeader = {},
            onDeleteHeader = {},
            onHeaderChange = { _, _ -> },
        )
    }
}
