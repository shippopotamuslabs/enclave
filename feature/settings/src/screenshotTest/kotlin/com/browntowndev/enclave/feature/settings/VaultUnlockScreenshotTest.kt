package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId
import com.browntowndev.enclave.feature.settings.components.UnlockVaultScreen

/**
 * ENC-439 goldens for the cold-start vault unlock gate: production
 * [UnlockVaultScreen] in the unauthenticated state, both families
 * (Tonal + NeoBrutalist) x Light/Dark. The gate is a trust surface with
 * no app-bar chrome and no glass (never haze over or behind the
 * credential field), so there is no glass pair — every render is the
 * solid spec `surfaceBase` screen under test.
 *
 * The preview is tall (1000.dp) so the full gate fits in one capture:
 * account header, Google sign-in, lock tile, warning row, password
 * field, biometric toggle, and the Unlock button.
 */

@PreviewTest
@Preview(name = "VaultUnlock Tonal Light", showBackground = true, widthDp = 360, heightDp = 1000)
@Composable
fun VaultUnlockTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        VaultUnlockSample()
    }
}

@PreviewTest
@Preview(name = "VaultUnlock Tonal Dark", showBackground = true, widthDp = 360, heightDp = 1000)
@Composable
fun VaultUnlockTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        VaultUnlockSample()
    }
}

@PreviewTest
@Preview(name = "VaultUnlock Neo Light", showBackground = true, widthDp = 360, heightDp = 1000)
@Composable
fun VaultUnlockNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        VaultUnlockSample()
    }
}

@PreviewTest
@Preview(name = "VaultUnlock Neo Dark", showBackground = true, widthDp = 360, heightDp = 1000)
@Composable
fun VaultUnlockNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        VaultUnlockSample()
    }
}

@Composable
private fun VaultUnlockSample() {
    // LocalContentColor mirrors the app root; previews have no enclosing
    // content color.
    CompositionLocalProvider(
        LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
    ) {
        UnlockVaultScreen(
            authState = VaultAuthUiState.Unauthenticated,
            errorMessage = null,
            onLoginClick = {},
            onSubmitVaultPassword = { _, _ -> },
        )
    }
}
