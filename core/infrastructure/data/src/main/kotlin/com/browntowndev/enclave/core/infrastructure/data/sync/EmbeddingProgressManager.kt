package com.browntowndev.enclave.core.infrastructure.data.sync

import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.browntowndev.enclave.application.port.repository.EmbeddingProgressPort
import com.browntowndev.enclave.domain.model.sync.SyncIndexingStatus
import com.browntowndev.enclave.domain.qualifier.ApplicationScope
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

        private val _isReindexing = MutableStateFlow(false)
        override val isReindexing: StateFlow<Boolean> = _isReindexing.asStateFlow()

        private val _progress = MutableStateFlow(0f)
        override val progress: StateFlow<Float> = _progress.asStateFlow()

        init {
            externalScope.launch {
                combine(
                    workManager.getWorkInfosForUniqueWorkFlow(CloudSyncTrigger.WORK_INITIAL_SYNC),
                    workManager.getWorkInfosForUniqueWorkFlow(CloudSyncTrigger.WORK_EMBEDDING_REGEN),
                ) { initialInfos, regenInfos ->
                    computeSyncIndexingStatus(initialInfos, regenInfos)
                }.collect { status ->
                    _syncIndexingStatus.value = status
                    _isReindexing.value = status is SyncIndexingStatus.Running
                    _progress.value = (status as? SyncIndexingStatus.Running)?.progressFraction ?: 0f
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
        val status =
            runningInitial.progress
                .getString(InitialSyncWorker.KEY_PROGRESS_STATUS)
                ?.takeIf { it.isNotBlank() }
                ?: "Syncing cloud data..."
        val fraction =
            runningInitial.progress
                .getFloat(InitialSyncWorker.KEY_PROGRESS_FRACTION, -1f)
                .takeIf { it >= 0f }
                ?.coerceIn(0f, 1f)
        return SyncIndexingStatus.Running(label = status, progressFraction = fraction)
    }

    val runningRegen = regenInfos.firstOrNull { it.state == WorkInfo.State.RUNNING }
    if (runningRegen != null) {
        val current = runningRegen.progress.getInt(EmbeddingRegenerationWorker.KEY_CURRENT, 0)
        val total = runningRegen.progress.getInt(EmbeddingRegenerationWorker.KEY_TOTAL, 0)
        val rawFraction = runningRegen.progress.getFloat(EmbeddingRegenerationWorker.KEY_FRACTION, -1f)
        return if (total > 0) {
            SyncIndexingStatus.Running(
                label = "Indexing data ($current/$total)...",
                progressFraction = rawFraction.takeIf { it >= 0f }?.coerceIn(0f, 1f),
            )
        } else {
            SyncIndexingStatus.Running(
                label = "Indexing models and data...",
                progressFraction = null,
            )
        }
    }

    val failedInitial = initialInfos.firstOrNull { it.state == WorkInfo.State.FAILED }
    if (failedInitial != null) {
        val error =
            failedInitial.outputData
                .getString(InitialSyncWorker.KEY_PROGRESS_STATUS)
                ?.takeIf { it.isNotBlank() }
                ?: "Cloud sync failed"
        return SyncIndexingStatus.Failed(error)
    }

    val failedRegen = regenInfos.firstOrNull { it.state == WorkInfo.State.FAILED }
    if (failedRegen != null) {
        val error =
            failedRegen.outputData
                .getString(EmbeddingRegenerationWorker.KEY_ERROR)
                ?.takeIf { it.isNotBlank() }
                ?: "Data indexing failed"
        return SyncIndexingStatus.Failed(error)
    }

    return SyncIndexingStatus.Idle
}
