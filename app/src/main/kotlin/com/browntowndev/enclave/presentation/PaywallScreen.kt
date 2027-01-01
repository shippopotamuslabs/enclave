package com.browntowndev.enclave.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@Composable
fun PaywallScreen(
    uiState: PaywallUiState,
    onSubscribeClick: () -> Unit,
    onSignOutClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding, vertical = ShippopotamusSpacing.s24),
        contentAlignment = Alignment.Center,
    ) {
        EnclavePanel(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(ShippopotamusSpacing.s16)) {
                Text(
                    text = "Subscribe to Enclave Cloud",
                    style = EnclaveThemeAccessor.spec.typography.titleMedium,
                    color = EnclaveThemeAccessor.colors.textPrimary,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text =
                        "Enclave Cloud needs an active subscription. Subscribe to continue, " +
                            "or sign out and sign in with an entitled account.",
                    style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
                Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
                EnclavePrimaryButton(
                    text = if (uiState.isStartingCheckout) "Starting checkout…" else "Subscribe",
                    onClick = onSubscribeClick,
                    enabled = !uiState.isStartingCheckout,
                )
                uiState.errorMessage?.let { message ->
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = message,
                        style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                        color = EnclaveThemeAccessor.colors.error,
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                EnclaveTextButton(text = "Sign out", onClick = onSignOutClick, enabled = !uiState.isStartingCheckout)
            }
        }
    }
}
