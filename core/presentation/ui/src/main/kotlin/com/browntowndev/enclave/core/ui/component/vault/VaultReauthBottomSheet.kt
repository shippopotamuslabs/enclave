@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.browntowndev.enclave.core.ui.component.vault

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet

/**
 * Settings re-auth surface. Wraps [VaultUnlockContent] inside the canonical
 * [EnclaveModalBottomSheet] spec chrome (ENC-439: sheet shape, `surfaceRaised`
 * container, spec drag handle and scrim) so the user can re-enter their vault
 * password without leaving the Settings screen — needed after a
 * post-Settings sign-in so the cloud DEK can be reconciled before the Firestore listener
 * starts.
 *
 * Hides the Google sign-in button (the user is guaranteed signed-in by the time this sheet
 * shows) and the biometric toggle (re-auth is not the moment to enroll a new fingerprint).
 *
 * @param showConfirmDialog when true, an overlay [VaultMismatchConfirmDialog] is rendered on
 *   top of the sheet to gate the destructive clobber.
 */
// ENC-943 (LongParameterList, 9 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun VaultReauthBottomSheet(
    authState: VaultAuthUiState,
    errorMessage: String?,
    isUnlocking: Boolean,
    showConfirmDialog: Boolean,
    isReconciling: Boolean,
    onSubmitVaultPassword: (password: String) -> Unit,
    onConfirmAdoptCloud: () -> Unit,
    onCancelReconciliation: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    EnclaveModalBottomSheet(
        onDismissRequest = {
            if (!isReconciling) onDismiss()
        },
        sheetState = sheetState,
    ) {
        VaultReauthSheetBody(
            authState = authState,
            errorMessage = errorMessage,
            isUnlocking = isUnlocking,
            showConfirmDialog = showConfirmDialog,
            isReconciling = isReconciling,
            onSubmitVaultPassword = onSubmitVaultPassword,
            onConfirmAdoptCloud = onConfirmAdoptCloud,
            onCancelReconciliation = onCancelReconciliation,
        )
    }
}

/**
 * Shared re-auth sheet body: the fixed `VaultUnlockContent` wiring (Google
 * sign-in and biometric toggle hidden) plus the optional mismatch dialog.
 * Single source of truth for both the live [VaultReauthBottomSheet] and the
 * ENC-439 screenshot golden staged via `EnclaveStagedSheet`, so the golden
 * cannot drift from production wiring (ENC-439 follow-up).
 */
// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
internal fun VaultReauthSheetBody(
    authState: VaultAuthUiState,
    errorMessage: String?,
    isUnlocking: Boolean,
    showConfirmDialog: Boolean,
    isReconciling: Boolean,
    onSubmitVaultPassword: (password: String) -> Unit,
    onConfirmAdoptCloud: () -> Unit,
    onCancelReconciliation: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding(),
    ) {
        VaultUnlockContent(
            authState = authState,
            errorMessage = errorMessage,
            isUnlocking = isUnlocking,
            showGoogleSignInOnUnauth = false,
            showBiometricToggle = false,
            onLoginClick = {},
            onSubmitVaultPassword = { password, _ -> onSubmitVaultPassword(password) },
            modifier = Modifier.fillMaxWidth(),
        )

        if (showConfirmDialog) {
            VaultMismatchConfirmDialog(
                isReconciling = isReconciling,
                onConfirm = onConfirmAdoptCloud,
                onCancel = onCancelReconciliation,
            )
        }
    }
}
