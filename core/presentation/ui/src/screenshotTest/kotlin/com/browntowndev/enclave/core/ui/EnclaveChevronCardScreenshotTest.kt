package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChevronCard
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/** Both-family screenshot goldens for ChevronCard (ENC-41). */
@PreviewTest
@Preview(name = "ChevronCard Tonal Light", showBackground = true)
@Composable
fun ChevronCardTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { ChevronCardSample() }
}

@PreviewTest
@Preview(name = "ChevronCard Tonal Dark", showBackground = true)
@Composable
fun ChevronCardTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { ChevronCardSample() }
}

@PreviewTest
@Preview(name = "ChevronCard Neo Light", showBackground = true)
@Composable
fun ChevronCardNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { ChevronCardSample() }
}

@PreviewTest
@Preview(name = "ChevronCard Neo Dark", showBackground = true)
@Composable
fun ChevronCardNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { ChevronCardSample() }
}

@Composable
private fun ChevronCardSample() {
    EnclaveChevronCard(
        title = "GPT-4o",
        onClick = {},
        subtitle = "Vision capable",
        footer = "Cloud provider",
        isMultimodal = true,
        modifier = Modifier.width(280.dp).padding(16.dp),
    )
}
