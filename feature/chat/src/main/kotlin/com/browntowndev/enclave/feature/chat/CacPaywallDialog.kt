package com.browntowndev.enclave.feature.chat

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton

internal const val ENCLAVE_SUBSCRIBE_URL = "https://shippopotamuslabs.com/enclave/subscribe"

@Composable
internal fun CacPaywallDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    EnclaveAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.cac_paywall_title)) },
        text = { Text(text = stringResource(R.string.cac_paywall_body)) },
        confirmButton = {
            EnclaveTextButton(
                text = stringResource(R.string.cac_paywall_action),
                onClick = {
                    onDismiss()
                    try {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, ENCLAVE_SUBSCRIBE_URL.toUri()),
                        )
                    } catch (_: ActivityNotFoundException) {
                        // No browser handler: keep the user on the current screen.
                    }
                },
            )
        },
        dismissButton = {
            EnclaveTextButton(
                text = stringResource(R.string.cac_paywall_cancel),
                onClick = onDismiss,
            )
        },
    )
}
