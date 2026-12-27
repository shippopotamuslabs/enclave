package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ConversationBenchmarkSnapshot
import com.browntowndev.enclave.application.port.inference.ConversationResponse
import com.browntowndev.enclave.application.port.inference.OnDeviceConversationPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.Message
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Implementation of [OnDeviceConversationPort] that wraps LiteRT's [Conversation].
 * This adapter handles Message creation and Content parsing, providing a clean
 * domain-focused interface.
 *
 * @param conversation The LiteRT Conversation to wrap.
 */
class ConversationImpl(
    private val conversation: Conversation,
    private val loggingPort: LoggingPort,
    private val imageToPngBytes: suspend (String) -> ByteArray,
) : OnDeviceConversationPort {
    companion object {
        private const val TAG = "ConversationImpl"
    }

    private val mutex = Mutex()

    override fun cancelProcess() {
        loggingPort.debug(TAG, "Cancelling LiteRT conversation process")
        conversation.cancelProcess()
    }

    @OptIn(ExperimentalApi::class)
    override fun benchmarkInfo(): ConversationBenchmarkSnapshot? =
        try {
            val info = conversation.getBenchmarkInfo()
            ConversationBenchmarkSnapshot(
                initTimeInSecond = info.initTimeInSecond,
                timeToFirstTokenInSecond = info.timeToFirstTokenInSecond,
                lastPrefillTokenCount = info.lastPrefillTokenCount,
                lastDecodeTokenCount = info.lastDecodeTokenCount,
                lastPrefillTokensPerSecond = info.lastPrefillTokensPerSecond,
                lastDecodeTokensPerSecond = info.lastDecodeTokensPerSecond,
            )
        } catch (e: Exception) {
            loggingPort.warning(TAG, "LiteRT benchmark info unavailable; falling back to estimated telemetry", e)
            null
        }

    override fun sendMessageAsync(
        message: String,
        options: GenerationOptions?,
    ): Flow<ConversationResponse> =
        flow {
            mutex.withLock {
                val userMessage = buildUserMessage(message, options)

                // Map reasoningBudget to LiteRT extraContext toggle
                // ARCHITECTURE FIX: Pass null to disable thinking instead of "false" string,
                // to match official Google Edge Gallery behavior and avoid unintended activation.
                val extraContext =
                    if ((options?.reasoningBudget ?: 0) > 0) {
                        mapOf("enable_thinking" to "true")
                    } else {
                        null
                    }

                loggingPort.debug(
                    TAG,
                    "sendMessageAsync reasoningBudget=${options?.reasoningBudget ?: 0}, " +
                        "enable_thinking_present=${extraContext != null}",
                )

                conversation.sendMessageAsync(userMessage, extraContext ?: emptyMap()).collect { partialResult ->
                    val text =
                        partialResult.contents.contents
                            .filterIsInstance<Content.Text>()
                            .joinToString(separator = "") { it.text }

                    val thought = partialResult.channels["thought"] ?: ""

                    emit(ConversationResponse(text = text, thought = thought))
                }
            }
        }.flowOn(Dispatchers.IO)

    private suspend fun buildUserMessage(
        message: String,
        options: GenerationOptions?,
    ): Message {
        var imageUris = options?.imageUris.orEmpty()
        if (imageUris.size > 1) {
            loggingPort.warning(TAG, "LiteRT supports only 1 image per request. Ignoring extra images.")
            imageUris = listOf(imageUris.first())
        }
        if (imageUris.isEmpty()) {
            return Message.user(message)
        }

        // Text last for the accurate last token; the trim-based blank check stays here.
        return liteRtImageUserMessage(
            imageUri = imageUris.first(),
            text = message.takeIf { it.trim().isNotEmpty() },
            imageToPngBytes = imageToPngBytes,
        )
    }
}

/**
 * Shared LiteRT image user-message construction (ENC-1245): image first, optional text last.
 * Callers own truncation, warnings, and blank predicates; a null [text] yields image-only contents.
 * Decode failures from [imageToPngBytes] propagate to the caller unchanged.
 */
internal suspend fun liteRtImageUserMessage(
    imageUri: String,
    text: String?,
    imageToPngBytes: suspend (String) -> ByteArray,
): Message {
    val contents = mutableListOf<Content>(Content.ImageBytes(imageToPngBytes(imageUri)))
    if (text != null) contents += Content.Text(text)
    return Message.user(Contents.of(contents))
}
