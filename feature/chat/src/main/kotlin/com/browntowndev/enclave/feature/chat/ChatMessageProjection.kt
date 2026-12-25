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
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.feature.chat.mapping.ChatInferenceErrorCopyMapper
import java.util.LinkedHashMap

internal data class ChatMessageProjectionResult(
    val messages: List<Message>,
    val handoffReady: Boolean,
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
            val handoffReady = computeHandoffReady(dbMessages, activeSnapshot, activeKey)
            return if (memo.handoffReady == handoffReady) memo else memo.copy(handoffReady = handoffReady)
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
        val dbMessagesMap: Map<MessageId, Message> = dbMessages.associateBy { it.id }

        val projectedMap = LinkedHashMap<MessageId, Message>(dbMessages.size + activeMessagesMap.size)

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
        }

        activeMessagesMap.forEach { (messageId, snapshot) ->
            if (messageId !in projectedMap) {
                projectedMap[messageId] = snapshot.toOrphanLiveMessage(chatId = chatId)
            }
        }

        val sorted =
            projectedMap.values
                .filterNot { message -> isDroppedFromTranscript(message, activeMessagesMap) }
                .sortedBy { it.createdAt ?: Long.MAX_VALUE }

        return ChatMessageProjectionResult(
            messages = sorted,
            handoffReady = computeHandoffReady(dbMessages, activeSnapshot, activeKey),
        )
    }

    private fun isDroppedFromTranscript(
        message: Message,
        activeMessagesMap: Map<MessageId, MessageSnapshot>,
    ): Boolean =
        // Session set: blank failed rows seen live this session.
        (message.id in failedBlankMessageIds && message.content.text.isBlank()) ||
            // Stateless blank rows: a persisted COMPLETE non-user row with no
            // text and no transcript content, absent from the live snapshot
            // map. PROCESSING/THINKING placeholders are blank too but stay.
            (message.role != Role.USER &&
                message.messageState == MessageState.COMPLETE &&
                message.id !in activeMessagesMap &&
                message.content.text.isBlank() &&
                message.transcriptSegments.all { it.isBlankText() }) ||
            // Safety-blocked rows never render in the transcript.
            (message.role != Role.USER && message.content.text.startsWith("[Blocked:"))

    private fun computeHandoffReady(
        dbMessages: List<Message>,
        activeSnapshot: AccumulatedMessages?,
        activeKey: ActiveChatTurnKey?,
    ): Boolean {
        val activeMessagesMap = activeSnapshot?.messages.orEmpty()
        val dbMessagesMap = dbMessages.associateBy { it.id }
        return activeSnapshot != null &&
            activeKey != null &&
            activeMessagesMap[activeKey.assistantMessageId]?.messageState == MessageState.COMPLETE &&
            dbMessagesMap[activeKey.assistantMessageId]?.messageState == MessageState.COMPLETE
    }

    private fun resolveMessage(
        chatId: ChatId?,
        dbMessage: Message,
        snapshot: MessageSnapshot?,
    ): Message =
        when {
            snapshot != null && snapshot.messageState != MessageState.COMPLETE ->
                snapshot.toMessage(chatId = chatId, createdAt = dbMessage.createdAt)
            snapshot != null && dbMessage.messageState != MessageState.COMPLETE ->
                snapshot.toMessage(chatId = chatId, createdAt = dbMessage.createdAt)
            else -> dbMessage.mergeWebSearchSourcesFrom(snapshot)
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
        val kind =
            snapshot.failureKind
                ?: snapshot.failureErrorCategory?.let(ChatInferenceErrorCopyMapper::kindForCategory)
                // Safety-blocked turns carry no failure kind; surface the
                // plain GENERIC copy instead of the raw blocked text.
                ?: ChatInferenceFailureKind.GENERIC.takeIf { snapshot.content.startsWith("[Blocked:") }
                ?: return
        if (snapshot.content.isBlank() && snapshot.thinkingRaw.isBlank()) {
            failedBlankMessageIds.add(messageId)
        }
        // One notice per turn: council seats can fail several snapshots for
        // the same user message. Fall back to per-message dedupe when no
        // user row exists.
        val latestUserMessage =
            dbMessages
                .filter { it.role == Role.USER }
                .maxByOrNull { it.createdAt ?: Long.MIN_VALUE }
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


