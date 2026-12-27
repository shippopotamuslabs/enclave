package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.chat.TurnStage
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.feature.chat.mapping.ChatInferenceErrorCopyMapper
import java.util.LinkedHashMap

internal data class ChatMessageProjectionResult(
    val messages: List<Message>,
    /**
     * Per-message turn phase on the projection path (ENC-1194 slice F):
     * the snapshot stamp for live rows, always Terminal for a COMPLETE
     * DB row (slice D: the DB row wins), the clamped orphan phase for
     * snapshot-only rows, and null for unstamped DB rows (the mapper
     * falls back to the row state).
     */
    val phasesByMessage: Map<MessageId, TurnPhase?> = emptyMap(),
)

/**
 * Stateful projection cache.
 *
 * Full-result memo: when all three inputs are reference-equal to the prior call, returns
 * the same [ChatMessageProjectionResult] reference with no allocations.
 *
 * Per-message cache: keyed on (dbMessage, snapshot) structural equality. Messages whose
 * inputs haven't changed reuse the previously projected [Message] instance, so downstream
 * structural-equality checks (e.g., Compose diffing) see stable references.
 *
 * Not thread-safe — must be created and used on a single coroutine (the combine lambda).
 */
internal class ChatMessageProjector {
    private data class MessageInputKey(
        val dbMessage: Message,
        val snapshot: MessageSnapshot?,
    )

    private val messageCache = HashMap<MessageId, Pair<MessageInputKey, Message>>()

    // ENC-1073: failed turns raise a snackbar notice instead of transcript
    // text. Ids already notified, plus blank failed rows to drop from the
    // transcript (a failed send with no partial text leaves no bubble).
    private val notifiedFailureIds = mutableSetOf<MessageId>()
    private val notifiedTurnKeys = mutableSetOf<MessageId>()
    private val failedBlankMessageIds = mutableSetOf<MessageId>()
    private val pendingNotices = mutableListOf<ChatNotice>()
    private var nextNoticeId = 1L

    private var memoDbMessages: List<Message>? = null
    private var memoSnapshot: AccumulatedMessages? = null
    private var memoKey: ActiveChatTurnKey? = null
    private var memoResult: ChatMessageProjectionResult? = null
    private var cachedActiveChatId: ChatId? = null

    fun onActiveChatChanged(chatId: ChatId?) {
        if (chatId == cachedActiveChatId) return
        cachedActiveChatId = chatId
        clear()
    }

    fun clear() {
        messageCache.clear()
        notifiedFailureIds.clear()
        notifiedTurnKeys.clear()
        failedBlankMessageIds.clear()
        pendingNotices.clear()
        // nextNoticeId intentionally not reset: notice ids stay monotonic
        // for the projector lifetime so a fresh notice never reuses an id
        // the ViewModel queue may still hold.
        memoDbMessages = null
        memoSnapshot = null
        memoKey = null
        memoResult = null
    }

    fun project(
        dbMessages: List<Message>,
        activeSnapshot: AccumulatedMessages?,
        activeKey: ActiveChatTurnKey?,
    ): ChatMessageProjectionResult {
        val memo = memoResult
        if (memo != null && matchesMemo(dbMessages, activeSnapshot, activeKey)) {
            return memo
        }

        val result = buildResult(dbMessages, activeSnapshot, activeKey)
        memoDbMessages = dbMessages
        memoSnapshot = activeSnapshot
        memoKey = activeKey
        memoResult = result
        return result
    }

    private fun matchesMemo(
        dbMessages: List<Message>,
        activeSnapshot: AccumulatedMessages?,
        activeKey: ActiveChatTurnKey?,
    ): Boolean =
        dbMessages === memoDbMessages &&
            activeSnapshot === memoSnapshot &&
            activeKey == memoKey

