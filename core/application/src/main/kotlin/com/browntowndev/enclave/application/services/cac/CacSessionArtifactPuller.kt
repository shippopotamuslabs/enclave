package com.browntowndev.enclave.application.services.cac

import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.chat.MessageId
import kotlinx.coroutines.CancellationException

/**
 * Shared artifact-pull core for [CacSessionLifecycleService] (ENC-1357):
 * enqueues the WorkManager backstop first, then runs the inline ingest
 * anchored to the producing assistant message, so a late retry anchors
 * to that message. Inline failures fall through to the backstop, which
 * retries after unlock or reconnect; cancellation always propagates.
 */
internal class CacSessionArtifactPuller(
    private val pull: CacSessionArtifactPull,
) {
    suspend fun pullSessionArtifacts(
        binding: CacChatBinding,
        chatId: String,
        originMessageId: MessageId? = null,
    ) {
        val origin = resolveCacOriginMessageId(pull.messagePort, chatId, originMessageId)
        pull.scheduler.enqueue(binding.sessionId, chatId, origin?.value)
        try {
            pull.ingestArtifacts(binding.sessionId, chatId, origin)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Backstop work retries the pull; the turn must not fail on it.
        }
    }
}
