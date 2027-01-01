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
import com.browntowndev.enclave.domain.model.chat.failureKindFromCodeOrNull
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

    // Failed turns raise notices instead of transcript error text.
    private val failureNotices = FailureNoticeCollector()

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
        failureNotices.clear()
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
            failureNotices.collectLive(messageId, snapshot, dbMessages)
        }
        val durableFailureIds = failureNotices.collectDurable(dbMessages, activeMessagesMap)
        failureNotices.collectDb(dbMessages, cachedActiveChatId)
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
                .filterNot { row -> isDroppedFromTranscript(row.message, activeMessagesMap, durableFailureIds) }
                .sortedBy { it.message.createdAt ?: Long.MAX_VALUE }

        return ChatMessageProjectionResult(
            rows = rows,
            messages = rows.map { row -> row.message },
        )
    }

    private fun isDroppedFromTranscript(
        message: Message,
        activeMessagesMap: Map<MessageId, MessageSnapshot>,
        durableFailureIds: Set<MessageId>,
    ): Boolean =
        (message.id in failureNotices.failedBlankIds &&
            message.content.text.isBlank() &&
            (message.id in activeMessagesMap || message.id !in durableFailureIds)) ||
            (message.role != Role.USER &&
                message.messageState.isTerminal &&
                message.id !in activeMessagesMap &&
                message.content.text.isBlank() &&
                message.transcriptSegments.all { it.isBlankText() } &&
                message.id !in durableFailureIds)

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

    /** Notices detected since the last drain, in arrival order. */
    fun drainNotices(): List<ChatNotice> = failureNotices.drain()
}

/** Owns failure-notice dedupe and emission for live and durable failures. */
private class FailureNoticeCollector {
    private val notifiedFailureIds = mutableSetOf<MessageId>()
    private val notifiedTurnKeys = mutableSetOf<MessageId>()
    private val failedBlankIdsInternal = mutableSetOf<MessageId>()
    private val pendingNotices = mutableListOf<ChatNotice>()
    private var nextNoticeId = 1L
    private var dbNoticesPrimed = false

    val failedBlankIds: Set<MessageId>
        get() = failedBlankIdsInternal

    fun clear() {
        notifiedFailureIds.clear()
        notifiedTurnKeys.clear()
        failedBlankIdsInternal.clear()
        pendingNotices.clear()
        dbNoticesPrimed = false
        // nextNoticeId stays monotonic so a fresh notice never reuses an id the queue may hold.
    }

    fun drain(): List<ChatNotice> {
        if (pendingNotices.isEmpty()) return emptyList()
        val drained = pendingNotices.toList()
        pendingNotices.clear()
        return drained
    }

    fun collectLive(
        messageId: MessageId,
        snapshot: MessageSnapshot,
        dbMessages: List<Message>,
    ) {
        // A stale non-terminal snapshot for a terminal DB row is ignored entirely.
        val dbRow = dbMessages.firstOrNull { message -> message.id == messageId }
        if (dbRow?.messageState?.isTerminal == true && !snapshot.messageState.isTerminal) return
        // The DB-row path may already have notified for this id.
        if (messageId in notifiedFailureIds) return
        val kind =
            snapshot.failureKind
                ?: snapshot.failureErrorCategory?.let(ChatInferenceErrorCopyMapper::kindForCategory)
                ?: return
        val hasPartialOutput = snapshot.content.isNotBlank()
        if (!hasPartialOutput && snapshot.thinkingRaw.isBlank()) {
            failedBlankIdsInternal.add(messageId)
        }
        val latestUserMessage =
            dbMessages
                .filter { it.role == Role.USER }
                .maxByOrNull { it.createdAt ?: Long.MIN_VALUE }
        emitFailureNotice(
            FailureEmission(
                kind = kind,
                failureId = messageId,
                anchorUser = latestUserMessage,
                hasPartialOutput = hasPartialOutput,
                correlationId = snapshot.failureCorrelationId,
                deferBlankWithoutAnchor = true,
            ),
        )
    }