    private fun buildResult(
        dbMessages: List<Message>,
        activeSnapshot: AccumulatedMessages?,
        activeKey: ActiveChatTurnKey?,
    ): ChatMessageProjectionResult {
        val activeMessagesMap: Map<MessageId, MessageSnapshot> = activeSnapshot?.messages.orEmpty()
        activeMessagesMap.forEach { (messageId, snapshot) ->
            collectFailureNotice(messageId, snapshot, dbMessages)
        }
        val chatId: ChatId? = activeKey?.chatId ?: dbMessages.firstOrNull()?.chatId
        val projectedMap = LinkedHashMap<MessageId, Message>(dbMessages.size + activeMessagesMap.size)
        val phasesMap = LinkedHashMap<MessageId, TurnPhase?>()

        dbMessages.forEach { dbMessage ->
            val snapshot = activeMessagesMap[dbMessage.id]
            val inputKey = MessageInputKey(dbMessage = dbMessage, snapshot = snapshot)
            val cached = messageCache[dbMessage.id]
            projectedMap[dbMessage.id] =
                if (cached != null && cached.first == inputKey) {
                    cached.second
                } else {
                    val projected = resolveMessage(chatId, dbMessage, snapshot)
                    messageCache[dbMessage.id] = inputKey to projected
                    projected
                }
            phasesMap[dbMessage.id] = dbBackedPhase(dbMessage, snapshot)
        }

        activeMessagesMap.forEach { (messageId, snapshot) ->
            if (messageId !in projectedMap) {
                projectedMap[messageId] = snapshot.toOrphanLiveMessage(chatId = chatId)
                phasesMap[messageId] = snapshot.orphanDisplayPhase()
            }
        }

        val sorted =
            projectedMap.values
                .filterNot { message -> isDroppedFromTranscript(message, activeMessagesMap) }
                .sortedBy { it.createdAt ?: Long.MAX_VALUE }

        return ChatMessageProjectionResult(
            messages = sorted,
            phasesByMessage = sorted.associate { message -> message.id to phasesMap[message.id] },
        )
    }

    private fun isDroppedFromTranscript(
        message: Message,
        activeMessagesMap: Map<MessageId, MessageSnapshot>,
    ): Boolean =
        (message.id in failedBlankMessageIds && message.content.text.isBlank()) ||
            (message.role != Role.USER &&
                message.messageState == MessageState.COMPLETE &&
                message.id !in activeMessagesMap &&
                message.content.text.isBlank() &&
                message.transcriptSegments.all { it.isBlankText() })

    // ENC-1194 slice D: a terminal DB row always wins. COMPLETE is the
    // only terminal row state Room stores today; a snapshot for that row
    // is ignored for content and state (web-search sources still merge,
    // as additive metadata only). The observe key retires on sight in
    // ChatSessionInteractor, so no acknowledgement gates this.
    private fun resolveMessage(
        chatId: ChatId?,
        dbMessage: Message,
        snapshot: MessageSnapshot?,
    ): Message =
        when {
            dbMessage.messageState == MessageState.COMPLETE ->
                dbMessage.mergeWebSearchSourcesFrom(snapshot)
            snapshot != null ->
                snapshot.toMessage(chatId = chatId, createdAt = dbMessage.createdAt)
            else -> dbMessage
        }

    // Slice F phase for a DB-backed row: a COMPLETE row is terminal even
    // when a stale snapshot still claims Active (slice D); otherwise the
    // snapshot stamp passes through (null when unstamped).
    private fun dbBackedPhase(
        dbMessage: Message,
        snapshot: MessageSnapshot?,
    ): TurnPhase? =
        if (dbMessage.messageState == MessageState.COMPLETE) {
            TurnPhase.Terminal(TurnOutcome.Finished)
        } else {
            snapshot?.turnPhase
        }

    /**
     * ENC-1073: a newly failed snapshot enqueues one snackbar notice (drained
     * by the reducer into the ViewModel queue). The transcript keeps only any
     * partial streamed text; no error copy is appended anywhere.
     */
    private fun collectFailureNotice(
        messageId: MessageId,
        snapshot: MessageSnapshot,
        dbMessages: List<Message>,
    ) {
        // A stale non-terminal snapshot for a terminal DB row is ignored
        // entirely (ENC-1194 slice D), notices included.
        val dbRow = dbMessages.firstOrNull { message -> message.id == messageId }
        if (dbRow?.messageState == MessageState.COMPLETE &&
            snapshot.messageState != MessageState.COMPLETE
        ) {
            return
        }
        val kind =
            snapshot.failureKind
                ?: snapshot.failureErrorCategory?.let(ChatInferenceErrorCopyMapper::kindForCategory)
                ?: return
        val hasPartialOutput = snapshot.content.isNotBlank()
        if (!hasPartialOutput && snapshot.thinkingRaw.isBlank()) {
            failedBlankMessageIds.add(messageId)
        }
        val latestUserMessage =
            dbMessages
                .filter { it.role == Role.USER }
                .maxByOrNull { it.createdAt ?: Long.MIN_VALUE }
        // Defer blank failures until the user row arrives so the inline error has a real anchor.
        if (!hasPartialOutput && latestUserMessage == null) return
        val alreadyNotified =
            if (latestUserMessage != null) {
                !notifiedTurnKeys.add(latestUserMessage.id)
            } else {
                !notifiedFailureIds.add(messageId)
            }
        if (alreadyNotified) return
        pendingNotices.add(
            ChatNoticeMapper.noticeFor(
                id = nextNoticeId++,
                kind = kind,
                retryText = latestUserMessage?.content?.text,
                targetMessageId = if (hasPartialOutput) messageId.value else latestUserMessage?.id?.value,
                isPartialStream = hasPartialOutput,
                correlationId = snapshot.failureCorrelationId,
            ),
        )
    }

