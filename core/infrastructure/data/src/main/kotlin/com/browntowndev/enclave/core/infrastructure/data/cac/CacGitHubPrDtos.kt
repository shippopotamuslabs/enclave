package com.browntowndev.enclave.core.infrastructure.data.cac

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal data class CacSessionPullRequestListDto(
    @SerialName("session_id") val sessionId: String,
    val repo: String,
    @SerialName("head_branch") val headBranch: String,
    @SerialName("pull_requests") val pullRequests: List<CacSessionPullRequestSummaryDto>,
)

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
    @SerialName("additions") val additions: Int = 0,
    @SerialName("deletions") val deletions: Int = 0,
)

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
)

@Serializable
internal data class CacSessionPullRequestChecksDto(
    val overall: String,
    val runs: List<CacSessionPullRequestCheckRunDto> = emptyList(),
)

@Serializable
internal data class CacSessionPullRequestCheckRunDto(
    val name: String,
    val status: String,
    val conclusion: String? = null,
)

@Serializable
internal data class CacSessionPullRequestReviewDto(
    val decision: String,
    @SerialName("conversation_count") val conversationCount: Int = 0,
    @SerialName("unresolved_conversation_count") val unresolvedConversationCount: Int? = null,
)

@Serializable
internal data class CacSessionPullRequestMergeDto(
    val ok: Boolean = false,
    val merged: Boolean = false,
    @SerialName("pull_request") val pullRequest: CacSessionPullRequestDetailDto,
)
