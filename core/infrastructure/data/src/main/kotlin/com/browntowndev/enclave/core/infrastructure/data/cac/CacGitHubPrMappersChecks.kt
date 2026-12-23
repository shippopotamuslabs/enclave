package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.domain.model.cac.GitHubCheckConclusion
import com.browntowndev.enclave.domain.model.cac.GitHubCheckRun
import com.browntowndev.enclave.domain.model.cac.GitHubCheckStatus
import com.browntowndev.enclave.domain.model.cac.GitHubChecksOverall
import com.browntowndev.enclave.domain.model.cac.GitHubChecksSummary
import com.browntowndev.enclave.domain.model.cac.GitHubReviewDecision
import com.browntowndev.enclave.domain.model.cac.GitHubReviewState

internal fun CacSessionPullRequestChecksDto.toDomain(): GitHubChecksSummary =
    GitHubChecksSummary(
        overall = overall.toChecksOverall(),
        runs = runs.map { it.toDomain() },
    )

internal fun CacSessionPullRequestCheckRunDto.toDomain(): GitHubCheckRun =
    GitHubCheckRun(
        name = name,
        status = status.toCheckStatus(),
        conclusion = conclusion.toConclusion(),
    )

internal fun CacSessionPullRequestReviewDto.toDomain(): GitHubReviewState =
    GitHubReviewState(
        decision = decision.toReviewDecision(),
        conversationCount = conversationCount,
        unresolvedConversationCount = unresolvedConversationCount ?: 0,
    )

internal fun String.toChecksOverall(): GitHubChecksOverall =
    when (this) {
        "pending" -> GitHubChecksOverall.PENDING
        "passing" -> GitHubChecksOverall.PASSING
        "failing" -> GitHubChecksOverall.FAILING
        else -> GitHubChecksOverall.NONE
    }

internal fun String.toCheckStatus(): GitHubCheckStatus =
    when (this) {
        "in_progress" -> GitHubCheckStatus.IN_PROGRESS
        "completed" -> GitHubCheckStatus.COMPLETED
        else -> GitHubCheckStatus.QUEUED
    }

internal fun String.toReviewDecision(): GitHubReviewDecision =
    when (this) {
        "approved" -> GitHubReviewDecision.APPROVED
        "changes_requested" -> GitHubReviewDecision.CHANGES_REQUESTED
        "review_required" -> GitHubReviewDecision.REVIEW_REQUIRED
        "commented" -> GitHubReviewDecision.COMMENTED
        else -> GitHubReviewDecision.NONE
    }

internal fun String?.toConclusion(): GitHubCheckConclusion? =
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
