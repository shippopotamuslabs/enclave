package com.browntowndev.enclave.domain.model.cac

/**
 * Typed result of a CAC coding tool execution (ENC-394 review).
 *
 * The application use case returns plain domain values only; encoding
 * them into the agent-facing JSON wire format is the infrastructure
 * adapter's job (the CompositeToolExecutor boundary in
 * :core:infrastructure:data). The daemon session id never appears in
 * any variant.
 */
sealed interface CacToolOutcome {
    /** Soft failure the model can react to; see [CacToolSoftFailure]. */
    data class SoftFailure(
        val failure: CacToolSoftFailure,
    ) : CacToolOutcome

    /** Completed command; streams already capped host-side. */
    data class CommandCompleted(
        val exitCode: Int,
        val stdout: String,
        val stderr: String,
        val truncated: Boolean,
        val omittedChars: Int,
    ) : CacToolOutcome

    /** Background command started; carries the model-facing process id. */
    data class CommandBackground(
        val processId: String,
    ) : CacToolOutcome

    /** File slice already windowed and capped host-side. */
    data class FileRead(
        val path: String,
        val content: String,
        val startLine: Int,
        val totalLines: Int,
        val truncated: Boolean,
    ) : CacToolOutcome

    /** File written or edited. */
    data class FileWritten(
        val path: String,
    ) : CacToolOutcome

    /**
     * Available daemon environments plus the configured defaults, for
     * list_coding_environments (ENC-972). [knownProjects] carries only
     * client-known project data (the configured default project, when
     * set); the daemon publishes no project list.
     */
    data class EnvironmentList(
        val environments: List<CacEnvironmentInfo>,
        val defaultEnvironment: String,
        val defaultProject: String,
    ) : CacToolOutcome {
        val knownProjects: List<String>
            get() = if (defaultProject.isNotBlank()) listOf(defaultProject) else emptyList()
    }

    /** Saved session checkpoints for `list_session_checkpoints` (CAC-120 / ENC-1493). */
    data class CheckpointList(
        val checkpoints: List<CacSessionCheckpoint>,
    ) : CacToolOutcome

    data class ProcessList(
        val processes: List<CacProcessInfo>,
    ) : CacToolOutcome

    /** Background process log slice, already capped host-side. */
    data class ProcessLog(
        val processId: String,
        val log: String,
        val truncated: Boolean,
        val omittedChars: Int,
    ) : CacToolOutcome

    data class ProcessKilled(
        val processId: String,
    ) : CacToolOutcome

    /** Todos replaced on the daemon session; [count] entries now set. */
    data class TodosUpdated(
        val count: Int,
    ) : CacToolOutcome

    /**
     * Host projection of the folded session state for
     * coding_session_status. Workdir comes from the persisted binding
     * (the daemon fold has none); processes are deliberately excluded:
     * the model calls list_processes on demand.
     */
    data class SessionStatusView(
        val status: CacSessionStatus,
        val environment: String,
        val project: String,
        val workdir: String,
        val todos: List<CacTodoItem>,
        val createdAt: String?,
        val lastActivityAt: String?,
        /** Daemon-reported failure error, surfaced so a failed session explains itself (ENC-973). */
        val error: String? = null,
    ) : CacToolOutcome
}
