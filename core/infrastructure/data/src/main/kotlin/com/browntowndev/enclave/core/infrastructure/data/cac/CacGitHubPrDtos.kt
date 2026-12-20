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
    val author: String = "",
    @SerialName("base_ref") val baseRef: String,
    @SerialName("head_ref") val headRef: String,
) {
    fun toListItem(repo: String): GitHubPullRequest {
        val lifecycle = lifecycleState(state, merged)
        return toSessionPullRequest(
            repo = repo,
            number = number,
            title = title,
            state = lifecycle,
            author = author,
            baseRef = baseRef,
            headRef = headRef,
            mergeability = listMergeability(lifecycle, isDraft(state, draft)),
        )
    }
}

@Serializable
internal data class CacSessionPullRequestDetailDto(
    val number: Int,
    val title: String,
    val state: String,
    val draft: Boolean = false,
    val merged: Boolean = false,
    val author: String = "",
    @SerialName("base_ref") val baseRef: String,
    @SerialName("head_ref") val headRef: String,
    @SerialName("session_id") val sessionId: String,
    val repo: String,
    val body: String = "",
    @SerialName("body_truncated") val bodyTruncated: Boolean = false,
    val mergeable: Boolean? = null,
    @SerialName("merge_block_reason") val mergeBlockReason: String? = null,
    val checks: CacSessionPullRequestChecksDto,
    val review: CacSessionPullRequestReviewDto,
    val truncated: Boolean = false,
    val files: List<CacDiffFileDto> = emptyList(),
) {
    fun toDomain(
        expectedSessionId: String,
        expectedNumber: Int,
    ): GitHubSessionPullRequestDetail {
        if (sessionId != expectedSessionId) throw SerializationException("session_id mismatch")
        if (number != expectedNumber) throw SerializationException("pull request number mismatch")
        val lifecycle = lifecycleState(state, merged)
        val mappedFiles = files.map { it.toPullRequestFile() to it.toPullRequestDiff() }
        return GitHubSessionPullRequestDetail(
            pullRequest =
                toSessionPullRequest(
                    repo = repo,
                    number = number,
                    title = title,
                    state = lifecycle,
                    author = author,
                    baseRef = baseRef,
                    headRef = headRef,
                    body = body,
                    mergeability =
                        detailMergeability(
                            lifecycle = lifecycle,
                            draft = isDraft(state, draft),
                            mergeable = mergeable,
                            mergeBlockReason = mergeBlockReason,
                        ),
                    files = mappedFiles.map { it.first },
                ),
            diffs = mappedFiles.map { it.second },
            checksAndReview =
                GitHubPullRequestReviewSnapshot(
                    checks = checks.toDomain(),
                    review = review.toDomain(),
                ),
            truncated = truncated,
            bodyTruncated = bodyTruncated,
        )
    }
}

@Serializable
internal data class CacSessionPullRequestChecksDto(
    val overall: String,
    val runs: List<CacSessionPullRequestCheckRunDto> = emptyList(),
) {
    fun toDomain(): GitHubChecksSummary =
        GitHubChecksSummary(
            overall = overall.toChecksOverall(),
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
            status = status.toCheckStatus(),
            conclusion = conclusion.toConclusion(),
        )
}

@Serializable
internal data class CacSessionPullRequestReviewDto(
    val decision: String,
    @SerialName("conversation_count") val conversationCount: Int = 0,
    @SerialName("unresolved_conversation_count") val unresolvedConversationCount: Int? = null,
) {
    fun toDomain(): GitHubReviewState =
        GitHubReviewState(
            decision = decision.toReviewDecision(),
            conversationCount = conversationCount,
            unresolvedConversationCount = unresolvedConversationCount ?: 0,
        )
}

