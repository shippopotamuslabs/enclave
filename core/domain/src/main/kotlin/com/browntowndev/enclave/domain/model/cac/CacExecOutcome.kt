package com.browntowndev.enclave.domain.model.cac

/**
 * Outcome of running a command in a CAC session, mirroring the daemon's
 * `session.exec`: foreground calls complete with captured output, while
 * background calls detach immediately and hand back a process id.
 */
sealed interface CacExecOutcome {
    data class Completed(
        val stdout: String,
        val stderr: String,
        val exitCode: Int,
    ) : CacExecOutcome

    data class Background(
        val processId: String,
    ) : CacExecOutcome
}
