package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestReviewSnapshot
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail
import kotlinx.serialization.SerializationException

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

internal fun CacSessionPullRequestListDto.toDomain(expectedSessionId: String): List<GitHubPullRequest> {
    if (sessionId != expectedSessionId) throw SerializationException("session_id mismatch")
    return pullRequests.map { it.toListItem(repo) }
}

internal fun CacSessionPullRequestSummaryDto.toListItem(repo: String): GitHubPullRequest {
    val lifecycle = lifecycleState(state, merged)
    val draftFlag = isDraft(state, draft)
    return toSessionPullRequest(
        identity =
            SessionPullRequestIdentity(
                repo = repo,
                number = number,
                title = title,
                state = lifecycle,
                author = author,
            ),
        refs =
            SessionPullRequestRefs(
                baseRef = baseRef,
                headRef = headRef,
                mergeability = mergeability(lifecycle, isDraft(state, draft)),
            ),
        isDraft = draftFlag,
        additions = additions,
        deletions = deletions,
    )
}

internal fun CacSessionPullRequestDetailDto.toDomain(
    expectedSessionId: String,
    expectedNumber: Int,
): GitHubSessionPullRequestDetail {
    if (sessionId != expectedSessionId) throw SerializationException("session_id mismatch")
    if (number != expectedNumber) throw SerializationException("pull request number mismatch")
    val lifecycle = lifecycleState(state, merged)
    val (prFiles, diffs) = files.map { it.toPullRequestFile() to it.toPullRequestDiff() }.unzip()
    return GitHubSessionPullRequestDetail(
        pullRequest =
            toSessionPullRequest(
                identity =
                    SessionPullRequestIdentity(
                        repo = repo,
                        number = number,
                        title = title,
                        state = lifecycle,
                        author = author,
                    ),
                refs =
                    SessionPullRequestRefs(
                        baseRef = baseRef,
                        headRef = headRef,
                        body = body,
                        mergeability =
                            mergeability(
                                lifecycle = lifecycle,
                                draft = isDraft(state, draft),
                                mergeable = mergeable,
                                mergeBlockReason = mergeBlockReason,
                            ),
                        files = prFiles,
                    ),
                isDraft = isDraft(state, draft),
                additions = prFiles.sumOf { it.additions },
                deletions = prFiles.sumOf { it.deletions },
            ),
        diffs = diffs,
        checksAndReview =
            GitHubPullRequestReviewSnapshot(
                checks = checks.toDomain(),
                review = review.toDomain(),
            ),
        truncated = truncated,
        bodyTruncated = bodyTruncated,
    )
}
