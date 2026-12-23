package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.assignment.CustomHeaderUi
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

/** Screenshot goldens for [ByokCustomHeadersEditor] across theme families. */
@PreviewTest
@Preview(name = "ByokCustomHeadersEditor Tonal Light", showBackground = true)
@Composable
fun ByokCustomHeadersEditorTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ByokCustomHeadersEditorSample()
    }
}

@PreviewTest
@Preview(name = "ByokCustomHeadersEditor Tonal Dark", showBackground = true)
@Composable
fun ByokCustomHeadersEditorTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ByokCustomHeadersEditorSample()
    }
}

@PreviewTest
@Preview(name = "ByokCustomHeadersEditor Empty Tonal Light", showBackground = true)
@Composable
fun ByokCustomHeadersEditorEmptyTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ByokCustomHeadersEditorEmptySample()
    }
}

@PreviewTest
@Preview(name = "ByokCustomHeadersEditor Empty Tonal Dark", showBackground = true)
@Composable
fun ByokCustomHeadersEditorEmptyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ByokCustomHeadersEditorEmptySample()
    }
}

@Composable
private fun ByokCustomHeadersEditorEmptySample() {
    Column(modifier = Modifier.fillMaxSize()) {
        ByokCustomHeadersEditor(
            headers = emptyList(),
            topPadding = 0.dp,
            onDone = {},
            onAddHeader = {},
            onDeleteHeader = {},
            onHeaderChange = { _, _ -> },
        )
    }
}

@Composable
private fun ByokCustomHeadersEditorSample() {
    Column(modifier = Modifier.fillMaxSize()) {
        ByokCustomHeadersEditor(
            headers =
                listOf(
                    CustomHeaderUi("X-Api-Version", "2024-01-01"),
                    CustomHeaderUi("X-Trace", "on"),
                ),
            topPadding = 0.dp,
            onDone = {},
            onAddHeader = {},
            onDeleteHeader = {},
            onHeaderChange = { _, _ -> },
        )
    }
}
