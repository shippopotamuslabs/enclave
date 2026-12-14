package com.browntowndev.enclave.core.infrastructure.data.repository

import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadFinalizeWorker
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.infrastructure.data.download.DownloadWorkKeys
import com.browntowndev.enclave.core.infrastructure.data.download.ModelDownloadWorker
import com.browntowndev.enclave.domain.model.download.DownloadKey
import com.browntowndev.enclave.domain.model.download.ModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Repository for observing WorkManager download progress using reactive Flow.
 *
 * Uses WorkManager's getWorkInfosForUniqueWorkFlow() API which properly emits
 * on both state AND progress changes - no manual polling required.
 *
 * Chain-aware: Prioritizes finalizer over download worker when both exist,
 * because in a two-worker chain, only the finalizer produces terminal states.
 */
@Singleton
class DownloadWorkRepository
    @Inject
    constructor(
        private val workManager: WorkManager,
        private val ioDispatcher: CoroutineDispatcher,
        private val loggingPort: LoggingPort,
    ) {
        companion object {
            private const val TAG = "DownloadWorkRepository"
        }

        /**
         * Get the work ID for the current unique work, preferring the finalizer
         * when both download and finalizer workers exist in the chain.
         * Returns null if no work is scheduled in a meaningful state.
         * Only returns work that is RUNNING, ENQUEUED, BLOCKED, or SUCCEEDED.
         */
        suspend fun getWorkId(): UUID? =
            try {
                val workInfos = workManager.getWorkInfosForUniqueWork(ModelConfig.WORK_TAG).get()
                selectBestWorkInfo(workInfos)?.id
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loggingPort.error(TAG, "Error getting work ID: ${e.message}")
                null
            }

        /**
         * Observe download progress using WorkManager's Flow API.
         *
         * Always uses [selectBestWorkInfo] to pick the most relevant worker in the chain
         * on every emission, so the UI follows the chain naturally without latching onto
         * a stale UUID from a previous snapshot.
         */
        fun observeDownloadProgress(): Flow<WorkInfo?> {
            loggingPort.debug(TAG, "[FLOW] Starting chain-aware progress observation")
            return workManager
                .getWorkInfosForUniqueWorkFlow(ModelConfig.WORK_TAG)
                .map { workInfos -> selectBestWorkInfo(workInfos) }
                .catch { e ->
                    loggingPort.error(TAG, "[FLOW] Error observing work: ${e.message}", e)
                    emit(null)
                }.flowOn(ioDispatcher)
        }

        /**
         * Get work info synchronously, chain-aware.
         * Selects the best candidate from the two-worker chain.
         */
        suspend fun getCurrentWorkInfo(): WorkInfo? =
            try {
                val workInfos = workManager.getWorkInfosForUniqueWork(ModelConfig.WORK_TAG).get()
                val info = selectBestWorkInfo(workInfos)
                if (info != null) {
                    val progress = info.progress.getLong(DownloadKey.PROGRESS.key, -1)
                    val downloaded = info.progress.getLong(DownloadKey.BYTES_DOWNLOADED.key, -1)
                    loggingPort.debug(TAG, "getCurrentWorkInfo: state=${info.state}, progress=$progress%, downloaded=$downloaded bytes")
                }
                info
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loggingPort.error(TAG, "Error getting work info: ${e.message}")
                null
            }

        /**
         * Cancel the current download work.
         */
        fun cancelDownload() {
            workManager.cancelUniqueWork(ModelConfig.WORK_TAG)
        }

        /**
         * Check if there's active download work.
         */
        suspend fun isWorkRunning(): Boolean =
            withContext(ioDispatcher) {
                try {
                    // Using getWorkInfosForUniqueWorkFlow().firstOrNull() avoids blocking the thread completely.
                    val workInfos =
                        workManager
                            .getWorkInfosForUniqueWorkFlow(ModelConfig.WORK_TAG)
                            .firstOrNull()
                            ?: emptyList()
                    val workInfo = selectBestWorkInfo(workInfos)

                    workInfo?.state == WorkInfo.State.ENQUEUED ||
                        workInfo?.state == WorkInfo.State.RUNNING ||
                        workInfo?.state == WorkInfo.State.BLOCKED
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    loggingPort.error(TAG, "Error checking if work is running: ${e.message}")
                    false
                }
            }

        /**
         * Selects the best WorkInfo from the chain for observation.
         *
         * Worker type is identified by class-name tags (set at enqueue time, always available)
         * with a fallback to output/progress data (only set after the worker runs).
         * This ensures correct selection even on first enqueue when no output data exists yet.
         *
         * Priority:
         * 1. Running finalizer (most relevant for UI)
         * 2. Succeeded finalizer (terminal)
         * 3. Failed worker carrying terminal session output, then any failed worker.
         *    The dependent finalizer is cascade-marked FAILED with EMPTY output when
         *    the downloader fails (ENC-863), so list order must never let that
         *    empty-output failure shadow the downloader's session/error output —
         *    the parser treats a missing session as stale and drops the failure.
         * 4. Running downloader
         * 5. Enqueued downloader (constraint-waiting: the key fix for first-install race)
         * 6. Succeeded downloader (intermediate — waiting for finalizer)
         * 7. Enqueued/blocked finalizer
         * 8. Any non-cancelled worker
         */
        @Suppress("ReturnCount")
        internal fun selectBestWorkInfo(workInfos: List<WorkInfo>): WorkInfo? {
            if (workInfos.isEmpty()) return null

            val finalizeWorkers = workInfos.filter { getStage(it) == DownloadWorkKeys.STAGE_FINALIZE }
            val downloadWorkers = workInfos.filter { getStage(it) == DownloadWorkKeys.STAGE_DOWNLOAD }
            val otherWorkers = workInfos.filter { getStage(it) == null }

            // Priority 1: Running finalizer
            finalizeWorkers.find { it.state == WorkInfo.State.RUNNING }?.let { return it }

            // Priority 2: Succeeded finalizer (terminal)
            finalizeWorkers.find { it.state == WorkInfo.State.SUCCEEDED }?.let { return it }

            // Priority 3: Failed worker. Prefer one carrying terminal session
            // output (ENC-863): a cascade-failed dependent finalizer has EMPTY
            // output and must not shadow the real failure by list position.
            workInfos
                .firstOrNull {
                    it.state == WorkInfo.State.FAILED &&
                        !it.outputData.getString(DownloadWorkKeys.KEY_SESSION_ID).isNullOrEmpty()
                }?.let { return it }
            workInfos.find { it.state == WorkInfo.State.FAILED }?.let { return it }

            // Priority 4: Running downloader
            downloadWorkers.find { it.state == WorkInfo.State.RUNNING }?.let { return it }
            otherWorkers.find { it.state == WorkInfo.State.RUNNING }?.let { return it }

            // Priority 5: Enqueued downloader (initial constraint-waiting state on first install)
            downloadWorkers.find { it.state == WorkInfo.State.ENQUEUED }?.let { return it }

            // Priority 6: Succeeded downloader (intermediate — waiting for finalizer to start)
            downloadWorkers.find { it.state == WorkInfo.State.SUCCEEDED }?.let { return it }

            // Priority 7: Enqueued/blocked finalizer, then any other enqueued/blocked
            finalizeWorkers
                .find { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }
                ?.let { return it }
            workInfos
                .find { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }
                ?.let { return it }

            // Priority 8: Any non-cancelled worker
            return workInfos.firstOrNull { it.state != WorkInfo.State.CANCELLED }
        }

        private fun getStage(info: WorkInfo): String? {
            // Primary: class-name tags populated at enqueue time (always available before worker runs)
            val tagStage =
                try {
                    when {
                        info.tags.any { it == ModelDownloadWorker::class.java.name } -> DownloadWorkKeys.STAGE_DOWNLOAD
                        info.tags.any { it == DownloadFinalizeWorker::class.java.name } -> DownloadWorkKeys.STAGE_FINALIZE
                        else -> null
                    }
                } catch (_: Exception) {
                    null
                }
            if (tagStage != null) return tagStage

            // Fallback: output/progress data (only available after the worker has run)
            return runCatching { info.outputData.getString(DownloadWorkKeys.KEY_WORKER_STAGE) }.getOrNull()
                ?: runCatching { info.progress.getString(DownloadWorkKeys.KEY_WORKER_STAGE) }.getOrNull()
        }
    }
