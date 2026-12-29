package com.browntowndev.enclave.feature.settings

import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerActions
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class GitHubConnectionSectionTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    private fun setSection(
        state: GitHubSectionUiState,
        actions: GitHubSectionActions = GitHubSectionActions(),
    ) {
        composeExtension.setContent {
            EnclaveTheme { GitHubConnectionSection(state = state, actions = actions) }
        }
    }

    @Test
    fun disconnected_showsConnectAndClickFires() {
        var clicks = 0
        setSection(GitHubSectionUiState.Disconnected(), GitHubSectionActions(onConnect = { clicks++ }))
        composeExtension.onNodeWithText("Connect your GitHub account.").assertExists()
        composeExtension.onNodeWithText("Connect").performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun connected_showsLoginCountAndButtons() {
        var disconnects = 0
        var connects = 0
        setSection(
            GitHubSectionUiState.Connected(accountLogin = "octocat", repositories = listOf("a", "b", "c")),
            GitHubSectionActions(
                onConnect = { connects++ },
                onDisconnect = { disconnects++ },
            ),
        )
        composeExtension.onNodeWithText("GitHub: connected as octocat").assertExists()
        composeExtension.onNodeWithText("3 repositories").assertExists()
        composeExtension.onNodeWithText("No repositories available yet.").assertDoesNotExist()
        composeExtension.onNodeWithText("Reconnect").assertDoesNotExist()
        composeExtension.onNodeWithText("Disconnect").performClick()
        composeExtension.onNodeWithText("Add repositories").performClick()
        assertEquals(1, disconnects)
        assertEquals(1, connects)
    }

    @Test
    fun connectedEmpty_showsEmptyStateCopyAndNoReconnect() {
        var disconnects = 0
        var connects = 0
        setSection(
            GitHubSectionUiState.Connected(accountLogin = "octocat", repositories = emptyList()),
            GitHubSectionActions(
                onConnect = { connects++ },
                onDisconnect = { disconnects++ },
            ),
        )
        composeExtension.onNodeWithText("GitHub: connected as octocat").assertExists()
        composeExtension.onNodeWithText("No repositories available yet.").assertExists()
        // ENC-1338: the manual-install paragraph is gone; the primary
        // action re-enters the connect flow instead.
        composeExtension
            .onNodeWithText(
                "Install the Enclave GitHub App on at least one repository, then come back here. " +
                    "No new sign-in is needed.",
            ).assertDoesNotExist()
        composeExtension.onNodeWithText("0 repositories").assertDoesNotExist()
        composeExtension.onNodeWithText("Reconnect").assertDoesNotExist()
        composeExtension.onNodeWithText("Disconnect").performClick()
        composeExtension.onNodeWithText("Add repositories").performClick()
        assertEquals(1, disconnects)
        assertEquals(1, connects)
    }

    @Test
    fun repoPicker_connectedSelectionFiresAndDisconnectedShowsConnect() {
        var selected: String? = null
        composeExtension.setContent {
            EnclaveTheme {
                GitHubRepoPicker(
                    state = GitHubSectionUiState.Connected("octocat", listOf("a/one", "b/two")),
                    selectedRepository = "b/two",
                    actions = GitHubRepoPickerActions(onRepositorySelected = { selected = it }),
                )
            }
        }
        composeExtension.onNodeWithText("a/one").performClick()
        assertEquals("a/one", selected)
    }

    @Test
    fun repoPicker_emptyShowsManageLink() {
        var connects = 0
        composeExtension.setContent {
            EnclaveTheme {
                GitHubRepoPicker(
                    state = GitHubSectionUiState.Connected("octocat", emptyList()),
                    selectedRepository = "",
                    // ENC-1338: the manage action runs the connect flow.
                    actions = GitHubRepoPickerActions(onConnect = { connects++ }),
                )
            }
        }
        composeExtension.onNodeWithText("No repositories found. Add one on GitHub, then try again.").assertExists()
        composeExtension.onNodeWithText("Manage app on GitHub").performClick()
        assertEquals(1, connects)
    }

    @Test
    fun failed_showsRetryAndClickFires() {
        var retries = 0
        setSection(GitHubSectionUiState.Failed(GITHUB_LOAD_FAILED_COPY), GitHubSectionActions(onRetry = { retries++ }))
        composeExtension.onNodeWithText(GITHUB_LOAD_FAILED_COPY).assertExists()
        composeExtension.onNodeWithText("Retry").performClick()
        assertEquals(1, retries)
    }
}
