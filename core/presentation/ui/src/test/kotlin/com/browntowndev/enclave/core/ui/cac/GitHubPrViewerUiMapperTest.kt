package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.core.testing.GitHubPrFixtures
import com.browntowndev.enclave.domain.model.cac.DiffHunk
import com.browntowndev.enclave.domain.model.cac.DiffLine
import com.browntowndev.enclave.domain.model.cac.DiffLineKind
import com.browntowndev.enclave.domain.model.cac.GitHubFileDiff
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestFile
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestFileStatus
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GitHubPrViewerUiMapperTest {
    @Test
    fun mergeReadyDetail_mapsHeaderChecksReviewAndEnabledMerge() {
        val ui = mergeReadyDetail().toViewerUi(expandedPaths = setOf("README.md"))
        assertEquals(GitHubPrFixtures.mergeReadyPullRequest.title, ui.header.title)
        assertEquals(GitHubPrChecksOverallUi.Passing, ui.checks.overall)
        assertEquals(GitHubPrReviewDecisionUi.Approved, ui.review.decision)
        assertEquals(GitHubPrMergeContentUi.Ready, ui.merge)
        assertEquals(2, ui.rows.size)
        assertTrue(ui.rows.single { it.path == "README.md" }.expanded)
        assertFalse(ui.truncated)
    }

    @Test
    fun position_passes_through_toHeader() {
        val position = GitHubPrPositionUi(index = 3, total = 6)
        val ui = mergeReadyDetail().toViewerUi(position = position)
        assertEquals(position, ui.header.position)
        assertEquals(null, mergeReadyDetail().toViewerUi().header.position)
    }

    @Test
    fun rows_join_file_facts_with_diff_hunks() {
        val ui = mergeReadyDetail().toViewerUi(expandedPaths = setOf("README.md"))
        val readme = ui.rows.single { it.path == "README.md" }
        assertEquals("README.md", readme.fileName)
        assertEquals(null, readme.directory)
        assertEquals(GitHubPrFileStatusUi.Modified, readme.status)
        assertEquals(2, readme.additions)
        assertEquals(1, readme.deletions)
        assertTrue(readme.truncated)
        assertEquals(1, readme.hunks.size)

        val added = ui.rows.single { it.path == "core/domain/GitHubPullRequest.kt" }
        assertEquals("GitHubPullRequest.kt", added.fileName)
        assertEquals("core/domain", added.directory)
        assertEquals(GitHubPrFileStatusUi.Added, added.status)
        assertEquals(12, added.additions)
        assertFalse(added.expanded)
    }

    @Test
    fun orphan_diff_without_file_entry_appends_a_modified_row_with_hunk_counts() {
        val detail =
            mergeReadyDetail().copy(
                diffs =
                    GitHubPrFixtures.mergeReadyDiffs +
                        GitHubFileDiff(
                            path = "orphan.kt",
                            truncated = false,
                            hunks =
                                listOf(
                                    DiffHunk(
                                        "@@ -1,2 +1,3 @@",
                                        listOf(
                                            DiffLine(DiffLineKind.CONTEXT, "same"),
                                            DiffLine(DiffLineKind.REMOVED, "gone"),
                                            DiffLine(DiffLineKind.ADDED, "one"),
                                            DiffLine(DiffLineKind.ADDED, "two"),
                                        ),
                                    ),
                                ),
                        ),
            )
        val ui = detail.toViewerUi()
        assertEquals(3, ui.rows.size)
        val orphan = ui.rows.last()
        assertEquals("orphan.kt", orphan.path)
        assertEquals(GitHubPrFileStatusUi.Modified, orphan.status)
        assertEquals(2, orphan.additions)
        assertEquals(1, orphan.deletions)
    }

    @Test
    fun duplicate_file_and_diff_paths_dedupe_first_wins() {
        val pullRequest =
            GitHubPrFixtures.mergeReadyPullRequest.copy(
                files =
                    listOf(
                        GitHubPullRequestFile("dup.kt", GitHubPullRequestFileStatus.ADDED, 5, 0),
                        GitHubPullRequestFile("dup.kt", GitHubPullRequestFileStatus.ADDED, 99, 0),
                        GitHubPullRequestFile("README.md", GitHubPullRequestFileStatus.MODIFIED, 2, 1),
                    ),
            )
        val detail =
            mergeReadyDetail().copy(
                pullRequest = pullRequest,
                diffs =
                    GitHubPrFixtures.mergeReadyDiffs +
                        listOf(
                            GitHubFileDiff(path = "dup.kt", hunks = emptyList(), truncated = true),
                            GitHubFileDiff(path = "dup.kt", hunks = emptyList(), truncated = false),
                            GitHubFileDiff(path = "orphan.kt", hunks = emptyList(), truncated = false),
                            GitHubFileDiff(path = "orphan.kt", hunks = emptyList(), truncated = false),
                        ),
            )
        val ui = detail.toViewerUi()
        assertEquals(listOf("dup.kt", "README.md", "core/domain/GitHubPullRequest.kt", "orphan.kt"), ui.rows.map { it.path })
        val dup = ui.rows.first()
        assertEquals(5, dup.additions)
        assertTrue(dup.truncated)
    }

    @Test
    fun checksFailingDetail_mapsBlockedMergeAndFailingChecks() {
        val ui = checksFailingDetail().toViewerUi()
        assertEquals(GitHubPrChecksOverallUi.Failing, ui.checks.overall)
        assertEquals(
            GitHubPrMergeContentUi.Blocked(GitHubPrMergeBlockReasonUi.ChecksFailing),
            ui.merge,
        )
        assertEquals(GitHubPrReviewDecisionUi.ChangesRequested, ui.review.decision)
    }
}

internal fun mergeReadyDetail(): GitHubSessionPullRequestDetail =
    GitHubSessionPullRequestDetail(
        pullRequest = GitHubPrFixtures.mergeReadyPullRequest,
        diffs = GitHubPrFixtures.mergeReadyDiffs,
        checksAndReview = GitHubPrFixtures.passingChecksAndReview,
    )

internal fun checksFailingDetail(): GitHubSessionPullRequestDetail =
    GitHubSessionPullRequestDetail(
        pullRequest = GitHubPrFixtures.mergeBlockedPullRequest,
        diffs = GitHubPrFixtures.mergeReadyDiffs,
        checksAndReview = GitHubPrFixtures.failingChecksAndReview,
    )
