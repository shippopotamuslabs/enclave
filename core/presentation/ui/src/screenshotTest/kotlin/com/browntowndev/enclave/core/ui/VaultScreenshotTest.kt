package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import com.browntowndev.enclave.core.ui.component.vault.VaultMismatchConfirmDialog
import com.browntowndev.enclave.core.ui.component.vault.VaultReauthSheetBody
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * ENC-439 goldens for the vault surfaces that live in `:core:presentation:ui`, both
 * family (Tonal) x Light/Dark:
 *
 *  - [VaultMismatchConfirmDialog] live on the canonical
 *    `EnclaveAlertDialog` spec chrome.
 *  - The re-auth sheet body staged via the shared [EnclaveStagedSheet]
 *    harness (a live `EnclaveModalBottomSheet` records blank in the
 *    preview harness — ENC-443 precedent): the shared
 *    [VaultReauthSheetBody] production wiring (Google sign-in and
 *    biometric toggle hidden), so the staged render pins
 *    the sheet shape, raised container, drag handle, and scrim the
 *    production sheet now renders through `EnclaveModalBottomSheet`.
 *
 * No glass pair: the vault gate is a trust surface and neither the
 * sheet nor the dialog is a glazed surface.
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
            isReconciling = false,
            onConfirm = {},
            onCancel = {},
        )
    }
}

@Composable
private fun VaultReauthSheetSample() {
    // LocalContentColor mirrors the app root; previews have no enclosing
    // content color.
    CompositionLocalProvider(
        LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
    ) {
        EnclaveStagedSheet {
            VaultReauthSheetBody(
                authState = VaultAuthUiState.Unauthenticated,
                errorMessage = null,
                isUnlocking = false,
                showConfirmDialog = false,
                isReconciling = false,
                onSubmitVaultPassword = {},
                onConfirmAdoptCloud = {},
                onCancelReconciliation = {},
            )
        }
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

@PreviewTest
@Preview(
    name = "VaultReauthSheet Tonal Light",
    showBackground = true,
    widthDp = 360,
    heightDp = 1100,
)
@Composable
fun VaultReauthSheetTonalLightPreview() {
    ThemedSample(darkTheme = false) {
        VaultReauthSheetSample()
    }
}

@PreviewTest
@Preview(
    name = "VaultReauthSheet Tonal Dark",
    showBackground = true,
    widthDp = 360,
    heightDp = 1100,
)
@Composable
fun VaultReauthSheetTonalDarkPreview() {
    ThemedSample(darkTheme = true) {
        VaultReauthSheetSample()
    }
}

