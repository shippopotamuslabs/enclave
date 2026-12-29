package com.browntowndev.enclave.core.infrastructure.data.cac

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import java.io.IOException

internal const val CAC_TEST_PASSWORD = "test-password-do-not-leak"

internal val CAC_TEST_ENDPOINT = CacEndpoint(mcpUrl = "https://daemon.example.com/mcp", bearerToken = CAC_TEST_PASSWORD)

internal data class RecordedCacRequest(
    val method: String?,
    val url: String,
    val authorization: String?,
    val body: String,
)

internal data class StubResponse(
    val code: Int = 200,
    val body: String? = null,
    val delayMs: Long = 0,
    val bodyBytes: ByteArray? = null,
    val contentType: String? = null,
)

/**
 * Scripted OkHttp interceptor stub (house pattern, cf.
 * GitHubLatestReleaseClientTest): records every request and answers with the
 * next queued response, so multi-request sequences (handshake + call) can be
 * asserted precisely without a real socket server.
 */
internal class StubCacServer {
    val requests = mutableListOf<RecordedCacRequest>()
    val responses = mutableListOf<StubResponse>()
    var failure: IOException? = null

    val okHttpClient: OkHttpClient =
        OkHttpClient
            .Builder()
            .addInterceptor { chain ->
                failure?.let { throw it }
                val request = chain.request()
                val capturedBody =
                    request.body?.let { body ->
                        Buffer().also { sink -> body.writeTo(sink) }.readUtf8()
                    } ?: ""
                requests.add(
                    RecordedCacRequest(
                        method = request.method,
                        url = request.url.toString(),
                        authorization = request.header("Authorization"),
                        body = capturedBody,
                    ),
                )
                val spec = responses.removeAt(0)
                if (spec.delayMs > 0) Thread.sleep(spec.delayMs)
                Response
                    .Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(spec.code)
                    .message("Stub")
                    .body(
                        if (spec.bodyBytes != null) {
                            spec.bodyBytes.toResponseBody(spec.contentType?.let { it.toMediaType() })
                        } else {
                            (spec.body ?: "").toResponseBody(spec.contentType?.let { it.toMediaType() })
                        },
                    )
                    .build()
            }.build()

    fun enqueue(spec: StubResponse) {
        responses.add(spec)
    }

    /** Queues a successful MCP handshake (initialize + 202 notification). */
    fun enqueueHandshake(nextRequestId: Int = 1) {
        enqueue(StubResponse(code = 200, body = initializeResultJson(nextRequestId)))
        enqueue(StubResponse(code = 202, body = null))
    }

    fun enqueueToolText(
        requestId: Int,
        text: String,
        isError: Boolean = false,
    ) {
        enqueue(StubResponse(code = 200, body = toolCallResultJson(requestId, text, isError)))
    }
}

internal fun initializeResultJson(
    id: Int,
    protocolVersion: String = "2025-11-25",
    includeToolsCapability: Boolean = true,
): String =
    buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put(
            "result",
            buildJsonObject {
                put("protocolVersion", protocolVersion)
                put(
                    "capabilities",
                    if (includeToolsCapability) {
                        buildJsonObject { put("tools", buildJsonObject {}) }
                    } else {
                        buildJsonObject {}
                    },
                )
                put(
                    "serverInfo",
                    buildJsonObject {
                        put("name", "cloud-agent-compute")
                        put("version", "0.1.0")
                    },
                )
            },
        )
    }.toString()

internal fun toolCallResultJson(
    id: Int,
    text: String,
    isError: Boolean = false,
): String =
    buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put("result", toolResultObject(text, isError))
    }.toString()

internal fun toolResultObject(
    text: String,
    isError: Boolean = false,
): JsonObject =
    buildJsonObject {
        put(
            "content",
            buildJsonArray {
                add(
                    buildJsonObject {
                        put("type", "text")
                        put("text", text)
                    },
                )
            },
        )
        if (isError) put("isError", true)
    }

internal fun argumentsOfSession(sessionId: String): JsonObject =
    buildJsonObject {
        put("session_id", sessionId)
    }
