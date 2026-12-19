package com.browntowndev.enclave.feature.settings

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.Rule
import org.junit.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@Tag("slow")
class GitHubConnectionSectionTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private fun setSection(
        state: GitHubSectionUiState,
        onConnect: () -> Unit = {},
        onDisconnect: () -> Unit = {},
        onRetry: () -> Unit = {},
        onOpenInstallations: () -> Unit = {},
    ) {
        composeTestRule.setContent {
            EnclaveTheme {
                GitHubConnectionSection(
                    state = state,
                    onConnectClick = onConnect,
                    onDisconnectClick = onDisconnect,
                    onRetryClick = onRetry,
                    onOpenInstallationsClick = onOpenInstallations,
                )
            }
        }
    }

    @Test
    fun disconnected_showsConnectAndClickFires() {
        var clicks = 0
        setSection(GitHubSectionUiState.Disconnected(), onConnect = { clicks++ })
        composeTestRule.onNodeWithText("Connect your GitHub account.").assertExists()
        composeTestRule.onNodeWithText("Connect").performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun connected_showsLoginCountAndButtons() {
        var reconnects = 0
        var disconnects = 0
        var installations = 0
        setSection(
            GitHubSectionUiState.Connected(accountLogin = "octocat", repositoryCount = 3),
            onConnect = { reconnects++ },
            onDisconnect = { disconnects++ },
            onOpenInstallations = { installations++ },
        )
        composeTestRule.onNodeWithText("GitHub: connected as octocat").assertExists()
        composeTestRule.onNodeWithText("3 repositories").assertExists()
        composeTestRule.onNodeWithText("Reconnect").performClick()
        composeTestRule.onNodeWithText("Disconnect").performClick()
        composeTestRule.onNodeWithText("Manage app on GitHub").performClick()
        assertEquals(1, reconnects)
        assertEquals(1, disconnects)
        assertEquals(1, installations)
    }

    @Test
    fun failed_showsRetryAndClickFires() {
        var retries = 0
        setSection(GitHubSectionUiState.Failed(GITHUB_LOAD_FAILED_COPY), onRetry = { retries++ })
        composeTestRule.onNodeWithText(GITHUB_LOAD_FAILED_COPY).assertExists()
        composeTestRule.onNodeWithText("Retry").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun hidden_rendersNothing() {
        setSection(GitHubSectionUiState.Hidden)
        composeTestRule.onAllNodesWithText("GitHub").assertCountEquals(0)
        composeTestRule.onAllNodesWithText("Connect").assertCountEquals(0)
    }

    @Test
    fun installationsUrl_pointsAtGitHubInstallationsSettings() {
        assertEquals("https://github.com/settings/installations", GITHUB_INSTALLATIONS_URL)
    }
}
