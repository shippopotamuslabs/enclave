package com.browntowndev.enclave.feature.history

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/** Seed goldens for :feature:history — top bar leaf (ENC-447). */
@PreviewTest
@Preview(name = "HistorySeed Tonal Light", showBackground = true)
@Composable
fun HistorySeedTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        HistorySeedTopBar()
    }
}

@PreviewTest
@Preview(name = "HistorySeed Tonal Dark", showBackground = true)
@Composable
fun HistorySeedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        HistorySeedTopBar()
    }
}

@PreviewTest
@Preview(name = "HistorySeed Neo Light", showBackground = true)
@Composable
fun HistorySeedNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        HistorySeedTopBar()
    }
}

@PreviewTest
@Preview(name = "HistorySeed Neo Dark", showBackground = true)
@Composable
fun HistorySeedNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        HistorySeedTopBar()
    }
}

@Composable
private fun HistorySeedTopBar() {
    HistoryTopBar(
        searchQuery = "",
        onSearchQueryChange = {},
        onBackClick = {},
        onSettingsClick = {},
    )
}
