package com.browntowndev.enclave.presentation

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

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
