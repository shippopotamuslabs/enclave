package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.domain.util.suspendRunCatching

internal class PersistAccumulatedChatMessagesUseCase(
    private val chatRepository: ChatPort,
    private val messageRepository: MessagePort,
    private val embeddingEngine: EmbeddingEnginePort,
    private val extractedUrls: Set<String>,
) {
    suspend operator fun invoke(accumulatorManager: ChatGenerationAccumulatorManager) {
        // Apply extracted flags from the tracker before persisting.
        // This ensures the DB write has extracted=true even if the accumulator
        // snapshot was created before the extraction event was processed.
        val extractedUrls = extractedUrls
        if (extractedUrls.isNotEmpty()) {
            accumulatorManager.markWebSearchSourcesExtracted(extractedUrls.toList())
        }

        // An embedding/flag Error must not abort persisting the remaining
        // messages: record the first one, finish the loop and the
        // extracted-flag step, then rethrow it unchanged (ENC-272). Ordinary
        // Exception failures degrade per message as before; cancellation
        // propagates immediately via suspendRunCatching.
        var deferredError: Error? = null

        accumulatorManager.messages.values.forEach { accumulator ->
            val content = sanitizePersistedContent(accumulator.content.toString())
            chatRepository.persistAllMessageData(
                messageId = accumulator.messageId,
                modelType = accumulator.modelType,
                thinkingStartTime = accumulator.thinkingStartTime ?: 0L,
                thinkingEndTime = accumulator.thinkingEndTime ?: 0L,
                thinkingDuration = accumulator.thinkingDurationSeconds.toInt(),
                thinkingRaw = accumulator.thinkingRaw.toString().ifBlank { null },
                content = content,
                messageState = accumulator.currentState,
                pipelineStep = getPipelineStepForModelType(accumulator.modelType),
                webSearchSources = accumulator.webSearchSources.toList(),
                artifacts = accumulator.artifacts.toList(),
                generatedMediaUris = accumulator.generatedMediaUris.toList(),
                generatedMediaAssetIds = accumulator.generatedMediaAssetIds.toList(),
                generatedMediaTypes = accumulator.generatedMediaTypes.toList(),
                generatedMediaPrompts = accumulator.generatedMediaPrompts.toList(),
                transcriptSegments = accumulator.toTranscriptSegments(),
                telemetry = accumulator.telemetryRows.toList(),
            )

            // Generate and save embedding for the assistant message. Embedding
            // failure is degraded (message stays saved without an embedding) and
            // must not be misreported as a persistence failure by callers.
            if (content.isNotBlank()) {
                val embeddingResult =
                    suspendRunCatching {
                        val embedding = embeddingEngine.getEmbedding(content)
                        messageRepository.saveEmbedding(accumulator.messageId, embedding)
                    }
                val embeddingError = embeddingResult.exceptionOrNull()
                if (embeddingError is Error && deferredError == null) {
                    deferredError = embeddingError
                }
                // Exception: degraded — assistant message saved without embedding.
            }
        }

        // Re-apply extracted flags after persisting sources.
        // The extract tool may have called markExtracted before sources were persisted,
        // so the DAO update was a no-op. Now that sources exist in the DB, apply the flags.
        if (extractedUrls.isNotEmpty()) {
            val flagResult =
                suspendRunCatching {
                    chatRepository.markWebSearchSourcesExtracted(extractedUrls.toList())
                }
            val flagError = flagResult.exceptionOrNull()
            if (flagError is Error && deferredError == null) {
                deferredError = flagError
            }
            // Exception: degraded — messages saved; extracted flags may lag
            // until next persist.
        }

        deferredError?.let { throw it }
    }

    private fun sanitizePersistedContent(content: String): String {
        val withoutToolCalls = TOOL_CALL_TRACE_REGEX.replace(content, "")
        return TOOL_RESULT_TRACE_REGEX.replace(withoutToolCalls, "").trim().take(MAX_PERSIST_CONTENT_CHARS)
    }

    private companion object {
        private const val MAX_PERSIST_CONTENT_CHARS = 100_000

        @Suppress("MaxLineLength")
        private val TOOL_CALL_TRACE_REGEX =
            Regex(
                """(?s)<tool_call\b[^>]*>.*?</tool_call>|<!\[CDATA\[<tool>\s*\{.*?\}\s*</tool>\]\]>|autocomplete\s*\{.*?\}\s*autocomplete|,?\{"name"\s*:\s*"[^"]+"\s*,\s*"arguments"\s*:\s*\{[^}]*\}\s*\}\s*,?""",
            )
        private val TOOL_RESULT_TRACE_REGEX = Regex("(?s)<tool_result>.*?</tool_result>")
    }
}
