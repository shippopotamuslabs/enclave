package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.domain.model.cac.GitHubCheckConclusion
import com.browntowndev.enclave.domain.model.cac.GitHubCheckRun
import com.browntowndev.enclave.domain.model.cac.GitHubCheckStatus
import com.browntowndev.enclave.domain.model.cac.GitHubChecksOverall
import com.browntowndev.enclave.domain.model.cac.GitHubChecksSummary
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
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

@Serializable
internal data class CacSessionPullRequestListDto(
    @SerialName("session_id") val sessionId: String,
    val repo: String,
    @SerialName("head_branch") val headBranch: String,
    @SerialName("pull_requests") val pullRequests: List<CacSessionPullRequestSummaryDto>,
) {
    fun toDomain(expectedSessionId: String): List<GitHubPullRequest> {
        if (sessionId != expectedSessionId) throw SerializationException("session_id mismatch")
        return pullRequests.map { it.toListItem(repo) }
    }
}

@Serializable
internal data class CacSessionPullRequestSummaryDto(
    val number: Int,
    val title: String,
    val state: String,
    val draft: Boolean = false,
    val merged: Boolean = false,
    @SerialName("html_url") val htmlUrl: String = "",
    val author: String = "",
    @SerialName("base_ref") val baseRef: String,
    @SerialName("head_ref") val headRef: String,
    @SerialName("head_sha") val headSha: String = "",
) {
    fun toListItem(repo: String): GitHubPullRequest =
        GitHubPullRequest(
            ref = GitHubPullRequestRef(repo, number),
            title = title,
            body = "",
            state = lifecycleState(),
            authorLogin = author,
            baseBranch = baseRef,
            headBranch = headRef,
            mergeability = listMergeability(),
        )

    fun lifecycleState(): GitHubPullRequestState =
        when {
            merged || state == "merged" -> GitHubPullRequestState.MERGED
            state == "closed" -> GitHubPullRequestState.CLOSED
            else -> GitHubPullRequestState.OPEN
        }

    private fun listMergeability(): GitHubPullRequestMergeability =
        when (lifecycleState()) {
            GitHubPullRequestState.MERGED ->
                GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.ALREADY_MERGED)
            GitHubPullRequestState.CLOSED -> GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.CLOSED)
            GitHubPullRequestState.OPEN ->
                if (draft || state == "draft") {
                    GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.DRAFT)
                } else {
                    GitHubPullRequestMergeability.Unknown
                }
        }
}

@Serializable
internal data class CacSessionPullRequestDetailDto(
    val number: Int,
    val title: String,
    val state: String,
    val draft: Boolean = false,
    val merged: Boolean = false,
    @SerialName("html_url") val htmlUrl: String = "",
    val author: String = "",
    @SerialName("base_ref") val baseRef: String,
    @SerialName("head_ref") val headRef: String,
    @SerialName("head_sha") val headSha: String = "",
    @SerialName("session_id") val sessionId: String,
    val repo: String,
    val body: String = "",
    @SerialName("body_truncated") val bodyTruncated: Boolean = false,
    @SerialName("body_max_bytes") val bodyMaxBytes: Int = 0,
    @SerialName("base_sha") val baseSha: String = "",
    val mergeable: Boolean? = null,
    @SerialName("mergeable_state") val mergeableState: String = "unknown",
    @SerialName("merge_block_reason") val mergeBlockReason: String? = null,
    val checks: CacSessionPullRequestChecksDto,
    val review: CacSessionPullRequestReviewDto,
    val truncated: Boolean = false,
    @SerialName("file_max_bytes") val fileMaxBytes: Int = 0,
    @SerialName("total_max_bytes") val totalMaxBytes: Int = 0,
    val files: List<CacSessionPullRequestFileDto> = emptyList(),
) {
    fun toDomain(
        expectedSessionId: String,
        expectedNumber: Int,
    ): GitHubSessionPullRequestDetail {
        if (sessionId != expectedSessionId) throw SerializationException("session_id mismatch")
        if (number != expectedNumber) throw SerializationException("pull request number mismatch")
        val summary =
            CacSessionPullRequestSummaryDto(
                number = number,
                title = title,
                state = state,
                draft = draft,
                merged = merged,
                htmlUrl = htmlUrl,
                author = author,
                baseRef = baseRef,
                headRef = headRef,
                headSha = headSha,
            )
        val pullRequest =
            summary.toListItem(repo).copy(
                body = body,
                mergeability = detailMergeability(summary.lifecycleState(), draft, state),
                files = files.map { it.toFile() },
            )
        return GitHubSessionPullRequestDetail(
            pullRequest = pullRequest,
            diffs = files.map { it.toDiff() },
            checksAndReview =
                GitHubPullRequestReviewSnapshot(
                    checks = checks.toDomain(),
                    review = review.toDomain(),
                ),
            truncated = truncated,
            bodyTruncated = bodyTruncated,
        )
    }

    private fun detailMergeability(
        lifecycle: GitHubPullRequestState,
        draft: Boolean,
        rawState: String,
    ): GitHubPullRequestMergeability {
        val reason = mergeBlockReason.toBlockReason()
        return when {
            reason != null -> GitHubPullRequestMergeability.Blocked(reason)
            lifecycle == GitHubPullRequestState.MERGED ->
                GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.ALREADY_MERGED)
            lifecycle == GitHubPullRequestState.CLOSED ->
                GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.CLOSED)
            draft || rawState == "draft" -> GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.DRAFT)
            mergeable == true && lifecycle == GitHubPullRequestState.OPEN -> GitHubPullRequestMergeability.Mergeable
            else -> GitHubPullRequestMergeability.Unknown
        }
    }
}

