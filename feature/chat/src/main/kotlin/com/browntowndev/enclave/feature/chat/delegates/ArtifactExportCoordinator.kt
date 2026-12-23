package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.domain.model.artifact.ArtifactExportDestination
import com.browntowndev.enclave.domain.model.artifact.ArtifactExportFormat
import com.browntowndev.enclave.domain.model.artifact.ArtifactExportOutcome
import com.browntowndev.enclave.domain.model.artifact.ExportArtifactDocumentsCommand
import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.usecase.artifact.ExportArtifactDocumentsUseCase
import com.browntowndev.enclave.application.usecase.chat.ChatUseCases
import com.browntowndev.enclave.application.usecase.chat.UpdateArtifactExportPreferenceUseCase
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.browntowndev.enclave.feature.chat.ArtifactCardUiModel
import com.browntowndev.enclave.feature.chat.ArtifactExportSheetState
import com.browntowndev.enclave.feature.chat.ArtifactExportWizardStep
import com.browntowndev.enclave.feature.chat.WizardExportDestination
import com.browntowndev.enclave.feature.chat.WizardExportFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

/** Presentation controller (ENC-525): export wizard state; document export behind ExportArtifactDocumentsUseCase, message lookup via ChatUseCases, preference persistence via UpdateArtifactExportPreferenceUseCase. */
class ArtifactExportCoordinator
    @Inject
    constructor(
        private val chatUseCases: ChatUseCases,
        private val updateArtifactExportPreferenceUseCase: UpdateArtifactExportPreferenceUseCase,
        private val exportArtifactDocumentsUseCase: ExportArtifactDocumentsUseCase,
        private val loggingPort: LoggingPort,
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        private val clock: Clock,
    ) {
        private val _artifactExportSheet = MutableStateFlow<ArtifactExportSheetState>(ArtifactExportSheetState.Hidden)
        val artifactExportSheet: StateFlow<ArtifactExportSheetState> = _artifactExportSheet.asStateFlow()

        private val _artifactExportMessages = Channel<String>(Channel.BUFFERED)
        val artifactExportMessages: Flow<String> = _artifactExportMessages.receiveAsFlow()

        fun onArtifactCardClick(
            messageId: MessageId,
            card: ArtifactCardUiModel,
        ) {
            _artifactExportSheet.value =
                ArtifactExportSheetState.Visible(
                    messageId = messageId.value,
                    artifactId = card.artifactId,
                    title = card.title,
                    step = ArtifactExportWizardStep.CHOOSE_FORMAT,
                    selectedFormat = null,
                    selectedDestination = null,
                    isExporting = false,
                    documentJson = card.documentJson,
                )
        }

        fun dismissArtifactExportSheet() {
            _artifactExportSheet.value = ArtifactExportSheetState.Hidden
        }

        fun onArtifactExportSelectFormat(format: WizardExportFormat) {
            val visible = _artifactExportSheet.value as? ArtifactExportSheetState.Visible ?: return
            _artifactExportSheet.value = visible.copy(selectedFormat = format, errorMessage = null)
        }

        fun onArtifactExportSelectDestination(destination: WizardExportDestination) {
            val visible = _artifactExportSheet.value as? ArtifactExportSheetState.Visible ?: return
            _artifactExportSheet.value = visible.copy(selectedDestination = destination, errorMessage = null)
        }

        fun onArtifactExportWizardBack() {
            when (val sheet = _artifactExportSheet.value) {
                is ArtifactExportSheetState.Visible -> {
                    when (sheet.step) {
                        ArtifactExportWizardStep.CHOOSE_DESTINATION -> {
                            _artifactExportSheet.value =
                                sheet.copy(
                                    step = ArtifactExportWizardStep.CHOOSE_FORMAT,
                                    selectedDestination = null,
                                    errorMessage = null,
                                )
                        }
                        ArtifactExportWizardStep.CHOOSE_FORMAT -> dismissArtifactExportSheet()
                    }
                }
                else -> Unit
            }
        }

        fun onArtifactExportWizardNext() {
            val visible = _artifactExportSheet.value as? ArtifactExportSheetState.Visible ?: return
            if (visible.selectedFormat == null) return
            _artifactExportSheet.value =
                visible.copy(step = ArtifactExportWizardStep.CHOOSE_DESTINATION, errorMessage = null)
        }

        fun onConfirmArtifactExport(
            scope: CoroutineScope,
            currentChatId: ChatId?,
            initialChatId: ChatId?,
        ) {
            val visible = _artifactExportSheet.value as? ArtifactExportSheetState.Visible ?: return
            if (visible.selectedFormat == null || visible.selectedDestination == null) return
            scope.launch {
                runArtifactExport(visible, currentChatId, initialChatId)
            }
        }

        private class ExportAttempt {
            var outcomeEmitted: Boolean = false
        }

        private suspend fun runArtifactExport(
            visible: ArtifactExportSheetState.Visible,
            currentChatId: ChatId?,
            initialChatId: ChatId?,
        ) {
            _artifactExportSheet.update { prev ->
                (prev as? ArtifactExportSheetState.Visible)?.copy(
                    isExporting = true,
                    errorMessage = null,
                ) ?: prev
            }
            val startedMs = clock.currentTimeMillis()
            val attempt = ExportAttempt()
            try {
                performExport(visible, currentChatId, initialChatId, startedMs, attempt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (!attempt.outcomeEmitted) emitExportOutcome(startedMs, success = false)
                loggingPort.error(TAG, "Artifact export failed", e)
                showArtifactExportError(e.message ?: "Export failed")
            }
        }

        private suspend fun performExport(
            visible: ArtifactExportSheetState.Visible,
            currentChatId: ChatId?,
            initialChatId: ChatId?,
            startedMs: Long,
            attempt: ExportAttempt,
        ) {
            val documentJson =
                resolveExportDocumentJson(visible, currentChatId, initialChatId)
                    ?: run {
                        showArtifactExportError("Chat is not ready. Try again in a moment.")
                        return
                    }
            if (documentJson.isBlank()) {
                showArtifactExportError("Document is still generating. Try again in a moment.")
                return
            }
            val format = exportFormatFor(visible.selectedFormat)
            val destination = exportDestinationFor(visible.selectedDestination)
            val result =
                exportArtifactDocumentsUseCase(
                    ExportArtifactDocumentsCommand(
                        documentJson = documentJson,
                        baseTitle = visible.title.ifBlank { "artifact" },
                        format = format,
                        destination = destination,
                    ),
                )
            result
                .onSuccess { outcome ->
                    handleExportSuccess(visible, format, startedMs, attempt, outcome)
                }.onFailure { error ->
                    handleExportFailure(startedMs, attempt, error)
                }
        }

        private fun exportFormatFor(format: WizardExportFormat?): ArtifactExportFormat =
            when (format) {
                WizardExportFormat.PDF -> ArtifactExportFormat.PDF
                WizardExportFormat.WORD -> ArtifactExportFormat.WORD
                WizardExportFormat.BOTH -> ArtifactExportFormat.BOTH
                null -> ArtifactExportFormat.PDF
            }

        private fun exportDestinationFor(destination: WizardExportDestination?): ArtifactExportDestination =
            when (destination) {
                WizardExportDestination.SHARE -> ArtifactExportDestination.SHARE
                WizardExportDestination.DOWNLOAD -> ArtifactExportDestination.DOWNLOAD
                null -> ArtifactExportDestination.SHARE
            }

        private suspend fun handleExportSuccess(
            visible: ArtifactExportSheetState.Visible,
            format: ArtifactExportFormat,
            startedMs: Long,
            attempt: ExportAttempt,
            outcome: ArtifactExportOutcome,
        ) {
            attempt.outcomeEmitted = true
            emitExportOutcome(startedMs, success = true)
            emitOutcomeMessage(outcome)
            persistFormatPreferenceIfNeeded(visible.artifactId, format)
            dismissArtifactExportSheet()
        }

        private suspend fun handleExportFailure(
            startedMs: Long,
            attempt: ExportAttempt,
            error: Throwable,
        ) {
            attempt.outcomeEmitted = true
            emitExportOutcome(startedMs, success = false)
            loggingPort.error(TAG, "Artifact export failed", error)
            showArtifactExportError(error.message ?: "Export failed")
        }

        /**
         * Emits the single operation outcome for one export attempt
         * (ENC-843), exactly once: the success/failure callbacks set the
         * emitted flag before calling this, and the catch-Throwable path
         * emits only when neither callback ran. Expected business
         * failures (generation/save/share) stay EXPECTED with a bounded
         * token; emission failure degrades to a local warning.
         */
        private suspend fun emitExportOutcome(
            startedMs: Long,
            success: Boolean,
        ) {
            val nowMs = clock.currentTimeMillis()
            val outcome =
                if (success) {
                    OperationOutcome(
                        eventId = UUID.randomUUID().toString(),
                        timestampMs = nowMs,
                        operationName = OPERATION_NAME,
                        outcome = OperationOutcomeKind.SUCCESS,
                        latencyMs = (nowMs - startedMs).coerceAtLeast(0L),
                    )
                } else {
                    OperationOutcome(
                        eventId = UUID.randomUUID().toString(),
                        timestampMs = nowMs,
                        operationName = OPERATION_NAME,
                        outcome = OperationOutcomeKind.FAILURE,
                        failureClass = FailureClassification.EXPECTED,
                        errorType = OperationErrorType.UNKNOWN,
                        errorMessage = "export_failed",
                        latencyMs = (nowMs - startedMs).coerceAtLeast(0L),
                    )
                }
            suspendRunCatching {
                emitOperationOutcomeUseCase(outcome)
            }.exceptionOrNull()?.let { failure ->
                loggingPort.warning(
                    TAG,
                    "Failed to emit artifact export outcome: ${failure::class.simpleName}",
                )
            }
        }

        suspend fun persistArtifactExportPreference(
            artifactId: String,
            format: MimeType,
        ) {
            withContext(Dispatchers.IO) {
                updateArtifactExportPreferenceUseCase(artifactId = artifactId, format = format)
            }
        }

        private suspend fun resolveExportDocumentJson(
            visible: ArtifactExportSheetState.Visible,
            currentChatId: ChatId?,
            initialChatId: ChatId?,
        ): String? {
            if (visible.documentJson.isNotBlank()) {
                return visible.documentJson
            }
            val chatId = currentChatId ?: initialChatId ?: return null
            return suspendRunCatching {
                chatUseCases.getChat(chatId)
                    .first()
                    .firstOrNull { message -> message.id.value == visible.messageId }
                    ?.content
                    ?.artifacts
                    ?.firstOrNull { artifact -> artifact.artifactId == visible.artifactId }
                    ?.content
                    .orEmpty()
            }.getOrDefault("")
        }

        private suspend fun showArtifactExportError(message: String) {
            _artifactExportMessages.send(message)
            _artifactExportSheet.update { prev ->
                (prev as? ArtifactExportSheetState.Visible)?.copy(
                    isExporting = false,
                    errorMessage = message,
                ) ?: prev
            }
        }

        private suspend fun emitOutcomeMessage(outcome: ArtifactExportOutcome) {
            when (outcome) {
                is ArtifactExportOutcome.Shared ->
                    _artifactExportMessages.send(
                        "Share sheet opened for ${outcome.fileCount} file(s).",
                    )
                is ArtifactExportOutcome.Downloaded ->
                    _artifactExportMessages.send(
                        "Saved to Downloads: ${outcome.savedDisplayNames.joinToString()}",
                    )
            }
        }

        private suspend fun persistFormatPreferenceIfNeeded(
            artifactId: String,
            format: ArtifactExportFormat,
        ) {
            when (format) {
                ArtifactExportFormat.PDF -> persistArtifactExportPreference(artifactId, MimeType.PDF)
                ArtifactExportFormat.WORD -> persistArtifactExportPreference(artifactId, MimeType.WORD)
                ArtifactExportFormat.BOTH -> Unit
            }
        }

        private companion object {
            private const val TAG = "ArtifactExportCoordinator"
            const val OPERATION_NAME = "chat.export.artifacts"
        }
    }
