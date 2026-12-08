package com.browntowndev.enclave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import com.browntowndev.enclave.core.ui.component.vault.VaultMismatchConfirmDialog
import com.browntowndev.enclave.core.ui.component.vault.VaultUnlockContent
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/**
 * ENC-439 goldens for the vault surfaces that live in `:core:ui`, both
 * families (Tonal + NeoBrutalist) x Light/Dark:
 *
 *  - [VaultMismatchConfirmDialog] live on the canonical
 *    `EnclaveAlertDialog` spec chrome.
 *  - The re-auth sheet body staged via the shared [EnclaveStagedSheet]
 *    harness (a live `EnclaveModalBottomSheet` records blank in the
 *    preview harness — ENC-443 precedent): [VaultUnlockContent] with
 *    the exact parameters `VaultReauthBottomSheet` passes (Google
 *    sign-in and biometric toggle hidden), so the staged render pins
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
            VaultUnlockContent(
                authState = VaultAuthUiState.Unauthenticated,
                errorMessage = null,
                showGoogleSignInOnUnauth = false,
                showBiometricToggle = false,
                onLoginClick = {},
                onSubmitVaultPassword = { _, _ -> },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@PreviewTest
@Preview(name = "VaultMismatchDialog Tonal Light", showBackground = true)
@Composable
fun VaultMismatchDialogTonalLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        VaultMismatchDialogSample()
    }
}

@PreviewTest
@Preview(name = "VaultMismatchDialog Tonal Dark", showBackground = true)
@Composable
fun VaultMismatchDialogTonalDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        VaultMismatchDialogSample()
    }
}

@PreviewTest
@Preview(name = "VaultMismatchDialog Neo Light", showBackground = true)
@Composable
fun VaultMismatchDialogNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        VaultMismatchDialogSample()
    }
}

@PreviewTest
@Preview(name = "VaultMismatchDialog Neo Dark", showBackground = true)
@Composable
fun VaultMismatchDialogNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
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
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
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
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        VaultReauthSheetSample()
    }
}

@PreviewTest
@Preview(
    name = "VaultReauthSheet Neo Light",
    showBackground = true,
    widthDp = 360,
    heightDp = 1100,
)
@Composable
fun VaultReauthSheetNeoLightPreview() {
    ThemedSample(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        VaultReauthSheetSample()
    }
}

@PreviewTest
@Preview(
    name = "VaultReauthSheet Neo Dark",
    showBackground = true,
    widthDp = 360,
    heightDp = 1100,
)
@Composable
fun VaultReauthSheetNeoDarkPreview() {
    ThemedSample(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        VaultReauthSheetSample()
    }
}
