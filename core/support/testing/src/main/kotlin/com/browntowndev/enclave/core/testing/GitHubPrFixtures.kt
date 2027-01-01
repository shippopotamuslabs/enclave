package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.domain.model.cac.GitHubCheckConclusion
import com.browntowndev.enclave.domain.model.cac.GitHubCheckRun
import com.browntowndev.enclave.domain.model.cac.GitHubCheckStatus
import com.browntowndev.enclave.domain.model.cac.GitHubChecksOverall
import com.browntowndev.enclave.domain.model.cac.GitHubChecksSummary
import com.browntowndev.enclave.domain.model.cac.GitHubDiffHunk
import com.browntowndev.enclave.domain.model.cac.GitHubDiffLine
import com.browntowndev.enclave.domain.model.cac.GitHubDiffLineKind
import com.browntowndev.enclave.domain.model.cac.GitHubFileDiff
import com.browntowndev.enclave.domain.model.cac.GitHubMergeBlockReason
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestFile
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestFileStatus
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestMergeability
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestRef
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestReviewSnapshot
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState
import com.browntowndev.enclave.domain.model.cac.GitHubReviewDecision
import com.browntowndev.enclave.domain.model.cac.GitHubReviewState

/** Deterministic GitHub PR fixtures for ENC-1067 fakes, tests, and later UI slices. */
object GitHubPrFixtures {
    const val SESSION_ID = "session-pr-1"
    const val EMPTY_SESSION_ID = "session-pr-none"
    const val CHAT_ID = "chat-pr-1"
    const val EMPTY_CHAT_ID = "chat-pr-none"
    const val REPO_SLUG = "shippopotamuslabs/enclave"
    const val HEAD_BRANCH = "cursor/enc-1067-github-pr-domain-6976"
    const val BASE_BRANCH = "main"

    val mergeReadyRef = GitHubPullRequestRef(REPO_SLUG, 42)
    val mergeBlockedRef = GitHubPullRequestRef(REPO_SLUG, 43)

    val mergeReadyPullRequest =
        GitHubPullRequest(
            ref = mergeReadyRef,
            title = "feat(chat): add PR domain model and port (ENC-1067)",
            body = "Slice 1 of the in-app PR viewer.",
            state = GitHubPullRequestState.OPEN,
            authorLogin = "shippopotamuslabs",
            baseBranch = BASE_BRANCH,
            headBranch = HEAD_BRANCH,
            mergeability = GitHubPullRequestMergeability.Mergeable,
            files =
                listOf(
                    GitHubPullRequestFile("core/domain/GitHubPullRequest.kt", GitHubPullRequestFileStatus.ADDED, 12, 0),
                    GitHubPullRequestFile("README.md", GitHubPullRequestFileStatus.MODIFIED, 2, 1),
                ),
            additions = 14,
            deletions = 1,
        )

    val mergeBlockedPullRequest =
        mergeReadyPullRequest.copy(
            ref = mergeBlockedRef,
            title = "fix(chat): blocked merge fixture (ENC-1067)",
            mergeability = GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.CHECKS_FAILING),
        )

    val mergeReadyDiffs =
        listOf(
            GitHubFileDiff(
                path = "core/domain/GitHubPullRequest.kt",
                truncated = false,
                hunks =
                    listOf(
                        GitHubDiffHunk(
                            "@@ -0,0 +1,2 @@",
                            listOf(
                                GitHubDiffLine(GitHubDiffLineKind.ADDED, "package github", newLineNumber = 1),
                                GitHubDiffLine(GitHubDiffLineKind.ADDED, "data class GitHubPullRequest", newLineNumber = 2),
                            ),
                        ),
                    ),
            ),
            GitHubFileDiff(
                path = "README.md",
                truncated = true,
                hunks =
                    listOf(
                        GitHubDiffHunk(
                            "@@ -1,3 +1,3 @@",
                            listOf(
                                GitHubDiffLine(GitHubDiffLineKind.CONTEXT, "# Enclave", 1, 1),
                                GitHubDiffLine(GitHubDiffLineKind.REMOVED, "old line", oldLineNumber = 2),
                                GitHubDiffLine(GitHubDiffLineKind.ADDED, "new line", newLineNumber = 2),
                            ),
                        ),
                    ),
            ),
        )

    val passingChecksAndReview =
        GitHubPullRequestReviewSnapshot(
            checks =
                GitHubChecksSummary(
                    GitHubChecksOverall.PASSING,
                    listOf(GitHubCheckRun("unit-tests", GitHubCheckStatus.COMPLETED, GitHubCheckConclusion.SUCCESS)),
                ),
            review = GitHubReviewState(GitHubReviewDecision.APPROVED, conversationCount = 1, unresolvedConversationCount = 0),
        )

    val failingChecksAndReview =
        GitHubPullRequestReviewSnapshot(
            checks =
                GitHubChecksSummary(
                    GitHubChecksOverall.FAILING,
                    listOf(GitHubCheckRun("unit-tests", GitHubCheckStatus.COMPLETED, GitHubCheckConclusion.FAILURE)),
                ),
            review = GitHubReviewState(GitHubReviewDecision.CHANGES_REQUESTED, conversationCount = 2, unresolvedConversationCount = 1),
        )
}
