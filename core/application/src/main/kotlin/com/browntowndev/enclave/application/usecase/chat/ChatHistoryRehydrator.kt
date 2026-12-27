package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.ChatSummary
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.MessageVisionAnalysis
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.application.port.inference.CommittedInferencePromptPort
import com.browntowndev.enclave.application.port.inference.LlmInferencePort
import com.browntowndev.enclave.application.port.inference.NoopCommittedInferencePromptPort
import com.browntowndev.enclave.application.port.repository.MessagePort

/**
 * Loads message history for a chat turn and hands it to [LlmInferencePort.setHistory].
 *
 * Responsibilities (AGENT-037):
 *  - Filter out the active user + assistant message pair
 *  - Apply the summary pointer to slice the DB result set
 *  - Prefer committed inference prompt content for prior USER messages when present
 *  - Attach vision-analysis text and file content
 *  - Prepend the saved summary as a SYSTEM message
 *  - Append timestamp metadata to USER messages
 *
 * FIFO trimming and rolling summarization are handled by the Rust preflight compaction
 * pipeline (AGENT-018) inside `create_session` — they are not performed here.
 */
class ChatHistoryRehydrator(
    private val messageRepository: MessagePort,
    private val committedInferencePrompts: CommittedInferencePromptPort = NoopCommittedInferencePromptPort,
) {
    suspend operator fun invoke(
        chatId: ChatId,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        service: LlmInferencePort,
        historyMessages: List<Message>? = null,
    ) {
        val summary = messageRepository.getChatSummary(chatId)
        // Turn-local snapshot supplied by the executor (ENC-641); standalone
        // callers load here as before. Summary slicing is in-memory only.
        val allMessages = historyMessages ?: messageRepository.getMessagesForChat(chatId)

        val relevantMessages =
            relevantMessages(
                summary = summary,
                allMessages = allMessages,
            )

        val filteredMessages =
            relevantMessages
                .filter {
                    // ENC-1210 (F1): a steer consumed before the first answer
                    // token leaves blank content but a UserSteer segment. Keep
                    // such turns so segment expansion can emit the envelope;
                    // the UI already keeps them visible the same way.
                    it.content.text.isNotBlank() ||
                        it.content.imageUris.isNotEmpty() ||
                        it.content.fileAttachments.isNotEmpty() ||
                        it.transcriptSegments.any { segment -> segment is MessageTranscriptSegment.UserSteer }
                }
                .filter { it.id != userMessageId }
                .filter { it.id != assistantMessageId }

        val analysesByMessage = messageRepository.getVisionAnalysesForMessages(filteredMessages.map { it.id })
        // One batch read for the whole reconstruction. The previous per-message
        // lookups ran once per user message in buildHistoryContent and again per
        // user message in the metadata pass below (N + N^2 storage hits on cache
        // miss); misses must not be re-queried within one reconstruction.
        val committedByMessageId =
            committedInferencePrompts
                .getAll(filteredMessages.filter { it.role == Role.USER }.map { it.id })
                .filterValues { it.isNotBlank() }
        val committedContents = committedByMessageId.values.toSet()
        val chatMessages = buildChatMessages(summary, filteredMessages, analysesByMessage, committedByMessageId)

        val messagesWithMetadata =
            chatMessages.map { message ->
                withSentAtMetadata(
                    message = message,
                    filteredMessages = filteredMessages,
                    committedContents = committedContents,
                )
            }

        service.setHistory(messagesWithMetadata)
    }

    /**
     * Messages after the summary pointer: everything after the last summarized
     * message, the full list when no summary was found for it, empty when a
     * summary exists without a pointer, and the full list without a summary.
     */
    private fun relevantMessages(
        summary: ChatSummary?,
        allMessages: List<Message>,
    ): List<Message> {
        if (summary == null) {
            return allMessages
        }
        val lastSummarizedMessageId = summary.lastSummarizedMessageId ?: return emptyList()
        val lastSummarizedIndex = allMessages.indexOfFirst { it.id == lastSummarizedMessageId }
        return if (lastSummarizedIndex != -1) {
            allMessages.subList(lastSummarizedIndex + 1, allMessages.size)
        } else {
            allMessages
        }
    }

    /** Appends the sent-at metadata line to USER messages whose original timestamp is known. */
    private fun withSentAtMetadata(
        message: ChatMessage,
        filteredMessages: List<Message>,
        committedContents: Set<String>,
    ): ChatMessage {
        if (message.role != Role.USER) {
            return message
        }
        val original = originalMessageFor(
            message = message,
            filteredMessages = filteredMessages,
            committedContents = committedContents,
        )
        val createdAt = original?.createdAt ?: return message
        val formattedTime = formatSentAtTimestamp(createdAt)
        return message.copy(content = "${message.content}\n\n[Metadata: Sent at $formattedTime]")
    }

    /** The stored message a chat message was built from; committed prompts have no stored original. */
    private fun originalMessageFor(
        message: ChatMessage,
        filteredMessages: List<Message>,
        committedContents: Set<String>,
    ): Message? {
        if (message.content in committedContents) {
            return null
        }
        return filteredMessages.firstOrNull {
            it.content.text == message.content.substringBefore("\n\n[Metadata:")
        }
    }

    private fun buildChatMessages(
        summary: ChatSummary?,
        filteredMessages: List<Message>,
        analysesByMessage: Map<MessageId, List<MessageVisionAnalysis>>,
        committedByMessageId: Map<MessageId, String>,
    ): List<ChatMessage> {
        val chatMessages = mutableListOf<ChatMessage>()
        if (summary != null) {
            chatMessages.add(ChatMessage(role = Role.SYSTEM, content = "Summary of previous conversation:\n${summary.content}"))
        }
        chatMessages.addAll(
            filteredMessages.flatMap { message ->
                historyMessagesFor(
                    message = message,
                    visionAnalyses = analysesByMessage[message.id].orEmpty(),
                    committedPrompt = committedByMessageId[message.id],
                )
            },
        )
        return chatMessages
    }

    /**
     * One stored message expands to its history chat messages. A prior
     * assistant turn carrying consumed UserSteer segments (ENC-1210) expands
     * in segment order: each answer run becomes one ASSISTANT message and
     * each steer becomes one USER message with the model-facing envelope, so
     * direct-service next-turn history (llama/LiteRT `setHistory`) contains
     * the envelope exactly once. Turns without steers keep the single-message
     * shape byte-for-byte. Rust-loop backends prefer the committed provider
     * transcript over this fallback, so cloud turns (whose engine folds the
     * envelope into that transcript) never emit it twice.
     */
    private fun historyMessagesFor(
        message: Message,
        visionAnalyses: List<MessageVisionAnalysis>,
        committedPrompt: String?,
    ): List<ChatMessage> {
        val single =
            ChatMessage(
                role = message.role,
                content = buildHistoryContent(message, visionAnalyses, committedPrompt),
            )
        if (message.role != Role.ASSISTANT || message.transcriptSegments.none { it is MessageTranscriptSegment.UserSteer }) {
            return listOf(single)
        }
        val expanded = mutableListOf<ChatMessage>()
        val runText = StringBuilder()
        fun flushRun() {
            if (runText.isNotBlank()) {
                expanded += ChatMessage(role = Role.ASSISTANT, content = runText.toString())
            }
            runText.clear()
        }
        message.transcriptSegments.forEach { segment ->
            when (segment) {
                is MessageTranscriptSegment.AssistantText -> runText.append(segment.text)
                is MessageTranscriptSegment.UserSteer -> {
                    flushRun()
                    expanded +=
                        ChatMessage(
                            role = Role.USER,
                            content = SteeringEnvelope.modelFacing(segment.verbatim),
                        )
                }
                else -> Unit
            }
        }
        flushRun()
        return expanded.ifEmpty { listOf(single) }
    }

    private fun buildHistoryContent(
        message: Message,
        visionAnalyses: List<MessageVisionAnalysis>,
        committedPrompt: String?,
    ): String {
        committedPrompt?.let { return it }

        val fileContent =
            if (message.content.fileAttachments.isNotEmpty()) {
                message.content.fileAttachments.joinToString(separator = "\n\n") { file ->
                    "File attached: ${file.name}\nContent:\n${file.content}"
                }
            } else {
                null
            }

        val visionContent =
            if (visionAnalyses.isNotEmpty()) {
                visionAnalyses.joinToString(separator = "\n\n") { analysis ->
                    "Attached image description:\n${analysis.analysisText}"
                }
            } else {
                null
            }

        val mainText = message.content.text

        return listOfNotNull(fileContent, visionContent, mainText)
            .filter { it.isNotBlank() }
            .joinToString(separator = "\n\n")
            .ifBlank {
                if (message.content.imageUris.isNotEmpty()) "[User attached one or more images]" else ""
            }
    }

}
