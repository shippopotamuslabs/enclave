package com.browntowndev.enclave.feature.history

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

/** Seed goldens for :feature:history — top bar leaf (ENC-447). */
@PreviewTest
@Preview(name = "HistorySeed Tonal Light", showBackground = true)
@Composable
fun HistorySeedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        HistorySeedTopBar()
    }
}

@PreviewTest
@Preview(name = "HistorySeed Tonal Dark", showBackground = true)
@Composable
fun HistorySeedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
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
