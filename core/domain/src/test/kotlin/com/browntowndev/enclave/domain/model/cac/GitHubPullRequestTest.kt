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
    fun `draft and counts default to false and zero`() {
        assertFalse(openMergeable.isDraft)
        assertEquals(0, openMergeable.additions)
        assertEquals(0, openMergeable.deletions)
        val draft = openMergeable.copy(isDraft = true, additions = 5, deletions = 3)
        assertTrue(draft.isDraft)
        assertEquals(5, draft.additions)
        assertEquals(3, draft.deletions)
    }

    @Test
    fun `repo slug validation accepts owner slash name and rejects blanks`() {
        assertTrue(isValidGitHubRepoSlug("shippopotamuslabs/enclave"))
        assertTrue(isValidGitHubRepoSlug("owner/.github"))
        assertTrue(isValidGitHubRepoSlug("owner/repo."))
        assertTrue(isValidGitHubRepoSlug("owner/repo-"))
        assertTrue(isValidGitHubRepoSlug("owner/repo_"))
        assertFalse(isValidGitHubRepoSlug("not-a-slug"))
        assertFalse(isValidGitHubRepoSlug(" "))
        assertFalse(isValidGitHubRepoSlug("owner/."))
        assertFalse(isValidGitHubRepoSlug("owner/.."))
        assertFalse(isValidGitHubRepoSlug("owner/a..b"))
        assertFalse(isValidGitHubRepoSlug("-owner/repo"))
        assertFalse(isValidGitHubRepoSlug("owner-/repo"))
        assertFalse(isValidGitHubRepoSlug("a/b/c"))
        val trimmed = GitHubPullRequestRef("  shippopotamuslabs/enclave  ", 42).normalizedOrNull()
        assertEquals(GitHubPullRequestRef("shippopotamuslabs/enclave", 42), trimmed)
        assertEquals(null, GitHubPullRequestRef("not-a-slug", 42).normalizedOrNull())
        assertEquals(null, GitHubPullRequestRef("shippopotamuslabs/enclave", 0).normalizedOrNull())
        assertTrue(isValidGitHubHeadBranch("cursor/enc-1067-github-pr-domain-6976"))
        assertFalse(isValidGitHubHeadBranch("bad branch"))
        assertFalse(isValidGitHubHeadBranch("feat/../main"))
    }

    @Test
    fun `session pull request ref trims session id and rejects blank or non-positive numbers`() {
        assertEquals(
            GitHubSessionPullRequestRef("session-1", 42),
            GitHubSessionPullRequestRef("  session-1  ", 42).normalizedOrNull(),
        )
        assertEquals(null, GitHubSessionPullRequestRef("  ", 42).normalizedOrNull())
        assertEquals(null, GitHubSessionPullRequestRef("session-1", 0).normalizedOrNull())
    }

    @Test
    fun `mapSuccess preserves non-success outcomes`() {
        val success: GitHubPrResult<Int> = GitHubPrResult.Success(2)
        assertEquals(GitHubPrResult.Success(4), success.mapSuccess { it * 2 })
        assertEquals(GitHubPrResult.InvalidInput, GitHubPrResult.InvalidInput.mapSuccess { it })
        assertEquals(GitHubPrResult.NotFound, GitHubPrResult.NotFound.mapSuccess { it })
    }
}
