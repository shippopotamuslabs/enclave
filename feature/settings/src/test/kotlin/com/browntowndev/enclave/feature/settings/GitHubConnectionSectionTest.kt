package com.browntowndev.enclave.feature.settings

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.jupiter.api.Tag
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// Compose rule tests run under the JUnit 4 runner per gospel android/testing.md
// ("createComposeRule() interaction tests ... with the compatible UI runner,
// independent of local Jupiter"), matching every sibling Settings compose test.
@RunWith(RobolectricTestRunner::class)
@Tag("slow")
class GitHubConnectionSectionTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private fun setSection(
        state: GitHubSectionUiState,
        actions: GitHubSectionActions = GitHubSectionActions(),
    ) {
        composeTestRule.setContent {
            EnclaveTheme { GitHubConnectionSection(state = state, actions = actions) }
        }
    }

    @Test
    fun disconnected_showsConnectAndClickFires() {
        var clicks = 0
        setSection(GitHubSectionUiState.Disconnected(), GitHubSectionActions(onConnect = { clicks++ }))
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
            GitHubSectionActions(
                onConnect = { reconnects++ },
                onDisconnect = { disconnects++ },
                onOpenInstallations = { installations++ },
            ),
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
        setSection(GitHubSectionUiState.Failed(GITHUB_LOAD_FAILED_COPY), GitHubSectionActions(onRetry = { retries++ }))
        composeTestRule.onNodeWithText(GITHUB_LOAD_FAILED_COPY).assertExists()
        composeTestRule.onNodeWithText("Retry").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun installationsUrl_pointsAtGitHubInstallationsSettings() {
        assertEquals("https://github.com/settings/installations", GITHUB_INSTALLATIONS_URL)
    }
}
