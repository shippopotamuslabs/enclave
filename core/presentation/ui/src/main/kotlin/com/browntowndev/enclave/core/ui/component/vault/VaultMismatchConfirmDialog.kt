package com.browntowndev.enclave.core.ui.component.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Confirmation dialog the user must accept before [com.browntowndev.enclave.domain.usecase
 * .security.AdoptCloudVaultUseCase] runs. The adopter is destructive — it wipes all local Room
 * data — so silent execution is forbidden.
 *
 * On the canonical [EnclaveAlertDialog] spec chrome (ENC-439, ENC-446 extraction):
 * panel shape, `surfaceRaised` container, `textPrimary` title, `textMuted` body.
 *
 * @param isReconciling when true, the confirm and cancel buttons disable and a spinner replaces
 *   the confirm-button label so the user knows the clobber is in flight.
 */
@Composable
fun VaultMismatchConfirmDialog(
    isReconciling: Boolean,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    val spec = EnclaveThemeAccessor.spec

    EnclaveAlertDialog(
        onDismissRequest = { if (!isReconciling) onCancel() },
        properties =
            DialogProperties(
                dismissOnBackPress = !isReconciling,
                dismissOnClickOutside = !isReconciling,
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
                text = "Replace local data with cloud?",
                style = spec.typography.titleLarge,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "This device's encryption key does not match the one stored in your account.",
                    style = spec.typography.bodyMedium,
                )
                Text(
                    text =
                        "Continuing will erase all local chats, memories, and studio media on this " +
                            "device, then re-download everything from your account. This cannot be undone.",
                    style = spec.typography.bodyMedium,
                )
                Text(
                    text = "Cancel keeps your local data intact and skips cloud sync for this session.",
                    style = spec.typography.bodySmall,
                    color = spec.colors.textMuted,
                )
            }
        },
        confirmButton = {
            if (isReconciling) {
                EnclaveTextButton(
                    onClick = onConfirm,
                    enabled = !isReconciling,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        EnclaveCircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = spec.colors.error,
                        )
                        Spacer(modifier = Modifier.height(0.dp))
                        Text(
                            text = "  Replacing...",
                            color = spec.colors.error,
                        )
                    }
                }
            } else {
                EnclaveTextButton(
                    text = "Replace local",
                    onClick = onConfirm,
                    enabled = !isReconciling,
                    color = spec.colors.error,
                )
            }
        },
        dismissButton = {
            EnclaveTextButton(
                text = "Cancel",
                onClick = onCancel,
                enabled = !isReconciling,
            )
        },
    )
}