@Serializable
internal data class CacSessionPullRequestChecksDto(
    val overall: String,
    val available: Boolean = true,
    val truncated: Boolean = false,
    val runs: List<CacSessionPullRequestCheckRunDto> = emptyList(),
) {
    fun toDomain(): GitHubChecksSummary =
        GitHubChecksSummary(
            overall =
                when (overall) {
                    "pending" -> GitHubChecksOverall.PENDING
                    "passing" -> GitHubChecksOverall.PASSING
                    "failing" -> GitHubChecksOverall.FAILING
                    else -> GitHubChecksOverall.NONE
                },
            runs = runs.map { it.toDomain() },
        )
}

@Serializable
internal data class CacSessionPullRequestCheckRunDto(
    val name: String,
    val status: String,
    val conclusion: String? = null,
) {
    fun toDomain(): GitHubCheckRun =
        GitHubCheckRun(
            name = name,
            status =
                when (status) {
                    "in_progress" -> GitHubCheckStatus.IN_PROGRESS
                    "completed" -> GitHubCheckStatus.COMPLETED
                    else -> GitHubCheckStatus.QUEUED
                },
            conclusion = conclusion.toConclusion(),
        )
}

@Serializable
internal data class CacSessionPullRequestReviewDto(
    val decision: String,
    @SerialName("conversation_count") val conversationCount: Int = 0,
    @SerialName("unresolved_conversation_count") val unresolvedConversationCount: Int? = null,
    val reviews: List<CacSessionPullRequestReviewItemDto> = emptyList(),
) {
    fun toDomain(): GitHubReviewState =
        GitHubReviewState(
            decision =
                when (decision) {
                    "approved" -> GitHubReviewDecision.APPROVED
                    "changes_requested" -> GitHubReviewDecision.CHANGES_REQUESTED
                    "review_required" -> GitHubReviewDecision.REVIEW_REQUIRED
                    "commented" -> GitHubReviewDecision.COMMENTED
                    else -> GitHubReviewDecision.NONE
                },
            conversationCount = conversationCount,
            unresolvedConversationCount = unresolvedConversationCount ?: 0,
        )
}

@Serializable
internal data class CacSessionPullRequestReviewItemDto(
    val id: Int? = null,
    val author: String = "",
    val state: String = "",
    val body: String = "",
)

