package com.browntowndev.enclave.feature.history

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Both-family goldens for the history delete-confirmation dialog (ENC-446):
 * the dialog now carries the ENC-443 spec chrome (panel shape, raised
 * surface, primary/muted content colors) instead of raw Material defaults.
 * Records live per the ENC-443 album-dialog precedent.
 */
@Composable
private fun DeleteDialogPlate() {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        DeleteConfirmationDialog(onConfirm = {}, onDismiss = {})
    }
}

@PreviewTest
@Preview(name = "DeleteChat Tonal Light", showBackground = true)
@Composable
fun DeleteChatTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        DeleteDialogPlate()
    }
}

@PreviewTest
@Preview(name = "DeleteChat Tonal Dark", showBackground = true)
@Composable
fun DeleteChatTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        DeleteDialogPlate()
    }
}

