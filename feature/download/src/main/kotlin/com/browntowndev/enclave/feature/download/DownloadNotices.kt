package com.browntowndev.enclave.feature.download

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Error
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
internal fun ErrorBanner(
    message: String,
    onRetry: () -> Unit,
) {
    EnclavePanel(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.Error,
                contentDescription = "Error",
                tint = EnclaveThemeAccessor.colors.error,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = message,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.error,
                modifier = Modifier.weight(1f),
            )
            EnclaveTextButton(text = "Retry", onClick = onRetry)
        }
    }
}

@Composable
internal fun BackgroundNotice(hasPermission: Boolean) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Default.CloudDownload,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint =
                if (hasPermission) {
                    EnclaveThemeAccessor.colors.textMuted
                } else {
                    EnclaveThemeAccessor.colors.error
                },
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text =
                if (hasPermission) {
                    "Downloads continue in background via notification"
                } else {
                    "Enable notifications for background download progress"
                },
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color =
                if (hasPermission) {
                    EnclaveThemeAccessor.colors.textMuted
                } else {
                    EnclaveThemeAccessor.colors.error
                },
        )
    }
}

/**
 * Dialog shown when user has previously denied notification permission.
 * Explains why the permission is needed for background download progress.
 */
@Composable
internal fun NotificationPermissionRationaleDialog(
    onRequestPermission: () -> Unit,
    onDismiss: () -> Unit,
) {
    EnclaveAlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.CloudDownload,
                contentDescription = "Notifications",
                tint = EnclaveThemeAccessor.colors.accent,
            )
        },
        title = {
            Text("Enable Download Notifications")
        },
        text = {
            Text(
                "Enclave needs notification permission to show download progress when the app is " +
                    "in the background. This allows you to monitor AI model downloads even when you switch " +
                    "to other apps.\n\nYour notification will show real-time progress, speed, and ETA for the download.",
            )
        },
        confirmButton = {
            EnclavePrimaryButton(text = "Enable Notifications", onClick = onRequestPermission)
        },
        dismissButton = {
            EnclaveTextButton(text = "Not Now", onClick = onDismiss)
        },
    )
}
