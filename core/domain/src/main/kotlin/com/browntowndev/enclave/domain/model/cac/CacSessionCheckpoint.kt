package com.browntowndev.enclave.domain.model.cac

/**
 * Session checkpoint summary returned by daemon `checkpoint.list` (CAC-120 / ENC-1493).
 * Note: [sessionId] is retained for UI/host use only and never emitted in agent tool JSON.
 */
data class CacSessionCheckpoint(
    val checkpointId: String,
    val sessionId: String = "",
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
