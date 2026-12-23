package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.chat.MessageId

/**
 * Artifact export events split out of [ChatViewModel] so the class stays under the TooManyFunctions
 * threshold (ENC-1031).
 */

fun ChatViewModel.onArtifactCardClick(
    messageId: MessageId,
    card: ArtifactCardUiModel,
) {
    artifactExportCoordinator.onArtifactCardClick(messageId, card)
}

fun ChatViewModel.dismissArtifactExportSheet() = artifactExportCoordinator.dismissArtifactExportSheet()

fun ChatViewModel.onArtifactExportSelectFormat(format: WizardExportFormat) = artifactExportCoordinator.onArtifactExportSelectFormat(format)

fun ChatViewModel.onArtifactExportSelectDestination(destination: WizardExportDestination) =
    artifactExportCoordinator.onArtifactExportSelectDestination(destination)

fun ChatViewModel.onArtifactExportWizardBack() = artifactExportCoordinator.onArtifactExportWizardBack()

fun ChatViewModel.onArtifactExportWizardNext() = artifactExportCoordinator.onArtifactExportWizardNext()

fun ChatViewModel.onConfirmArtifactExport() {
    artifactExportCoordinator.onConfirmArtifactExport(
        scope = vmScope,
        currentChatId = inferenceOrchestrator.currentChatId.value,
        initialChatId = initialChatId,
    )
}
