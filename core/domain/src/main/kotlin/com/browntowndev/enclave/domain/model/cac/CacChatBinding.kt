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
    /**
     * Outbox directory and guidance returned by session.create (ENC-1466),
     * forwarded into the start_coding_session result so the model learns
     * where finished deliverables go. Persisted with the binding (like
     * [workdir]) so provisioning-poll re-reads keep them; empty for bindings
     * created before schema v19 until their next session create.
     */
    val outboxDir: String = "",
    val outboxGuidance: String = "",
    /**
     * Living-document edit context captured at bind time (ENC-1480, schema
     * v21): the one stored home every contract write reads, so a heal after
     * the provisioning window or process death still writes the replaces
     * section. Nulls for a non-edit chat (a brand-new document); existing
     * rows migrate with nulls.
     */
    val replacesItemId: String? = null,
    val currentStateJson: String? = null,
    val schemaJson: String? = null,
    val livingDocumentTitle: String? = null,
) {
    /** The bind-time [LivingDocumentEditContext], or null for a non-edit chat. */
    fun livingDocumentEditContext(): LivingDocumentEditContext? =
        replacesItemId?.takeIf { it.isNotBlank() }?.let { itemId ->
            LivingDocumentEditContext(
                replacesItemId = itemId,
                currentStateJson = currentStateJson,
                schemaJson = schemaJson,
                title = livingDocumentTitle.orEmpty(),
            )
        }

    /**
     * Copy refreshed from a folded daemon [state]: status and placement are
     * taken from the daemon, falling back to this binding's values when the
     * state carries none, and [updatedAtEpochMs] is stamped with
     * [nowEpochMs]. The single refresh mapping shared by the lifecycle
     * service, the status tool, and background progress polling (ENC-973).
     */
    fun refreshedFrom(
        state: CacSessionState,
        nowEpochMs: Long,
    ): CacChatBinding =
        copy(
            status = state.status,
            environment = state.environment?.takeIf { it.isNotBlank() } ?: environment,
            project = state.project?.takeIf { it.isNotBlank() } ?: project,
            updatedAtEpochMs = nowEpochMs,
        )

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
