package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveGlassHost
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/** ENC-1086 goldens: Connectors list with GitHub Available (disconnected) and Connected, every theme family x light/dark. */
@PreviewTest
@Preview(name = "Connectors Available Tonal Light", showBackground = true)
@Composable
fun ConnectorsAvailableTonalLightPreview() = ConnectorsSample(GitHubSectionUiState.Disconnected(), false, EnclaveThemeId.Tonal)

@PreviewTest
@Preview(name = "Connectors Available Tonal Dark", showBackground = true)
@Composable
fun ConnectorsAvailableTonalDarkPreview() = ConnectorsSample(GitHubSectionUiState.Disconnected(), true, EnclaveThemeId.Tonal)

@PreviewTest
@Preview(name = "Connectors Available Neo Light", showBackground = true)
@Composable
fun ConnectorsAvailableNeoLightPreview() = ConnectorsSample(GitHubSectionUiState.Disconnected(), false, EnclaveThemeId.NeoBrutalist)

@PreviewTest
@Preview(name = "Connectors Available Neo Dark", showBackground = true)
@Composable
fun ConnectorsAvailableNeoDarkPreview() = ConnectorsSample(GitHubSectionUiState.Disconnected(), true, EnclaveThemeId.NeoBrutalist)

@PreviewTest
@Preview(name = "Connectors Connected Tonal Light", showBackground = true)
@Composable
fun ConnectorsConnectedTonalLightPreview() = ConnectorsConnectedSample(false, EnclaveThemeId.Tonal)

@PreviewTest
@Preview(name = "Connectors Connected Tonal Dark", showBackground = true)
@Composable
fun ConnectorsConnectedTonalDarkPreview() = ConnectorsConnectedSample(true, EnclaveThemeId.Tonal)

@PreviewTest
@Preview(name = "Connectors Connected Neo Light", showBackground = true)
@Composable
fun ConnectorsConnectedNeoLightPreview() = ConnectorsConnectedSample(false, EnclaveThemeId.NeoBrutalist)

@PreviewTest
@Preview(name = "Connectors Connected Neo Dark", showBackground = true)
@Composable
fun ConnectorsConnectedNeoDarkPreview() = ConnectorsConnectedSample(true, EnclaveThemeId.NeoBrutalist)

@Composable
private fun ConnectorsConnectedSample(darkTheme: Boolean, family: EnclaveThemeId) =
    ConnectorsSample(GitHubSectionUiState.Connected("octocat", listOf("a/one")), darkTheme, family)

@Composable
private fun ConnectorsSample(state: GitHubSectionUiState, darkTheme: Boolean, family: EnclaveThemeId) {
    EnclaveTheme(darkTheme = darkTheme, themeFamily = family) {
        EnclaveGlassHost {
            ConnectorsScreen(
                entries = listOfNotNull(gitHubConnectorEntry(state)),
                isLoading = state == GitHubSectionUiState.Loading,
                loadingText = "Loading your GitHub connection...",
                query = "",
                onQueryChange = {},
                onEntryClick = {},
                onNavigateBack = {},
            )
        }
    }
}
