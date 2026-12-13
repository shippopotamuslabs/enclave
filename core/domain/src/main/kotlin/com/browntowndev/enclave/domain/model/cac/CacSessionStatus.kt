package com.browntowndev.enclave.domain.model.cac

import java.util.Locale

/**
 * Folded CAC session status as reported by the daemon in `session.get_state`.
 *
 * [UNKNOWN] is the forward-compatible fallback for status strings added by
 * newer daemon versions, so decoding a folded state never fails on an
 * unrecognized status.
 */
enum class CacSessionStatus {
    PROVISIONING,
    RUNNING,
    IDLE,
    WAITING,
    DONE,
    FAILED,
    STOPPED,
    UNKNOWN,
    ;

    val isTerminal: Boolean
        get() = this == DONE || this == FAILED || this == STOPPED

    companion object {
        fun fromWire(raw: String?): CacSessionStatus =
            when (raw?.trim()?.lowercase(Locale.ROOT)) {
                "provisioning" -> PROVISIONING
                "running" -> RUNNING
                "idle" -> IDLE
                "waiting" -> WAITING
                "done" -> DONE
                "failed" -> FAILED
                "stopped" -> STOPPED
                else -> UNKNOWN
            }
    }
}
