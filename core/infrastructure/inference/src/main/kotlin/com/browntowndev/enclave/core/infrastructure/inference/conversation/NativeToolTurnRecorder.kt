package com.browntowndev.enclave.core.infrastructure.inference.conversation

/** One completed native LiteRT tool turn: the request the model made and the result it received. */
data class CompletedNativeToolTurn(
    val toolName: String,
    val argumentsJson: String,
    val resultJson: String,
)

/**
 * Append-only record of native tool turns completed in the current LiteRT turn.
 * The live native conversation keeps these turns internally but exposes no read
 * back, so the steer preface rebuilds them from this record before close (ENC-1242).
 */
internal class NativeToolTurnRecorder {
    private val lock = Any()
    private val turns = mutableListOf<CompletedNativeToolTurn>()

    fun record(turn: CompletedNativeToolTurn) {
        synchronized(lock) { turns += turn }
    }

    fun snapshot(): List<CompletedNativeToolTurn> = synchronized(lock) { turns.toList() }

    fun reset() {
        synchronized(lock) { turns.clear() }
    }
}

/** Read-back surface for [NativeToolTurnRecorder] on the conversation manager (ENC-1242). */
internal interface CompletedNativeToolTurnsProvider {
    fun completedNativeToolTurns(): List<CompletedNativeToolTurn>
}
