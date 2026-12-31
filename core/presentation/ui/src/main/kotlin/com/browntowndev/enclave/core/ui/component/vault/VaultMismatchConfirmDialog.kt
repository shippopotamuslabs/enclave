package com.browntowndev.enclave.core.ui.component.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Confirmation dialog the user must accept before the account-switch wipe runs.
 * The wipe is destructive — it deletes all local data on this device — so silent
 * execution is forbidden (ENC-1372).
 *
 * On the canonical [EnclaveAlertDialog] spec chrome (ENC-439, ENC-446 extraction):
 * panel shape, `surfaceRaised` container, `textPrimary` title, `textMuted` body.
 *
 * @param isWipeInProgress when true, the confirm and cancel buttons disable and a spinner
 *   replaces the confirm-button label so the user knows the wipe is in flight.
 * @param localDataMayBeDeleted when true, a previous wipe attempt already started deleting
 *   local data, so the copy must not promise that cancelling keeps the data (ENC-1372).
 */
@Composable
fun VaultMismatchConfirmDialog(
    isWipeInProgress: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    localDataMayBeDeleted: Boolean = false,
) {
    val spec = EnclaveThemeAccessor.spec

    EnclaveAlertDialog(
        onDismissRequest = { if (!isWipeInProgress) onCancel() },
        properties =
            DialogProperties(
                dismissOnBackPress = !isWipeInProgress,
                dismissOnClickOutside = !isWipeInProgress,
            ),
        icon = {
            Icon(
                imageVector = Icons.Default.WarningAmber,
                contentDescription = null,
                tint = spec.colors.error,
                modifier = Modifier.size(40.dp),
            )
        },
        title = {
            Text(
                text = "You signed in with a different account.",
                style = spec.typography.titleLarge,
            )
        },
        text = {
            VaultMismatchDialogText(spec = spec, localDataMayBeDeleted = localDataMayBeDeleted)
        },
        confirmButton = {
            EnclaveTextButton(
                onClick = onConfirm,
                enabled = !isWipeInProgress,
            ) {
                VaultMismatchConfirmLabel(isWipeInProgress = isWipeInProgress, spec = spec)
            }
        },
        dismissButton = {
            EnclaveTextButton(
                text = "Cancel",
                onClick = onCancel,
                enabled = !isWipeInProgress,
            )
        },
    )
}

@Composable
private fun VaultMismatchDialogText(
    spec: com.browntowndev.enclave.core.ui.theme.EnclaveThemeSpec,
    localDataMayBeDeleted: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "The local data on this device belongs to the previous account.",
            style = spec.typography.bodyMedium,
        )
        Text(
            text =
                if (localDataMayBeDeleted) {
                    "Local data on this device may already have been deleted. " +
                        "Delete local data and continue signing in with the new account? " +
                        "This cannot be undone."
                } else {
                    "Delete local data on this device and continue signing in with the new account? " +
                        "This cannot be undone."
                },
            style = spec.typography.bodyMedium,
        )
        Text(
            text =
                if (localDataMayBeDeleted) {
                    "Cancel signs you out of the new account. It does not restore local data."
                } else {
                    "Cancel keeps the local data. The app signs you out of the new account."
                },
            style = spec.typography.bodySmall,
            color = spec.colors.textMuted,
        )
    }
}

@Composable
private fun VaultMismatchConfirmLabel(
    isWipeInProgress: Boolean,
    spec: com.browntowndev.enclave.core.ui.theme.EnclaveThemeSpec,
) {
    if (isWipeInProgress) {
        EnclaveCircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            color = spec.colors.error,
        )
        Text(
            text = "  Deleting...",
            color = spec.colors.error,
        )
    } else {
        Text(
            text = "Delete local data",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = spec.colors.error,
        )
    }
}
