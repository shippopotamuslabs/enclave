package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.vault.VaultMismatchConfirmDialog
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * ENC-439 goldens for the vault surfaces that live in `:core:presentation:ui`, both
 * family (Tonal) x Light/Dark: [VaultMismatchConfirmDialog] live on the canonical
 * `EnclaveAlertDialog` spec chrome.
 * No glass pair: the vault gate is a trust surface and the dialog is
 * not a glazed surface. The settings re-auth sheet and its goldens were
 * deleted in ENC-1371 (sheetless sign-in flow).
 */

@Composable
private fun VaultMismatchDialogSample() {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        VaultMismatchConfirmDialog(
            isWipeInProgress = false,
            onConfirm = {},
            onCancel = {},
        )
    }
}

@PreviewTest
@Preview(name = "VaultMismatchDialog Tonal Light", showBackground = true)
@Composable
fun VaultMismatchDialogTonalLightPreview() {
    ThemedSample(darkTheme = false) {
        VaultMismatchDialogSample()
    }
}

@PreviewTest
@Preview(name = "VaultMismatchDialog Tonal Dark", showBackground = true)
@Composable
fun VaultMismatchDialogTonalDarkPreview() {
    ThemedSample(darkTheme = true) {
        VaultMismatchDialogSample()
    }
}
