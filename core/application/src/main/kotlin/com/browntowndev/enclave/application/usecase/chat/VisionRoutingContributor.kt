package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.repository.ActiveModelProviderPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.domain.model.chat.selectLatestImageBearingUserMessage
import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * Local lane: resolves the turn's image target and vision routing
 * (DIRECT/TOOL/NONE) from local message storage and the active model
 * configurations. Runs before any external dispatch; resolution
 * failures propagate as they did inline in the preparer.
 */
class VisionRoutingContributor(
    private val activeModelProvider: ActiveModelProviderPort,
    private val messageRepository: MessagePort,
) : TurnContextContributor {
    override val lane: TurnContextLane = TurnContextLane.LOCAL

    override suspend fun contribute(context: TurnContext): TurnContextContribution {
        val visionConfig = activeModelProvider.getActiveConfiguration(ModelType.VISION)
        // Only a caller-supplied snapshot switches resolution to in-memory;
        // standalone callers keep the repository reads exactly as before.
        val historyMessages = context.historyMessages
        val resolvedImageTarget =
            if (historyMessages != null) {
                selectLatestImageBearingUserMessage(
                    currentUserMessage = historyMessages.firstOrNull { it.id == context.userMessageId },
                    history = historyMessages,
                    currentUserMessageId = context.userMessageId,
                )
            } else {
                messageRepository.resolveLatestImageBearingUserMessage(
                    chatId = context.chatId,
                    currentUserMessageId = context.userMessageId,
                )
            }
        val activeVisionCapable = context.config?.isMultimodal == true
        val apiVisionConfigured = visionConfig?.isLocal == false && visionConfig.isMultimodal
        val hasImageContext = resolvedImageTarget != null
        val imageHandling =
            when {
                hasImageContext && activeVisionCapable -> ChatImageHandling.DIRECT
                hasImageContext && apiVisionConfigured && !activeVisionCapable -> ChatImageHandling.TOOL
                else -> ChatImageHandling.NONE
            }
        return VisionContribution(
            resolvedImageTarget = resolvedImageTarget,
            imageHandling = imageHandling,
        )
    }
}
