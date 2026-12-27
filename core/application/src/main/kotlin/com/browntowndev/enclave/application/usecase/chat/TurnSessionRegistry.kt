package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.DegradedSteerHandoff
import com.browntowndev.enclave.domain.model.chat.MessageId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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
    internal val settledDegradedHandoffs = ConcurrentHashMap<ChatId, CopyOnWriteArrayList<DegradedSteerHandoff>>()
    private val publishLock = Any()
    private val membershipState = MutableStateFlow<Map<ActiveChatTurnKey, TurnSession>>(emptyMap())
    internal val membership: StateFlow<Map<ActiveChatTurnKey, TurnSession>> = membershipState.asStateFlow()

    /** Files [session] under its key, fencing any previous session for that key. */
    fun register(session: TurnSession) {
        val evicted: TurnSession?
        synchronized(publishLock) {
            evicted = sessions.put(session.key, session)
            publishMembershipLocked()
        }
        if (evicted != null && evicted !== session) {
            evicted.fence()
        }
    }

    fun sessionFor(key: ActiveChatTurnKey): TurnSession? = sessions[key]

    fun remove(key: ActiveChatTurnKey): TurnSession? =
        synchronized(publishLock) {
            val removed = sessions.remove(key)
            if (removed != null) publishMembershipLocked()
            removed
        }

    /** Removes the session for [key] only when it is still [expectedSession]. */
    fun remove(
        key: ActiveChatTurnKey,
        expectedSession: TurnSession,
    ): Boolean =
        synchronized(publishLock) {
            val removed = sessions.remove(key, expectedSession)
            if (removed) publishMembershipLocked()
            removed
        }

    private fun publishMembershipLocked() {
        membershipState.value = sessions.toMap()
    }

    fun keysSnapshot(): Set<ActiveChatTurnKey> = synchronized(publishLock) { sessions.keys.toSet() }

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
            session.degradedHandoffs().forEach { handoff ->
                val stashed =
                    settledDegradedHandoffs.computeIfAbsent(session.key.chatId) { CopyOnWriteArrayList() }
                if (stashed.none { stashedHandoff -> stashedHandoff.id == handoff.id }) {
                    stashed.add(handoff)
                }
            }
            remove(session.key, session)
        }
    }

    /**
     * Cancels only [key]'s session (stop as signal, ENC-1194 slice E):
     * the owning session performs the terminal transition, persist, and
     * publish; the caller never writes the DB itself. Unknown keys are
     * a no-op.
     */
    suspend fun cancel(key: ActiveChatTurnKey) {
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
