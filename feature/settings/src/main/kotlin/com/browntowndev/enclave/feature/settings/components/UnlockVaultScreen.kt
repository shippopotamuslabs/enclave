package com.browntowndev.enclave.feature.settings.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import com.browntowndev.enclave.core.ui.component.vault.VaultUnlockContent
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Full-screen wrapper around the shared [VaultUnlockContent] body. Owns the spec
 * `surfaceBase` background, system-bar / IME insets, and vertical scroll behaviour for the
 * cold-start unlock route. Intentionally solid in both families (ENC-439): this trust
 * surface has no app-bar chrome and no glass is glazed over or behind the credential
 * field.
 */
// ENC-943 (LongParameterList, 11 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun UnlockVaultScreen(
    authState: VaultAuthUiState,
    errorMessage: String?,
    isUnlocking: Boolean = false,
    isVaultLocked: Boolean = true,
    isBiometricEnrollmentPending: Boolean = false,
    isBiometricUnlockConfigured: Boolean = false,
    onLoginClick: () -> Unit,
    onSubmitVaultPassword: (password: String, enableBiometric: Boolean) -> Unit,
    onBiometricUnlockClick: (() -> Unit)? = null,
    unlockSyncProgress: Float? = null,
    unlockSyncStatus: String? = null,
) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(EnclaveThemeAccessor.colors.surfaceBase),
    ) {
        VaultUnlockContent(
            authState = authState,
            errorMessage = errorMessage,
            isUnlocking = isUnlocking,
            isVaultLocked = isVaultLocked,
            isBiometricEnrollmentPending = isBiometricEnrollmentPending,
            showGoogleSignInOnUnauth = true,
            showBiometricToggle = true,
            initialBiometricEnabled = isBiometricUnlockConfigured,
            onLoginClick = onLoginClick,
            onSubmitVaultPassword = onSubmitVaultPassword,
            onBiometricUnlockClick = onBiometricUnlockClick,
            unlockSyncProgress = unlockSyncProgress,
            unlockSyncStatus = unlockSyncStatus,
            modifier =
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
        )
    }
}
