package com.browntowndev.enclave.core.infrastructure.data.cac

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/**
 * Shared JSON configuration for CAC MCP payloads. Unknown keys are ignored
 * so daemon-side additions (folded-state fields Enclave does not model)
 * never break decoding.
 */
internal val cacMcpJson =
    Json {
        ignoreUnknownKeys = true
    }

/** JSON-RPC response envelope returned by the daemon's MCP HTTP endpoint. */
@Serializable
internal data class CacJsonRpcResponse(
    val id: JsonElement? = null,
    val result: JsonElement? = null,
    val error: CacJsonRpcError? = null,
)

@Serializable
internal data class CacJsonRpcError(
    val code: Int = 0,
    val message: String = "",
)

/** `initialize` result: negotiated protocol version and declared capabilities. */
@Serializable
internal data class CacInitializeResult(
    val protocolVersion: String = "",
    val capabilities: CacInitializeCapabilities? = null,
)

@Serializable
internal data class CacInitializeCapabilities(
    /** Non-null when the server declares tool support. */
    val tools: JsonElement? = null,
)

/** `tools/call` result: text content blocks plus the MCP error flag. */
@Serializable
internal data class CacToolCallResult(
    val content: List<CacToolContent> = emptyList(),
    val isError: Boolean = false,
)

@Serializable
internal data class CacToolContent(
    val type: String = "",
    val text: String = "",
)

/**
 * Wire shape of the daemon's folded session state (`session.get_state`,
 * `session.list`). Fields Enclave does not model (tenant, kind, messages,
 * tool_calls, intent notes, archive/sequence bookkeeping) are dropped by
 * [cacMcpJson]'s unknown-key tolerance.
 */
@Serializable
internal data class CacSessionStateDto(
    @SerialName("session_id") val sessionId: String,
    val status: String,
    val environment: String? = null,
    val project: String? = null,
    val provider: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("last_activity_at") val lastActivityAt: String? = null,
    val todos: List<CacTodoDto> = emptyList(),
    val processes: List<CacProcessDto> = emptyList(),
    val waiting: CacWaitingDto? = null,
    val completion: CacCompletionDto? = null,
    val failure: CacFailureDto? = null,
)

@Serializable
internal data class CacTodoDto(
    val text: String,
    val status: String? = null,
)

@Serializable
internal data class CacProcessDto(
    @SerialName("process_id") val processId: String,
    val command: String,
    @SerialName("started_at") val startedAt: String,
    val pid: Int? = null,
    @SerialName("exited_at") val exitedAt: String? = null,
    @SerialName("exit_code") val exitCode: Int? = null,
)

@Serializable
internal data class CacWaitingDto(
    val question: String,
    val since: String? = null,
)

@Serializable
internal data class CacCompletionDto(
    val summary: String? = null,
    val at: String? = null,
)

@Serializable
internal data class CacFailureDto(
    val error: String? = null,
    val at: String? = null,
)

/** `session.create` return shape. `workdir` exists only here, not in folded state. */
@Serializable
internal data class CacCreatedSessionDto(
    @SerialName("session_id") val sessionId: String,
    val environment: String,
    val project: String,
    val provider: String,
    val workdir: String,
    val status: String,
    @SerialName("outbox_dir") val outboxDir: String? = null,
    @SerialName("outbox_guidance") val outboxGuidance: String? = null,
)

/**
 * `session.exec` result. Foreground calls return stdout/stderr/exit_code;
 * background calls additionally carry `process_id` (and `pid`).
 */
@Serializable
internal data class CacExecResultDto(
    val stdout: String = "",
    val stderr: String = "",
    @SerialName("exit_code") val exitCode: Int = 0,
    @SerialName("process_id") val processId: String? = null,
    val pid: Int? = null,
)

/** Projection of the daemon's folded environment state (`env.list` entries). */
@Serializable
internal data class CacEnvironmentDto(
    val name: String,
    val status: String,
    val version: Int = 0,
    val repo: String? = null,
    @SerialName("checkpoint_ref") val checkpointRef: String? = null,
    @SerialName("published_checkpoint_ref") val publishedCheckpointRef: String? = null,
)

/** Wire shape of `session.stop` (`checkpointStopSession`, CAC-117 / ENC-1492). */
@Serializable
internal data class CacStopSessionDto(
    val ok: Boolean = true,
    val stopped: String? = null,
    val status: String? = null,
    @SerialName("checkpoint_id") val checkpointId: String? = null,
    @SerialName("expires_at") val expiresAt: String? = null,
)

/** Wire shape of `checkpoint.list` entries (CAC-120 / ENC-1493). */
@Serializable
internal data class CacSessionCheckpointDto(
    @SerialName("checkpoint_id") val checkpointId: String,
    @SerialName("session_id") val sessionId: String = "",
    val environment: String? = null,
    val repo: String? = null,
    val branch: String? = null,
    @SerialName("head_commit") val headCommit: String? = null,
    val title: String? = null,
    @SerialName("taken_at") val takenAt: String,
    @SerialName("last_activity_at") val lastActivityAt: String? = null,
    @SerialName("expires_at") val expiresAt: String,
    @SerialName("dirty_at_capture") val dirtyAtCapture: Boolean = false,
)

/** Structured error payload emitted by daemon `isError` tool results (CAC-120). */
@Serializable
internal data class CacStructuredErrorDto(
    val ok: Boolean = false,
    val code: String? = null,
    val error: String? = null,
    @SerialName("checkpoint_id") val checkpointId: String? = null,
    @SerialName("expires_at") val expiresAt: String? = null,
)
