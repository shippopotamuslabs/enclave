package com.browntowndev.enclave.presentation

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
fun PaywallRoute(viewModel: PaywallViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(viewModel) {
        viewModel.checkoutUrlEvents.collect { url ->
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
            } catch (_: ActivityNotFoundException) {
                viewModel.onCheckoutOpenFailed()
            }
        }
    }
    PaywallScreen(
        uiState = uiState,
        onSubscribeClick = viewModel::onSubscribeClick,
        onSignOutClick = viewModel::onSignOutClick,
    )
}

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
                .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding, vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        EnclavePanel(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = "Subscribe to Enclave Cloud",
                    style = EnclaveThemeAccessor.spec.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = EnclaveThemeAccessor.colors.textPrimary,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text =
                        "Enclave Cloud needs an active subscription. Subscribe to continue, " +
                            "or sign out and use Enclave without an account.",
                    style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
                Spacer(modifier = Modifier.height(20.dp))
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

@Composable
fun EntitlementLoadingScreen(onSignOutClick: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            EnclaveCircularProgressIndicator()
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Checking your plan…",
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
            Spacer(modifier = Modifier.height(20.dp))
            EnclaveTextButton(text = "Sign out", onClick = onSignOutClick)
        }
    }
}