@Serializable
internal data class CacSessionPullRequestFileDto(
    val path: String,
    @SerialName("old_path") val oldPath: String? = null,
    val status: String,
    val additions: Int = 0,
    val deletions: Int = 0,
    val binary: Boolean = false,
    val diff: String = "",
    val truncated: Boolean = false,
) {
    fun toFile(): GitHubPullRequestFile =
        GitHubPullRequestFile(
            path = path,
            status = status.toFileStatus(),
            additions = additions,
            deletions = deletions,
            previousPath = oldPath,
        )

    fun toDiff(): GitHubFileDiff =
        GitHubFileDiff(
            path = path,
            hunks = parseUnifiedDiff(diff),
            truncated = truncated,
        )
}

@Serializable
internal data class CacSessionPullRequestMergeDto(
    val ok: Boolean = false,
    val merged: Boolean = false,
    val sha: String? = null,
    val message: String = "",
    @SerialName("pull_request") val pullRequest: CacSessionPullRequestDetailDto,
)

internal fun parseSessionPullRequestList(
    body: String,
    expectedSessionId: String,
): List<GitHubPullRequest> = cacMcpJson.decodeFromString<CacSessionPullRequestListDto>(body).toDomain(expectedSessionId)

internal fun parseSessionPullRequestDetail(
    body: String,
    expectedSessionId: String,
    expectedNumber: Int,
): GitHubSessionPullRequestDetail =
    cacMcpJson.decodeFromString<CacSessionPullRequestDetailDto>(body).toDomain(expectedSessionId, expectedNumber)

internal fun parseSessionPullRequestMerge(
    body: String,
    expectedSessionId: String,
    expectedNumber: Int,
): GitHubSessionPullRequestDetail {
    val parsed = cacMcpJson.decodeFromString<CacSessionPullRequestMergeDto>(body)
    if (!parsed.ok || !parsed.merged) throw SerializationException("merge was not confirmed")
    return parsed.pullRequest.toDomain(expectedSessionId, expectedNumber)
}

private fun String.toFileStatus(): GitHubPullRequestFileStatus =
    when (this) {
        "added" -> GitHubPullRequestFileStatus.ADDED
        "removed" -> GitHubPullRequestFileStatus.REMOVED
        "modified" -> GitHubPullRequestFileStatus.MODIFIED
        "renamed" -> GitHubPullRequestFileStatus.RENAMED
        "copied" -> GitHubPullRequestFileStatus.COPIED
        "changed" -> GitHubPullRequestFileStatus.CHANGED
        "unchanged" -> GitHubPullRequestFileStatus.UNCHANGED
        else -> throw SerializationException("unknown file status")
    }

private fun String?.toBlockReason(): GitHubMergeBlockReason? =
    when (this) {
        null -> null
        "draft" -> GitHubMergeBlockReason.DRAFT
        "conflicts" -> GitHubMergeBlockReason.CONFLICTS
        "checks_failing" -> GitHubMergeBlockReason.CHECKS_FAILING
        "review_required" -> GitHubMergeBlockReason.REVIEW_REQUIRED
        "changes_requested" -> GitHubMergeBlockReason.CHANGES_REQUESTED
        "behind" -> GitHubMergeBlockReason.BEHIND
        "unstable" -> GitHubMergeBlockReason.UNSTABLE
        "closed" -> GitHubMergeBlockReason.CLOSED
        "already_merged" -> GitHubMergeBlockReason.ALREADY_MERGED
        "unknown" -> GitHubMergeBlockReason.UNKNOWN
        else -> GitHubMergeBlockReason.UNKNOWN
    }

private fun String?.toConclusion(): GitHubCheckConclusion? =
    when (this) {
        null, "" -> null
        "success" -> GitHubCheckConclusion.SUCCESS
        "failure" -> GitHubCheckConclusion.FAILURE
        "neutral" -> GitHubCheckConclusion.NEUTRAL
        "cancelled" -> GitHubCheckConclusion.CANCELLED
        "skipped" -> GitHubCheckConclusion.SKIPPED
        "timed_out" -> GitHubCheckConclusion.TIMED_OUT
        "action_required" -> GitHubCheckConclusion.ACTION_REQUIRED
        "startup_failure" -> GitHubCheckConclusion.STARTUP_FAILURE
        "stale" -> GitHubCheckConclusion.STALE
        else -> null
    }
