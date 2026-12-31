package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.cac.NoopCacSessionLifecyclePort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatSummary
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.MessageVisionAnalysis
import com.browntowndev.enclave.domain.model.chat.ResolvedImageTarget
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Turn-end CAC artifact pull (ENC-1357): when a successfully completed
 * assistant turn used CAC coding tools, pull the bound session's artifacts
 * while the session stays alive for the next turn. A turn without a coding
 * tool call pulls nothing, and neither do failed, blocked, cancelled, or
 * interrupted turns: their terminal state must never trigger a pull.
 *
 * Membership uses the FULL [ToolDefinition.CODING_TOOL_NAME_SET], not
 * the executor-backed subset: a start-session-only turn still pulls,
 * and the pull is a harmless empty list call when the daemon outbox is
 * empty. Gating on the executor subset would skip the pull on the turn
 * that binds a session and may already have produced files through
 * gate-handled tools.
 *
 * The persisted message is the default evidence source. When the caller
 * passes [terminalSnapshot] (the in-memory terminal state of the
 * producing message), the snapshot decides instead: a finished turn
 * whose save failed ([TurnOutcome.NotSaved]) leaves only a PROCESSING
 * placeholder row with no transcript, so the persisted read would miss
 * the coding-tool evidence and silently skip the pull (and its
 * backstop enqueue). Failed/blocked snapshots still never pull.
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
            terminalSnapshot: MessageSnapshot? = null,
        ) {
            val usedCodingTool =
                if (terminalSnapshot != null && terminalSnapshot.messageId == originMessageId) {
                    if (!terminalSnapshot.isSuccessfulTerminal()) return
                    usedCodingTool(terminalSnapshot.transcriptSegments)
                } else {
                    val message = messagePort.getMessageById(originMessageId) ?: return
                    if (message.chatId != chatId) return
                    if (!message.isSuccessfulTerminal()) return
                    usedCodingTool(message.transcriptSegments)
                }
            if (!usedCodingTool) return
            lifecyclePort.pullArtifactsAfterTurn(chatId.value, originMessageId)
        }

        companion object {
            /** Inert pull with no lifecycle behind it; see [NoopCacSessionLifecyclePort]. */
            fun inactive(): PullCacArtifactsAfterTurnUseCase =
                PullCacArtifactsAfterTurnUseCase(NoopCacSessionLifecyclePort, NoopPullMessagePort)
        }
    }

/**
 * Persisted success predicate (ENC-1357): only a Finished row counts.
 * Failed and blocked turns persist as FAILED with a [Message.failureKind]
 * code (blocked maps to a TOOL_BLOCKED failure), cancelled turns as
 * CANCELLED, so COMPLETE with no failure kind is the successful shape.
 * The in-memory accumulator reads COMPLETE even for failed turns, which
 * is why the persisted state — never accumulator completeness — gates.
 */
private fun Message.isSuccessfulTerminal(): Boolean =
    messageState == MessageState.COMPLETE && failureKind == null

/**
 * In-memory terminal success predicate (ENC-1357). The stamped
 * [TurnPhase] wins when present: Finished and NotSaved (generation
 * finished, save failed) count as success; Failed (blocked turns map
 * here as TOOL_BLOCKED), Cancelled, and Interrupted never do. Without a
 * phase, any failure evidence vetoes the pull, and success requires a
 * COMPLETE state or the completed-but-not-saved flag.
 */
private fun MessageSnapshot.isSuccessfulTerminal(): Boolean {
    val outcome = (turnPhase as? TurnPhase.Terminal)?.outcome
    return when (outcome) {
        is TurnOutcome.Failed, is TurnOutcome.Cancelled, is TurnOutcome.Interrupted -> false
        is TurnOutcome.Finished, is TurnOutcome.NotSaved -> true
        null -> {
            val failedEvidence =
                failureKind != null || failureErrorCategory != null || failureKindCode != null
            !failedEvidence && (completedButNotSaved || messageState == MessageState.COMPLETE)
        }
    }
}

private fun usedCodingTool(segments: List<MessageTranscriptSegment>): Boolean =
    segments
        .filterIsInstance<MessageTranscriptSegment.ToolCalls>()
        .flatMap { it.calls }
        .any { it.toolName in ToolDefinition.CODING_TOOL_NAME_SET }

/** No-op message reads for the inert pull; the noop lifecycle never pulls anyway. */
// ENC-1432 (TooManyFunctions): noop double: the method set mirrors MessagePort, which it stands in for
@Suppress("TooManyFunctions")
private object NoopPullMessagePort : MessagePort {
    override suspend fun saveMessage(message: Message): MessageId = message.id

    override suspend fun saveEmbedding(
        messageId: MessageId,
        embedding: FloatArray,
    ) = Unit

    override suspend fun searchSimilarMessages(
        queryVector: FloatArray,
        limit: Int,
    ): List<MessageId> = emptyList()

    override suspend fun getMessageById(id: MessageId): Message? = null

    override suspend fun getMessagesForChat(chatId: ChatId): List<Message> = emptyList()

    override suspend fun saveVisionAnalysis(
        userMessageId: MessageId,
        imageUri: String,
        promptText: String,
        analysisText: String,
        modelType: ModelType,
    ) = Unit

    override suspend fun getVisionAnalysesForMessages(userMessageIds: List<MessageId>): Map<MessageId, List<MessageVisionAnalysis>> =
        emptyMap()

    override suspend fun resolveLatestImageBearingUserMessage(
        chatId: ChatId,
        currentUserMessageId: MessageId,
    ): ResolvedImageTarget? = null

    override suspend fun searchMessagesInChat(
        chatId: ChatId,
        queryVector: FloatArray,
        limit: Int,
    ): List<Message> = emptyList()

    override suspend fun searchMessagesAcrossChats(
        queryVector: FloatArray,
        limit: Int,
    ): List<Message> = emptyList()

    override suspend fun getMessagesAround(
        chatId: ChatId,
        timestamp: Long,
        before: Int,
        after: Int,
    ): List<Message> = emptyList()

    override suspend fun getChatSummary(chatId: ChatId): ChatSummary? = null

    override suspend fun saveChatSummary(summary: ChatSummary) = Unit

    override suspend fun deleteChatSummary(chatId: ChatId) = Unit

    override suspend fun softDeleteMessage(messageId: MessageId) = Unit
}
