package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.application.port.inference.ChatTitleGeneratorPort
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.domain.util.ChatTitleSanitizer
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

/**
 * Generates a chat title on-device and applies it via [ChatPort.renameChat].
 *
 * Runs asynchronously, in parallel with the main inference turn. The chat already has a
 * deterministic truncated title (set at creation time), so this use case only *upgrades*
 * it. If the generator returns `null` or low-quality output, the existing title is kept
 * (no-op) — there is no user-facing failure path.
 */
open class GenerateChatTitleUseCase
    @Inject
    constructor(
        private val titleGenerator: ChatTitleGeneratorPort,
        private val chatRepository: ChatPort,
    ) {
        /**
         * @param chatId The chat whose title should be upgraded.
         * @param prompt The first user message text.
         */
        open suspend operator fun invoke(
            chatId: ChatId,
            prompt: String,
        ) {
            if (prompt.isBlank()) return
            val raw =
                try {
                    titleGenerator.generateTitle(prompt)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Degraded: fall back to the existing chat title.
                    null
                }
            val title = ChatTitleSanitizer.sanitize(raw)
            if (title == null) {
                return
            }
            chatRepository.renameChat(chatId, title)
        }
    }
