package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Memory
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveNavRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwitch

/** Both-family screenshot goldens for NavRow (ENC-41). */
@PreviewTest
@Preview(name = "NavRow Tonal Light", showBackground = true)
@Composable
fun NavRowTonalLightPreview() {
    ThemedSample(darkTheme = false) { NavRowSample() }
}

@PreviewTest
@Preview(name = "NavRow Tonal Dark", showBackground = true)
@Composable
fun NavRowTonalDarkPreview() {
    ThemedSample(darkTheme = true) { NavRowSample() }
}

@PreviewTest
@Preview(name = "NavRow Trailing Tonal Light", showBackground = true)
@Composable
fun NavRowTrailingTonalLightPreview() {
    ThemedSample(darkTheme = false) { NavRowTrailingSample() }
}

@PreviewTest
@Preview(name = "NavRow Trailing Tonal Dark", showBackground = true)
@Composable
fun NavRowTrailingTonalDarkPreview() {
    ThemedSample(darkTheme = true) { NavRowTrailingSample() }
}

@Composable
private fun NavRowSample() {
    EnclaveNavRow(
        title = "Local Models",
        subtitle = "Manage on-device models",
        icon = Icons.Default.Memory,
        onClick = {},
        modifier = Modifier.width(280.dp).padding(16.dp),
    )
}

@Composable
private fun NavRowTrailingSample() {
    EnclaveNavRow(
        title = "Live Voice",
        subtitle = "Manage realtime providers",
        icon = Icons.Default.Memory,
        onClick = {},
        modifier = Modifier.width(280.dp).padding(16.dp),
        trailingContent = { EnclaveSwitch(checked = true, onCheckedChange = {}) },
    )
}
