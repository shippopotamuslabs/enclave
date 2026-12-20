package com.browntowndev.enclave.domain.model.cac

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GitHubPullRequestTest {
    private val openMergeable =
        GitHubPullRequest(
            ref = GitHubPullRequestRef("shippopotamuslabs/enclave", 42),
            title = "Ready",
            body = "",
            state = GitHubPullRequestState.OPEN,
            authorLogin = "octocat",
            baseBranch = "main",
            headBranch = "feature",
            mergeability = GitHubPullRequestMergeability.Mergeable,
        )

    @Test
    fun `merge button is enabled only for open mergeable pull requests`() {
        assertEquals(GitHubMergeButtonState.ENABLED, openMergeable.mergeButtonState())
        assertEquals(
            GitHubMergeButtonState.BLOCKED,
            openMergeable
                .copy(mergeability = GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.REVIEW_REQUIRED))
                .mergeButtonState(),
        )
        assertEquals(
            GitHubMergeButtonState.DISABLED,
            openMergeable.copy(mergeability = GitHubPullRequestMergeability.Unknown).mergeButtonState(),
        )
        assertEquals(
            GitHubMergeButtonState.DISABLED,
            openMergeable.copy(state = GitHubPullRequestState.MERGED).mergeButtonState(),
        )
    }

    @Test
    fun `repo slug validation accepts owner slash name and rejects blanks`() {
        assertTrue(isValidGitHubRepoSlug("shippopotamuslabs/enclave"))
        assertFalse(isValidGitHubRepoSlug("not-a-slug"))
        assertFalse(isValidGitHubRepoSlug(" "))
    }
}
