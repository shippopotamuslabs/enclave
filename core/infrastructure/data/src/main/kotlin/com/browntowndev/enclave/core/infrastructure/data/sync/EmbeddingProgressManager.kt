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
    private var lastLoggedFailureKey: FailedWorkKey? = null

    fun onSnapshot(snapshot: SyncIndexingSnapshot) {
        val status = snapshot.status
        if (status !is SyncIndexingStatus.Failed) {
            lastLoggedFailureKey = null
            return
        }
        val key =
            FailedWorkKey(
                phase = status.phase,
                workId = snapshot.failedWorkId,
                reason = status.reason,
            )
        if (key == lastLoggedFailureKey) return
        lastLoggedFailureKey = key
        // SettingsUiStateAssemblerPart4 deliberately hides raw exception text
        // behind generic copy (ENC-1088), so log the persisted WorkInfo reason
        // whenever a FAILED entry is observed across restarts (ENC-1040).
        loggingPort.warning(
            TAG,
            "Observed failed ${status.phase} work id=${snapshot.failedWorkId} " +
                "attempts=${snapshot.failedAttempts} reason=${status.reason ?: "<none>"}",
        )
    }

    private data class FailedWorkKey(
        val phase: SyncIndexingPhase,
        val workId: UUID?,
        val reason: String?,
    )

    companion object {
        private const val TAG = "EmbeddingProgressManager"
    }
}

internal data class SyncIndexingSnapshot(
    val status: SyncIndexingStatus,
    val failedWorkId: UUID? = null,
    val failedAttempts: Int = 0,
)

internal fun computeSyncIndexingStatus(
    initialInfos: List<WorkInfo>,
    regenInfos: List<WorkInfo>,
): SyncIndexingStatus = computeSyncIndexingSnapshot(initialInfos, regenInfos).status

@Suppress("ReturnCount")
internal fun computeSyncIndexingSnapshot(
    initialInfos: List<WorkInfo>,
    regenInfos: List<WorkInfo>,
): SyncIndexingSnapshot {
    val runningInitial = initialInfos.firstOrNull { it.state == WorkInfo.State.RUNNING }
    if (runningInitial != null) {
        return SyncIndexingSnapshot(runningInitialStatus(runningInitial))
    }

    val runningRegen = regenInfos.firstOrNull { it.state == WorkInfo.State.RUNNING }
    if (runningRegen != null) {
        return SyncIndexingSnapshot(runningRegenStatus(runningRegen))
    }

    val failedInitial = initialInfos.firstOrNull { it.state == WorkInfo.State.FAILED }
    if (failedInitial != null) {
        val reason =
            failedInitial.outputData
                .getString(InitialSyncWorker.KEY_PROGRESS_STATUS)
                ?.takeIf { it.isNotBlank() }
        return SyncIndexingSnapshot(
            status =
                SyncIndexingStatus.Failed(
                    phase = SyncIndexingPhase.CLOUD_SYNC,
                    reason = reason,
                ),
            failedWorkId = failedInitial.id,
            failedAttempts = failedInitial.runAttemptCount,
        )
    }

    val failedRegen = regenInfos.firstOrNull { it.state == WorkInfo.State.FAILED }
    if (failedRegen != null) {
        val reason =
            failedRegen.outputData
                .getString(EmbeddingRegenerationWorker.KEY_ERROR)
                ?.takeIf { it.isNotBlank() }
        return SyncIndexingSnapshot(
            status =
                SyncIndexingStatus.Failed(
                    phase = SyncIndexingPhase.EMBEDDING_INDEXING,
                    reason = reason,
                ),
            failedWorkId = failedRegen.id,
            failedAttempts = failedRegen.runAttemptCount,
        )
    }

    return SyncIndexingSnapshot(SyncIndexingStatus.Idle)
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
