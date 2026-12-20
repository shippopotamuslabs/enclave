package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.core.testing.GitHubPrFixtures
import com.browntowndev.enclave.domain.model.cac.GitHubMergeBlockReason
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestFileStatus
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestMergeability
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState
import kotlinx.serialization.SerializationException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class CacGitHubPrDtosTest {
    @Test
    fun listPayload_mapsDraftClosedAndMergedSummaries() {
        val pullRequests =
            parseSessionPullRequestList(
                listJson(
                    summaryJson(42, "open"),
                    summaryJson(43, "draft", draft = true),
                    summaryJson(44, "closed"),
                    summaryJson(45, "merged", merged = true),
                ),
                GitHubPrFixtures.SESSION_ID,
            )
        assertEquals(listOf(42, 43, 44, 45), pullRequests.map { it.ref.number })
        assertEquals(GitHubPullRequestMergeability.Unknown, pullRequests[0].mergeability)
        assertEquals(
            GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.DRAFT),
            pullRequests[1].mergeability,
        )
        assertEquals(GitHubPullRequestState.OPEN, pullRequests[1].state)
        assertEquals(GitHubPullRequestState.CLOSED, pullRequests[2].state)
        assertEquals(GitHubPullRequestState.MERGED, pullRequests[3].state)
    }

    @Test
    fun detailPayload_mapsMergeableFilesChecksAndReview() {
        val detail =
            parseSessionPullRequestDetail(
                detailJson(mergeable = true, mergeBlockReason = "null"),
                GitHubPrFixtures.SESSION_ID,
                42,
            )
        assertEquals(GitHubPullRequestMergeability.Mergeable, detail.pullRequest.mergeability)
        assertEquals("Slice 1", detail.pullRequest.body)
        assertEquals(GitHubPullRequestFileStatus.MODIFIED, detail.pullRequest.files.single().status)
        assertEquals("new line", detail.diffs.single().hunks.single().lines.single { it.text == "new line" }.text)
        assertEquals("unit-tests", detail.checksAndReview.checks.runs.single().name)
        assertEquals(1, detail.checksAndReview.review.conversationCount)
        assertFalse(detail.truncated)
    }

    @Test
    fun detailPayload_blocksDraftMergedAndClosedWithoutDaemonReason() {
        val draft =
            parseSessionPullRequestDetail(
                detailJson(mergeable = true, mergeBlockReason = "null", state = "draft", draft = true),
                GitHubPrFixtures.SESSION_ID,
                42,
            )
        assertEquals(
            GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.DRAFT),
            draft.pullRequest.mergeability,
        )
        val merged =
            parseSessionPullRequestDetail(
                detailJson(mergeable = true, mergeBlockReason = "null", state = "merged", merged = true),
                GitHubPrFixtures.SESSION_ID,
                42,
            )
        assertEquals(
            GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.ALREADY_MERGED),
            merged.pullRequest.mergeability,
        )
        val closed =
            parseSessionPullRequestDetail(
                detailJson(mergeable = true, mergeBlockReason = "null", state = "closed"),
                GitHubPrFixtures.SESSION_ID,
                42,
            )
        assertEquals(
            GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.CLOSED),
            closed.pullRequest.mergeability,
        )
    }

    @Test
    fun detailPayload_mapsChecksFailingBlockReason() {
        val detail =
            parseSessionPullRequestDetail(
                detailJson(number = 43, mergeable = false, mergeBlockReason = "\"checks_failing\""),
                GitHubPrFixtures.SESSION_ID,
                43,
            )
        assertEquals(
            GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.CHECKS_FAILING),
            detail.pullRequest.mergeability,
        )
    }

    @Test
    fun mergePayload_requiresConfirmedMerge() {
        val merged =
            parseSessionPullRequestMerge(
                mergeJson(),
                GitHubPrFixtures.SESSION_ID,
                42,
            )
        assertEquals(GitHubPullRequestState.MERGED, merged.pullRequest.state)
        assertThrows(SerializationException::class.java) {
            parseSessionPullRequestMerge(
                mergeJson().replace("\"merged\":true", "\"merged\":false"),
                GitHubPrFixtures.SESSION_ID,
                42,
            )
        }
    }

    @Test
    fun mismatchedSessionOrNumber_isRejected() {
        assertThrows(SerializationException::class.java) {
            parseSessionPullRequestList(listJson(summaryJson()), "other-session")
        }
        assertThrows(SerializationException::class.java) {
            parseSessionPullRequestDetail(
                detailJson(mergeable = true, mergeBlockReason = "null"),
                GitHubPrFixtures.SESSION_ID,
                99,
            )
        }
    }

    private fun listJson(vararg summaries: String): String =
        """
        {"session_id":"${GitHubPrFixtures.SESSION_ID}","repo":"${GitHubPrFixtures.REPO_SLUG}","head_branch":"${GitHubPrFixtures.HEAD_BRANCH}","pull_requests":[${summaries.joinToString(",")}]}
        """.trimIndent()

    private fun summaryJson(
        number: Int = 42,
        state: String = "open",
        draft: Boolean = false,
        merged: Boolean = false,
    ): String =
        """{"number":$number,"title":"Ready","state":"$state","draft":$draft,"merged":$merged,"html_url":"https://github.com/shippopotamuslabs/enclave/pull/$number","author":"octocat","base_ref":"main","head_ref":"${GitHubPrFixtures.HEAD_BRANCH}","head_sha":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"}"""

    private fun detailJson(
        number: Int = 42,
        mergeable: Boolean,
        mergeBlockReason: String,
        state: String = "open",
        merged: Boolean = false,
        draft: Boolean = false,
    ): String {
        val diff = "@@ -1,3 +1,3 @@\\n # Enclave\\n-old line\\n+new line\\n"
        return """
            {"number":$number,"title":"Ready","state":"$state","draft":$draft,"merged":$merged,"html_url":"https://github.com/shippopotamuslabs/enclave/pull/$number","author":"octocat","base_ref":"main","head_ref":"${GitHubPrFixtures.HEAD_BRANCH}","head_sha":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","session_id":"${GitHubPrFixtures.SESSION_ID}","repo":"${GitHubPrFixtures.REPO_SLUG}","body":"Slice 1","body_truncated":false,"body_max_bytes":65536,"base_sha":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","mergeable":$mergeable,"mergeable_state":"clean","merge_block_reason":$mergeBlockReason,"checks":{"overall":"passing","available":true,"truncated":false,"runs":[{"name":"unit-tests","status":"completed","conclusion":"success"}]},"review":{"decision":"approved","conversation_count":1,"unresolved_conversation_count":0,"reviews":[]},"truncated":false,"file_max_bytes":65536,"total_max_bytes":524288,"files":[{"path":"README.md","old_path":null,"status":"modified","additions":1,"deletions":1,"binary":false,"diff":"$diff","truncated":false}]}
            """.trimIndent()
    }

    private fun mergeJson(): String =
        """
        {"ok":true,"merged":true,"sha":"cccccccccccccccccccccccccccccccccccccccc","message":"Pull Request successfully merged","pull_request":${detailJson(mergeable = false, mergeBlockReason = "\"already_merged\"", state = "merged", merged = true)}}
        """.trimIndent()
}