    /**
     * Notices the latest row when it is a dead turn (FAILED + INTERRUPTED)
     * the live path never noticed in this process, and returns its id so
     * the projector keeps the row in the transcript. Historical or
     * superseded failures produce no notice.
     */
    fun collectDurable(
        dbMessages: List<Message>,
        activeMessagesMap: Map<MessageId, MessageSnapshot>,
    ): Set<MessageId> {
        val row = dbMessages.lastOrNull() ?: return emptySet()
        val kind = failureKindFromCodeOrNull(row.failureKind) ?: return emptySet()
        if (
            row.role != Role.ASSISTANT ||
            row.messageState != MessageState.FAILED ||
            kind != ChatInferenceFailureKind.INTERRUPTED
        ) {
            return emptySet()
        }
        val snapshot = activeMessagesMap[row.id]
        val liveOwnsNotice =
            snapshot != null &&
                snapshot.messageState.isTerminal &&
                (snapshot.failureKind != null || snapshot.failureErrorCategory != null)
        if (!liveOwnsNotice) {
            val precedingUser = dbMessages.dropLast(1).lastOrNull { it.role == Role.USER }
            emitFailureNotice(
                FailureEmission(
                    kind = kind,
                    failureId = row.id,
                    anchorUser = precedingUser,
                    hasPartialOutput = row.content.text.isNotBlank(),
                    correlationId = row.failureCorrelationId,
                    deferBlankWithoutAnchor = false,
                ),
            )
        }
        return setOf(row.id)
    }

    private fun emitFailureNotice(emission: FailureEmission) {
        // Live blank failures defer until a user row anchors them; durable
        // rows have no later anchor coming, so they anchor to themselves.
        if (!emission.hasPartialOutput && emission.anchorUser == null && emission.deferBlankWithoutAnchor) return
        val alreadyNotified =
            if (emission.anchorUser != null) {
                !notifiedTurnKeys.add(emission.anchorUser.id)
            } else {
                !notifiedFailureIds.add(emission.failureId)
            }
        if (alreadyNotified) return
        notifiedFailureIds.add(emission.failureId)
        pendingNotices.add(
            ChatNoticeMapper.noticeFor(
                id = nextNoticeId++,
                kind = emission.kind,
                retryText = emission.anchorUser?.content?.text,
                context =
                    ChatNoticeContext(
                        targetMessageId =
                            if (emission.hasPartialOutput) {
                                emission.failureId.value
                            } else {
                                (emission.anchorUser?.id ?: emission.failureId).value
                            },
                        isPartialStream = emission.hasPartialOutput,
                        correlationId = emission.correlationId,
                    ),
            ),
        )
    }

    private data class FailureEmission(
        val kind: ChatInferenceFailureKind,
        val failureId: MessageId,
        val anchorUser: Message?,
        val hasPartialOutput: Boolean,
        val correlationId: String?,
        val deferBlankWithoutAnchor: Boolean,
    )
    /**
     * A turn can settle FAILED in the DB before the projector consumes the
     * terminal snapshot (the observe key retires to null on the terminal
     * row). Derive the same notice from the persisted row, deduped against
     * the snapshot path by assistant id, and primed against history on
     * first projection so old failures stay silent. The durable
     * dead-turn collector runs before this and is not primed away.
     */
    fun collectDb(
        dbMessages: List<Message>,
        activeChatId: ChatId?,
    ) {
        val failedRows = failedDbRows(dbMessages)
        if (!dbNoticesPrimed) {
            // Prime only against the first list that belongs to the active
            // chat; an empty pre-navigation list must not consume the slot.
            if (!belongsToActiveChat(dbMessages, activeChatId)) return
            dbNoticesPrimed = true
            failedRows.forEach { message -> notifiedFailureIds.add(message.id) }
            return
        }
        val latestUser = latestUserMessage(dbMessages)
        failedRows.forEach { row -> collectDbRow(row, latestUser) }
    }

    private fun belongsToActiveChat(
        dbMessages: List<Message>,
        activeChatId: ChatId?,
    ): Boolean {
        if (dbMessages.isEmpty()) return false
        if (activeChatId == null) return true
        return dbMessages.any { message -> message.chatId == activeChatId }
    }

    private fun collectDbRow(
        row: Message,
        latestUser: Message?,
    ) {
        if (row.id in notifiedFailureIds) return
        if (row.content.text.isBlank() && row.thinkingRaw.isNullOrBlank()) {
            failedBlankIdsInternal.add(row.id)
        }
        emitFailureNotice(
            FailureEmission(
                kind = failureKindFromCode(row.failureKind),
                failureId = row.id,
                anchorUser = latestUser,
                hasPartialOutput = row.content.text.isNotBlank(),
                correlationId = row.failureCorrelationId,
                deferBlankWithoutAnchor = true,
            ),
        )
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


