package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.qualifier.CacHttpClient
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import okhttp3.Call
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Singleton

// Shared CAC IOException → diagnostic mapping (ENC-1024).
internal fun cacIoDiagnostic(error: IOException): CacConnectionDiagnostic =
    if (error is UnknownHostException || error is ConnectException || error is SocketTimeoutException) {
        CacConnectionDiagnostic.UNREACHABLE
    } else {
        CacConnectionDiagnostic.TRANSPORT_IO
    }

internal sealed interface CacHttpCallResult {
    data class Success(
        val body: String,
    ) : CacHttpCallResult

    data class HttpError(
        val code: Int,
        val body: String = "",
    ) : CacHttpCallResult

    data class Failure(
        val diagnostic: CacConnectionDiagnostic,
        val cause: IOException,
    ) : CacHttpCallResult
}

internal sealed interface CacHttpBytesCallResult {
    data class Success(
        val bytes: ByteArray,
        val contentType: String?,
        val code: Int,
    ) : CacHttpBytesCallResult

    data class HttpError(
        val code: Int,
        val body: String = "",
    ) : CacHttpBytesCallResult

    data class Failure(
        val diagnostic: CacConnectionDiagnostic,
        val cause: IOException,
    ) : CacHttpBytesCallResult
}

/** Binary variant of [executeCacHttp] for artifact downloads (ENC-1091). */
internal suspend fun executeCacHttpBytes(call: Call): CacHttpBytesCallResult =
    withContext(Dispatchers.IO) {
        try {
            call.execute().use { http ->
                if (http.isSuccessful) {
                    CacHttpBytesCallResult.Success(http.body.bytes(), http.body.contentType()?.toString(), http.code)
                } else {
                    val errorBody =
                        try {
                            http.body.string()
                        } catch (_: IOException) {
                            ""
                        }
                    CacHttpBytesCallResult.HttpError(http.code, errorBody)
                }
            }
        } catch (error: IOException) {
            CacHttpBytesCallResult.Failure(cacIoDiagnostic(error), error)
        }
    }

/** Shared CAC HTTP execution (ENC-1024): runs [call] on IO, reads a success body, maps IOException once. */
internal suspend fun executeCacHttp(call: Call): CacHttpCallResult =
    withContext(Dispatchers.IO) {
        try {
            call.execute().use { http ->
                if (http.isSuccessful) {
                    CacHttpCallResult.Success(http.body.string())
                } else {
                    val errorBody =
                        try {
                            http.body.string()
                        } catch (_: IOException) {
                            ""
                        }
                    CacHttpCallResult.HttpError(http.code, errorBody)
                }
            }
        } catch (error: IOException) {
            CacHttpCallResult.Failure(cacIoDiagnostic(error), error)
        }
    }

/**
 * Resolved CAC endpoint: MCP URL plus the bearer credential. The
 * credential is the daemon MCP password in direct-daemon mode, or the
 * Firebase ID token when the endpoint is the ENC-1030 gateway; it is
 * sent only as an `Authorization: Bearer` header.
 */
data class CacEndpoint(
    val mcpUrl: String,
    val bearerToken: String,
)

/**
 * Minimal MCP Streamable HTTP client for the CAC daemon (ENC-386).
 *
 * The daemon transport is stateless: single JSON-RPC POSTs to `/mcp`, no
 * session header, no SSE stream. This client performs the `initialize`
 * handshake plus `notifications/initialized` once per endpoint, then issues
 * `tools/call` requests gated by a compile-time allowlist. Transport, HTTP,
 * and JSON-RPC failures are mapped onto [CacRemoteException] subtypes; the
 * bearer token is sent as a header and never logged or included in any
 * exception message.
 */
