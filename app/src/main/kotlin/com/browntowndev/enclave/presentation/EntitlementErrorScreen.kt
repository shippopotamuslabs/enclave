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
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@Composable
fun EntitlementErrorScreen(
    onRetryClick: () -> Unit,
    onSignOutClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding, vertical = ShippopotamusSpacing.s24),
        contentAlignment = Alignment.Center,
    ) {
        EnclavePanel(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(ShippopotamusSpacing.s16)) {
                Text(
                    text = "Can't check your plan",
                    style = EnclaveThemeAccessor.spec.typography.titleMedium,
                    color = EnclaveThemeAccessor.colors.textPrimary,
                )
                Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
                Text(
                    text =
                        "You're still signed in. Check your connection and try again, " +
                            "or sign out to use Enclave without an account.",
                    style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
                Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
                EnclavePrimaryButton(text = "Retry", onClick = onRetryClick)
                Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
                EnclaveTextButton(text = "Sign out", onClick = onSignOutClick)
            }
        }
    }
}

@Preview(name = "Entitlement Error Light", showBackground = true)
@Composable
private fun EntitlementErrorLightPreview() {
    EnclaveTheme(darkTheme = false) {
        EntitlementErrorScreen(onRetryClick = {}, onSignOutClick = {})
    }
}

@Preview(name = "Entitlement Error Dark", showBackground = true)
@Composable
private fun EntitlementErrorDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        EntitlementErrorScreen(onRetryClick = {}, onSignOutClick = {})
    }
}
