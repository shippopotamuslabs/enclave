package com.browntowndev.enclave.feature.settings

import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerActions
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.api.extension.InvocationInterceptor
import org.junit.jupiter.api.extension.ReflectiveInvocationContext
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.runner.Description
import org.junit.runners.model.Statement
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.lang.reflect.Method

/** Bridges the JUnit 4 [AndroidComposeTestRule] into Jupiter via its `apply` statement. */
class ComposeRuleExtension : InvocationInterceptor {
    val rule = createComposeRule()

    override fun interceptTestMethod(
        invocation: InvocationInterceptor.Invocation<Void?>,
        invocationContext: ReflectiveInvocationContext<Method>,
        extensionContext: ExtensionContext,
    ) {
        val method = invocationContext.executable
        val description = Description.createTestDescription(extensionContext.requiredTestClass.name, method.name)
        val statement = object : Statement() { override fun evaluate() { invocation.proceed() } }
        rule.apply(statement, description).evaluate()
    }
}

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class GitHubConnectionSectionTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    private fun setSection(state: GitHubSectionUiState, actions: GitHubSectionActions = GitHubSectionActions()) {
        composeExtension.rule.setContent {
            EnclaveTheme { GitHubConnectionSection(state = state, actions = actions) }
        }
    }

    @Test
    fun disconnected_showsConnectAndClickFires() {
        var clicks = 0
        setSection(GitHubSectionUiState.Disconnected(), GitHubSectionActions(onConnect = { clicks++ }))
        composeExtension.rule.onNodeWithText("Connect your GitHub account.").assertExists()
        composeExtension.rule.onNodeWithText("Connect").performClick()
        assertEquals(1, clicks)
    }

    @Test
    fun connected_showsLoginCountAndButtons() {
        var reconnects = 0
        var disconnects = 0
        var installations = 0
        setSection(
            GitHubSectionUiState.Connected(accountLogin = "octocat", repositories = listOf("a", "b", "c")),
            GitHubSectionActions(
                onConnect = { reconnects++ },
                onDisconnect = { disconnects++ },
                onOpenInstallations = { installations++ },
            ),
        )
        composeExtension.rule.onNodeWithText("GitHub: connected as octocat").assertExists()
        composeExtension.rule.onNodeWithText("3 repositories").assertExists()
        composeExtension.rule.onNodeWithText("Reconnect").performClick()
        composeExtension.rule.onNodeWithText("Disconnect").performClick()
        composeExtension.rule.onNodeWithText("Manage app on GitHub").performClick()
        assertEquals(1, reconnects)
        assertEquals(1, disconnects)
        assertEquals(1, installations)
    }

    @Test
    fun repoPicker_connectedSelectionFiresAndDisconnectedShowsConnect() {
        var selected: String? = null
        composeExtension.rule.setContent {
            EnclaveTheme {
                GitHubRepoPicker(
                    state = GitHubSectionUiState.Connected("octocat", listOf("a/one", "b/two")),
                    selectedRepository = "b/two",
                    actions = GitHubRepoPickerActions(onRepositorySelected = { selected = it }),
                )
            }
        }
        composeExtension.rule.onNodeWithText("a/one").performClick()
        assertEquals("a/one", selected)
    }

    @Test
    fun repoPicker_emptyShowsManageLink() {
        var installations = 0
        composeExtension.rule.setContent {
            EnclaveTheme {
                GitHubRepoPicker(
                    state = GitHubSectionUiState.Connected("octocat", emptyList()),
                    selectedRepository = "",
                    actions = GitHubRepoPickerActions(onOpenInstallations = { installations++ }),
                )
            }
        }
        composeExtension.rule.onNodeWithText("No repositories found. Add one on GitHub, then try again.").assertExists()
        composeExtension.rule.onNodeWithText("Manage app on GitHub").performClick()
        assertEquals(1, installations)
    }

    @Test
    fun failed_showsRetryAndClickFires() {
        var retries = 0
        setSection(GitHubSectionUiState.Failed(GITHUB_LOAD_FAILED_COPY), GitHubSectionActions(onRetry = { retries++ }))
        composeExtension.rule.onNodeWithText(GITHUB_LOAD_FAILED_COPY).assertExists()
        composeExtension.rule.onNodeWithText("Retry").performClick()
        assertEquals(1, retries)
    }

}
