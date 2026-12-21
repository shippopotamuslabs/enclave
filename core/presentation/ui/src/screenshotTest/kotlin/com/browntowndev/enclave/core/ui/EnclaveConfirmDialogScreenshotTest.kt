package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveConfirmDialog
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/** Both-family screenshot goldens for the ENC-793 shared confirm dialog. */
@Composable
private fun ConfirmDialogSample() {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        EnclaveConfirmDialog(
            title = "Delete Chat?",
            message = "This chat will be permanently deleted. This action cannot be undone.",
            onConfirm = {},
            onDismiss = {},
        )
    }
}

@PreviewTest
@Preview(name = "ConfirmDialog Tonal Light", showBackground = true)
@Composable
fun ConfirmDialogTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        ConfirmDialogSample()
    }
}

@PreviewTest
@Preview(name = "ConfirmDialog Tonal Dark", showBackground = true)
@Composable
fun ConfirmDialogTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        ConfirmDialogSample()
    }
}

@PreviewTest
@Preview(name = "ConfirmDialog Neo Light", showBackground = true)
@Composable
fun ConfirmDialogNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ConfirmDialogSample()
    }
}

@PreviewTest
@Preview(name = "ConfirmDialog Neo Dark", showBackground = true)
@Composable
fun ConfirmDialogNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        ConfirmDialogSample()
    }
}