@Singleton
class CacMcpClient
    @Inject
    constructor(
        @param:CacHttpClient private val okHttpClient: OkHttpClient,
        private val endpointResolver: CacEndpointResolver,
    ) {
        private val delegate = CacMcpClientDelegate(okHttpClient = okHttpClient)

        /**
         * Calls a tool and returns the result's text content verbatim. Payload
         * decoding (JSON or raw string) is the caller's job.
         *
         * @throws IllegalArgumentException when [toolName] is outside the allowlist.
         * @throws CacRemoteException.DaemonError when the tool returns `isError`.
         */
        internal suspend fun callTool(
            endpoint: CacEndpoint,
            toolName: String,
            arguments: JsonObject,
            callTimeoutMs: Long? = null,
        ): String {
            require(toolName in ALLOWED_TOOLS) { "CAC tool not allowlisted: $toolName" }
            return executeWithSingleAuthRetry(endpoint, toolName, arguments, callTimeoutMs)
        }

        /**
         * Dedicated gate for the two setup-session tools that have no authenticated
         * HTTP route on the CAC daemon (ENC-1132). Kept separate from [ALLOWED_TOOLS]
         * so generic session callers cannot invoke environment authoring tools.
         */
        internal suspend fun callEnvironmentSetupTool(
            endpoint: CacEndpoint,
            toolName: String,
            arguments: JsonObject,
            callTimeoutMs: Long? = null,
        ): String {
            require(toolName in ENV_SETUP_TOOLS) { "CAC environment setup tool not allowlisted: $toolName" }
            return executeWithSingleAuthRetry(endpoint, toolName, arguments, callTimeoutMs)
        }

        /**
         * ENC-1312: on a 401, force-refresh the Firebase ID token via
         * [CacEndpointResolver] and retry the call exactly once. No
         * refresh path (debug override, signed out) rethrows the
         * original [CacRemoteException.Unauthorized] unchanged.
         */
        private suspend fun executeWithSingleAuthRetry(
            endpoint: CacEndpoint,
            toolName: String,
            arguments: JsonObject,
            callTimeoutMs: Long?,
        ): String =
            try {
                delegate.executeAllowedTool(endpoint, toolName, arguments, callTimeoutMs)
            } catch (error: CacRemoteException.Unauthorized) {
                val refreshed =
                    try {
                        endpointResolver.refreshedGatewayEndpoint()
                    } catch (_: CacRemoteException) {
                        throw error
                    }
                if (refreshed == null) throw error
                delegate.executeAllowedTool(refreshed, toolName, arguments, callTimeoutMs)
            }

        /**
         * Performs a fresh MCP handshake for [endpoint] (ENC-387 connection
         * test), bypassing the cached-success shortcut so a candidate
         * endpoint is really proven. Success still populates the cache.
         */
        internal suspend fun handshake(endpoint: CacEndpoint) = delegate.ensureInitialized(endpoint, force = true)

        internal companion object {
            const val PROTOCOL_VERSION = "2025-11-25"
            const val CLIENT_NAME = "enclave-cac"
            const val CLIENT_VERSION = "1.0"
            const val JSON_RPC_VERSION = "2.0"
            const val TEXT_CONTENT_TYPE = "text"
            const val HEADER_AUTHORIZATION = "Authorization"
            const val HEADER_ACCEPT = "Accept"
            const val MEDIA_TYPE_JSON = "application/json"
            const val HTTP_UNAUTHORIZED = 401
            const val HTTP_METHOD_NOT_ALLOWED = 405
            const val HTTP_PAYLOAD_TOO_LARGE = 413
            val HTTP_REDIRECT_RANGE = 300..399

            /**
             * Compile-time v1 tool allowlist (ENC-386): the `session.*` run tools
             * plus `env.list`/`env.get`. Authoring tools (`env.set_script`,
             * `env.request_approval`) live in [ENV_SETUP_TOOLS] only, and
             * `env.setup_start` / `env.publish` stay excluded because HTTP routes
             * exist. `session.post_message` and `session.set_waiting`/`clear_waiting`
             * remain excluded.
             */
            val ALLOWED_TOOLS =
                setOf(
                    "session.create",
                    "session.exec",
                    "session.read",
                    "session.write",
                    "session.edit",
                    "session.process_list",
                    "session.process_log",
                    "session.process_kill",
                    "session.set_todos",
                    "session.complete",
                    "session.fail",
                    "session.get_state",
                    "session.list",
                    "session.stop",
                    "checkpoint.list",
                    "env.list",
                    "env.get",
                )

            /** Setup-session tools with no HTTP route on CAC, reachable only via [callEnvironmentSetupTool]. */
            val ENV_SETUP_TOOLS =
                setOf(
                    "env.set_script",
                    "env.request_approval",
                )
        }
    }
