package com.browntowndev.enclave.domain.model.cac

/**
 * Projection of the daemon's folded session state (`session.get_state`),
 * limited to what Enclave consumers need: identity, status, placement
 * (environment/project), activity timestamps, todos, processes, and the
 * waiting/terminal-outcome details. The daemon's message feed, tool-call
 * timeline, intent notes, and archive/sequence bookkeeping are not modeled.
 *
 * Timestamps are the daemon's ISO-8601 strings, passed through verbatim.
 */
data class CacSessionState(
    val sessionId: String,
    val status: CacSessionStatus,
    val environment: String? = null,
    val project: String? = null,
    val provider: String? = null,
    val createdAt: String? = null,
    val lastActivityAt: String? = null,
    val todos: List<CacTodoItem> = emptyList(),
    val processes: List<CacProcessInfo> = emptyList(),
    val waiting: CacWaitingInfo? = null,
    val completion: CacCompletionInfo? = null,
    val failure: CacFailureInfo? = null,
) {
    val hasRunningProcess: Boolean
        get() = processes.any { it.isRunning }
}

/** Why a session is waiting on the user, exposed by the fold while status is WAITING. */
data class CacWaitingInfo(
    val question: String,
    val since: String? = null,
)

/** Terminal outcome recorded by `session.complete`; survives a later stop. */
data class CacCompletionInfo(
    val summary: String? = null,
    val at: String? = null,
)

/** Terminal outcome recorded by `session.fail`; survives a later stop. */
data class CacFailureInfo(
    val error: String? = null,
    val at: String? = null,
)
