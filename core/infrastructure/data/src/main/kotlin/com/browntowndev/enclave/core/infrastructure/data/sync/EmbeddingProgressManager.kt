package com.browntowndev.enclave.core.infrastructure.data.sync

import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.browntowndev.enclave.application.port.repository.EmbeddingProgressPort
import com.browntowndev.enclave.application.qualifier.ApplicationScope
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.sync.SyncIndexingPhase
import com.browntowndev.enclave.domain.model.sync.SyncIndexingStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
open class EmbeddingProgressManager
    @Inject
    constructor(
        private val workManager: WorkManager,
        @ApplicationScope private val externalScope: CoroutineScope,
        private val loggingPort: LoggingPort,
    ) : EmbeddingProgressPort {
        private val _syncIndexingStatus = MutableStateFlow<SyncIndexingStatus>(SyncIndexingStatus.Idle)
        override val syncIndexingStatus: StateFlow<SyncIndexingStatus> = _syncIndexingStatus.asStateFlow()
        private val failureLogTracker = SyncFailureLogTracker(loggingPort)

        init {
            externalScope.launch {
                combine(
                    workManager.getWorkInfosForUniqueWorkFlow(CloudSyncTrigger.WORK_INITIAL_SYNC),
                    workManager.getWorkInfosForUniqueWorkFlow(CloudSyncTrigger.WORK_EMBEDDING_REGEN),
                ) { initialInfos, regenInfos ->
                    computeSyncIndexingSnapshot(initialInfos, regenInfos)
                }.collect { snapshot ->
                    failureLogTracker.onSnapshot(snapshot)
                    _syncIndexingStatus.value = snapshot.status
                }
            }
        }
    }

internal class SyncFailureLogTracker(
    private val loggingPort: LoggingPort,
) {
    private val lastLoggedByPhase = mutableMapOf<SyncIndexingPhase, FailedWorkKey>()

    fun onSnapshot(snapshot: SyncIndexingSnapshot) {
        if (snapshot !is SyncIndexingSnapshot.Failed) return
        val status = snapshot.status
        val key =
            FailedWorkKey(
                phase = status.phase,
                workId = snapshot.workId,
                reason = status.reason,
            )
        // WorkInfo.State.FAILED is terminal (any real retry gets a new UUID),
        // so never clear entries when another worker's RUNNING or higher-precedence
        // FAILED state temporarily shadows this phase.
        if (lastLoggedByPhase[status.phase] == key) return
        lastLoggedByPhase[status.phase] = key
        // SettingsUiStateAssemblerPart4 deliberately hides raw exception text
        // behind generic copy (ENC-1088), so log the persisted WorkInfo reason
        // as an operational observation when first seen across restarts (ENC-1040).
        loggingPort.warning(
            TAG,
            "Observed failed ${status.phase} work id=${snapshot.workId} " +
                "attempts=${snapshot.attempts} reason=${status.reason ?: "<none>"}",
        )
    }

    private data class FailedWorkKey(
        val phase: SyncIndexingPhase,
        val workId: UUID,
        val reason: String?,
    )

    companion object {
        private const val TAG = "EmbeddingProgressManager"
    }
}

internal sealed interface SyncIndexingSnapshot {
    val status: SyncIndexingStatus

    data class Failed(
        override val status: SyncIndexingStatus.Failed,
        val workId: UUID,
        val attempts: Int,
    ) : SyncIndexingSnapshot

    data class Other(
        override val status: SyncIndexingStatus,
    ) : SyncIndexingSnapshot
}

@Suppress("ReturnCount")
internal fun computeSyncIndexingSnapshot(
    initialInfos: List<WorkInfo>,
    regenInfos: List<WorkInfo>,
): SyncIndexingSnapshot {
    val runningInitial = initialInfos.firstOrNull { it.state == WorkInfo.State.RUNNING }
    if (runningInitial != null) {
        return SyncIndexingSnapshot.Other(runningInitialStatus(runningInitial))
    }

    val runningRegen = regenInfos.firstOrNull { it.state == WorkInfo.State.RUNNING }
    if (runningRegen != null) {
        return SyncIndexingSnapshot.Other(runningRegenStatus(runningRegen))
    }

    failedSnapshot(initialInfos, SyncIndexingPhase.CLOUD_SYNC, InitialSyncWorker.KEY_PROGRESS_STATUS)
        ?.let { return it }
    failedSnapshot(regenInfos, SyncIndexingPhase.EMBEDDING_INDEXING, EmbeddingRegenerationWorker.KEY_ERROR)
        ?.let { return it }

    return SyncIndexingSnapshot.Other(SyncIndexingStatus.Idle)
}

private fun failedSnapshot(
    infos: List<WorkInfo>,
    phase: SyncIndexingPhase,
    reasonKey: String,
): SyncIndexingSnapshot.Failed? {
    val failed = infos.firstOrNull { it.state == WorkInfo.State.FAILED } ?: return null
    val reason = failed.outputData.getString(reasonKey)?.takeIf { it.isNotBlank() }
    return SyncIndexingSnapshot.Failed(
        status = SyncIndexingStatus.Failed(phase = phase, reason = reason),
        workId = failed.id,
        attempts = failed.runAttemptCount,
    )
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
