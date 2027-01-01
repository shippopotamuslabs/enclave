package com.browntowndev.enclave.core.ui.cac

import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

/** Position switcher tap fires the open-list callback (ENC-1428 correction). */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class GitHubPrHeaderSemanticsTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun `switcher tap fires onOpenPrSwitcher`() {
        var clicked = false
        val copy =
            GitHubPrHeaderCopy(
                title = "Pull request",
                loading = "Loading pull request",
                empty = "No pull request for this session",
                authorLine = { login -> "Opened by $login" },
                identityLine = { slug, number -> "$slug #$number" },
                branchLine = { head, base -> "$head into $base" },
                stateLabel = { state -> state.name },
                positionLine = { index, total -> "Pull request · $index of $total" },
                switcherLabel = "Show all pull requests",
            )
        val content =
            GitHubPrHeaderContentUi(
                title = "feat(chat): gate the working-diff screen on session state",
                body = "",
                authorLogin = "sean",
                state = GitHubPrLifecycleUi.Merged,
                repoSlug = "shippopotamuslabs/enclave",
                number = 579,
                baseBranch = "main",
                headBranch = "enc-1070-diff-gate",
                position = GitHubPrPositionUi(index = 3, total = 6),
            )
        composeExtension.setContent {
            EnclaveTheme {
                GitHubPrHeader(
                    state = GitHubPrLoadUi.Ready(content),
                    copy = copy,
                    actions = GitHubPrHeaderActions(onOpenPrSwitcher = { clicked = true }),
                )
            }
        }

        composeExtension.onNodeWithText("Pull request · 3 of 6").assertExists()
        composeExtension.onNodeWithContentDescription("Show all pull requests").performClick()

        assertTrue(clicked)
    }
}
