package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

/** Screenshot goldens for the Provided model detail screen (ENC-1077). */
@PreviewTest
@Preview(name = "ProvidedModelDetailHealthy Tonal Light", showBackground = true)
@Composable
fun ProvidedModelDetailHealthyTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ProvidedModelConfigureScreen(
            uiState = previewProvidedModelHealthyState,
            callbacks =
                ProvidedModelConfigureCallbacks(
                onNavigateBack = {},
                onRoutingChange = {},
                onShowProvidersSheet = {},
                onSelectPreferredProvider = {},
                onDismissProvidersSheet = {},
                onSave = {},
                ),
        )
    }
}

@PreviewTest
@Preview(name = "ProvidedModelDetailHealthy Tonal Dark", showBackground = true)
@Composable
fun ProvidedModelDetailHealthyTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ProvidedModelConfigureScreen(
            uiState = previewProvidedModelHealthyState,
            callbacks =
                ProvidedModelConfigureCallbacks(
                onNavigateBack = {},
                onRoutingChange = {},
                onShowProvidersSheet = {},
                onSelectPreferredProvider = {},
                onDismissProvidersSheet = {},
                onSave = {},
                ),
        )
    }
}

@PreviewTest
@Preview(name = "ProvidedModelDetailNotFound Tonal Light", showBackground = true)
@Composable
fun ProvidedModelDetailNotFoundTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ProvidedModelConfigureScreen(
            uiState = previewProvidedModelNotFoundState,
            callbacks =
                ProvidedModelConfigureCallbacks(
                onNavigateBack = {},
                onRoutingChange = {},
                onShowProvidersSheet = {},
                onSelectPreferredProvider = {},
                onDismissProvidersSheet = {},
                onSave = {},
                ),
        )
    }
}

@PreviewTest
@Preview(name = "ProvidedModelDetailNotFound Tonal Dark", showBackground = true)
@Composable
fun ProvidedModelDetailNotFoundTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ProvidedModelConfigureScreen(
            uiState = previewProvidedModelNotFoundState,
            callbacks =
                ProvidedModelConfigureCallbacks(
                onNavigateBack = {},
                onRoutingChange = {},
                onShowProvidersSheet = {},
                onSelectPreferredProvider = {},
                onDismissProvidersSheet = {},
                onSave = {},
                ),
        )
    }
}