@Serializable
internal data class CacSessionPullRequestMergeDto(
    val ok: Boolean = false,
    val merged: Boolean = false,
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

internal fun CacDiffFileDto.toPullRequestFile(): GitHubPullRequestFile =
    GitHubPullRequestFile(
        path = path,
        status = status.toFileStatus(),
        additions = additions,
        deletions = deletions,
        previousPath = oldPath,
    )

internal fun CacDiffFileDto.toPullRequestDiff(): GitHubFileDiff =
    GitHubFileDiff(
        path = path,
        hunks = parseUnifiedDiff(diff),
        truncated = truncated,
    )

private fun listMergeability(
    lifecycle: GitHubPullRequestState,
    draft: Boolean,
): GitHubPullRequestMergeability =
    when (lifecycle) {
        GitHubPullRequestState.MERGED ->
            GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.ALREADY_MERGED)
        GitHubPullRequestState.CLOSED -> GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.CLOSED)
        GitHubPullRequestState.OPEN ->
            if (draft) {
                GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.DRAFT)
            } else {
                GitHubPullRequestMergeability.Unknown
            }
    }

private fun detailMergeability(
    lifecycle: GitHubPullRequestState,
    draft: Boolean,
    mergeable: Boolean?,
    mergeBlockReason: String?,
): GitHubPullRequestMergeability {
    val reason = mergeBlockReason.toBlockReason()
    return when {
        reason != null -> GitHubPullRequestMergeability.Blocked(reason)
        lifecycle == GitHubPullRequestState.MERGED ->
            GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.ALREADY_MERGED)
        lifecycle == GitHubPullRequestState.CLOSED ->
            GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.CLOSED)
        draft -> GitHubPullRequestMergeability.Blocked(GitHubMergeBlockReason.DRAFT)
        mergeable == true && lifecycle == GitHubPullRequestState.OPEN -> GitHubPullRequestMergeability.Mergeable
        else -> GitHubPullRequestMergeability.Unknown
    }
}

private fun lifecycleState(
    state: String,
    merged: Boolean,
): GitHubPullRequestState =
    when {
        merged || state == "merged" -> GitHubPullRequestState.MERGED
        state == "closed" -> GitHubPullRequestState.CLOSED
        else -> GitHubPullRequestState.OPEN
    }

private fun isDraft(
    state: String,
    draft: Boolean,
): Boolean = draft || state == "draft"

private fun toSessionPullRequest(
    repo: String,
    number: Int,
    title: String,
    state: GitHubPullRequestState,
    author: String,
    baseRef: String,
    headRef: String,
    mergeability: GitHubPullRequestMergeability,
    body: String = "",
    files: List<GitHubPullRequestFile> = emptyList(),
): GitHubPullRequest =
    GitHubPullRequest(
        ref = GitHubPullRequestRef(repo, number),
        title = title,
        body = body,
        state = state,
        authorLogin = author,
        baseBranch = baseRef,
        headBranch = headRef,
        mergeability = mergeability,
        files = files,
    )

private fun String.toChecksOverall(): GitHubChecksOverall =
    when (this) {
        "pending" -> GitHubChecksOverall.PENDING
        "passing" -> GitHubChecksOverall.PASSING
        "failing" -> GitHubChecksOverall.FAILING
        else -> GitHubChecksOverall.NONE
    }

private fun String.toCheckStatus(): GitHubCheckStatus =
    when (this) {
        "in_progress" -> GitHubCheckStatus.IN_PROGRESS
        "completed" -> GitHubCheckStatus.COMPLETED
        else -> GitHubCheckStatus.QUEUED
    }

private fun String.toReviewDecision(): GitHubReviewDecision =
    when (this) {
        "approved" -> GitHubReviewDecision.APPROVED
        "changes_requested" -> GitHubReviewDecision.CHANGES_REQUESTED
        "review_required" -> GitHubReviewDecision.REVIEW_REQUIRED
        "commented" -> GitHubReviewDecision.COMMENTED
        else -> GitHubReviewDecision.NONE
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
