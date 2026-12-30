package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

private val sampleConnectedState =
    GitHubSectionUiState.Connected(
        accountLogin = "shippopotamuslabs",
        repositories = listOf("enclave", "stratum", "cloud-agent-compute"),
    )

private val sampleEmptyState =
    GitHubSectionUiState.Connected(
        accountLogin = "shippopotamuslabs",
        repositories = emptyList(),
    )

/** GitHub connection section previews for Connected, No repos, Disconnected, and Failed (Tonal Light + Dark). */
@PreviewTest
@Preview(name = "GitHub Connected Tonal Light", showBackground = true)
@Composable
fun GitHubConnectedTonalLightPreview() = GitHubSectionSample(sampleConnectedState, darkTheme = false)

@PreviewTest
@Preview(name = "GitHub Connected Tonal Dark", showBackground = true)
@Composable
fun GitHubConnectedTonalDarkPreview() = GitHubSectionSample(sampleConnectedState, darkTheme = true)

@PreviewTest
@Preview(name = "GitHub Connected Empty Tonal Light", showBackground = true)
@Composable
fun GitHubConnectedEmptyTonalLightPreview() = GitHubSectionSample(sampleEmptyState, darkTheme = false)

@PreviewTest
@Preview(name = "GitHub Connected Empty Tonal Dark", showBackground = true)
@Composable
fun GitHubConnectedEmptyTonalDarkPreview() = GitHubSectionSample(sampleEmptyState, darkTheme = true)

@PreviewTest
@Preview(name = "GitHub Disconnected Tonal Light", showBackground = true)
@Composable
fun GitHubDisconnectedTonalLightPreview() =
    GitHubSectionSample(GitHubSectionUiState.Disconnected(), darkTheme = false)

@PreviewTest
@Preview(name = "GitHub Disconnected Tonal Dark", showBackground = true)
@Composable
fun GitHubDisconnectedTonalDarkPreview() =
    GitHubSectionSample(GitHubSectionUiState.Disconnected(), darkTheme = true)

@PreviewTest
@Preview(name = "GitHub Failed Tonal Light", showBackground = true)
@Composable
fun GitHubFailedTonalLightPreview() =
    GitHubSectionSample(GitHubSectionUiState.Failed(GITHUB_LOAD_FAILED_COPY), darkTheme = false)

@PreviewTest
@Preview(name = "GitHub Failed Tonal Dark", showBackground = true)
@Composable
fun GitHubFailedTonalDarkPreview() =
    GitHubSectionSample(GitHubSectionUiState.Failed(GITHUB_LOAD_FAILED_COPY), darkTheme = true)

@Composable
private fun GitHubSectionSample(
    state: GitHubSectionUiState,
    darkTheme: Boolean,
) {
    EnclaveTheme(darkTheme = darkTheme) {
        // The real route hosts the section under EnclaveTabScaffold, whose contentColor
        // provides textPrimary and surfaceBase canvas; stage the same ambient here.
        CompositionLocalProvider(
            LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
        ) {
            Column(
                modifier =
                    Modifier
                        .background(EnclaveThemeAccessor.colors.surfaceBase)
                        .padding(16.dp),
            ) {
                GitHubConnectionSection(
                    state = state,
                    actions = GitHubSectionActions(),
                )
            }
        }
    }
}
