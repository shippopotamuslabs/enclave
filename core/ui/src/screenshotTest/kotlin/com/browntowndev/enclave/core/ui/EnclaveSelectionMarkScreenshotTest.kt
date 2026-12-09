package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionMark
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/** Both-family screenshot goldens for SelectionMark (ENC-41). */
@PreviewTest
@Preview(name = "SelectionMark Tonal Light", showBackground = true)
@Composable
fun SelectionMarkTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { SelectionMarkSample() }
}

@PreviewTest
@Preview(name = "SelectionMark Tonal Dark", showBackground = true)
@Composable
fun SelectionMarkTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { SelectionMarkSample() }
}

@PreviewTest
@Preview(name = "SelectionMark Neo Light", showBackground = true)
@Composable
fun SelectionMarkNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { SelectionMarkSample() }
}

@PreviewTest
@Preview(name = "SelectionMark Neo Dark", showBackground = true)
@Composable
fun SelectionMarkNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { SelectionMarkSample() }
}

@Composable
private fun SelectionMarkSample() {
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.padding(16.dp),
    ) {
        EnclaveSelectionMark(selected = true)
        EnclaveSelectionMark(selected = false)
    }
}
