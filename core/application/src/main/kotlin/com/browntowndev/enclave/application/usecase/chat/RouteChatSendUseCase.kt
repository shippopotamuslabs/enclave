package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatId
import javax.inject.Inject
import kotlinx.coroutines.Job

/** Outcome of routing one send press; see [RouteChatSendUseCase.route]. */
enum class ChatSendRoute {
    /** The press landed as a live steer; the draft clears. */
    Steered,

    /** A live turn exists but cannot take the press as a steer; the draft stays. */
    KeptDraft,

    /** No steer landed and no inference is running; the press starts a new turn. */
    StartNewTurn,

    /** Inference is already running and no steer landed; the press drops, draft stays. */
    DroppedWhileGenerating,
}

/**
 * Send-press routing (ENC-1251, moved out of the chat orchestrator): a live
 * turn takes the press as a steer through [SteerComposerUseCase]; a press
 * that arrives while the previous send is still starting joins that send and
 * retries the steer once; a press during active inference with no steer
 * landing is dropped; otherwise the press starts a new turn.
 *
 * [route]'s chat-id provider is resolved inside each attempt, never cached
 * across the join: navigation can change the current chat while the previous
 * send starts, and the retry must steer the then-current chat (the old
 * orchestrator read `_currentChatId` fresh inside `submitLiveSteer`).
 */
class RouteChatSendUseCase
    @Inject
    constructor(
        private val steerComposer: SteerComposerUseCase,
    ) {
        suspend fun route(
            chatIdProvider: () -> ChatId?,
            text: String,
            hasAttachments: Boolean,
            previousSend: Job?,
            isInferenceActive: () -> Boolean,
        ): ChatSendRoute {
            attemptSteer(chatIdProvider, text, hasAttachments)?.let { route -> return route }
            if (previousSend?.isActive == true) {
                previousSend.join()
                attemptSteer(chatIdProvider, text, hasAttachments)?.let { route -> return route }
            }
            return if (isInferenceActive()) ChatSendRoute.DroppedWhileGenerating else ChatSendRoute.StartNewTurn
        }

        private suspend fun attemptSteer(
            chatIdProvider: () -> ChatId?,
            text: String,
            hasAttachments: Boolean,
        ): ChatSendRoute? {
            val resolvedChatId = chatIdProvider() ?: return null
            return when (
                steerComposer.dispatchDuringLiveTurn(
                    chatId = resolvedChatId,
                    text = text,
                    hasAttachments = hasAttachments,
                )
            ) {
                null -> null
                SteerDuringTurn.Submitted -> ChatSendRoute.Steered
                SteerDuringTurn.KeptDraft -> ChatSendRoute.KeptDraft
            }
        }
    }
