package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import java.util.concurrent.ConcurrentHashMap

/**
 * Holds live [TurnSession]s by their `ActiveChatTurnKey` (ENC-1194 slice B).
 *
 * Isolation is by key: cancelling or removing one key's session can never
 * touch another key's session. Drivers register their session at submit and
 * remove it once the turn settles; slice C moves drivers onto the registry.
 * This slice builds the registry core only — no driver uses it yet.
 */
class TurnSessionRegistry {
    private val sessions = ConcurrentHashMap<ActiveChatTurnKey, TurnSession>()

    /** Files [session] under its key, replacing any previous session for that key. */
    fun register(session: TurnSession) {
        sessions[session.key] = session
    }

    fun sessionFor(key: ActiveChatTurnKey): TurnSession? = sessions[key]

    fun remove(key: ActiveChatTurnKey): TurnSession? = sessions.remove(key)

    fun keysSnapshot(): Set<ActiveChatTurnKey> = sessions.keys.toSet()

    /** Cancels only [key]'s session (settles its active messages as cancelled). Unknown keys are a no-op. */
    suspend fun cancel(key: ActiveChatTurnKey) {
        sessions[key]?.cancel()
    }
}
