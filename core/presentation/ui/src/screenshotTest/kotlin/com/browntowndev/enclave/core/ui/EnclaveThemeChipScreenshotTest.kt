package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveThemeChip
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/** Both-family screenshot goldens for ThemeChip (ENC-41). */
@PreviewTest
@Preview(name = "ThemeChip Tonal Light", showBackground = true)
@Composable
fun ThemeChipTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { ThemeChipSample() }
}

@PreviewTest
@Preview(name = "ThemeChip Tonal Dark", showBackground = true)
@Composable
fun ThemeChipTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { ThemeChipSample() }
}

@PreviewTest
@Preview(name = "ThemeChip Neo Light", showBackground = true)
@Composable
fun ThemeChipNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { ThemeChipSample() }
}

@PreviewTest
@Preview(name = "ThemeChip Neo Dark", showBackground = true)
@Composable
fun ThemeChipNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { ThemeChipSample() }
}

@Composable
private fun ThemeChipSample() {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.width(280.dp).padding(16.dp),
    ) {
        EnclaveThemeChip(text = "System", selected = true, onClick = {}, modifier = Modifier.width(120.dp))
        EnclaveThemeChip(text = "Light", selected = false, onClick = {}, modifier = Modifier.width(120.dp))
    }
}
