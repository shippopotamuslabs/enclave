package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.port.security.CacCredentialPort
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.domain.model.cac.CacCreatedSession
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentInfo
import com.browntowndev.enclave.domain.model.cac.CacExecOutcome
import com.browntowndev.enclave.domain.model.cac.CacProcessInfo
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacTodoItem
import com.browntowndev.enclave.domain.model.cac.normalizeCacMcpUrl
import kotlinx.coroutines.flow.first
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
 * Configuration is resolved per call, so edits in the configure screen
 * (or a cleared credential) take effect immediately without restarting
 * the client. Two endpoint modes (ENC-1030):
 *
 * - A user-configured daemon URL in the persisted CAC settings wins:
 *   the daemon URL comes from the settings and the bearer credential is
 *   the stored MCP password from [CacCredentialPort].
 * - With no configured URL, the ENC-1030 `cacGateway` Firebase Function
 *   is the endpoint and the bearer credential is the signed-in user's
 *   Firebase ID token from [FirebaseIdTokenProvider]. The gateway
 *   resolves the tenant from that token alone; the stored MCP password
 *   is never consulted in this mode. Signed-out (no token) resolves to
 *   [CacRemoteException.NotConfigured], never to a configuration prompt.
 */
@Singleton
@Suppress("TooManyFunctions")
class CacSessionPortImpl
    @Inject
    constructor(
        private val client: CacMcpClient,
        private val settingsPort: SettingsPort,
        private val credentialPort: CacCredentialPort,
        private val idTokenProvider: FirebaseIdTokenProvider,
        private val gatewayUrlProvider: CacGatewayUrlProvider,
    ) : CacSessionPort {
        override suspend fun createSession(
            environment: String?,
            project: String?,
        ): CacCreatedSession {
            val arguments =
                buildJsonObject {
                    environment?.takeIf { it.isNotBlank() }?.let { put("environment", it) }
                    project?.takeIf { it.isNotBlank() }?.let { put("project", it) }
                }
            return decodePayload<CacCreatedSessionDto>(client.callTool(endpoint(), "session.create", arguments)).toDomain()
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

        override suspend fun stop(sessionId: String) {
            sessionToolText(sessionId, "session.stop", sessionArguments(sessionId))
        }

        override suspend fun listEnvironments(): List<CacEnvironmentInfo> =
            decodePayload<List<CacEnvironmentDto>>(
                client.callTool(endpoint(), "env.list", buildJsonObject {}),
            ).map { it.toDomain() }

        /**
         * Resolves the current endpoint, or throws
         * [CacRemoteException.NotConfigured]. A configured daemon URL
         * selects the direct-daemon mode; otherwise the ENC-1030
         * gateway is the default and the ID token is the credential.
         */
        private suspend fun endpoint(): CacEndpoint {
            val config = settingsPort.settingsFlow.first().cacConfig
            if (config.daemonUrl.isNotBlank()) {
                val password = credentialPort.getCacMcpPassword()
                if (password.isNullOrBlank()) {
                    throw CacRemoteException.NotConfigured
                }
                return CacEndpoint(mcpUrl = normalizeCacMcpUrl(config.daemonUrl), password = password)
            }
            val idToken = idTokenProvider.idToken()
            if (idToken.isNullOrBlank()) {
                throw CacRemoteException.NotConfigured
            }
            val gatewayUrl = gatewayUrlProvider.gatewayUrl() ?: throw CacRemoteException.NotConfigured
            return CacEndpoint(mcpUrl = gatewayUrl, password = idToken)
        }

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
