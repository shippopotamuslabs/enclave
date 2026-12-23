package com.browntowndev.enclave.core.infrastructure.data.cac
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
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
import kotlinx.serialization.serializer
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

internal class CacMcpClientDelegate(
    private val okHttpClient: OkHttpClient,
) {
    val requestIdCounter = AtomicLong(0L)

    val initializationMutex = Mutex()

    @Volatile
    var initializedUrl: String? = null

    suspend fun executeAllowedTool(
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
            toolResult.content.firstOrNull { it.type == CacMcpClient.TEXT_CONTENT_TYPE }?.text
                ?: toolResult.content.firstOrNull()?.text
                ?: ""
        if (toolResult.isError) {
            throw CacRemoteException.DaemonError(text)
        }
        return text
    }

    /** Performs the MCP handshake for [endpoint] unless already initialized for it. */
    suspend fun ensureInitialized(
        endpoint: CacEndpoint,
        force: Boolean = false,
    ) {
        if (!force && initializedUrl == endpoint.mcpUrl) return
        initializationMutex.withLock {
            if (!force && initializedUrl == endpoint.mcpUrl) return@withLock
            val requestId = nextRequestId()
            val params =
                buildJsonObject {
                    put("protocolVersion", CacMcpClient.PROTOCOL_VERSION)
                    put("capabilities", buildJsonObject {})
                    put(
                        "clientInfo",
                        buildJsonObject {
                            put("name", CacMcpClient.CLIENT_NAME)
                            put("version", CacMcpClient.CLIENT_VERSION)
                        },
                    )
                }
            val response =
                executeRequest(endpoint, buildRequestBody(requestId, "initialize", params), requestId, callTimeoutMs = null)
            val resultElement = response.result ?: throw CacRemoteException.NotMcpEndpoint
            requireValidInitializeResult(resultElement)
            val notification =
                buildJsonObject {
                    put("jsonrpc", CacMcpClient.JSON_RPC_VERSION)
                    put("method", "notifications/initialized")
                }
            performHttp(endpoint, notification.toString(), callTimeoutMs = null)
            initializedUrl = endpoint.mcpUrl
        }
    }

    /** Sends a JSON-RPC request and returns the validated response envelope. */
    suspend fun executeRequest(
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
    fun decodeEnvelope(responseText: String): CacJsonRpcResponse =
        try {
            cacMcpJson.decodeFromString(responseText)
        } catch (ignored: SerializationException) {
            // An undecodable body means this is not an MCP endpoint (wrong
            // host/path), whatever the HTTP status claimed.
            throw CacRemoteException.NotMcpEndpoint
        }

    fun validateEnvelope(
        parsed: CacJsonRpcResponse,
        expectedId: Long,
    ) {
        val responseId = parsed.id?.jsonPrimitive?.contentOrNull
        if (responseId != expectedId.toString()) throw CacRemoteException.NotMcpEndpoint
        parsed.error?.let { throw CacRemoteException.DaemonError(it.message) }
    }

    fun decodeToolResult(resultElement: JsonElement): CacToolCallResult =
        try {
            cacMcpJson.decodeFromJsonElement(serializer<CacToolCallResult>(), resultElement)
        } catch (error: SerializationException) {
            throw CacRemoteException.TransportIo(error)
        }

    @Suppress("SwallowedException")
    fun requireValidInitializeResult(resultElement: JsonElement): CacInitializeResult {
        val initializeResult =
            try {
                cacMcpJson.decodeFromJsonElement(serializer<CacInitializeResult>(), resultElement)
            } catch (ignored: SerializationException) {
                throw CacRemoteException.NotMcpEndpoint
            }
        if (initializeResult.protocolVersion != CacMcpClient.PROTOCOL_VERSION ||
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
    suspend fun performHttp(
        endpoint: CacEndpoint,
        body: String,
        callTimeoutMs: Long?,
    ): String =
        withContext(Dispatchers.IO) {
            val request =
                Request
                    .Builder()
                    .url(endpoint.mcpUrl)
                    .header(CacMcpClient.HEADER_AUTHORIZATION, "Bearer ${endpoint.bearerToken}")
                    .header(CacMcpClient.HEADER_ACCEPT, CacMcpClient.MEDIA_TYPE_JSON)
                    .post(body.toRequestBody(CacMcpClient.MEDIA_TYPE_JSON.toMediaType()))
                    .build()
            val call = okHttpClient.newCall(request)
            if (callTimeoutMs != null && callTimeoutMs > 0L) {
                call.timeout().timeout(callTimeoutMs, TimeUnit.MILLISECONDS)
            }
            when (val result = executeCacHttp(call)) {
                is CacHttpCallResult.Success -> result.body
                is CacHttpCallResult.HttpError ->
                    when {
                        result.code == CacMcpClient.HTTP_UNAUTHORIZED -> {
                            initializedUrl = null
                            throw CacRemoteException.Unauthorized
                        }
                        result.code == CacMcpClient.HTTP_METHOD_NOT_ALLOWED -> throw CacRemoteException.NotMcpEndpoint
                        result.code == CacMcpClient.HTTP_PAYLOAD_TOO_LARGE -> throw CacRemoteException.TransportIo()
                        result.code in CacMcpClient.HTTP_REDIRECT_RANGE -> throw CacRemoteException.NotMcpEndpoint
                        else -> throw CacRemoteException.TransportIo()
                    }
                is CacHttpCallResult.Failure -> throw if (result.diagnostic == CacConnectionDiagnostic.UNREACHABLE) {
                    CacRemoteException.Unreachable(result.cause)
                } else {
                    CacRemoteException.TransportIo(result.cause)
                }
            }
        }

    fun nextRequestId(): Long = requestIdCounter.incrementAndGet()

    fun buildRequestBody(
        requestId: Long,
        method: String,
        params: JsonObject,
    ): String =
        buildJsonObject {
            put("jsonrpc", CacMcpClient.JSON_RPC_VERSION)
            put("id", requestId)
            put("method", method)
            put("params", params)
        }.toString()
}
