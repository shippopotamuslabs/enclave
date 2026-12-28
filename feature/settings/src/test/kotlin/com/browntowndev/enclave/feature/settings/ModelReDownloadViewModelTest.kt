package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.download.DownloadWorkObserverPort
import com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.download.DownloadRequestKind
import com.browntowndev.enclave.domain.model.download.DownloadWorkLifecycle
import com.browntowndev.enclave.domain.model.download.DownloadWorkSnapshot
import com.browntowndev.enclave.domain.model.download.ScheduledDownload
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class ModelReDownloadViewModelTest {
    private val reDownloadModelUseCase = FakeReDownloadModelUseCase()
    private val reDownloadModelPackUseCase = FakeReDownloadModelPackUseCase()
    private var workFlow: Flow<DownloadWorkSnapshot?> = flowOf(null)
    private val observerPort =
        object : DownloadWorkObserverPort {
            override fun observeDownloadWork(): Flow<DownloadWorkSnapshot?> = workFlow
        }
    private val errorHandler = FakeViewModelErrorHandler()
    private lateinit var viewModel: ModelReDownloadViewModel

    @BeforeEach
    fun setup() {
        viewModel =
            ModelReDownloadViewModel(
                reDownloadModelUseCase,
                reDownloadModelPackUseCase,
                ObserveDownloadWorkUseCase(observerPort),
                errorHandler,
            )
    }

    private fun snapshot(
        lifecycle: DownloadWorkLifecycle,
        isTerminalSuccess: Boolean = false,
        isTerminalFailure: Boolean = false,
        isIntermediateDownloadSuccess: Boolean = false,
        downloadedBytes: Long = -1L,
        totalBytes: Long = -1L,
        aggregateProgress: Float? = null,
    ): DownloadWorkSnapshot =
        DownloadWorkSnapshot(
            id = "work-1",
            lifecycle = lifecycle,
            isTerminalSuccess = isTerminalSuccess,
            isTerminalFailure = isTerminalFailure,
            isIntermediateDownloadSuccess = isIntermediateDownloadSuccess,
            isFinalizing = false,
            postProcessProgress = null,
            aggregateProgress = aggregateProgress,
            unassignedFileProgress = null,
            downloadedBytes = downloadedBytes,
            totalBytes = totalBytes,
        )

    @Test
    fun `reDownloadModel transitions to Preparing then Downloading and Complete`() =
        runTest {
            val modelId = LocalModelId("test")

            reDownloadModelUseCase.result =
                Result.success(
                    ScheduledDownload(
                        sessionId = "test-session",
                        requestKind = DownloadRequestKind.RESTORE_SOFT_DELETED_MODEL,
                        targetModelId = modelId,
                    ),
                )

            val running = snapshot(DownloadWorkLifecycle.RUNNING, downloadedBytes = 50L, totalBytes = 100L)
            val succeeded = snapshot(DownloadWorkLifecycle.SUCCEEDED, isTerminalSuccess = true)
            // Gate the flow between emissions: back-to-back StateFlow writes
            // conflate, so the intermediate state is only observable while the
            // flow is parked. Terminal states are also transient (Complete is
            // removed after a delay), so each stage is asserted in its window.
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            workFlow =
                kotlinx.coroutines.flow.flow {
                    emit(running)
                    gate.await()
                    emit(succeeded)
                }

            viewModel.reDownloadModel(modelId.value)
            runCurrent()
            assertEquals(ReDownloadProgressUi.Downloading(0.5f), viewModel.uiState.value.modelStates[modelId.value])

            gate.complete(Unit)
            runCurrent()
            assertEquals(ReDownloadProgressUi.Complete, viewModel.uiState.value.modelStates[modelId.value])

            advanceTimeBy(2_000)
            runCurrent()
            assertEquals(null, viewModel.uiState.value.modelStates[modelId.value])
        }

    @Test
    fun `reDownloadModel on use case failure transitions to Failed`() =
        runTest {
            val modelId = LocalModelId("test")
            reDownloadModelUseCase.result = Result.failure(Exception("Fetch failed"))

            viewModel.reDownloadModel(modelId.value)
            runCurrent()

            // Failed is shown for FAILURE_DELAY_MS and then removed; assert it
            // inside its window, then assert the removal after the delay.
            assertEquals(ReDownloadProgressUi.Failed("Download failed"), viewModel.uiState.value.modelStates[modelId.value])
            assertEquals(listOf("settings.redownload.model"), errorHandler.handledOperationNames)
            assertEquals(listOf(FailureClassification.EXPECTED), errorHandler.handledClassifications)
            assertEquals(listOf("settings_redownload_model_failed"), errorHandler.handledMessages)
            assertEquals(listOf(OperationErrorType.HTTP_5XX), errorHandler.handledRequests.map { it.errorType })

            advanceTimeBy(3_000)
            runCurrent()
            assertEquals(null, viewModel.uiState.value.modelStates[modelId.value])
        }

    @Test
    fun `reDownloadModel keeps observing while downloader succeeds before finalizer`() =
        runTest {
            val modelId = LocalModelId("test")

            reDownloadModelUseCase.result =
                Result.success(
                    ScheduledDownload(
                        sessionId = "test-session",
                        requestKind = DownloadRequestKind.RESTORE_SOFT_DELETED_MODEL,
                        targetModelId = modelId,
                    ),
                )

            val downloaderSucceeded =
                snapshot(DownloadWorkLifecycle.SUCCEEDED, isIntermediateDownloadSuccess = true)
            val finalizerSucceeded = snapshot(DownloadWorkLifecycle.SUCCEEDED, isTerminalSuccess = true)
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            workFlow =
                kotlinx.coroutines.flow.flow {
                    emit(downloaderSucceeded)
                    gate.await()
                    emit(finalizerSucceeded)
                }

            viewModel.reDownloadModel(modelId.value)
            runCurrent()

            // The intermediate success must surface Finalizing and keep the
            // observation alive — the behaviour this test is named for.
            assertTrue(
                viewModel.uiState.value.modelStates[modelId.value] is ReDownloadProgressUi.Finalizing,
                "expected Finalizing but was ${viewModel.uiState.value.modelStates[modelId.value]}",
            )

            gate.complete(Unit)
            runCurrent()
            assertEquals(ReDownloadProgressUi.Complete, viewModel.uiState.value.modelStates[modelId.value])
        }

    @Test
    fun `reDownloadPack waits for finalizer after downloader succeeds`() =
        runTest {
            reDownloadModelPackUseCase.result =
                Result.success(
                    listOf(
                        ScheduledDownload(
                            sessionId = "pack-session",
                            requestKind = DownloadRequestKind.INITIALIZE_MODELS,
                        ),
                    ),
                )

            val downloaderSucceeded =
                snapshot(
                    DownloadWorkLifecycle.SUCCEEDED,
                    isIntermediateDownloadSuccess = true,
                    aggregateProgress = 1f,
                )
            val finalizerSucceeded = snapshot(DownloadWorkLifecycle.SUCCEEDED, isTerminalSuccess = true)
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            workFlow =
                kotlinx.coroutines.flow.flow {
                    emit(downloaderSucceeded)
                    gate.await()
                    emit(finalizerSucceeded)
                }

            viewModel.reDownloadPack("sdxl-t2i")
            runCurrent()

            // The pack waits in Finalizing after the downloader succeeds; only
            // the finalizer's terminal snapshot completes it.
            assertTrue(
                viewModel.uiState.value.packStates["sdxl-t2i"] is ReDownloadProgressUi.Finalizing,
                "expected Finalizing but was ${viewModel.uiState.value.packStates["sdxl-t2i"]}",
            )

            gate.complete(Unit)
            runCurrent()
            assertEquals(ReDownloadProgressUi.Complete, viewModel.uiState.value.packStates["sdxl-t2i"])
        }

    private fun packSuccessResult() {
        reDownloadModelPackUseCase.result =
            Result.success(
                listOf(
                    ScheduledDownload(
                        sessionId = "pack-session",
                        requestKind = DownloadRequestKind.INITIALIZE_MODELS,
                    ),
                ),
            )
    }

    @Test
    fun `reDownloadPack enqueued work is Queued not Downloading`() =
        runTest {
            packSuccessResult()
            // Enqueued (e.g. waiting on the wifi constraint) is not running:
            // stale aggregate progress must not render as Downloading (ENC-911),
            // but the queued marker stays so re-taps dedupe.
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            workFlow =
                kotlinx.coroutines.flow.flow {
                    emit(snapshot(DownloadWorkLifecycle.ENQUEUED, aggregateProgress = 0.4f))
                    gate.await()
                }

            viewModel.reDownloadPack("juggernaut-t2i")
            runCurrent()

            assertEquals(ReDownloadProgressUi.Queued, viewModel.uiState.value.packStates["juggernaut-t2i"])
        }

    @Test
    fun `reDownloadPack running work is Downloading`() =
        runTest {
            packSuccessResult()
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            workFlow =
                kotlinx.coroutines.flow.flow {
                    emit(snapshot(DownloadWorkLifecycle.RUNNING, aggregateProgress = 0.4f))
                    gate.await()
                    emit(snapshot(DownloadWorkLifecycle.SUCCEEDED, isTerminalSuccess = true))
                }

            viewModel.reDownloadPack("juggernaut-t2i")
            runCurrent()

            assertEquals(ReDownloadProgressUi.Downloading(0.4f), viewModel.uiState.value.packStates["juggernaut-t2i"])
        }

    @Test
    fun `reDownloadPack cancelled work is Failed not Downloading`() =
        runTest {
            packSuccessResult()
            workFlow =
                flowOf(
                    snapshot(DownloadWorkLifecycle.RUNNING, aggregateProgress = 0.4f),
                    snapshot(DownloadWorkLifecycle.CANCELLED, isTerminalFailure = true),
                )

            viewModel.reDownloadPack("juggernaut-t2i")
            runCurrent()

            assertEquals(
                ReDownloadProgressUi.Failed("Download failed"),
                viewModel.uiState.value.packStates["juggernaut-t2i"],
            )
        }

    @Test
    fun `reDownloadModel work disappearing mid-download is Failed not Downloading`() =
        runTest {
            val modelId = LocalModelId("test")
            reDownloadModelUseCase.result =
                Result.success(
                    ScheduledDownload(
                        sessionId = "test-session",
                        requestKind = DownloadRequestKind.INITIALIZE_MODELS,
                        targetModelId = null,
                    ),
                )
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            workFlow =
                kotlinx.coroutines.flow.flow {
                    emit(snapshot(DownloadWorkLifecycle.RUNNING, downloadedBytes = 50L, totalBytes = 100L))
                    gate.await()
                    emit(null)
                }

            viewModel.reDownloadModel(modelId.value)
            runCurrent()
            assertEquals(ReDownloadProgressUi.Downloading(0.5f), viewModel.uiState.value.modelStates[modelId.value])

            gate.complete(Unit)
            runCurrent()
            assertEquals(
                ReDownloadProgressUi.Failed("Download failed"),
                viewModel.uiState.value.modelStates[modelId.value],
            )
        }

    @Test
    fun `reDownloadModel enqueued work with stale totals is Queued not Downloading`() =
        runTest {
            reDownloadModelUseCase.result =
                Result.success(
                    ScheduledDownload(
                        sessionId = "test-session",
                        requestKind = DownloadRequestKind.INITIALIZE_MODELS,
                        targetModelId = null,
                    ),
                )
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            workFlow =
                kotlinx.coroutines.flow.flow {
                    emit(
                        snapshot(
                            DownloadWorkLifecycle.ENQUEUED,
                            downloadedBytes = 50L,
                            totalBytes = 100L,
                        ),
                    )
                    gate.await()
                }

            viewModel.reDownloadModel("test")
            runCurrent()

            assertEquals(ReDownloadProgressUi.Queued, viewModel.uiState.value.modelStates["test"])
        }

    @Test
    fun `reDownloadModel duplicate tap while queued does not enqueue twice`() =
        runTest {
            reDownloadModelUseCase.result =
                Result.success(
                    ScheduledDownload(
                        sessionId = "test-session",
                        requestKind = DownloadRequestKind.INITIALIZE_MODELS,
                        targetModelId = null,
                    ),
                )
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            workFlow =
                kotlinx.coroutines.flow.flow {
                    emit(snapshot(DownloadWorkLifecycle.ENQUEUED))
                    gate.await()
                }

            viewModel.reDownloadModel("test")
            runCurrent()
            viewModel.reDownloadModel("test")
            runCurrent()

            assertEquals(listOf(LocalModelId("test")), reDownloadModelUseCase.calls)
            assertEquals(ReDownloadProgressUi.Queued, viewModel.uiState.value.modelStates["test"])
        }

    @Test
    fun `reDownloadPack duplicate tap while queued does not enqueue twice`() =
        runTest {
            packSuccessResult()
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            workFlow =
                kotlinx.coroutines.flow.flow {
                    emit(snapshot(DownloadWorkLifecycle.BLOCKED, aggregateProgress = 0.4f))
                    gate.await()
                }

            viewModel.reDownloadPack("juggernaut-t2i")
            runCurrent()
            viewModel.reDownloadPack("juggernaut-t2i")
            runCurrent()

            assertEquals(listOf("juggernaut-t2i"), reDownloadModelPackUseCase.calls)
            assertEquals(ReDownloadProgressUi.Queued, viewModel.uiState.value.packStates["juggernaut-t2i"])
        }
}
