package com.browntowndev.enclave.feature.settings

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

/** ENC-1038 goldens: GitHub detail section in the Connected-empty state (no repositories), Light + Dark. */
@PreviewTest
@Preview(name = "GitHub Connected Empty Tonal Light", showBackground = true)
@Composable
fun GitHubConnectedEmptyTonalLightPreview() = GitHubSectionSample(darkTheme = false)

@PreviewTest
@Preview(name = "GitHub Connected Empty Tonal Dark", showBackground = true)
@Composable
fun GitHubConnectedEmptyTonalDarkPreview() = GitHubSectionSample(darkTheme = true)

@Composable
private fun GitHubSectionSample(darkTheme: Boolean) {
    EnclaveTheme(darkTheme = darkTheme) {
        // The real route hosts the section under EnclaveTabScaffold, whose contentColor
        // provides textPrimary; stage the same ambient here (SettingsComponents precedent).
        CompositionLocalProvider(
            LocalContentColor provides EnclaveThemeAccessor.colors.textPrimary,
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                GitHubConnectionSection(
                    state = GitHubSectionUiState.Connected("octocat", emptyList()),
                    actions = GitHubSectionActions(),
                )
            }
        }
    }
}
