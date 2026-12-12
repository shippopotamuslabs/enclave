package com.browntowndev.enclave.domain.model.cac

/**
 * Host-managed binding between one Enclave chat and the CAC session created
 * for it. The daemon base URL is captured at creation time so a binding is
 * never silently reattached after the configured daemon changes.
 *
 * Timestamps are epoch milliseconds: this is an Enclave-owned record, unlike
 * [CacSessionState] whose timestamps mirror the daemon's ISO-8601 strings.
 */
data class CacChatBinding(
    val chatId: String,
    val sessionId: String,
    val daemonUrl: String,
    val environment: String,
    val project: String,
    val status: CacSessionStatus,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
    /**
     * Tombstone flag: a stop for this binding could not be delivered (chat
     * deleted or terminal marking while the daemon was unreachable) and a
     * deferred stop retry is outstanding (ENC-388).
     */
    val pendingStop: Boolean = false,
    /**
     * Workspace path returned by session.create, persisted with the
     * binding (ENC-394): folded daemon state has no workdir, so this
     * host-side record is the durable source. Empty for bindings created
     * before schema v7 until their next session create.
     */
    val workdir: String = "",
) {
    companion object {
        fun fromState(
            state: CacSessionState,
            chatId: String,
            daemonUrl: String,
            nowEpochMs: Long,
        ): CacChatBinding =
            CacChatBinding(
                chatId = chatId,
                sessionId = state.sessionId,
                daemonUrl = daemonUrl,
                environment = state.environment.orEmpty(),
                project = state.project.orEmpty(),
                status = state.status,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            )
    }
}
