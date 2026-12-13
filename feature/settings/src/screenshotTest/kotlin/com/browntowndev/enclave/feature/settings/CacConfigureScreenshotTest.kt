package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/**
 * ENC-382 goldens for the CAC remote-coding configure screen:
 *
 * - Empty sample (fresh install): every field blank, save disabled.
 * - Configured sample hosted (the SettingsNavigationRoutes wiring):
 *   production [CacConfigureScreen] under `EnclaveGlassHost`, both
 *   families x Light/Dark.
 * - The configured sample UNHOSTED under Tonal (the glass pair).
 *
 * Robolectric goldens prove tint/translucency, not a real blur of detailed
 * content; the blur itself is exercised on device.
 */
@PreviewTest
@Preview(name = "CacConfigureEmpty Tonal Light", showBackground = true)
@Composable
fun CacConfigureEmptyTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacConfigureEmptySample() }
    }
}

@PreviewTest
@Preview(name = "CacConfigureEmpty Tonal Dark", showBackground = true)
@Composable
fun CacConfigureEmptyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacConfigureEmptySample() }
    }
}

@PreviewTest
@Preview(name = "CacConfigureEmpty Neo Light", showBackground = true)
@Composable
fun CacConfigureEmptyNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacConfigureEmptySample() }
    }
}

@PreviewTest
@Preview(name = "CacConfigureEmpty Neo Dark", showBackground = true)
@Composable
fun CacConfigureEmptyNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacConfigureEmptySample() }
    }
}

@PreviewTest
@Preview(name = "CacConfigure Tonal Light", showBackground = true)
@Composable
fun CacConfigureTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "CacConfigure Tonal Dark", showBackground = true)
@Composable
fun CacConfigureTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "CacConfigure Neo Light", showBackground = true)
@Composable
fun CacConfigureNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "CacConfigure Neo Dark", showBackground = true)
@Composable
fun CacConfigureNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacConfigureSample() }
    }
}

@PreviewTest
@Preview(name = "CacConfigure Tonal Solid Light", showBackground = true)
@Composable
fun CacConfigureTonalSolidLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        CacConfigureSample()
    }
}

@PreviewTest
@Preview(name = "CacConfigure Tonal Solid Dark", showBackground = true)
@Composable
fun CacConfigureTonalSolidDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        CacConfigureSample()
    }
}

@Composable
private fun CacConfigureEmptySample() {
    // LocalContentColor mirrors the app root the other settings samples
    // pin; previews have no enclosing content color.
    CompositionLocalProvider(
        LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
    ) {
        CacConfigureScreen(
            editorState = CacEditorUiState(),
            onNavigateBack = {},
            onCacUrlChange = {},
            onCacPasswordChange = {},
            onCacDefaultEnvironmentChange = {},
            onCacProjectChange = {},
            onClearCacMcpPassword = {},
            onTestCacConnection = {},
            onRemoveCacSettings = {},
            onSaveCacSettings = {},
        )
    }
}

@Composable
private fun CacConfigureSample() {
    CompositionLocalProvider(
        LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
    ) {
        CacConfigureScreen(
            editorState =
                CacEditorUiState(
                    url = "https://daemon.example.com",
                    passwordPresent = true,
                    environments = listOf("stratum", "cac-live-test", "default"),
                    defaultEnvironment = "stratum",
                    defaultProject = "cac-live-test",
                ),
            onNavigateBack = {},
            onCacUrlChange = {},
            onCacPasswordChange = {},
            onCacDefaultEnvironmentChange = {},
            onCacProjectChange = {},
            onClearCacMcpPassword = {},
            onTestCacConnection = {},
            onRemoveCacSettings = {},
            onSaveCacSettings = {},
        )
    }
}

@PreviewTest
@Preview(name = "CacConfigureSuccess Tonal Light", showBackground = true)
@Composable
fun CacConfigureSuccessTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacConfigureSuccessSample() }
    }
}

@PreviewTest
@Preview(name = "CacConfigureSuccess Tonal Dark", showBackground = true)
@Composable
fun CacConfigureSuccessTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveGlassHost { CacConfigureSuccessSample() }
    }
}

@PreviewTest
@Preview(name = "CacConfigureSuccess Neo Light", showBackground = true)
@Composable
fun CacConfigureSuccessNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacConfigureSuccessSample() }
    }
}

@PreviewTest
@Preview(name = "CacConfigureSuccess Neo Dark", showBackground = true)
@Composable
fun CacConfigureSuccessNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveGlassHost { CacConfigureSuccessSample() }
    }
}

@Composable
private fun CacConfigureSuccessSample() {
    CompositionLocalProvider(
        LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
    ) {
        CacConfigureScreen(
            editorState =
                CacEditorUiState(
                    url = "https://daemon.example.com",
                    passwordPresent = true,
                    connectionTestStatus = CacConnectionTestStatus.SUCCESS,
                    environments = listOf("stratum", "cac-live-test", "default"),
                    defaultEnvironment = "stratum",
                    defaultProject = "cac-live-test",
                ),
            onNavigateBack = {},
            onCacUrlChange = {},
            onCacPasswordChange = {},
            onCacDefaultEnvironmentChange = {},
            onCacProjectChange = {},
            onClearCacMcpPassword = {},
            onTestCacConnection = {},
            onRemoveCacSettings = {},
            onSaveCacSettings = {},
        )
    }
}
