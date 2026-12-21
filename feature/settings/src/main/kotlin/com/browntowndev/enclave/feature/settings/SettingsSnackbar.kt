package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.collect

/**
 * The settings routes' snackbar plumbing (ENC-793): a remembered
 * [SnackbarHostState] plus the collector that forwards the view model's
 * snackbar messages into it — the block every settings route hand-rolled.
 */
@Composable
internal fun rememberSettingsSnackbarHostState(viewModel: SettingsViewModel): SnackbarHostState {
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.snackbarMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    return snackbarHostState
}
