package com.browntowndev.enclave.domain.model.cac

/**
 * Session checkpoint summary returned by daemon `checkpoint.list` (CAC-120 / ENC-1493).
 * The daemon session id is deliberately not modeled here: it stays on the
 * wire DTO only and never appears in agent tool JSON.
 */
data class CacSessionCheckpoint(
    val checkpointId: String,
    val environment: String? = null,
    val repo: String? = null,
    val branch: String? = null,
    val headCommit: String? = null,
    val title: String? = null,
    val takenAt: String,
    val lastActivityAt: String? = null,
    val expiresAt: String,
    val dirtyAtCapture: Boolean = false,
)
