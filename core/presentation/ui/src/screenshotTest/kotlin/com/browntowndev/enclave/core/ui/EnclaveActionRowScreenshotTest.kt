package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveActionRow

/** Both-family screenshot goldens for ActionRow (ENC-41). */
@PreviewTest
@Preview(name = "ActionRow Tonal Light", showBackground = true)
@Composable
fun ActionRowTonalLightPreview() {
    ThemedSample(darkTheme = false) { ActionRowSample() }
}

@PreviewTest
@Preview(name = "ActionRow Tonal Dark", showBackground = true)
@Composable
fun ActionRowTonalDarkPreview() {
    ThemedSample(darkTheme = true) { ActionRowSample() }
}

@Composable
private fun ActionRowSample() {
    EnclaveActionRow(
        title = "Attach File",
        icon = Icons.Default.AttachFile,
        onClick = {},
        modifier = Modifier.width(280.dp).padding(16.dp),
    )
}
