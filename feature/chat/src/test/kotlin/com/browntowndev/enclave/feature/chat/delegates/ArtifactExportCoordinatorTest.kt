package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.usecase.chat.UpdateArtifactExportPreferenceUseCase
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.ui.error.OperationOutcomeEmitter
import com.browntowndev.enclave.domain.model.artifact.ArtifactExportOutcome
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.SystemClock
import com.browntowndev.enclave.feature.chat.FakeChatUseCases
import com.browntowndev.enclave.feature.chat.FakeExportArtifactDocumentsUseCase
import com.browntowndev.enclave.feature.chat.ArtifactCardUiModel
import com.browntowndev.enclave.feature.chat.ArtifactExportSheetState
import com.browntowndev.enclave.feature.chat.ArtifactExportWizardStep
import com.browntowndev.enclave.feature.chat.WizardExportDestination
import com.browntowndev.enclave.feature.chat.WizardExportFormat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/**
 * ENC-843: the export coordinator is the single emission boundary for
 * `chat.export.artifacts` (its only caller of the export use case), so
 * each confirm emits exactly one outcome.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainDispatcherRule::class)
class ArtifactExportCoordinatorTest {
    private val loggingPort = FakeLoggingPort()
    private val telemetryEventPort = FakeTelemetryEventPort()
    private val exportUseCase = FakeExportArtifactDocumentsUseCase()
    private val coordinator =
        ArtifactExportCoordinator(
            chatUseCases = FakeChatUseCases(),
            updateArtifactExportPreferenceUseCase =
                UpdateArtifactExportPreferenceUseCase(FakeChatPort()),
            exportArtifactDocumentsUseCase = exportUseCase,
            loggingPort = loggingPort,
            operationOutcomeEmitter =
                OperationOutcomeEmitter(
                    EmitOperationOutcomeUseCase(telemetryEventPort),
                    SystemClock(),
                    loggingPort,
                ),
            clock = SystemClock(),
        )

    private fun showExportSheet() {
        coordinator.onArtifactCardClick(
            messageId = MessageId("msg-1"),
            card =
                ArtifactCardUiModel(
                    artifactId = "artifact-1",
                    title = "Report",
                    documentJson = """{"title":"Report"}""",
                    badgeLabel = "",
                    subtitle = "",
                    ctaLabel = "",
                ),
        )
        coordinator.onArtifactExportSelectFormat(WizardExportFormat.BOTH)
        coordinator.onArtifactExportSelectDestination(WizardExportDestination.DOWNLOAD)
    }

    private fun showBlankExportSheet() {
        coordinator.onArtifactCardClick(
            messageId = MessageId("msg-1"),
            card =
                ArtifactCardUiModel(
                    artifactId = "artifact-1",
                    title = "Report",
                    documentJson = "",
                    badgeLabel = "",
                    subtitle = "",
                    ctaLabel = "",
                ),
        )
        coordinator.onArtifactExportSelectFormat(WizardExportFormat.BOTH)
        coordinator.onArtifactExportSelectDestination(WizardExportDestination.DOWNLOAD)
    }

    @Test
    fun `successful export emits exactly one SUCCESS outcome and dismisses sheet`() =
        runTest {
            exportUseCase.result =
                Result.success(ArtifactExportOutcome.Downloaded(listOf("Report.pdf")))
            showExportSheet()

            coordinator.onConfirmArtifactExport(
                scope = this,
                currentChatId = ChatId("chat-1"),
                initialChatId = null,
            )
            advanceUntilIdle()

            val outcomes = telemetryEventPort.emittedOperationOutcomes
            assertEquals(1, outcomes.size)
            val outcome = outcomes.single()
            assertEquals("chat.export.artifacts", outcome.operationName)
            assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
            assertEquals(null, outcome.failureClass)
            assertEquals(null, outcome.errorType)
            assertTrue(coordinator.artifactExportSheet.value is ArtifactExportSheetState.Hidden)
            assertEquals(1, exportUseCase.calls.size)
        }

    @Test
    fun `failed export emits exactly one EXPECTED failure and keeps sheet error`() =
        runTest {
            exportUseCase.result = Result.failure(IllegalStateException("docgen exploded in /secret/path"))
            showExportSheet()

            coordinator.onConfirmArtifactExport(
                scope = this,
                currentChatId = ChatId("chat-1"),
                initialChatId = null,
            )
            advanceUntilIdle()

            val outcomes = telemetryEventPort.emittedOperationOutcomes
            assertEquals(1, outcomes.size)
            val outcome = outcomes.single()
            assertEquals("chat.export.artifacts", outcome.operationName)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.UNKNOWN, outcome.errorType)
            assertEquals("export_failed", outcome.errorMessage)
            val sheet = coordinator.artifactExportSheet.value as ArtifactExportSheetState.Visible
            assertEquals(ArtifactExportWizardStep.CHOOSE_FORMAT, sheet.step)
            assertTrue(sheet.errorMessage != null)
        }

    @Test
    fun `telemetry emit failure warns locally and export still completes`() =
        runTest {
            telemetryEventPort.emitFailure = IllegalStateException("db exploded")
            exportUseCase.result =
                Result.success(ArtifactExportOutcome.Downloaded(listOf("Report.pdf")))
            showExportSheet()

            coordinator.onConfirmArtifactExport(
                scope = this,
                currentChatId = ChatId("chat-1"),
                initialChatId = null,
            )
            advanceUntilIdle()

            assertTrue(telemetryEventPort.emittedOperationOutcomes.isEmpty())
            assertEquals(1, loggingPort.warningCalls.size)
            assertTrue(coordinator.artifactExportSheet.value is ArtifactExportSheetState.Hidden)
        }

    @Test
    fun `document not ready emits exactly one EXPECTED outcome and skips export`() =
        runTest {
            showBlankExportSheet()

            coordinator.onConfirmArtifactExport(
                scope = this,
                currentChatId = null,
                initialChatId = null,
            )
            advanceUntilIdle()

            val outcomes = telemetryEventPort.emittedOperationOutcomes
            assertEquals(1, outcomes.size)
            val outcome = outcomes.single()
            assertEquals("chat.export.artifacts", outcome.operationName)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, outcome.errorType)
            assertEquals("document_not_ready", outcome.errorMessage)
            assertTrue(exportUseCase.calls.isEmpty())
            val sheet = coordinator.artifactExportSheet.value as ArtifactExportSheetState.Visible
            assertEquals("Chat is not ready. Try again in a moment.", sheet.errorMessage)
            assertEquals(false, sheet.isExporting)
        }

    @Test
    fun `document still generating emits exactly one EXPECTED outcome and skips export`() =
        runTest {
            showBlankExportSheet()

            coordinator.onConfirmArtifactExport(
                scope = this,
                currentChatId = ChatId("chat-1"),
                initialChatId = null,
            )
            advanceUntilIdle()

            val outcomes = telemetryEventPort.emittedOperationOutcomes
            assertEquals(1, outcomes.size)
            val outcome = outcomes.single()
            assertEquals("chat.export.artifacts", outcome.operationName)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.VALIDATION_FAILED, outcome.errorType)
            assertEquals("document_still_generating", outcome.errorMessage)
            assertTrue(exportUseCase.calls.isEmpty())
            val sheet = coordinator.artifactExportSheet.value as ArtifactExportSheetState.Visible
            assertEquals("Document is still generating. Try again in a moment.", sheet.errorMessage)
            assertEquals(false, sheet.isExporting)
        }
}
