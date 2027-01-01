package com.browntowndev.enclave.domain.model.chat

/**
 * Shared name of the chat-id navigation argument / saved-state key.
 *
 * Single definition for every consumer of the `chatId` argument:
 * `feature/chat` (saved-state reads/writes), `:app` navigation templates
 * and graphs, and the chat notification deep link in
 * `feature/chat-inference-service`. All of those modules depend on
 * `:core:domain` (where [ChatId] also lives); `feature/chat-inference-service`
 * cannot depend on `feature/chat`, so the constant cannot live there.
 */
object ChatNavArgs {
    const val CHAT_ID = "chatId"

    /** Pull-request number argument of the GitHub PR destination (ENC-1428); nullable for legacy entries. */
    const val PR_NUMBER = "prNumber"
}
