package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.application.qualifier.CacHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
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
    data class Success(val body: String) : CacHttpCallResult
    data class HttpError(val code: Int, val body: String = "") : CacHttpCallResult
    data class Failure(val diagnostic: CacConnectionDiagnostic, val cause: IOException) : CacHttpCallResult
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
    ) {
        private val requestIdCounter = AtomicLong(0L)
        private val initializationMutex = Mutex()

        @Volatile
        private var initializedUrl: String? = null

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
            return executeAllowedTool(endpoint, toolName, arguments, callTimeoutMs)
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
            return executeAllowedTool(endpoint, toolName, arguments, callTimeoutMs)
        }

        private suspend fun executeAllowedTool(
            endpoint: CacEndpoint,
            toolName: String,
            arguments: JsonObject,
            callTimeoutMs: Long?,
        ): String {
            ensureInitialized(endpoint)
            val requestId = nextRequestId()
            val params =
                buildJsonObject {
                    put("name", toolName)
                    put("arguments", arguments)
                }
            val response =
                executeRequest(endpoint, buildRequestBody(requestId, "tools/call", params), requestId, callTimeoutMs)
            val resultElement = response.result ?: throw CacRemoteException.NotMcpEndpoint
            val toolResult = decodeToolResult(resultElement)
            val text =
                toolResult.content.firstOrNull { it.type == TEXT_CONTENT_TYPE }?.text
                    ?: toolResult.content.firstOrNull()?.text
                    ?: ""
            if (toolResult.isError) {
                throw CacRemoteException.DaemonError(text)
            }
            return text
        }

        /**
         * Performs a fresh MCP handshake for [endpoint] (ENC-387 connection
         * test), bypassing the cached-success shortcut so a candidate
         * endpoint is really proven. Success still populates the cache.
         */
        internal suspend fun handshake(endpoint: CacEndpoint) = ensureInitialized(endpoint, force = true)

        /** Performs the MCP handshake for [endpoint] unless already initialized for it. */
        private suspend fun ensureInitialized(
            endpoint: CacEndpoint,
            force: Boolean = false,
        ) {
            if (!force && initializedUrl == endpoint.mcpUrl) return
            initializationMutex.withLock {
                if (!force && initializedUrl == endpoint.mcpUrl) return@withLock
                val requestId = nextRequestId()
                val params =
                    buildJsonObject {
                        put("protocolVersion", PROTOCOL_VERSION)
                        put("capabilities", buildJsonObject {})
                        put(
                            "clientInfo",
                            buildJsonObject {
                                put("name", CLIENT_NAME)
                                put("version", CLIENT_VERSION)
                            },
                        )
                    }
                val response =
                    executeRequest(endpoint, buildRequestBody(requestId, "initialize", params), requestId, callTimeoutMs = null)
                val resultElement = response.result ?: throw CacRemoteException.NotMcpEndpoint
                requireValidInitializeResult(resultElement)
                val notification =
                    buildJsonObject {
                        put("jsonrpc", JSON_RPC_VERSION)
                        put("method", "notifications/initialized")
                    }
                performHttp(endpoint, notification.toString(), callTimeoutMs = null)
                initializedUrl = endpoint.mcpUrl
            }
        }

        /** Sends a JSON-RPC request and returns the validated response envelope. */
        private suspend fun executeRequest(
            endpoint: CacEndpoint,
            body: String,
            expectedId: Long,
            callTimeoutMs: Long?,
        ): CacJsonRpcResponse {
            val parsed = decodeEnvelope(performHttp(endpoint, body, callTimeoutMs))
            validateEnvelope(parsed, expectedId)
            return parsed
        }

        @Suppress("SwallowedException")
        private fun decodeEnvelope(responseText: String): CacJsonRpcResponse =
            try {
                cacMcpJson.decodeFromString(responseText)
            } catch (ignored: SerializationException) {
                // An undecodable body means this is not an MCP endpoint (wrong
                // host/path), whatever the HTTP status claimed.
                throw CacRemoteException.NotMcpEndpoint
            }

        private fun validateEnvelope(
            parsed: CacJsonRpcResponse,
            expectedId: Long,
        ) {
            val responseId = parsed.id?.jsonPrimitive?.contentOrNull
            if (responseId != expectedId.toString()) throw CacRemoteException.NotMcpEndpoint
            parsed.error?.let { throw CacRemoteException.DaemonError(it.message) }
        }

        private fun decodeToolResult(resultElement: JsonElement): CacToolCallResult =
            try {
                cacMcpJson.decodeFromJsonElement(CacToolCallResult.serializer(), resultElement)
            } catch (error: SerializationException) {
                throw CacRemoteException.TransportIo(error)
            }

        @Suppress("SwallowedException")
        private fun requireValidInitializeResult(resultElement: JsonElement): CacInitializeResult {
            val initializeResult =
                try {
                    cacMcpJson.decodeFromJsonElement(CacInitializeResult.serializer(), resultElement)
                } catch (ignored: SerializationException) {
                    throw CacRemoteException.NotMcpEndpoint
                }
            if (initializeResult.protocolVersion != PROTOCOL_VERSION ||
                initializeResult.capabilities?.tools == null
            ) {
                throw CacRemoteException.NotMcpEndpoint
            }
            return initializeResult
        }

        /**
         * Executes one HTTP POST and returns the response body text. HTTP status
         * codes and I/O failures are mapped onto [CacRemoteException] subtypes.
         */
        private suspend fun performHttp(
            endpoint: CacEndpoint,
            body: String,
            callTimeoutMs: Long?,
        ): String =
            withContext(Dispatchers.IO) {
                val request =
                    Request
                        .Builder()
                        .url(endpoint.mcpUrl)
                        .header(HEADER_AUTHORIZATION, "Bearer ${endpoint.bearerToken}")
                        .header(HEADER_ACCEPT, MEDIA_TYPE_JSON)
                        .post(body.toRequestBody(MEDIA_TYPE_JSON.toMediaType()))
                        .build()
                val call = okHttpClient.newCall(request)
                if (callTimeoutMs != null && callTimeoutMs > 0L) {
                    call.timeout().timeout(callTimeoutMs, TimeUnit.MILLISECONDS)
                }
                when (val result = executeCacHttp(call)) {
                    is CacHttpCallResult.Success -> result.body
                    is CacHttpCallResult.HttpError -> when {
                        result.code == HTTP_UNAUTHORIZED -> {
                            initializedUrl = null
                            throw CacRemoteException.Unauthorized
                        }
                        result.code == HTTP_METHOD_NOT_ALLOWED -> throw CacRemoteException.NotMcpEndpoint
                        result.code == HTTP_PAYLOAD_TOO_LARGE -> throw CacRemoteException.TransportIo()
                        result.code in HTTP_REDIRECT_RANGE -> throw CacRemoteException.NotMcpEndpoint
                        else -> throw CacRemoteException.TransportIo()
                    }
                    is CacHttpCallResult.Failure -> throw if (result.diagnostic == CacConnectionDiagnostic.UNREACHABLE) {
                        CacRemoteException.Unreachable(result.cause)
                    } else {
                        CacRemoteException.TransportIo(result.cause)
                    }
                }
            }

        private fun nextRequestId(): Long = requestIdCounter.incrementAndGet()

        private fun buildRequestBody(
            requestId: Long,
            method: String,
            params: JsonObject,
        ): String =
            buildJsonObject {
                put("jsonrpc", JSON_RPC_VERSION)
                put("id", requestId)
                put("method", method)
                put("params", params)
            }.toString()

        private companion object {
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
