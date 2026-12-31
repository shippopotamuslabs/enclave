package com.browntowndev.enclave.feature.download

import com.browntowndev.enclave.domain.model.download.DownloadBatchTarget
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.DownloadScreenPlan
import com.browntowndev.enclave.domain.model.download.DownloadScreenPlanner
import com.browntowndev.enclave.domain.model.download.OptionalDownloadPack
import com.browntowndev.enclave.domain.model.download.OptionalPackDownloadStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Runtime state for one optional pack, projected to UI by [OptionalPackBatchCoordinator]. */
internal data class OptionalPackRuntimeState(
    val status: OptionalPackDownloadStatus = OptionalPackDownloadStatus.IDLE,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val progress: Float = 0f,
    val speedMBs: Double? = null,
    val postProcessProgress: Float? = null,
    val errorMessage: String? = null,
)

/**
 * Sequential optional-pack batch queue for [OptionalPackBatchCoordinator]
 * (ENC-1412). Owns the pending queue, the active batch target, and the
 * per-pack runtime states; launching a pack sets the active target before
 * any orchestrator work starts so emissions attribute to that pack.
 */
internal class OptionalPackBatchQueue(
    private val screenPlan: DownloadScreenPlan,
    private val modelsResult: DownloadModelsResult,
    initialBatchTarget: DownloadBatchTarget?,
    private val scope: CoroutineScope,
    private val onStartBatch: suspend (DownloadModelsResult) -> Boolean,
    private val onObserveWorkProgress: () -> Unit,
) {
    internal val pendingOptionalQueue = ArrayDeque<String>()

    internal val activeBatchFlow = MutableStateFlow(initialBatchTarget)
    val activeBatch: StateFlow<DownloadBatchTarget?> = activeBatchFlow.asStateFlow()

    internal val runtimeStates =
        MutableStateFlow(
            screenPlan.optionalPacks.associate { pack ->
                pack.packId to OptionalPackRuntimeState(totalBytes = pack.totalBytes)
            },
        )

    fun enqueueOptionalPack(packId: String) {
        if (activeBatchFlow.value == DownloadBatchTarget.Optional(packId)) {
            return
        }
        if (packId !in pendingOptionalQueue) {
            pendingOptionalQueue.addLast(packId)
        }
        updateOptionalRuntime(packId) {
            copy(
                status = OptionalPackDownloadStatus.QUEUED,
                speedMBs = null,
                errorMessage = null,
            )
        }
    }

    fun removeFromQueue(packId: String) {
        pendingOptionalQueue.removeAll { it == packId }
    }

    fun launchNextQueuedOptionalPack() {
        scope.launch {
            startNextQueuedLoop()
        }
    }

    suspend fun startNextQueuedLoop() {
        if (activeBatchFlow.value != null) return
        val nextId = pendingOptionalQueue.removeFirstOrNull() ?: return
        val pack = screenPlan.optionalPacks.firstOrNull { it.packId == nextId } ?: return
        startOptionalPackBatchLoop(pack)
    }

    suspend fun startOptionalPackBatchLoop(initialPack: OptionalDownloadPack) {
        var currentPack: OptionalDownloadPack? = initialPack
        while (currentPack != null) {
            val pack = currentPack
            updateOptionalRuntime(pack.packId) {
                copy(
                    status = OptionalPackDownloadStatus.DOWNLOADING,
                    bytesDownloaded = 0L,
                    totalBytes = pack.totalBytes,
                    progress = 0f,
                    speedMBs = null,
                    postProcessProgress = null,
                    errorMessage = null,
                )
            }
            // Set active target before starting orchestrator work so all emissions attribute to this pack.
            activeBatchFlow.value = DownloadBatchTarget.Optional(pack.packId)
            val packSlice = DownloadScreenPlanner.sliceForAssets(modelsResult, pack.assets)
            val started = onStartBatch(packSlice)
            if (started) {
                onObserveWorkProgress()
                return
            }
            updateOptionalRuntime(pack.packId) {
                copy(
                    status = OptionalPackDownloadStatus.FAILED,
                    speedMBs = null,
                    errorMessage = "Download failed",
                )
            }
            if (activeBatchFlow.value == DownloadBatchTarget.Optional(pack.packId)) {
                activeBatchFlow.value = null
            }
            val nextId = pendingOptionalQueue.removeFirstOrNull()
            currentPack = nextId?.let { id -> screenPlan.optionalPacks.firstOrNull { it.packId == id } }
        }
    }

    fun updateOptionalRuntime(
        packId: String,
        transform: OptionalPackRuntimeState.() -> OptionalPackRuntimeState,
    ) {
        runtimeStates.update { states ->
            val current = states[packId] ?: OptionalPackRuntimeState()
            states + (packId to current.transform())
        }
    }
}
