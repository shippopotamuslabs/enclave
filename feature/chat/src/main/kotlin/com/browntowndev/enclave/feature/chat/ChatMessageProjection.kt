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
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.chat.TurnStage
import com.browntowndev.enclave.domain.model.chat.toMessageState
import com.browntowndev.enclave.domain.model.chat.toTurnPhase
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.feature.chat.mapping.ChatInferenceErrorCopyMapper
import java.util.LinkedHashMap

/** One projected row: the message plus its stamped phase, if any. */
internal data class ProjectedMessage(
    val message: Message,
    /** Stamped phase; null falls back to the row's messageState. */
    val turnPhase: TurnPhase?,
)

internal data class ChatMessageProjectionResult(
    val rows: List<ProjectedMessage>,
    val messages: List<Message>,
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
        collectDurableFailureNotices(
            dbMessages = dbMessages,
            activeMessagesMap = activeMessagesMap,
            state =
                DurableNoticeState(
                    notifiedTurnKeys = notifiedTurnKeys,
                    notifiedFailureIds = notifiedFailureIds,
                    pendingNotices = pendingNotices,
                    allocateNoticeId = { nextNoticeId++ },
                ),
        )
        val chatId: ChatId? = activeKey?.chatId ?: dbMessages.firstOrNull()?.chatId
        val projectedMap = LinkedHashMap<MessageId, ProjectedMessage>(dbMessages.size + activeMessagesMap.size)

        dbMessages.forEach { dbMessage ->
            val snapshot = activeMessagesMap[dbMessage.id]
            val inputKey = MessageInputKey(dbMessage = dbMessage, snapshot = snapshot)
            val cached = messageCache[dbMessage.id]
            val projected =
                if (cached != null && cached.first == inputKey) {
                    cached.second
                } else {
                    val resolved = resolveMessage(chatId, dbMessage, snapshot)
                    messageCache[dbMessage.id] = inputKey to resolved
                    resolved
                }
            projectedMap[dbMessage.id] = ProjectedMessage(projected, snapshot?.turnPhase)
        }

        activeMessagesMap.forEach { (messageId, snapshot) ->
            if (messageId !in projectedMap) {
                projectedMap[messageId] = snapshot.toOrphanProjected(chatId = chatId)
            }
        }

        val rows =
            projectedMap.values
                .filterNot { row -> isDroppedFromTranscript(row.message, activeMessagesMap) }
                .sortedBy { it.message.createdAt ?: Long.MAX_VALUE }

        return ChatMessageProjectionResult(
            rows = rows,
            messages = rows.map { row -> row.message },
        )
    }

    private fun isDroppedFromTranscript(
        message: Message,
        activeMessagesMap: Map<MessageId, MessageSnapshot>,
    ): Boolean =
        (message.id in failedBlankMessageIds && message.content.text.isBlank()) ||
            (message.role != Role.USER &&
                message.messageState.isTerminal &&
                message.id !in activeMessagesMap &&
                message.content.text.isBlank() &&
                message.transcriptSegments.all { it.isBlankText() } &&
                !message.isDurableFailure())

    // A terminal DB row always wins over a live snapshot for content and
    // state; web-search sources still merge as additive metadata only.
    private fun resolveMessage(
        chatId: ChatId?,
        dbMessage: Message,
        snapshot: MessageSnapshot?,
    ): Message =
        when {
            dbMessage.messageState.isTerminal ->
                dbMessage.mergeWebSearchSourcesFrom(snapshot)
            snapshot != null ->
                snapshot.toMessage(chatId = chatId, createdAt = dbMessage.createdAt)
            else -> dbMessage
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
        if (dbRow?.messageState?.isTerminal == true &&
            !snapshot.messageState.isTerminal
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
                context =
                    ChatNoticeContext(
                        targetMessageId =
                            if (hasPartialOutput) messageId.value else latestUserMessage?.id?.value,
                        isPartialStream = hasPartialOutput,
                        correlationId = snapshot.failureCorrelationId,
                    ),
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

/**
 * ENC-1467: a durably FAILED row carrying a failure kind (e.g. a dead turn
 * reconciled to FAILED+INTERRUPTED after process death) must stay in the
 * transcript so its failure notice has a visible anchor, instead of
 * vanishing like a blank legacy row.
 */
private fun Message.isDurableFailure(): Boolean =
    messageState == MessageState.FAILED && !failureKind.isNullOrBlank()

/**
 * ENC-1467: durable FAILED rows whose live failure was never noticed in
 * this process (e.g. a turn killed with the app, reconciled to
 * FAILED+INTERRUPTED on chat open) collect the same notice the live
 * snapshot path would have raised, anchored like it: blank failures to the
 * preceding user row, partials to the assistant row. Rows still in the
 * active snapshot are owned by the live path; the shared notified sets
 * keep a live-then-durable hand-off from notifying twice in one projector
 * lifetime. Top-level (with the projector's notice state passed in) so the
 * projector stays under the function-count threshold.
 */
/** Projector notice state shared with the durable-failure collector (ENC-1467). */
private class DurableNoticeState(
    val notifiedTurnKeys: MutableSet<MessageId>,
    val notifiedFailureIds: MutableSet<MessageId>,
    val pendingNotices: MutableList<ChatNotice>,
    val allocateNoticeId: () -> Long,
)

private fun collectDurableFailureNotices(
    dbMessages: List<Message>,
    activeMessagesMap: Map<MessageId, MessageSnapshot>,
    state: DurableNoticeState,
) {
    dbMessages.forEachIndexed { index, row ->
        durableFailureNotice(row, index, dbMessages, activeMessagesMap, state)
    }
}

private fun durableFailureNotice(
    row: Message,
    index: Int,
    dbMessages: List<Message>,
    activeMessagesMap: Map<MessageId, MessageSnapshot>,
    state: DurableNoticeState,
) {
    if (row.role != Role.ASSISTANT || !row.isDurableFailure() || row.id in activeMessagesMap) return
    val kind =
        ChatInferenceFailureKind.entries.firstOrNull { it.name == row.failureKind } ?: return
    val hasPartialOutput = row.content.text.isNotBlank()
    val precedingUser = dbMessages.subList(0, index).lastOrNull { it.role == Role.USER }
    if (!hasPartialOutput && precedingUser == null) return
    val alreadyNotified =
        if (precedingUser != null) {
            !state.notifiedTurnKeys.add(precedingUser.id)
        } else {
            !state.notifiedFailureIds.add(row.id)
        }
    if (alreadyNotified) return
    state.pendingNotices.add(
        ChatNoticeMapper.noticeFor(
            id = state.allocateNoticeId(),
            kind = kind,
            retryText = precedingUser?.content?.text,
            context =
                ChatNoticeContext(
                    targetMessageId = if (hasPartialOutput) row.id.value else precedingUser?.id?.value,
                    isPartialStream = hasPartialOutput,
                    correlationId = null,
                ),
        ),
    )
}

private fun MessageTranscriptSegment.isBlankText(): Boolean =
    when (this) {
        is MessageTranscriptSegment.Thinking -> text.isBlank()
        is MessageTranscriptSegment.AssistantText -> text.isBlank()
        is MessageTranscriptSegment.ToolCalls -> calls.isEmpty()
        is MessageTranscriptSegment.UserSteer -> verbatim.isBlank()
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
 * Snapshot-only row (Room has not caught up yet): clamp the display phase
 * once, then derive the message state from that clamped phase. THINKING and
 * GENERATING read as PROCESSING until the durable DB row exists.
 */
private fun MessageSnapshot.toOrphanProjected(chatId: ChatId?): ProjectedMessage {
    val source = turnPhase ?: messageState.toTurnPhase(failureKindCode)
    val display =
        when (source) {
            is TurnPhase.Active ->
                if (source.stage == TurnStage.THINKING || source.stage == TurnStage.GENERATING) {
                    TurnPhase.Active(TurnStage.PROCESSING)
                } else {
                    source
                }

            is TurnPhase.Terminal -> source
        }
    val base = toMessage(chatId = chatId)
    val message =
        when {
            display != source ->
                base.copy(
                    messageState = MessageState.PROCESSING,
                    thinkingRaw = null,
                    thinkingDurationSeconds = null,
                    thinkingStartTime = null,
                    thinkingEndTime = null,
                    transcriptSegments = emptyList(),
                )

            turnPhase != null && base.messageState != display.toMessageState() ->
                base.copy(messageState = display.toMessageState())

            else -> base
        }
    return ProjectedMessage(message, display)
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
                artifacts = emptyList(),
            ),
        thinkingRaw = thinkingRaw.ifBlank { null },
        thinkingDurationSeconds = thinkingDurationSeconds,
        thinkingStartTime = thinkingStartTime.takeIf { startTime -> startTime != 0L },
        thinkingEndTime = thinkingEndTime.takeIf { endTime -> endTime != 0L },
        createdAt = createdAt,
        messageState = messageState,
        failureKind = failureKindCode ?: failureKind?.name,
        modelType = modelType,
        webSearchSources = webSearchSources,
        transcriptSegments = transcriptSegments,
    )


