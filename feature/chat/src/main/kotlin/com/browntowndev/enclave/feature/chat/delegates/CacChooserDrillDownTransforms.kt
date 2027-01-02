package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.domain.model.cac.CacEnvironmentBranchList
import com.browntowndev.enclave.domain.model.cac.CacSessionCheckpoint
import com.browntowndev.enclave.feature.chat.CacBranchRowUi
import com.browntowndev.enclave.feature.chat.CacBranchesLoadStateUi
import com.browntowndev.enclave.feature.chat.CacCheckpointBranchGroupUi
import com.browntowndev.enclave.feature.chat.CacCheckpointItemUi
import com.browntowndev.enclave.feature.chat.CacCheckpointsLoadStateUi
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil

private const val MILLIS_PER_DAY = 86_400_000.0
private const val SHORT_SHA_LENGTH = 7
private const val DETACHED_BRANCH_LABEL = "(detached)"
private const val CHECKPOINT_DATE_PATTERN = "MMM d, yyyy · h:mm a"

internal fun CacEnvironmentBranchList.toBranchesLoadState(): CacBranchesLoadStateUi.Loaded {
    val rows =
        branches.map { branch ->
            CacBranchRowUi(
                name = branch.name,
                shortSha = branch.sha.take(SHORT_SHA_LENGTH),
                isDefault = defaultBranch != null && branch.name == defaultBranch,
                isProtected = branch.isProtected,
            )
        }
    return CacBranchesLoadStateUi.Loaded(
        defaultBranch = defaultBranch,
        branches = rows,
    )
}

internal fun mapCheckpointsToLoadState(
    checkpoints: List<CacSessionCheckpoint>,
    liveBranchNames: Set<String>?,
    nowEpochMs: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
): CacCheckpointsLoadStateUi.Loaded {
    val formatter = DateTimeFormatter.ofPattern(CHECKPOINT_DATE_PATTERN, Locale.US).withZone(zoneId)
    val items =
        checkpoints.map { checkpoint ->
            val takenEpochMs = parseEpochMsOrNull(checkpoint.takenAt) ?: 0L
            val expiresEpochMs = parseEpochMsOrNull(checkpoint.expiresAt) ?: 0L
            val isExpired = expiresEpochMs <= nowEpochMs
            val daysUntilExpiry =
                if (isExpired) {
                    0
                } else {
                    ceil((expiresEpochMs - nowEpochMs) / MILLIS_PER_DAY).toInt().coerceAtLeast(1)
                }
            val branchName = checkpoint.branch?.takeIf { it.isNotBlank() } ?: DETACHED_BRANCH_LABEL
            val isUpstreamDeleted =
                liveBranchNames != null &&
                    !checkpoint.branch.isNullOrBlank() &&
                    checkpoint.branch !in liveBranchNames
            val takenAtLabel =
                if (takenEpochMs > 0L) formatter.format(Instant.ofEpochMilli(takenEpochMs)) else checkpoint.takenAt
            CacCheckpointItemUi(
                checkpointId = checkpoint.checkpointId,
                branch = branchName,
                title = checkpoint.title?.takeIf { it.isNotBlank() } ?: checkpoint.checkpointId,
                takenAtLabel = takenAtLabel,
                takenAtEpochMs = takenEpochMs,
                dirtyAtCapture = checkpoint.dirtyAtCapture,
                daysUntilExpiry = daysUntilExpiry,
                isExpired = isExpired,
                isUpstreamDeleted = isUpstreamDeleted,
            )
        }
    return groupCheckpointItems(items)
}

internal fun reconcileUpstreamDeleted(
    state: CacCheckpointsLoadStateUi.Loaded,
    liveBranchNames: Set<String>,
): CacCheckpointsLoadStateUi.Loaded {
    val updatedItems =
        state.groups.flatMap { group ->
            group.checkpoints.map { item ->
                val deleted = item.branch != DETACHED_BRANCH_LABEL && item.branch !in liveBranchNames
                item.copy(isUpstreamDeleted = deleted)
            }
        }
    return groupCheckpointItems(updatedItems)
}

private fun groupCheckpointItems(items: List<CacCheckpointItemUi>): CacCheckpointsLoadStateUi.Loaded {
    val groups =
        items
            .groupBy { it.branch }
            .map { (branch, groupItems) ->
                val sorted = groupItems.sortedByDescending { it.takenAtEpochMs }
                CacCheckpointBranchGroupUi(
                    branch = branch,
                    checkpoints = sorted,
                    isUpstreamDeleted = sorted.any { it.isUpstreamDeleted },
                    allExpired = sorted.all { it.isExpired },
                )
            }.sortedByDescending { group -> group.checkpoints.firstOrNull()?.takenAtEpochMs ?: 0L }
    return CacCheckpointsLoadStateUi.Loaded(
        groups = groups,
        hasAnyActive = items.any { !it.isExpired },
        hasAnyExpired = items.any { it.isExpired },
    )
}

private fun parseEpochMsOrNull(iso: String): Long? =
    runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()
