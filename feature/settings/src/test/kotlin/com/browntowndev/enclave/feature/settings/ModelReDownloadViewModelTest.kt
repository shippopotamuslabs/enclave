package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.download.DownloadRequestKind
import com.browntowndev.enclave.domain.model.download.DownloadWorkLifecycle
import com.browntowndev.enclave.domain.model.download.DownloadWorkSnapshot
import com.browntowndev.enclave.domain.model.download.ScheduledDownload
import com.browntowndev.enclave.application.port.download.DownloadWorkObserverPort
import com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.ReDownloadModelPackUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.ReDownloadModelUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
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
    private lateinit var viewModel: ModelReDownloadViewModel

    @BeforeEach
    fun setup() {
        viewModel =
            ModelReDownloadViewModel(
                reDownloadModelUseCase,
                reDownloadModelPackUseCase,
                ObserveDownloadWorkUseCase(observerPort),
            )
    }

    private fun snapshot(
        lifecycle: DownloadWorkLifecycle,
        isTerminalSuccess: Boolean = false,
        isIntermediateDownloadSuccess: Boolean = false,
        unassignedFileProgress: String? = null,
        aggregateProgress: Float? = null,
    ): DownloadWorkSnapshot =
        DownloadWorkSnapshot(
            id = "work-1",
            lifecycle = lifecycle,
            isTerminalSuccess = isTerminalSuccess,
            isTerminalFailure = false,
            isIntermediateDownloadSuccess = isIntermediateDownloadSuccess,
            isFinalizing = false,
            postProcessProgress = null,
            aggregateProgress = aggregateProgress,
            unassignedFileProgress = unassignedFileProgress,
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

            val running = snapshot(DownloadWorkLifecycle.RUNNING, unassignedFileProgress = "unassigned|50|100")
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
            assertEquals(ReDownloadProgressUi.Downloading(0.5f), viewModel.reDownloadStates.value[modelId.value])

            gate.complete(Unit)
            runCurrent()
            assertEquals(ReDownloadProgressUi.Complete, viewModel.reDownloadStates.value[modelId.value])

            advanceTimeBy(2_000)
            runCurrent()
            assertEquals(null, viewModel.reDownloadStates.value[modelId.value])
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
            assertEquals(ReDownloadProgressUi.Failed("Fetch failed"), viewModel.reDownloadStates.value[modelId.value])

            advanceTimeBy(3_000)
            runCurrent()
            assertEquals(null, viewModel.reDownloadStates.value[modelId.value])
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
                viewModel.reDownloadStates.value[modelId.value] is ReDownloadProgressUi.Finalizing,
                "expected Finalizing but was ${viewModel.reDownloadStates.value[modelId.value]}",
            )

            gate.complete(Unit)
            runCurrent()
            assertEquals(ReDownloadProgressUi.Complete, viewModel.reDownloadStates.value[modelId.value])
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
                viewModel.packReDownloadStates.value["sdxl-t2i"] is ReDownloadProgressUi.Finalizing,
                "expected Finalizing but was ${viewModel.packReDownloadStates.value["sdxl-t2i"]}",
            )

            gate.complete(Unit)
            runCurrent()
            assertEquals(ReDownloadProgressUi.Complete, viewModel.packReDownloadStates.value["sdxl-t2i"])
        }
}
