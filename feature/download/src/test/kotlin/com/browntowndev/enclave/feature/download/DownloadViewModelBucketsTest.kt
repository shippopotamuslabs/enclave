package com.browntowndev.enclave.feature.download

import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.DownloadProgressUpdate
import com.browntowndev.enclave.domain.model.download.DownloadState
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.DownloadWorkLifecycle
import com.browntowndev.enclave.domain.model.download.DownloadWorkSnapshot
import com.browntowndev.enclave.domain.model.download.FileProgress
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.model.download.LocalImagePackIds
import com.browntowndev.enclave.domain.model.download.ModelPackTestFixtures
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadViewModelBucketsTest {
    private val fixture = DownloadViewModelTestFixture()
    private val orchestrator get() = fixture.orchestrator
    private val decisionPort get() = fixture.decisionPort
    private val workObserver get() = fixture.workObserver
    private var scriptedUpdate: DownloadProgressUpdate?
        get() = fixture.scriptedUpdate
        set(value) {
            fixture.scriptedUpdate = value
        }

    private fun createViewModel(
        modelsResult: DownloadModelsResult,
        autoStartDownloads: Boolean = true,
    ): DownloadViewModel = fixture.createViewModel(modelsResult, autoStartDownloads)

    @Test
    fun `auto-starts only essentials and never auto-starts optional packs`() =
        runTest {
            val whisper = ModelPackTestFixtures.essentialWhisperAsset()
            val sdxl = ModelPackTestFixtures.optionalSdxlAsset()
            val mixed =
                DownloadModelsResult(
                    allModels = emptyMap(),
                    utilityAssets = listOf(whisper, sdxl),
                    modelsToDownload = listOf(whisper, sdxl),
                    scanResult =
                        ModelScanResult(
                            missingModels = listOf(whisper, sdxl),
                            partialDownloads = emptyMap(),
                            allValid = false,
                        ),
                )

            orchestrator.onStartDownloads = { result ->
                orchestrator.downloadStateFlow.value =
                    DownloadState(
                        status = DownloadStatus.DOWNLOADING,
                        modelsTotal = result.modelsToDownload.size,
                    )
            }

            val viewModel = createViewModel(mixed)
            collectDownloadUiState(viewModel)
            advanceUntilIdle()

            assertEquals(1, orchestrator.startCalls.size)
            assertEquals(listOf(whisper), orchestrator.startCalls.single().first.modelsToDownload)
            assertFalse(viewModel.uiState.value.canContinue)
            assertEquals(1, viewModel.uiState.value.optionalPacks.size)
            assertEquals(OptionalPackStatusUi.IDLE, viewModel.uiState.value.optionalPacks.single().status)
        }

    @Test
    fun `optional-only result does not auto-start and keeps screen open until user continues`() =
        runTest {
            val sdxl = ModelPackTestFixtures.optionalSdxlAsset()
            val optionalOnly =
                DownloadModelsResult(
                    allModels = emptyMap(),
                    utilityAssets = listOf(sdxl),
                    modelsToDownload = listOf(sdxl),
                    scanResult = ModelScanResult(missingModels = listOf(sdxl), partialDownloads = emptyMap(), allValid = false),
                )

            val viewModel = createViewModel(optionalOnly)
            collectDownloadUiState(viewModel)
            advanceUntilIdle()

            assertTrue(orchestrator.startCalls.isEmpty())
            assertTrue(viewModel.uiState.value.canContinue)
            assertFalse(viewModel.uiState.value.autoNavigateOnReady)
        }

    @Test
    fun `tapping Download on optional pack queues while essentials run then starts when essentials finish`() =
        runTest {
            val whisper = ModelPackTestFixtures.essentialWhisperAsset()
            val sdxl = ModelPackTestFixtures.optionalSdxlAsset()
            val mixed =
                DownloadModelsResult(
                    allModels = emptyMap(),
                    utilityAssets = listOf(whisper, sdxl),
                    modelsToDownload = listOf(whisper, sdxl),
                    scanResult = ModelScanResult(missingModels = listOf(whisper, sdxl), partialDownloads = emptyMap(), allValid = false),
                )
            orchestrator.onStartDownloads = { _ ->
                orchestrator.downloadStateFlow.value = DownloadState(status = DownloadStatus.DOWNLOADING)
            }

            val viewModel = createViewModel(mixed)
            collectDownloadUiState(viewModel)
            advanceUntilIdle()

            viewModel.optionalPackActions.downloadOptionalPack(LocalImagePackIds.SDXL)
            advanceUntilIdle()

            assertEquals(OptionalPackDecision.CHOSEN, decisionPort.getDecision(LocalImagePackIds.SDXL))
            assertEquals(1, orchestrator.startCalls.size)
            assertEquals(OptionalPackStatusUi.QUEUED, viewModel.uiState.value.optionalPacks.single().status)

            orchestrator.downloadStateFlow.value = DownloadState(status = DownloadStatus.READY, overallProgress = 1f)
            advanceUntilIdle()

            assertEquals(2, orchestrator.startCalls.size)
            assertEquals(listOf(sdxl), orchestrator.startCalls[1].first.modelsToDownload)
            assertTrue(viewModel.uiState.value.canContinue)
            assertEquals(OptionalPackStatusUi.DOWNLOADING, viewModel.uiState.value.optionalPacks.single().status)
        }

    @Test
    fun `skip bottom sheet defaults remember checked, writes decline, and abandons active download`() =
        runTest {
            val sdxl = ModelPackTestFixtures.optionalSdxlAsset()
            val chat = ModelPackTestFixtures.optionalChatAsset()
            val result =
                DownloadModelsResult(
                    allModels = mapOf(ModelType.MAIN to chat),
                    utilityAssets = listOf(sdxl),
                    modelsToDownload = listOf(sdxl, chat),
                    scanResult = ModelScanResult(missingModels = listOf(sdxl, chat), partialDownloads = emptyMap(), allValid = false),
                )
            orchestrator.onStartDownloads = { _ ->
                orchestrator.downloadStateFlow.value = DownloadState(status = DownloadStatus.DOWNLOADING)
            }

            val viewModel = createViewModel(result)
            collectDownloadUiState(viewModel)
            advanceUntilIdle()

            viewModel.optionalPackActions.downloadOptionalPack(LocalImagePackIds.SDXL)
            advanceUntilIdle()

            viewModel.optionalPackActions.requestSkipOptionalPack(LocalImagePackIds.SDXL)
            val sheet = viewModel.uiState.value.skipSheet
            assertTrue(sheet?.rememberDecision == true)
            assertTrue(sheet?.isDownloading == true)

            viewModel.optionalPackActions.confirmSkipOptionalPack()
            advanceUntilIdle()

            assertNull(viewModel.uiState.value.skipSheet)
            assertEquals(1, orchestrator.cancelCount)
            assertEquals(OptionalPackDecision.DECLINED, decisionPort.getDecision(LocalImagePackIds.SDXL))
            assertEquals(listOf("asset:chat.gguf"), viewModel.uiState.value.optionalPacks.map { it.packId })

            // Session-only skip (unchecked) hides for session without persisting DECLINED.
            viewModel.optionalPackActions.requestSkipOptionalPack("asset:chat.gguf")
            viewModel.optionalPackActions.setRememberSkipDecision(false)
            viewModel.optionalPackActions.confirmSkipOptionalPack()
            advanceUntilIdle()

            assertEquals(OptionalPackDecision.NOT_CHOSEN, decisionPort.getDecision("asset:chat.gguf"))
            assertTrue(viewModel.uiState.value.optionalPacks.isEmpty())
            assertTrue(viewModel.uiState.value.canContinue)
        }

    @Test
    fun `terminal failure in PR 394 work pipeline fails only that optional pack and keeps Continue enabled`() =
        runTest {
            val sdxl = ModelPackTestFixtures.optionalSdxlAsset()
            val chat = ModelPackTestFixtures.optionalChatAsset()
            val result =
                DownloadModelsResult(
                    allModels = mapOf(ModelType.MAIN to chat),
                    utilityAssets = listOf(sdxl),
                    modelsToDownload = listOf(sdxl, chat),
                    scanResult = ModelScanResult(missingModels = listOf(sdxl, chat), partialDownloads = emptyMap(), allValid = false),
                )
            orchestrator.onStartDownloads = { batch ->
                val target = batch.modelsToDownload.single()
                orchestrator.downloadStateFlow.value =
                    DownloadState(
                        status = DownloadStatus.DOWNLOADING,
                        currentDownloads =
                            listOf(
                                FileProgress(
                                    filename = target.metadata.localFileName,
                                    sha256 = target.metadata.sha256,
                                    bytesDownloaded = target.metadata.sizeInBytes,
                                    totalBytes = target.metadata.sizeInBytes,
                                    status = FileStatus.DOWNLOADING,
                                ),
                            ),
                    )
            }

            val viewModel = createViewModel(result)
            collectDownloadUiState(viewModel)
            advanceUntilIdle()

            viewModel.optionalPackActions.downloadOptionalPack(LocalImagePackIds.SDXL)
            advanceUntilIdle()

            // Simulate PR #394 deterministic SHA-256 terminal failure emission from WorkObserver -> Parser.
            scriptedUpdate =
                DownloadProgressUpdate(
                    status = DownloadStatus.ERROR,
                    errorMessage = "Hash verification failed for ${sdxl.metadata.localFileName}",
                    currentDownloads =
                        listOf(
                            FileProgress(
                                filename = sdxl.metadata.localFileName,
                                sha256 = sdxl.metadata.sha256,
                                bytesDownloaded = sdxl.metadata.sizeInBytes,
                                totalBytes = sdxl.metadata.sizeInBytes,
                                status = FileStatus.FAILED,
                            ),
                        ),
                )
            workObserver.seed(
                DownloadWorkSnapshot(
                    id = "work-sha-fail",
                    lifecycle = DownloadWorkLifecycle.FAILED,
                    isTerminalSuccess = false,
                    isTerminalFailure = true,
                    isIntermediateDownloadSuccess = false,
                    isFinalizing = false,
                    postProcessProgress = null,
                    aggregateProgress = null,
                    unassignedFileProgress = null,
                ),
            )
            advanceUntilIdle()

            assertEquals(DownloadStatusUi.READY, viewModel.uiState.value.status)
            assertTrue(viewModel.uiState.value.canContinue)

            val sdxlUi = viewModel.uiState.value.optionalPacks.first { it.packId == LocalImagePackIds.SDXL }
            val chatUi = viewModel.uiState.value.optionalPacks.first { it.packId == "asset:chat.gguf" }
            assertEquals(OptionalPackStatusUi.FAILED, sdxlUi.status)
            assertEquals("Hash verification failed for ${sdxl.metadata.localFileName}", sdxlUi.errorMessage)
            assertEquals(OptionalPackStatusUi.IDLE, chatUi.status)

            // Retry restarts just the failed pack (new WorkManager chain replaces prior FAILED snapshot).
            scriptedUpdate = null
            workObserver.seed(null)
            viewModel.optionalPackActions.retryOptionalPack(LocalImagePackIds.SDXL)
            advanceUntilIdle()
            assertEquals(2, orchestrator.startCalls.size)
            assertEquals(OptionalPackStatusUi.DOWNLOADING, viewModel.uiState.value.optionalPacks.first { it.packId == LocalImagePackIds.SDXL }.status)
        }

    @Test
    fun `toUi and toDomain preserve requirement and localZipInstallModels`() {
        val whisper = ModelPackTestFixtures.essentialWhisperAsset()
        val sdxl = ModelPackTestFixtures.optionalSdxlAsset()
        val original =
            DownloadModelsResult(
                allModels = emptyMap(),
                utilityAssets = listOf(whisper, sdxl),
                modelsToDownload = listOf(whisper, sdxl),
                scanResult =
                    ModelScanResult(
                        missingModels = listOf(whisper),
                        partialDownloads = emptyMap(),
                        allValid = false,
                        localZipInstallModels = listOf(sdxl),
                    ),
                optionalModelsToDownload = listOf(sdxl),
            )

        assertEquals(original, original.toUi().toDomain())
    }

    @Test
    fun `returning sign-in shape offers carried optionals, auto-starts only essentials, and optional failure never blocks entry`() =
        runTest {
            val whisper = ModelPackTestFixtures.essentialWhisperAsset()
            val sdxl = ModelPackTestFixtures.optionalSdxlAsset()
            val chat = ModelPackTestFixtures.optionalChatAsset()
            // Chosen in a previous session, download failed: row stays offerable as IDLE.
            decisionPort.setDecision("asset:chat.gguf", OptionalPackDecision.CHOSEN)
            val result = returningSignInResult(whisper, sdxl, chat)
            orchestrator.onStartDownloads = { _ ->
                orchestrator.downloadStateFlow.value = DownloadState(status = DownloadStatus.DOWNLOADING)
            }

            val viewModel = createViewModel(result)
            collectDownloadUiState(viewModel)
            advanceUntilIdle()

            // Essentials auto-start alone; optionals are offered, never auto-started.
            assertEquals(1, orchestrator.startCalls.size)
            assertEquals(listOf(whisper), orchestrator.startCalls.single().first.modelsToDownload)
            assertEquals(
                listOf(LocalImagePackIds.SDXL, "asset:chat.gguf"),
                viewModel.uiState.value.optionalPacks.map { it.packId },
            )
            assertTrue(viewModel.uiState.value.optionalPacks.all { it.status == OptionalPackStatusUi.IDLE })
            assertFalse(viewModel.uiState.value.canContinue)

            // Essentials done: entry allowed with optionals untouched, no auto-navigation.
            orchestrator.downloadStateFlow.value = DownloadState(status = DownloadStatus.READY, overallProgress = 1f)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.canContinue)
            assertFalse(viewModel.uiState.value.autoNavigateOnReady)

            // Explicit Download tap enqueues only that pack and persists CHOSEN.
            viewModel.optionalPackActions.downloadOptionalPack("asset:chat.gguf")
            advanceUntilIdle()
            assertEquals(OptionalPackDecision.CHOSEN, decisionPort.getDecision("asset:chat.gguf"))
            assertEquals(2, orchestrator.startCalls.size)
            val optionalSlice = orchestrator.startCalls[1].first
            assertEquals(listOf(chat), optionalSlice.modelsToDownload)
            assertEquals(listOf(chat), optionalSlice.utilityAssets)

            // Optional failure is contained to its pack; entry stays available.
            orchestrator.downloadStateFlow.value =
                DownloadState(status = DownloadStatus.ERROR, errorMessage = "Hash verification failed")
            advanceUntilIdle()
            val chatUi = viewModel.uiState.value.optionalPacks.first { it.packId == "asset:chat.gguf" }
            assertEquals(OptionalPackStatusUi.FAILED, chatUi.status)
            assertTrue(viewModel.uiState.value.canContinue)
        }

    @Test
    fun `returning sign-in shape hides declined pack and skip with remember on persists DECLINED`() =
        runTest {
            val sdxl = ModelPackTestFixtures.optionalSdxlAsset()
            val chat = ModelPackTestFixtures.optionalChatAsset()
            decisionPort.setDecision(LocalImagePackIds.SDXL, OptionalPackDecision.DECLINED)
            val result =
                DownloadModelsResult(
                    allModels = emptyMap(),
                    utilityAssets = emptyList(),
                    modelsToDownload = emptyList(),
                    scanResult =
                        ModelScanResult(
                            missingModels = emptyList(),
                            partialDownloads = emptyMap(),
                            allValid = true,
                        ),
                    optionalModelsToDownload = listOf(sdxl, chat),
                )

            val viewModel = createViewModel(result)
            collectDownloadUiState(viewModel)
            advanceUntilIdle()

            // Declined pack produces no row; essentials satisfied so entry is allowed.
            assertEquals(listOf("asset:chat.gguf"), viewModel.uiState.value.optionalPacks.map { it.packId })
            assertTrue(orchestrator.startCalls.isEmpty())
            assertTrue(viewModel.uiState.value.canContinue)

            viewModel.optionalPackActions.requestSkipOptionalPack("asset:chat.gguf")
            assertTrue(viewModel.uiState.value.skipSheet?.rememberDecision == true)
            viewModel.optionalPackActions.confirmSkipOptionalPack()
            advanceUntilIdle()

            assertEquals(OptionalPackDecision.DECLINED, decisionPort.getDecision("asset:chat.gguf"))
            assertTrue(viewModel.uiState.value.optionalPacks.isEmpty())
            assertTrue(viewModel.uiState.value.canContinue)
        }

    private fun returningSignInResult(
        whisper: LocalModelAsset,
        sdxl: LocalModelAsset,
        chat: LocalModelAsset,
    ): DownloadModelsResult =
        DownloadModelsResult(
            allModels = emptyMap(),
            utilityAssets = listOf(whisper),
            modelsToDownload = listOf(whisper),
            scanResult =
                ModelScanResult(
                    missingModels = listOf(whisper),
                    partialDownloads = emptyMap(),
                    allValid = false,
                ),
            optionalModelsToDownload = listOf(sdxl, chat),
        )
}
