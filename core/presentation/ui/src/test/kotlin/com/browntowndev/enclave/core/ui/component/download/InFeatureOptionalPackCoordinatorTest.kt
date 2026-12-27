package com.browntowndev.enclave.core.ui.component.download

import com.browntowndev.enclave.application.usecase.download.InFeatureOptionalPackUseCases
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.core.testing.download.FakeInFeatureOptionalPackUseCases
import com.browntowndev.enclave.core.testing.fakeOperationOutcomeEmitter
import com.browntowndev.enclave.domain.model.download.DownloadFileSpec
import com.browntowndev.enclave.domain.model.download.FeaturePackScope
import com.browntowndev.enclave.domain.model.download.InFeatureOptionalPackPrompt
import com.browntowndev.enclave.domain.model.download.InFeaturePackOfferKind
import com.browntowndev.enclave.domain.model.download.PackRepairEvidence
import com.browntowndev.enclave.domain.model.download.PackRepairReason
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandlerImpl
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InFeatureOptionalPackCoordinatorTest {
    private val telemetryPort = FakeTelemetryEventPort()
    private val loggingPort = FakeLoggingPort()
    private val clock = TestClock(4_242L)

    private fun repairPrompt(
        reason: PackRepairReason = PackRepairReason.HASH_DOWNLOAD_FAILED,
        errorMessage: String? = "SHA-256 verification failed",
    ) = InFeatureOptionalPackPrompt(
        packId = "asset:gemma-4.litertlm",
        displayName = "Gemma 4 E4B",
        totalBytes = 3_486_040_064L,
        kind = InFeaturePackOfferKind.REPAIR_PACK,
        affectedSlots = listOf(ModelType.DEFAULT, ModelType.MAIN),
        fileSpecs =
            listOf(
                DownloadFileSpec(
                    remoteFileName = "gemma-4.litertlm",
                    localFileName = "gemma-4.litertlm",
                    sha256 = "abc123",
                    sizeInBytes = 3_486_040_064L,
                ),
            ),
        localFileNamesToClean = listOf("gemma-4.litertlm"),
        errorMessage = errorMessage,
        evidence =
            when (reason) {
                PackRepairReason.HASH_DOWNLOAD_FAILED ->
                    PackRepairEvidence.create(
                        forcedReason = PackRepairReason.HASH_DOWNLOAD_FAILED,
                        missingOrInvalidFileNames = listOf("gemma-4.litertlm"),
                        hashFailedArtifactFileNames = listOf("gemma-4.litertlm"),
                        partialArtifactFileNames = listOf("mmproj-gemma-4.litertlm"),
                    )
                PackRepairReason.FILES_MISSING_OR_INVALID ->
                    PackRepairEvidence.create(
                        forcedReason = PackRepairReason.FILES_MISSING_OR_INVALID,
                        missingOrInvalidFileNames = listOf("gemma-4.litertlm"),
                        partialArtifactFileNames = listOf("mmproj-gemma-4.litertlm"),
                    )
            },
    )

    private fun coordinator(
        useCases: InFeatureOptionalPackUseCases,
        handler: ViewModelErrorHandler = FakeViewModelErrorHandler(),
    ): InFeatureOptionalPackCoordinator =
        InFeatureOptionalPackCoordinator(
            optionalPackUseCases = useCases,
            errorHandler = handler,
            operationOutcomeEmitter = fakeOperationOutcomeEmitter(telemetryPort = telemetryPort, clock = clock, loggingPort = loggingPort),
        )

    private fun realHandler(appScope: TestScope): ViewModelErrorHandlerImpl =
        ViewModelErrorHandlerImpl(
            loggingPort,
            clock,
            fakeOperationOutcomeEmitter(telemetryPort = telemetryPort, clock = clock, loggingPort = loggingPort),
            appScope,
        )

    private fun TestScope.startWithFlow(
        flow: Flow<InFeatureOptionalPackPrompt?>,
        featureScope: FeaturePackScope,
        prefix: String,
    ): InFeatureOptionalPackCoordinator {
        val coordinator = coordinator(FakeInFeatureOptionalPackUseCases().bundleWithFlow(flow))
        coordinator.start(
            scope = backgroundScope,
            featureScope = featureScope,
            operationNamePrefix = prefix,
        )
        runCurrent()
        return coordinator
    }

    @Test
    fun `chat repair prompt emits exactly one hash-failure outcome with pinned evidence`() =
        runTest {
            val fake = FakeInFeatureOptionalPackUseCases()
            val coordinator = startWithFlow(fake.promptFlow, FeaturePackScope.CHAT, "chat")
            fake.promptFlow.value = repairPrompt()
            runCurrent()

            assertEquals(1, telemetryPort.emittedOperationOutcomes.size)
            val outcome = telemetryPort.emittedOperationOutcomes.single()
            assertEquals("chat.optional_pack.repair_prompt", outcome.operationName)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.SHA256_MISMATCH, outcome.errorType)
            assertEquals(4_242L, outcome.timestampMs)
            assertEquals(
                "pack_hash_download_failed pack=asset:gemma-4.litertlm " +
                    "slots=DEFAULT,MAIN missing=gemma-4.litertlm " +
                    "hash_failed=gemma-4.litertlm partial=mmproj-gemma-4.litertlm " +
                    "| SHA-256 verification failed",
                outcome.errorMessage,
            )
            assertEquals(InFeaturePackOfferKindUi.REPAIR_PACK, coordinator.prompt.value?.kind)
        }

    @Test
    fun `studio missing-files repair emits resource-not-found outcome without detail suffix`() =
        runTest {
            val shared = MutableSharedFlow<InFeatureOptionalPackPrompt?>(extraBufferCapacity = 4)
            val coordinator = startWithFlow(shared, FeaturePackScope.STUDIO, "studio")
            shared.emit(
                repairPrompt(
                    reason = PackRepairReason.FILES_MISSING_OR_INVALID,
                    errorMessage = null,
                ).copy(
                    packId = "sdxl",
                    affectedSlots = listOf(ModelType.IMAGE_GENERATION),
                    evidence =
                        PackRepairEvidence.create(
                            missingOrInvalidFileNames = listOf("sdxl-diffusion.bin"),
                        ),
                ),
            )
            runCurrent()

            assertEquals(1, telemetryPort.emittedOperationOutcomes.size)
            val outcome = telemetryPort.emittedOperationOutcomes.single()
            assertEquals("studio.optional_pack.repair_prompt", outcome.operationName)
            assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, outcome.errorType)
            assertEquals(
                "pack_files_missing_or_invalid pack=sdxl slots=IMAGE_GENERATION missing=sdxl-diffusion.bin",
                outcome.errorMessage,
            )
        }

    @Test
    fun `offer download prompt emits nothing`() =
        runTest {
            val fake = FakeInFeatureOptionalPackUseCases()
            val coordinator = startWithFlow(fake.promptFlow, FeaturePackScope.CHAT, "chat")
            fake.promptFlow.value =
                repairPrompt().copy(
                    kind = InFeaturePackOfferKind.OFFER_DOWNLOAD,
                    evidence = PackRepairEvidence.EMPTY,
                    errorMessage = null,
                )
            runCurrent()

            assertTrue(telemetryPort.emittedOperationOutcomes.isEmpty())
        }

    @Test
    fun `same repair prompt collected twice emits exactly once`() =
        runTest {
            val shared = MutableSharedFlow<InFeatureOptionalPackPrompt?>(extraBufferCapacity = 4)
            val coordinator = startWithFlow(shared, FeaturePackScope.CHAT, "chat")
            val prompt = repairPrompt()
            shared.emit(prompt)
            shared.emit(prompt.copy())
            runCurrent()

            assertEquals(1, telemetryPort.emittedOperationOutcomes.size)
        }

    @Test
    fun `repair for same pack flipping reason and download state during repair emits exactly once`() =
        runTest {
            val shared = MutableSharedFlow<InFeatureOptionalPackPrompt?>(extraBufferCapacity = 4)
            val coordinator = startWithFlow(shared, FeaturePackScope.CHAT, "chat")
            shared.emit(repairPrompt())
            shared.emit(
                repairPrompt(
                    reason = PackRepairReason.FILES_MISSING_OR_INVALID,
                    errorMessage = null,
                ).copy(
                    isDownloadInProgress = true,
                    evidence =
                        PackRepairEvidence.create(
                            missingOrInvalidFileNames = listOf("gemma-4.litertlm"),
                        ),
                ),
            )
            runCurrent()

            assertEquals(1, telemetryPort.emittedOperationOutcomes.size)
            assertEquals(OperationErrorType.SHA256_MISMATCH, telemetryPort.emittedOperationOutcomes.single().errorType)
            assertTrue(coordinator.prompt.value?.isDownloadInProgress == true)
        }

    @Test
    fun `repair failure with hash evidence emits bounded sha mismatch outcome`() =
        runTest {
            val appScope = TestScope()
            val fake = FakeInFeatureOptionalPackUseCases()
            val coordinator =
                coordinator(fake.bundleWithFlow(fake.promptFlow), realHandler(appScope)).also {
                    it.start(backgroundScope, FeaturePackScope.CHAT, "chat")
                }
            fake.promptFlow.value = repairPrompt()
            runCurrent()
            fake.repairFailure = IllegalStateException("boom")
            telemetryPort.emittedOperationOutcomes.clear()

            coordinator.onRepair(this)
            advanceUntilIdle()
            appScope.advanceUntilIdle()

            val outcome = telemetryPort.emittedOperationOutcomes.single()
            assertEquals("chat.optional_pack.repair", outcome.operationName)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.SHA256_MISMATCH, outcome.errorType)
            assertEquals("pack_action_failed;pack=asset:gemma-4.litertlm;action=repair", outcome.errorMessage)
        }

    @Test
    fun `repair failure from provided inference maps http status over hash evidence`() =
        runTest {
            val appScope = TestScope()
            val fake = FakeInFeatureOptionalPackUseCases()
            val coordinator =
                coordinator(fake.bundleWithFlow(fake.promptFlow), realHandler(appScope)).also {
                    it.start(backgroundScope, FeaturePackScope.CHAT, "chat")
                }
            fake.promptFlow.value = repairPrompt()
            runCurrent()
            fake.repairFailure = ProvidedInferenceException.Upstream(500, "x")
            telemetryPort.emittedOperationOutcomes.clear()

            coordinator.onRepair(this)
            advanceUntilIdle()
            appScope.advanceUntilIdle()

            val outcome = telemetryPort.emittedOperationOutcomes.single()
            assertEquals(OperationErrorType.HTTP_5XX, outcome.errorType)
            assertEquals("pack_action_failed;pack=asset:gemma-4.litertlm;action=repair", outcome.errorMessage)
        }

    @Test
    fun `repair failure from stream-ended provided inference falls through to hash evidence`() =
        runTest {
            val appScope = TestScope()
            val fake = FakeInFeatureOptionalPackUseCases()
            val coordinator =
                coordinator(fake.bundleWithFlow(fake.promptFlow), realHandler(appScope)).also {
                    it.start(backgroundScope, FeaturePackScope.CHAT, "chat")
                }
            fake.promptFlow.value = repairPrompt()
            runCurrent()
            fake.repairFailure = ProvidedInferenceException.StreamEndedUnexpectedly()
            telemetryPort.emittedOperationOutcomes.clear()

            coordinator.onRepair(this)
            advanceUntilIdle()
            appScope.advanceUntilIdle()

            val outcome = telemetryPort.emittedOperationOutcomes.single()
            assertEquals(OperationErrorType.SHA256_MISMATCH, outcome.errorType)
            assertEquals("pack_action_failed;pack=asset:gemma-4.litertlm;action=repair", outcome.errorMessage)
        }

    @Test
    fun `download failure with hash evidence emits resource not found outcome`() =
        runTest {
            val appScope = TestScope()
            val fake = FakeInFeatureOptionalPackUseCases()
            val coordinator =
                coordinator(fake.bundleWithFlow(fake.promptFlow), realHandler(appScope)).also {
                    it.start(backgroundScope, FeaturePackScope.CHAT, "chat")
                }
            fake.promptFlow.value = repairPrompt()
            runCurrent()
            fake.startDownloadFailure = IllegalStateException("boom")
            telemetryPort.emittedOperationOutcomes.clear()

            coordinator.onDownload(this)
            advanceUntilIdle()
            appScope.advanceUntilIdle()

            val outcome = telemetryPort.emittedOperationOutcomes.single()
            assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, outcome.errorType)
            assertEquals("pack_action_failed;pack=asset:gemma-4.litertlm;action=download", outcome.errorMessage)
        }

    @Test
    fun `unassign failure without hash evidence emits resource not found outcome`() =
        runTest {
            val appScope = TestScope()
            val fake = FakeInFeatureOptionalPackUseCases()
            val coordinator =
                coordinator(fake.bundleWithFlow(fake.promptFlow), realHandler(appScope)).also {
                    it.start(backgroundScope, FeaturePackScope.CHAT, "chat")
                }
            fake.promptFlow.value =
                repairPrompt(reason = PackRepairReason.FILES_MISSING_OR_INVALID, errorMessage = null)
            runCurrent()
            fake.unassignFailure = IllegalStateException("boom")
            telemetryPort.emittedOperationOutcomes.clear()

            coordinator.onUnassign(this)
            advanceUntilIdle()
            appScope.advanceUntilIdle()

            val outcome = telemetryPort.emittedOperationOutcomes.single()
            assertEquals("chat.optional_pack.unassign", outcome.operationName)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, outcome.errorType)
            assertEquals("pack_action_failed;pack=asset:gemma-4.litertlm;action=unassign", outcome.errorMessage)
        }

    @Test
    fun `pack action cancellation emits no outcome`() =
        runTest {
            val appScope = TestScope()
            val fake = FakeInFeatureOptionalPackUseCases()
            val coordinator =
                coordinator(fake.bundleWithFlow(fake.promptFlow), realHandler(appScope)).also {
                    it.start(backgroundScope, FeaturePackScope.CHAT, "chat")
                }
            fake.promptFlow.value = repairPrompt()
            runCurrent()
            fake.repairFailure = CancellationException("cancelled")
            telemetryPort.emittedOperationOutcomes.clear()

            coordinator.onRepair(this)
            advanceUntilIdle()
            appScope.advanceUntilIdle()

            assertTrue(telemetryPort.emittedOperationOutcomes.isEmpty())
        }

    @Test
    fun `cancellation during emit records no outcome and logs no warning`() =
        runTest {
            telemetryPort.emitFailure = CancellationException("cancelled")
            val shared = MutableSharedFlow<InFeatureOptionalPackPrompt?>(extraBufferCapacity = 4)
            val coordinator = startWithFlow(shared, FeaturePackScope.CHAT, "chat")
            shared.emit(repairPrompt())
            runCurrent()

            assertTrue(telemetryPort.emittedOperationOutcomes.isEmpty())
            assertTrue(loggingPort.warningCalls.isEmpty())
        }

    @Test
    fun `emit failure logs a warning, sets UI, and does not retry for the same pack`() =
        runTest {
            telemetryPort.emitFailure = IllegalStateException("outbox down")
            val shared = MutableSharedFlow<InFeatureOptionalPackPrompt?>(extraBufferCapacity = 4)
            val coordinator = startWithFlow(shared, FeaturePackScope.CHAT, "chat")
            shared.emit(repairPrompt())
            runCurrent()

            assertTrue(telemetryPort.emittedOperationOutcomes.isEmpty())
            assertEquals(InFeaturePackOfferKindUi.REPAIR_PACK, coordinator.prompt.value?.kind)
            assertEquals(1, loggingPort.warningCalls.size)
            assertEquals("InFeatureOptionalPackCoordinator", loggingPort.warningCalls.single().first)

            telemetryPort.emitFailure = null
            shared.emit(repairPrompt())
            runCurrent()

            assertTrue(telemetryPort.emittedOperationOutcomes.isEmpty())
            assertEquals(1, loggingPort.warningCalls.size)
        }
}
