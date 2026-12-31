package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Turn-end CAC artifact pull (ENC-1357): when a completed assistant turn
 * used CAC coding tools, pull the bound session's artifacts while the
 * session stays alive for the next turn. A turn without a coding tool
 * call pulls nothing.
 *
 * Membership uses the FULL [ToolDefinition.CODING_TOOL_NAME_SET], not
 * the executor-backed subset: a start-session-only turn still pulls,
 * and the pull is a harmless empty list call when the daemon outbox is
 * empty. Gating on the executor subset would skip the pull on the turn
 * that binds a session and may already have produced files through
 * gate-handled tools.
 */
@Singleton
class PullCacArtifactsAfterTurnUseCase
    @Inject
    constructor(
        private val lifecyclePort: CacSessionLifecyclePort,
        private val messagePort: MessagePort,
    ) {
        suspend operator fun invoke(
            chatId: ChatId,
            originMessageId: MessageId,
        ) {
            val message = messagePort.getMessageById(originMessageId) ?: return
            if (message.chatId != chatId) return
            val usedCodingTool =
                message.transcriptSegments
                    .filterIsInstance<MessageTranscriptSegment.ToolCalls>()
                    .flatMap { it.calls }
                    .any { it.toolName in ToolDefinition.CODING_TOOL_NAME_SET }
            if (!usedCodingTool) return
            lifecyclePort.pullArtifactsAfterTurn(chatId.value, originMessageId)
        }
    }
