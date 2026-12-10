package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/**
 * Both-family goldens for the shared [EnclaveAlertDialog] spec chrome
 * (ENC-443 chrome, wrapper extracted ENC-446): panel shape, raised
 * container, and primary/muted title and text colors in all four
 * family/mode combinations. No glass pair — dialogs are not glazed
 * surfaces, same reasoning as ENC-443.
 */
@Composable
private fun AlertDialogSample() {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        EnclaveAlertDialog(
            onDismissRequest = {},
            title = { Text(text = "Sample Dialog") },
            text = { Text(text = "Spec chrome sample on the raised surface.") },
            confirmButton = {
                TextButton(onClick = {}) {
                    Text(text = "Confirm")
                }
            },
            dismissButton = {
                TextButton(onClick = {}) {
                    Text(text = "Cancel")
                }
            },
        )
    }
}

@PreviewTest
@Preview(name = "AlertDialog Tonal Light", showBackground = true)
@Composable
fun AlertDialogTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) { AlertDialogSample() }
}

@PreviewTest
@Preview(name = "AlertDialog Tonal Dark", showBackground = true)
@Composable
fun AlertDialogTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) { AlertDialogSample() }
}

@PreviewTest
@Preview(name = "AlertDialog Neo Light", showBackground = true)
@Composable
fun AlertDialogNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) { AlertDialogSample() }
}

@PreviewTest
@Preview(name = "AlertDialog Neo Dark", showBackground = true)
@Composable
fun AlertDialogNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) { AlertDialogSample() }
}
