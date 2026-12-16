package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.ProviderAppendOnlyContext
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.ProviderAppendOnlyContextFactory

/** State-key bucket for turns that carry no usable chat id. */
internal const val NO_CHAT_STATE_KEY = "__no_chat__"

/** The non-blank chat id value for [chatId], or null when the id is absent or blank. */
internal fun openAiChatStateKeyOrNull(chatId: ChatId?): String? = chatId?.value?.takeIf { it.isNotBlank() }

/** State key for [chatId]; absent or blank ids share the [NO_CHAT_STATE_KEY] bucket. */
internal fun openAiChatStateKey(chatId: ChatId?): String = openAiChatStateKeyOrNull(chatId) ?: NO_CHAT_STATE_KEY

/** Per-chat append-only transcript context owned outside the inference service class. */
internal class OpenAiAppendOnlySession(
    private val host: OpenAiSdkTurnHost,
) {
    private val loggingPort get() = host.loggingPort
    private val tag get() = host.tag

    private val appendOnlyContexts = mutableMapOf<String, ProviderAppendOnlyContext>()
    private var activeAppendOnlyKey: String? = null

    fun appendOnlyContextForTests(): ProviderAppendOnlyContext? = activeAppendOnlyKey?.let(appendOnlyContexts::get)

    fun clearOnRustCompactionBoundary(revisionAfter: Long? = null) {
        appendOnlyContexts.values.forEach { it.clearOnRustCompactionBoundary(revisionAfter) }
    }

    fun resetForNewPrompt(chatId: ChatId? = null) {
        val key = openAiChatStateKeyOrNull(chatId) ?: activeAppendOnlyKey
        key?.let { appendOnlyContexts[it]?.markTurnBoundaryForReanchor() }
    }

    fun close() {
        appendOnlyContexts.values.forEach { it.invalidate() }
        appendOnlyContexts.clear()
        activeAppendOnlyKey = null
    }

    fun ensureAppendOnlyContext(chatId: ChatId?): ProviderAppendOnlyContext {
        val key = openAiChatStateKey(chatId)
        activeAppendOnlyKey = key
        appendOnlyContexts[key]?.let { return it }
        return ProviderAppendOnlyContextFactory
            .create(
                onLogCleared = { reason ->
                    loggingPort.warning(
                        tag,
                        "Append-only message log cleared: $reason",
                    )
                },
            ).also { appendOnlyContexts[key] = it }
    }
}
