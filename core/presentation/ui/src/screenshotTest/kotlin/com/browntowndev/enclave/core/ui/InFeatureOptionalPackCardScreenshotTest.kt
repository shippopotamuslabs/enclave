package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackCardPreviewSample

@Composable
private fun OptionalPackCardGoldenHost() {
    Box(modifier = Modifier.width(360.dp)) {
        InFeatureOptionalPackCardPreviewSample()
    }
}

@PreviewTest
@Preview(name = "InFeatureOptionalPackCard Tonal Light", showBackground = true)
@Composable
fun InFeatureOptionalPackCardTonalLightScreenshot() {
    ThemedSample(darkTheme = false) { OptionalPackCardGoldenHost() }
}

@PreviewTest
@Preview(name = "InFeatureOptionalPackCard Tonal Dark", showBackground = true, backgroundColor = 0xFF0E1117)
@Composable
fun InFeatureOptionalPackCardTonalDarkScreenshot() {
    ThemedSample(darkTheme = true) { OptionalPackCardGoldenHost() }
}

