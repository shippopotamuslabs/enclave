package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.domain.model.cac.CacCheckpointStopResult
import com.browntowndev.enclave.domain.model.cac.CacCreateSessionRequest
import com.browntowndev.enclave.domain.model.cac.CacCreatedSession
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentInfo
import com.browntowndev.enclave.domain.model.cac.CacExecOutcome
import com.browntowndev.enclave.domain.model.cac.CacProcessInfo
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionCheckpoint
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacTodoItem
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [CacSessionPort] implementation over [CacMcpClient] (ENC-386).
 *
 * The endpoint is resolved per call by [CacEndpointResolver]: the
 * ENC-1030 gateway, or a debug-build daemon override when one is
 * present. Stored daemon URLs from older installs are ignored.
 */
@Singleton
// ENC-1433: implements CacSessionPort in full; the function count mirrors that port surface while delegates own the internal logic.
@Suppress("TooManyFunctions")
class CacSessionPortImpl
    @Inject
    constructor(
        private val client: CacMcpClient,
        private val endpointResolver: CacEndpointResolver,
    ) : CacSessionPort {
        override suspend fun createSession(request: CacCreateSessionRequest): CacCreatedSession {
            val arguments =
                buildJsonObject {
                    request.environment?.takeIf { it.isNotBlank() }?.let { put("environment", it) }
                    request.project?.takeIf { it.isNotBlank() }?.let { put("project", it) }
                    request.branch?.takeIf { it.isNotBlank() }?.let { put("branch", it) }
                    request.checkpointId?.takeIf { it.isNotBlank() }?.let { put("checkpoint_id", it) }
                }
            val text =
                try {
                    client.callTool(endpoint(), "session.create", arguments)
                } catch (error: CacRemoteException.DaemonError) {
                    throw mapCreateSessionDaemonError(error)
                }
            return decodePayload<CacCreatedSessionDto>(text).toDomain()
        }

        private fun mapCreateSessionDaemonError(error: CacRemoteException.DaemonError): CacRemoteException {
            val dto =
                try {
                    cacMcpJson.decodeFromString<CacStructuredErrorDto>(error.errorMessage)
                } catch (_: SerializationException) {
                    return error
                }
            return when (dto.code) {
                "checkpoint_expired" ->
                    CacRemoteException.CheckpointExpired(
                        checkpointId = dto.checkpointId,
                        expiresAt = dto.expiresAt,
                        detail = dto.error,
                    )
                "checkpoint_restore_failed" ->
                    CacRemoteException.CheckpointRestoreFailed(
                        checkpointId = dto.checkpointId,
                        detail = dto.error,
                    )
                else -> error
            }
        }

        override suspend fun execute(
            sessionId: String,
            command: String,
            timeoutMs: Long?,
            background: Boolean,
        ): CacExecOutcome {
            val arguments =
                buildJsonObject {
                    put("session_id", sessionId)
                    put("command", command)
                    timeoutMs?.let { put("timeout_ms", it) }
                    if (background) put("background", true)
                }
            val callTimeoutMs = (timeoutMs ?: DEFAULT_EXEC_TIMEOUT_MS) + EXEC_TIMEOUT_BUFFER_MS
            val text = sessionToolText(sessionId, "session.exec", arguments, callTimeoutMs)
            return decodePayload<CacExecResultDto>(text).toDomain()
        }

        override suspend fun readFile(
            sessionId: String,
            path: String,
        ): String =
            sessionToolText(
                sessionId,
                "session.read",
                buildJsonObject {
                    put("session_id", sessionId)
                    put("path", path)
                },
            )

        override suspend fun writeFile(
            sessionId: String,
            path: String,
            content: String,
        ) {
            sessionToolText(
                sessionId,
                "session.write",
                buildJsonObject {
                    put("session_id", sessionId)
                    put("path", path)
                    put("content", content)
                },
            )
        }

        override suspend fun editFile(
            sessionId: String,
            path: String,
            oldText: String,
            newText: String,
        ) {
            sessionToolText(
                sessionId,
                "session.edit",
                buildJsonObject {
                    put("session_id", sessionId)
                    put("path", path)
                    put("old_text", oldText)
                    put("new_text", newText)
                },
            )
        }

        override suspend fun listProcesses(sessionId: String): List<CacProcessInfo> =
            decodePayload<List<CacProcessDto>>(
                sessionToolText(sessionId, "session.process_list", sessionArguments(sessionId)),
            ).map { it.toDomain() }

        override suspend fun readProcessLog(
            sessionId: String,
            processId: String,
            lines: Int?,
        ): String =
            sessionToolText(
                sessionId,
                "session.process_log",
                buildJsonObject {
                    put("session_id", sessionId)
                    put("process_id", processId)
                    lines?.let { put("lines", it) }
                },
            )

        override suspend fun killProcess(
            sessionId: String,
            processId: String,
        ) {
            sessionToolText(
                sessionId,
                "session.process_kill",
                buildJsonObject {
                    put("session_id", sessionId)
                    put("process_id", processId)
                },
            )
        }

        override suspend fun setTodos(
            sessionId: String,
            todos: List<CacTodoItem>,
        ) {
            sessionToolText(
                sessionId,
                "session.set_todos",
                buildJsonObject {
                    put("session_id", sessionId)
                    put(
                        "todos",
                        buildJsonArray {
                            todos.forEach { todo ->
                                add(
                                    buildJsonObject {
                                        put("text", todo.text)
                                        put("status", todo.status)
                                    },
                                )
                            }
                        },
                    )
                },
            )
        }

        override suspend fun complete(
            sessionId: String,
            summary: String?,
        ) {
            sessionToolText(
                sessionId,
                "session.complete",
                buildJsonObject {
                    put("session_id", sessionId)
                    summary?.let { put("summary", it) }
                },
            )
        }

        override suspend fun fail(
            sessionId: String,
            error: String?,
        ) {
            sessionToolText(
                sessionId,
                "session.fail",
                buildJsonObject {
                    put("session_id", sessionId)
                    error?.let { put("error", it) }
                },
            )
        }

        override suspend fun getState(sessionId: String): CacSessionState =
            decodePayload<CacSessionStateDto>(
                sessionToolText(sessionId, "session.get_state", sessionArguments(sessionId)),
            ).toDomain()

        override suspend fun listSessions(): List<CacSessionState> =
            decodePayload<List<CacSessionStateDto>>(
                client.callTool(endpoint(), "session.list", buildJsonObject {}),
            ).map { it.toDomain() }

        /**
         * Routes through daemon `checkpointStopSession` (CAC-117 / ENC-1492):
         * returns the verified checkpoint metadata when captured. Failure to
         * capture or verify returns `isError` and throws [CacRemoteException.DaemonError]
         * while leaving the sprite alive.
         */
        override suspend fun stop(sessionId: String): CacCheckpointStopResult {
            val text = sessionToolText(sessionId, "session.stop", sessionArguments(sessionId))
            if (text.isBlank()) return CacCheckpointStopResult()
            val dto = decodePayload<CacStopSessionDto>(text)
            // ENC-1492: an explicit ok=false payload is a failed checkpoint
            // stop even without the MCP isError flag; never report it as a
            // clean stop (the binding would record STOPPED with no checkpoint).
            if (!dto.ok) {
                val status = dto.status?.takeIf { it.isNotBlank() }
                throw CacRemoteException.DaemonError(
                    if (status != null) "session stop failed: $status" else "session stop failed",
                )
            }
            return dto.toDomain()
        }

        override suspend fun listEnvironments(): List<CacEnvironmentInfo> =
            decodePayload<List<CacEnvironmentDto>>(
                client.callTool(endpoint(), "env.list", buildJsonObject {}),
            ).map { it.toDomain() }

        override suspend fun listSessionCheckpoints(
            environment: String?,
            branch: String?,
        ): List<CacSessionCheckpoint> {
            val arguments =
                buildJsonObject {
                    environment?.takeIf { it.isNotBlank() }?.let { put("environment", it) }
                    branch?.takeIf { it.isNotBlank() }?.let { put("branch", it) }
                }
            return decodePayload<List<CacSessionCheckpointDto>>(
                client.callTool(endpoint(), "checkpoint.list", arguments),
            ).map { it.toDomain() }
        }

        /**
         * Resolves the current endpoint via [CacEndpointResolver], or
         * throws [CacRemoteException.NotConfigured]. A configured
         * daemon URL selects the direct-daemon mode; otherwise the
         * ENC-1030 gateway is the default and the ID token is the
         * credential.
         */
        private suspend fun endpoint(): CacEndpoint = endpointResolver.resolveEndpoint()

        /**
         * Calls a session-scoped tool, translating the daemon's
         * `unknown session <id>` error text into [CacRemoteException.SessionGone].
         */
        private suspend fun sessionToolText(
            sessionId: String,
            toolName: String,
            arguments: JsonObject,
            callTimeoutMs: Long? = null,
        ): String =
            try {
                client.callTool(endpoint(), toolName, arguments, callTimeoutMs)
            } catch (error: CacRemoteException.DaemonError) {
                if (error.errorMessage.startsWith(UNKNOWN_SESSION_PREFIX)) {
                    throw CacRemoteException.SessionGone(sessionId)
                }
                throw error
            }

        private fun sessionArguments(sessionId: String): JsonObject =
            buildJsonObject {
                put("session_id", sessionId)
            }

        private inline fun <reified T> decodePayload(text: String): T = decodeCacPayload(text)

        private companion object {
            const val UNKNOWN_SESSION_PREFIX = "unknown session"
            const val DEFAULT_EXEC_TIMEOUT_MS = 120_000L
            const val EXEC_TIMEOUT_BUFFER_MS = 30_000L
        }
    }
