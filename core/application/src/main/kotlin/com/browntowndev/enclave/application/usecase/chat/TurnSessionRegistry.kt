package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Holds live [TurnSession]s by their [ActiveChatTurnKey].
 *
 * A key has at most one live session, and only that session publishes for
 * the key: [register] fences any evicted session for the same key, so the
 * evicted session settles cancelled and never publishes again. Isolation
 * is by key: cancelling or removing one key's session never touches
 * another key's session.
 */
@Singleton
class TurnSessionRegistry
    @Inject
    constructor() {
    private val sessions = ConcurrentHashMap<ActiveChatTurnKey, TurnSession>()

    /** Files [session] under its key, fencing any previous session for that key. */
    fun register(session: TurnSession) {
        val evicted = sessions.put(session.key, session)
        if (evicted != null && evicted !== session) {
            evicted.fence()
        }
    }

    fun sessionFor(key: ActiveChatTurnKey): TurnSession? = sessions[key]

    fun remove(key: ActiveChatTurnKey): TurnSession? = sessions.remove(key)

    /** Removes the session for [key] only when it is still [expectedSession]. */
    fun remove(
        key: ActiveChatTurnKey,
        expectedSession: TurnSession,
    ): Boolean = sessions.remove(key, expectedSession)

    fun keysSnapshot(): Set<ActiveChatTurnKey> = sessions.keys.toSet()

    /**
     * Runs [block] as the registered owner of [session]: register, start,
     * execute, then remove in `finally` (only when still the registered
     * session). Driver failures and cancellation propagate unchanged after
     * the [TurnSession.execute] settle and the removal.
     */
    suspend fun runRegistered(
        session: TurnSession,
        block: suspend TurnSession.() -> Unit,
    ) {
        register(session)
        try {
            session.start()
            session.execute(block)
        } finally {
            remove(session.key, session)
        }
    }

    /** Cancels only [key]'s session. Unknown keys are a no-op. */
    suspend fun cancel(key: ActiveChatTurnKey) {
        sessions[key]?.cancel()
    }

    /**
     * Stop as signal only (ENC-1194 slice E): asks the session owning
     * [key] to perform the terminal transition, persist, and publish.
     * Unknown keys are a no-op; the caller never writes the DB itself.
     */
    suspend fun requestCancel(key: ActiveChatTurnKey) {
        sessions[key]?.cancel()
    }

    /**
     * True when a live session owns [messageId] in [chatId]: either the
     * message is the session's primary assistant message, or the session
     * holds a phase for it (council seats share the primary key).
     */
    fun hasLiveSessionForMessage(
        chatId: ChatId,
        messageId: MessageId,
    ): Boolean = sessions.values.any { session ->
        session.key.chatId == chatId &&
            (session.key.assistantMessageId == messageId || session.phaseFor(messageId) != null)
    }
}
