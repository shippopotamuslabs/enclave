package com.browntowndev.enclave.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

// ENC-1450: a null [onSignOutClick] hides Sign out. Gate callers pass null
// when presence is not SignedIn, so a fresh signed-out user never sees a
// sign-out action for a session that does not exist.
@Composable
fun EntitlementLoadingScreen(onSignOutClick: (() -> Unit)?) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            EnclaveCircularProgressIndicator()
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Checking your plan…",
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
            onSignOutClick?.let { onClick ->
                Spacer(modifier = Modifier.height(20.dp))
                EnclaveTextButton(text = "Sign out", onClick = onClick)
            }
        }
    }
}
