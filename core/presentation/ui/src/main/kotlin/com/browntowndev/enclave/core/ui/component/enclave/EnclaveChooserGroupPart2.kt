package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

@Preview(showBackground = true)
@Composable
private fun EnclaveChooserGroupTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveChooserGroup {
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
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveChooserGroupNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveChooserGroup {
            EnclaveChooserInfoRow(text = "No environments yet.")
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveChooserGroupTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveChooserGroup {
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
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveChooserGroupNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveChooserGroup {
            EnclaveChooserInfoRow(text = "No environments yet.")
        }
    }
}
