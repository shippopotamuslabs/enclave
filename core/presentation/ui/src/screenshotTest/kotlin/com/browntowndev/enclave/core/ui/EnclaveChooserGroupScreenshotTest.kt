package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserCheck
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserChevron
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserGroup
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserIconSlot
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserInfoRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserRow
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/** Both-family screenshot goldens for the chooser group standard (ENC-1146). */
@PreviewTest
@Preview(name = "ChooserGroup Tonal Light", showBackground = true)
@Composable
fun ChooserGroupTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { ChooserGroupSample() }
}

@PreviewTest
@Preview(name = "ChooserGroup Tonal Dark", showBackground = true)
@Composable
fun ChooserGroupTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { ChooserGroupSample() }
}

@PreviewTest
@Preview(name = "ChooserGroup Neo Light", showBackground = true)
@Composable
fun ChooserGroupNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { ChooserGroupSample() }
}

@PreviewTest
@Preview(name = "ChooserGroup Neo Dark", showBackground = true)
@Composable
fun ChooserGroupNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { ChooserGroupSample() }
}

@Composable
private fun ChooserGroupSample() {
    EnclaveChooserGroup(modifier = Modifier.width(320.dp).padding(16.dp)) {
        EnclaveChooserRow(
            title = "From GitHub repo…",
            subtitle = "Clone a repo into a new environment",
            leading = { EnclaveChooserIconSlot(icon = Icons.Filled.CheckCircle) },
            trailing = { EnclaveChooserChevron() },
            onClick = {},
        )
        EnclaveChooserDivider()
        EnclaveChooserRow(
            title = "enclave",
            subtitle = "shippopotamuslabs/enclave",
            leading = { EnclaveChooserIconSlot(icon = Icons.Filled.CheckCircle) },
            trailing = { EnclaveChooserCheck() },
            onClick = {},
        )
        EnclaveChooserDivider()
        EnclaveChooserInfoRow(text = "No environments yet.")
    }
}
