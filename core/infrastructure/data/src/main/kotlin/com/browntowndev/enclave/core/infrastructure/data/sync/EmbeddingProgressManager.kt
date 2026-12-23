package com.browntowndev.enclave.core.infrastructure.data.sync

import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.browntowndev.enclave.application.port.repository.EmbeddingProgressPort
import com.browntowndev.enclave.domain.model.sync.SyncIndexingPhase
import com.browntowndev.enclave.domain.model.sync.SyncIndexingStatus
import com.browntowndev.enclave.application.qualifier.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
open class EmbeddingProgressManager
    @Inject
    constructor(
        private val workManager: WorkManager,
        @ApplicationScope private val externalScope: CoroutineScope,
    ) : EmbeddingProgressPort {
        private val _syncIndexingStatus = MutableStateFlow<SyncIndexingStatus>(SyncIndexingStatus.Idle)
        override val syncIndexingStatus: StateFlow<SyncIndexingStatus> = _syncIndexingStatus.asStateFlow()

        init {
            externalScope.launch {
                combine(
                    workManager.getWorkInfosForUniqueWorkFlow(CloudSyncTrigger.WORK_INITIAL_SYNC),
                    workManager.getWorkInfosForUniqueWorkFlow(CloudSyncTrigger.WORK_EMBEDDING_REGEN),
                ) { initialInfos, regenInfos ->
                    computeSyncIndexingStatus(initialInfos, regenInfos)
                }.collect { status ->
                    _syncIndexingStatus.value = status
                }
            }
        }
    }

@Suppress("ReturnCount")
internal fun computeSyncIndexingStatus(
    initialInfos: List<WorkInfo>,
    regenInfos: List<WorkInfo>,
): SyncIndexingStatus {
    val runningInitial = initialInfos.firstOrNull { it.state == WorkInfo.State.RUNNING }
    if (runningInitial != null) {
        return runningInitialStatus(runningInitial)
    }

    val runningRegen = regenInfos.firstOrNull { it.state == WorkInfo.State.RUNNING }
    if (runningRegen != null) {
        return runningRegenStatus(runningRegen)
    }

    val failedInitial = initialInfos.firstOrNull { it.state == WorkInfo.State.FAILED }
    if (failedInitial != null) {
        val reason =
            failedInitial.outputData
                .getString(InitialSyncWorker.KEY_PROGRESS_STATUS)
                ?.takeIf { it.isNotBlank() }
        return SyncIndexingStatus.Failed(
            phase = SyncIndexingPhase.CLOUD_SYNC,
            reason = reason,
        )
    }

    val failedRegen = regenInfos.firstOrNull { it.state == WorkInfo.State.FAILED }
    if (failedRegen != null) {
        val reason =
            failedRegen.outputData
                .getString(EmbeddingRegenerationWorker.KEY_ERROR)
                ?.takeIf { it.isNotBlank() }
        return SyncIndexingStatus.Failed(
            phase = SyncIndexingPhase.EMBEDDING_INDEXING,
            reason = reason,
        )
    }

    return SyncIndexingStatus.Idle
}

private fun runningInitialStatus(runningInitial: WorkInfo): SyncIndexingStatus.Running {
    val applied =
        runningInitial.progress
            .getLong(InitialSyncWorker.KEY_APPLIED_COUNT, 0L)
            .coerceAtLeast(0L)
            .toInt()
    val total =
        runningInitial.progress
            .getLong(InitialSyncWorker.KEY_TOTAL_ESTIMATE, -1L)
            .takeIf { it > 0L }
            ?.toInt()
    val fraction =
        runningInitial.progress
            .getFloat(InitialSyncWorker.KEY_PROGRESS_FRACTION, -1f)
            .takeIf { it >= 0f }
            ?.coerceIn(0f, 1f)
    return SyncIndexingStatus.Running(
        phase = SyncIndexingPhase.CLOUD_SYNC,
        appliedCount = applied,
        totalCount = total,
        progressFraction = fraction,
    )
}

private fun runningRegenStatus(runningRegen: WorkInfo): SyncIndexingStatus.Running {
    val current =
        runningRegen.progress
            .getInt(EmbeddingRegenerationWorker.KEY_CURRENT, 0)
            .coerceAtLeast(0)
    val total =
        runningRegen.progress
            .getInt(EmbeddingRegenerationWorker.KEY_TOTAL, -1)
            .takeIf { it > 0 }
    val fraction =
        runningRegen.progress
            .getFloat(EmbeddingRegenerationWorker.KEY_FRACTION, -1f)
            .takeIf { it >= 0f }
            ?.coerceIn(0f, 1f)
    return SyncIndexingStatus.Running(
        phase = SyncIndexingPhase.EMBEDDING_INDEXING,
        appliedCount = current,
        totalCount = total,
        progressFraction = if (total != null) fraction else null,
    )
}
