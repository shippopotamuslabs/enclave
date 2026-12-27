package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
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
}
