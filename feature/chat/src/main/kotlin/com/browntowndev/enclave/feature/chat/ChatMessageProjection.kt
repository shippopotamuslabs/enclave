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
import com.browntowndev.enclave.domain.model.chat.failureKindFromCode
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
// ENC-1474 (TooManyFunctions, kept): the projector owns one projection lifecycle; the shared notice-enqueue step and DB-row path are slices of that same lifecycle, not separable collaborators.
@Suppress("TooManyFunctions")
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

    // ENC-1474: DB-row failure notices prime against rows already present on
    // first projection (history must not re-notify on chat open); rows that
    // settle FAILED mid-session notify even when the live snapshot retired
    // before the projector consumed it.
    private var dbNoticesPrimed = false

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
        dbNoticesPrimed = false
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
        collectDbFailureNotices(dbMessages)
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
                message.transcriptSegments.all { it.isBlankText() })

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
        // ENC-1474: the DB-row path may already have notified for this id.
        if (messageId in notifiedFailureIds) return
        val kind =
            snapshot.failureKind
                ?: snapshot.failureErrorCategory?.let(ChatInferenceErrorCopyMapper::kindForCategory)
                ?: return
        enqueueFailureNotice(
            assistantMessageId = messageId,
            kind = kind,
            correlationId = snapshot.failureCorrelationId,
            hasPartialOutput = snapshot.content.isNotBlank(),
            hasBlankThinking = snapshot.thinkingRaw.isBlank(),
            latestUserMessage = latestUserMessage(dbMessages),
        )
    }

    // ENC-1474: the one notice-enqueue step shared by the snapshot path and
    // the DB-row path. Blank tracking, deferring blank failures until a user
    // row anchors them, dedupe by user turn / assistant id, and the notice
    // build all live here so the paths cannot drift.
    // ENC-1474 (LongParameterList): shared notice contract: the bounded inputs every failure notice is built from
    @Suppress("LongParameterList")
    private fun enqueueFailureNotice(
        assistantMessageId: MessageId,
        kind: ChatInferenceFailureKind,
        correlationId: String?,
        hasPartialOutput: Boolean,
        hasBlankThinking: Boolean,
        latestUserMessage: Message?,
    ) {
        if (!hasPartialOutput && hasBlankThinking) {
            failedBlankMessageIds.add(assistantMessageId)
        }
        // Defer blank failures until the user row arrives so the inline error has a real anchor.
        if (!hasPartialOutput && latestUserMessage == null) return
        val alreadyNotified =
            if (latestUserMessage != null) {
                !notifiedTurnKeys.add(latestUserMessage.id)
            } else {
                !notifiedFailureIds.add(assistantMessageId)
            }
        if (alreadyNotified) return
        notifiedFailureIds.add(assistantMessageId)
        pendingNotices.add(
            ChatNoticeMapper.noticeFor(
                id = nextNoticeId++,
                kind = kind,
                retryText = latestUserMessage?.content?.text,
                context =
                    ChatNoticeContext(
                        targetMessageId =
                            if (hasPartialOutput) assistantMessageId.value else latestUserMessage?.id?.value,
                        isPartialStream = hasPartialOutput,
                        correlationId = correlationId,
                    ),
            ),
        )
    }

    /**
     * ENC-1474: a turn can settle FAILED in the DB before the projector ever
     * consumes the terminal snapshot (the observe key retires to null on the
     * terminal row, cancelling snapshot collection). The persisted FAILED
     * row carries the failure kind, so derive the same notice from it —
     * deduped against the snapshot path by assistant id, and primed against
     * history on first projection so old failures stay silent.
     */
    private fun collectDbFailureNotices(dbMessages: List<Message>) {
        val failedRows = failedDbRows(dbMessages)
        if (!dbNoticesPrimed) {
            // ENC-1474: prime only against the first list that belongs to the
            // active chat. An empty pre-navigation list or the previous
            // chat's replayed rows must not consume the priming slot.
            if (!belongsToActiveChat(dbMessages)) return
            dbNoticesPrimed = true
            failedRows.forEach { message -> notifiedFailureIds.add(message.id) }
            return
        }
        val latestUserMessage = latestUserMessage(dbMessages)
        failedRows.forEach { dbMessage ->
            collectDbFailureNoticeRow(dbMessage = dbMessage, latestUserMessage = latestUserMessage)
        }
    }

    private fun belongsToActiveChat(dbMessages: List<Message>): Boolean {
        if (dbMessages.isEmpty()) return false
        val activeChatId = cachedActiveChatId ?: return true
        return dbMessages.any { message -> message.chatId == activeChatId }
    }

    /** One DB FAILED row's notice collection (ENC-1474), via the shared enqueue step. */
    private fun collectDbFailureNoticeRow(
        dbMessage: Message,
        latestUserMessage: Message?,
    ) {
        if (dbMessage.id in notifiedFailureIds) return
        enqueueFailureNotice(
            assistantMessageId = dbMessage.id,
            kind = failureKindFromCode(dbMessage.failureKind),
            correlationId = dbMessage.failureCorrelationId,
            hasPartialOutput = dbMessage.content.text.isNotBlank(),
            hasBlankThinking = dbMessage.thinkingRaw.isNullOrBlank(),
            latestUserMessage = latestUserMessage,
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
        is MessageTranscriptSegment.UserSteer -> verbatim.isBlank()
    }

/** Persisted FAILED assistant rows carrying a failure kind (ENC-1474). */
private fun failedDbRows(dbMessages: List<Message>): List<Message> =
    dbMessages.filter { message ->
        message.role == Role.ASSISTANT &&
            message.messageState == MessageState.FAILED &&
            !message.failureKind.isNullOrBlank()
    }

private fun latestUserMessage(dbMessages: List<Message>): Message? =
    dbMessages
        .filter { it.role == Role.USER }
        .maxByOrNull { it.createdAt ?: Long.MIN_VALUE }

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
        failureCorrelationId = failureCorrelationId,
        modelType = modelType,
        webSearchSources = webSearchSources,
        transcriptSegments = transcriptSegments,
    )


