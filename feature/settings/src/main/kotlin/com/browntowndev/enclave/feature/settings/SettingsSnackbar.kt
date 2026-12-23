package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect

/**
 * The settings routes' snackbar plumbing (ENC-793): a remembered
 * [SnackbarHostState] plus the collector that forwards the view model's
 * snackbar messages into it — the block every settings route hand-rolled.
 */
@Composable
internal fun rememberSettingsSnackbarHostState(viewModel: SettingsViewModel): SnackbarHostState =
    rememberSettingsSnackbarHostState(viewModel.snackbarMessages)

@Composable
internal fun rememberSettingsSnackbarHostState(viewModel: ByokConfigureViewModel): SnackbarHostState =
    rememberSettingsSnackbarHostState(viewModel.snackbarMessages)

@Composable
internal fun rememberSettingsSnackbarHostState(viewModel: TtsConfigureViewModel): SnackbarHostState =
    rememberSettingsSnackbarHostState(viewModel.snackbarMessages)

@Composable
internal fun rememberSettingsSnackbarHostState(viewModel: LiveVoiceConfigureViewModel): SnackbarHostState =
    rememberSettingsSnackbarHostState(viewModel.snackbarMessages)

@Composable
internal fun rememberSettingsSnackbarHostState(viewModel: MediaConfigureViewModel): SnackbarHostState =
    rememberSettingsSnackbarHostState(viewModel.snackbarMessages)

@Composable
private fun rememberSettingsSnackbarHostState(snackbarMessages: Flow<String>): SnackbarHostState {
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(snackbarMessages) {
        snackbarMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    return snackbarHostState
}
