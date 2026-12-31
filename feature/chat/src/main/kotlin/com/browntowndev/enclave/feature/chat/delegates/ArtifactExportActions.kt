package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.feature.chat.ArtifactCardUiModel
import com.browntowndev.enclave.feature.chat.ChatInputDeps
import com.browntowndev.enclave.feature.chat.ChatSessionDeps
import com.browntowndev.enclave.feature.chat.WizardExportDestination
import com.browntowndev.enclave.feature.chat.WizardExportFormat
import kotlinx.coroutines.CoroutineScope

/**
 * Artifact export wizard actions for
 * [com.browntowndev.enclave.feature.chat.ChatViewModel] (ENC-1395). Wizard state
 * lives in [ArtifactExportCoordinator]; this class holds the chat-id
 * fallback glue for the confirm action.
 */
class ArtifactExportActions(
    private val sessionDeps: ChatSessionDeps,
    private val inputDeps: ChatInputDeps,
    private val scope: CoroutineScope,
    private val initialChatIdProvider: () -> ChatId?,
) {
    private val artifactExportCoordinator: ArtifactExportCoordinator
        get() = sessionDeps.artifactExportCoordinator

    private val inferenceOrchestrator: InferenceOrchestrator
        get() = inputDeps.inferenceOrchestrator

    fun onArtifactCardClick(
        messageId: MessageId,
        card: ArtifactCardUiModel,
    ) {
        artifactExportCoordinator.onArtifactCardClick(messageId, card)
    }

    fun dismissArtifactExportSheet() = artifactExportCoordinator.dismissArtifactExportSheet()

    fun onArtifactExportSelectFormat(format: WizardExportFormat) =
        artifactExportCoordinator.onArtifactExportSelectFormat(format)

    fun onArtifactExportSelectDestination(destination: WizardExportDestination) =
        artifactExportCoordinator.onArtifactExportSelectDestination(destination)

    fun onArtifactExportWizardBack() = artifactExportCoordinator.onArtifactExportWizardBack()

    fun onArtifactExportWizardNext() = artifactExportCoordinator.onArtifactExportWizardNext()

    fun onConfirmArtifactExport() {
        artifactExportCoordinator.onConfirmArtifactExport(
            scope = scope,
            currentChatId = inferenceOrchestrator.currentChatId.value,
            initialChatId = initialChatIdProvider(),
        )
    }
}