    /** Notices detected since the last drain, in arrival order. */
    fun drainNotices(): List<ChatNotice> {
        if (pendingNotices.isEmpty()) return emptyList()
        val drained = pendingNotices.toList()
        pendingNotices.clear()
        return drained
    }
}

private fun MessageTranscriptSegment.isBlankText(): Boolean =
    when (this) {
        is MessageTranscriptSegment.Thinking -> text.isBlank()
        is MessageTranscriptSegment.AssistantText -> text.isBlank()
        is MessageTranscriptSegment.ToolCalls -> calls.isEmpty()
    }

private fun Message.mergeWebSearchSourcesFrom(snapshot: MessageSnapshot?): Message {
    if (snapshot == null || snapshot.webSearchSources.isEmpty() || webSearchSources.isNotEmpty()) {
        return this
    }
    val mergedSources = snapshot.webSearchSources
    return copy(
        webSearchSources = mergedSources,
        content = content.copy(webSearchSources = mergedSources),
    )
}

internal fun projectChatMessages(
    dbMessages: List<Message>,
    activeSnapshot: AccumulatedMessages?,
    activeKey: ActiveChatTurnKey?,
): ChatMessageProjectionResult = ChatMessageProjector().project(dbMessages, activeSnapshot, activeKey)

/**
 * Display phase for a snapshot-only row (ENC-1194 slice F): mirrors the
 * [toOrphanLiveMessage] clamp. THINKING/GENERATING stamps read as
 * PROCESSING until the durable DB row exists; the real phase in
 * `TurnSession` is untouched.
 */
private fun MessageSnapshot.orphanDisplayPhase(): TurnPhase? =
    when (val phase = turnPhase) {
        is TurnPhase.Active ->
            if (phase.stage == TurnStage.THINKING || phase.stage == TurnStage.GENERATING) {
                TurnPhase.Active(TurnStage.PROCESSING)
            } else {
                phase
            }

        else -> phase
    }

/**
 * Snapshot-only rows (Room has not caught up yet) should not jump straight to THINKING/GENERATING.
 * Show PROCESSING until the durable db row exists and [resolveMessage] can take over.
 */
private fun MessageSnapshot.toOrphanLiveMessage(chatId: ChatId?): Message {
    val message = toMessage(chatId = chatId)
    return when (message.messageState) {
        MessageState.THINKING, MessageState.GENERATING ->
            message.copy(
                messageState = MessageState.PROCESSING,
                thinkingRaw = null,
                thinkingDurationSeconds = null,
                thinkingStartTime = null,
                thinkingEndTime = null,
                transcriptSegments = emptyList(),
            )
        else -> message
    }
}

private fun MessageSnapshot.toMessage(
    chatId: ChatId?,
    createdAt: Long? = null,
): Message =
    Message(
        id = messageId,
        chatId = chatId,
        role = Role.ASSISTANT,
        content =
            Content(
                text = content,
                pipelineStep = pipelineStep,
                artifacts = if (messageState == MessageState.COMPLETE) artifacts else emptyList(),
            ),
        thinkingRaw = thinkingRaw.ifBlank { null },
        thinkingDurationSeconds = thinkingDurationSeconds,
        thinkingStartTime = thinkingStartTime.takeIf { startTime -> startTime != 0L },
        thinkingEndTime = thinkingEndTime.takeIf { endTime -> endTime != 0L },
        createdAt = createdAt,
        messageState = messageState,
        modelType = modelType,
        webSearchSources = webSearchSources,
        transcriptSegments = transcriptSegments,
    )


