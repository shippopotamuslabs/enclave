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
    fun `canMerge is true only for open mergeable pull requests`() {
        assertTrue(openMergeable.canMerge())
        assertFalse(
            openMergeable
                .copy(mergeability = GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.REVIEW_REQUIRED))
                .canMerge(),
        )
        assertEquals(
            GitHubMergeBlockReason.REVIEW_REQUIRED,
            openMergeable
                .copy(mergeability = GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.REVIEW_REQUIRED))
                .mergeBlockReason(),
        )
        assertFalse(openMergeable.copy(mergeability = GitHubPullRequestMergeability.Unknown).canMerge())
        assertFalse(openMergeable.copy(state = GitHubPullRequestState.MERGED).canMerge())
        assertEquals(
            GitHubMergeBlockReason.ALREADY_MERGED,
            openMergeable.copy(state = GitHubPullRequestState.MERGED).mergeBlockReason(),
        )
    }

    @Test
    fun `repo slug validation accepts owner slash name and rejects blanks`() {
        assertTrue(isValidGitHubRepoSlug("shippopotamuslabs/enclave"))
        assertFalse(isValidGitHubRepoSlug("not-a-slug"))
        assertFalse(isValidGitHubRepoSlug(" "))
    }
}
