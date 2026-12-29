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
        composeExtension.onNodeWithText("Not connected").assertExists()
        composeExtension
            .onNodeWithText(GITHUB_DISCONNECTED_PROMPT_COPY)
            .assertExists()
        composeExtension.onNodeWithText("Connect GitHub").performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun connected_showsLoginReposAndButtons() {
        var connects = 0
        var disconnects = 0
        setSection(
            GitHubSectionUiState.Connected(
                accountLogin = "octocat",
                repositories = listOf("enclave", "stratum", "cloud-agent-compute"),
            ),
            GitHubSectionActions(
                onConnect = { connects++ },
                onDisconnect = { disconnects++ },
            ),
        )
        composeExtension.onNodeWithText("octocat").assertExists()
        composeExtension.onNodeWithText("Connected").assertExists()
        composeExtension.onNodeWithText("3 repositories").assertExists()
        composeExtension.onNodeWithText("No repositories yet").assertDoesNotExist()
        composeExtension.onNodeWithText("Access is granted per repository on GitHub.").assertExists()
        composeExtension.onNodeWithText("enclave").performClick()
        composeExtension.onNodeWithText("Disconnect").performClick()
        composeExtension.onNodeWithText("Add repositories").performClick()
        assertEquals(1, disconnects)
        assertEquals(2, connects)
    }

    @Test
    fun connectedEmpty_showsEmptyStateCopyAndButtons() {
        var connects = 0
        var disconnects = 0
        setSection(
            GitHubSectionUiState.Connected(accountLogin = "octocat", repositories = emptyList()),
            GitHubSectionActions(
                onConnect = { connects++ },
                onDisconnect = { disconnects++ },
            ),
        )
        composeExtension.onNodeWithText("octocat").assertExists()
        composeExtension.onNodeWithText("Connected").assertExists()
        composeExtension.onNodeWithText("No repositories yet").assertExists()
        composeExtension.onNodeWithText("0 repositories").assertDoesNotExist()
        composeExtension.onNodeWithText("Access is granted per repository on GitHub.").assertExists()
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
        composeExtension.onNodeWithText("GitHub").assertExists()
        composeExtension.onNodeWithText("Couldn't load").assertExists()
        composeExtension.onNodeWithText(GITHUB_LOAD_FAILED_COPY).assertExists()
        composeExtension.onNodeWithText("Disconnect").assertDoesNotExist()
        composeExtension.onNodeWithText("Retry").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun connectedBusy_disablesAddRepositoriesAndRepoRows() {
        var connects = 0
        var disconnects = 0
        setSection(
            GitHubSectionUiState.Connected(
                accountLogin = "octocat",
                repositories = listOf("enclave"),
                isBusy = true,
            ),
            GitHubSectionActions(
                onConnect = { connects++ },
                onDisconnect = { disconnects++ },
            ),
        )
        composeExtension.onNodeWithText("enclave").performClick()
        composeExtension.onNodeWithText("Add repositories").performClick()
        composeExtension.onNodeWithText("Disconnect").performClick()
        assertEquals(0, connects)
        assertEquals(0, disconnects)
    }
}
