package com.browntowndev.enclave.feature.chat

import androidx.compose.runtime.Immutable

/** Uniform selection mode inside the Remote session environment drill-down (ENC-1494). */
enum class CacChooserModeUi {
    FRESH,
    BRANCH,
    RESUME,
}

/** One live Git branch row in the Remote session drill-down (ENC-1494). */
@Immutable
data class CacBranchRowUi(
    val name: String,
    val shortSha: String,
    val isDefault: Boolean = false,
    val isProtected: Boolean = false,
)

/** One session checkpoint row inside the Resume tab (ENC-1494). */
@Immutable
data class CacCheckpointItemUi(
    val checkpointId: String,
    val branch: String,
    val title: String,
    val takenAtLabel: String,
    val takenAtEpochMs: Long,
    val dirtyAtCapture: Boolean,
    val daysUntilExpiry: Int,
    val isExpired: Boolean,
    val isUpstreamDeleted: Boolean,
)

/** Group of checkpoints sharing a branch name, ordered newest-first (ENC-1494). */
@Immutable
data class CacCheckpointBranchGroupUi(
    val branch: String,
    val checkpoints: List<CacCheckpointItemUi>,
    val isUpstreamDeleted: Boolean,
    val allExpired: Boolean,
)

@Immutable
sealed interface CacBranchesLoadStateUi {
    data object Idle : CacBranchesLoadStateUi

    data object Loading : CacBranchesLoadStateUi

    @Immutable
    data class Loaded(
        val defaultBranch: String?,
        val branches: List<CacBranchRowUi>,
    ) : CacBranchesLoadStateUi

    data object Failed : CacBranchesLoadStateUi
}

@Immutable
sealed interface CacCheckpointsLoadStateUi {
    data object Idle : CacCheckpointsLoadStateUi

    data object Loading : CacCheckpointsLoadStateUi

    @Immutable
    data class Loaded(
        val groups: List<CacCheckpointBranchGroupUi>,
        val hasAnyActive: Boolean,
        val hasAnyExpired: Boolean,
    ) : CacCheckpointsLoadStateUi {
        fun findCheckpoint(checkpointId: String?): CacCheckpointItemUi? {
            if (checkpointId.isNullOrBlank()) return null
            return groups.asSequence().flatMap { it.checkpoints.asSequence() }.firstOrNull { it.checkpointId == checkpointId }
        }

        fun hasActiveCheckpoint(checkpointId: String?): Boolean = findCheckpoint(checkpointId)?.isExpired == false
    }

    data object Failed : CacCheckpointsLoadStateUi
}

@Immutable
sealed interface CacRestoreStateUi {
    data object Idle : CacRestoreStateUi

    @Immutable
    data class Restoring(
        val checkpointId: String,
    ) : CacRestoreStateUi

    @Immutable
    data class Failed(
        val checkpointId: String,
        val errorCode: String,
        val detail: String,
    ) : CacRestoreStateUi
}

/** Bundled callbacks for the inline Remote session environment drill-down (ENC-1494). */
@Immutable
data class CacChooserDrillDownActions(
    val onEnvironmentDrillDown: (String) -> Unit = {},
    val onDrillDownBack: () -> Unit = {},
    val onModeSelected: (CacChooserModeUi) -> Unit = {},
    val onBranchSelected: (String) -> Unit = {},
    val onCheckpointSelected: (String) -> Unit = {},
    val onRetryBranchesLoad: () -> Unit = {},
    val onRetryCheckpointsLoad: () -> Unit = {},
    val onRetryRestore: () -> Unit = {},
)

/** Bundled parameters for the Remote session environment drill-down step (ENC-1494). */
internal data class ChooserDrillDownStepArgs(
    val chooser: CacSessionChooserUiState,
    val detail: CacChooserStepUi.EnvironmentDetail,
    val onSearchQueryChange: (String) -> Unit,
    val onStartClick: () -> Unit,
    val actions: CacChooserDrillDownActions,
)

/** Live branch search filter: blank passes through; otherwise name or SHA contains, ignoreCase. */
internal fun List<CacBranchRowUi>.filteredByBranchQuery(query: String): List<CacBranchRowUi> {
    if (query.isBlank()) return this
    val trimmed = query.trim()
    return filter { branch ->
        branch.name.contains(trimmed, ignoreCase = true) ||
            branch.shortSha.contains(trimmed, ignoreCase = true)
    }
}
