package com.browntowndev.enclave.domain.model.cac

/**
 * Result of creating a CAC session (`session.create`). The status is
 * PROVISIONING while a named environment's setup script replays, otherwise
 * RUNNING. The daemon's vault bootstrap file path is deliberately not
 * modeled; Enclave never reads it.
 */
data class CacCreatedSession(
    val sessionId: String,
    val environment: String,
    val project: String,
    val provider: String,
    val workdir: String,
    val status: CacSessionStatus,
    /** Daemon outbox directory for finished deliverables (ENC-1466); empty when the daemon omits it. */
    val outboxDir: String = "",
    /** Daemon guidance text for the outbox contract (ENC-1466); empty when the daemon omits it. */
    val outboxGuidance: String = "",
)
