package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwipeToDeleteRow
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/** Both-family screenshot goldens for the ENC-793 shared swipe-to-delete row. */
@Composable
private fun SwipeRowSample() {
    EnclaveSwipeToDeleteRow(onDelete = {}) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(EnclaveThemeAccessor.colors.surfaceRaised)
                    .padding(16.dp),
        ) {
            Text("Swipe me")
        }
    }
}

@PreviewTest
@Preview(name = "SwipeRow Tonal Light", showBackground = true)
@Composable
fun SwipeRowTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { SwipeRowSample() }
}

@PreviewTest
@Preview(name = "SwipeRow Tonal Dark", showBackground = true)
@Composable
fun SwipeRowTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { SwipeRowSample() }
}

@PreviewTest
@Preview(name = "SwipeRow Neo Light", showBackground = true)
@Composable
fun SwipeRowNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { SwipeRowSample() }
}

@PreviewTest
@Preview(name = "SwipeRow Neo Dark", showBackground = true)
@Composable
fun SwipeRowNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { SwipeRowSample() }
}
