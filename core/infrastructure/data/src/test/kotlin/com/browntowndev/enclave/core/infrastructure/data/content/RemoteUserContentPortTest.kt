package com.browntowndev.enclave.core.infrastructure.data.content

import com.browntowndev.enclave.application.port.content.USER_CONTENT_CHUNK_BYTES
import com.browntowndev.enclave.application.port.content.UserContentEncryptItem
import com.browntowndev.enclave.application.port.content.UserContentEnrollResult
import com.browntowndev.enclave.application.port.content.UserContentException
import com.browntowndev.enclave.application.port.content.UserContentTarget
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.UnknownHostException
import java.util.Base64

/** Fake HTTP transport recording requests and answering per content-function contract (ENC-1385). */
private class FakeContentTransport : Interceptor {
    data class Recorded(
        val functionName: String,
        val authorization: String?,
        val body: JsonObject,
    )

    val requests = mutableListOf<Recorded>()
    val chunkBytesByKey = mutableMapOf<String, ByteArray>()
    var forcedCode: Int? = null
    var throwUnknownHost = false

    /** When set, returned verbatim as the 200 body for every function. */
    var forcedBody: String? = null

    /** When true, batch responses omit the `results` array. */
    var omitBatchResults = false

    /** When set, decrypt-chunk responses return this `dataB64` value. */
    var decryptChunkDataB64: String? = null

    fun count(functionName: String): Int = requests.count { it.functionName == functionName }

    fun lastBody(functionName: String): JsonObject = requests.last { it.functionName == functionName }.body

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val buffer = Buffer()
        request.body?.writeTo(buffer)
        val bodyText = buffer.readUtf8()
        val functionName = request.url.pathSegments.lastOrNull().orEmpty()
        val parsed = if (bodyText.isBlank()) JsonObject(emptyMap()) else Json.parseToJsonElement(bodyText).jsonObject
        requests += Recorded(functionName, request.header("Authorization"), parsed)
        if (throwUnknownHost) throw UnknownHostException("offline")
        val code = forcedCode ?: 200
        val json =
            when {
                forcedBody != null -> forcedBody.orEmpty()
                code == 200 -> responseJsonFor(functionName, parsed)
                else -> """{"error":{"code":"internal","message":"boom"}}"""
            }
        return Response
            .Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "Error")
            .body(json.toResponseBody("application/json".toMediaType()))
            .build()
    }

    private fun responseJsonFor(
        functionName: String,
        body: JsonObject,
    ): String =
        when (functionName) {
            USER_CONTENT_ENROLL_FUNCTION -> """{"enrolled":true,"created":true}"""
            USER_CONTENT_ENCRYPT_FUNCTION -> {
                buildJsonObject {
                    put("collection", body.stringField("collection"))
                    put("entityId", body.stringField("entityId"))
                    put("field", body.stringField("field"))
                    put("contentHashSha3Hex", "hash-abc")
                }.toString()
            }
            USER_CONTENT_DECRYPT_FUNCTION -> """{"plaintext":"hello world"}"""
            USER_CONTENT_ENCRYPT_BATCH_FUNCTION -> {
                if (omitBatchResults) {
                    """{"something":true}"""
                } else {
                    val items = body["items"]?.jsonArray.orEmpty()
                    buildJsonObject {
                        put(
                            "results",
                            buildJsonArray {
                                items.forEachIndexed { index, element ->
                                    val item = element as? JsonObject
                                    if (item?.stringField("plaintext").isNullOrEmpty()) {
                                        add(
                                            buildJsonObject {
                                                put("collection", item?.stringField("collection"))
                                                put("entityId", item?.stringField("entityId"))
                                                put("field", item?.stringField("field"))
                                                put("ok", false)
                                                put("error", "invalid_plaintext")
                                            },
                                        )
                                    } else {
                                        add(
                                            buildJsonObject {
                                                put("collection", item.stringField("collection"))
                                                put("entityId", item.stringField("entityId"))
                                                put("field", item.stringField("field"))
                                                put("ok", true)
                                                put("contentHashSha3Hex", "hash-${index + 1}")
                                            },
                                        )
                                    }
                                }
                            },
                        )
                    }.toString()
                }
            }
            USER_CONTENT_DECRYPT_BATCH_FUNCTION -> {
                if (omitBatchResults) {
                    """{"something":true}"""
                } else {
                    val items = body["items"]?.jsonArray.orEmpty()
                    buildJsonObject {
                        put(
                            "results",
                            buildJsonArray {
                                items.forEach { element ->
                                    val item = element as? JsonObject
                                    val entityId = item?.stringField("entityId").orEmpty()
                                    if (entityId == "missing") {
                                        add(
                                            buildJsonObject {
                                                put("collection", item?.stringField("collection"))
                                                put("entityId", entityId)
                                                put("field", item?.stringField("field"))
                                                put("ok", false)
                                                put("error", "not_found")
                                            },
                                        )
                                    } else {
                                        add(
                                            buildJsonObject {
                                                put("collection", item?.stringField("collection"))
                                                put("entityId", entityId)
                                                put("field", item?.stringField("field"))
                                                put("ok", true)
                                                put("plaintext", "first")
                                            },
                                        )
                                    }
                                }
                            },
                        )
                    }.toString()
                }
            }
            USER_CONTENT_ENCRYPT_CHUNK_FUNCTION -> {
                val entityId = body.stringField("entityId").orEmpty()
                val index = body["index"]?.jsonPrimitive?.int ?: 0
                chunkBytesByKey[chunkKey(entityId, index)] =
                    Base64.getDecoder().decode(body.stringField("dataB64").orEmpty())
                buildJsonObject {
                    put("envelope", "PCENC:v2:kms:fake:$entityId:$index")
                    put("chunkHashSha3Hex", "chunk-hash-$index")
                }.toString()
            }
            USER_CONTENT_DECRYPT_CHUNK_FUNCTION -> {
                val dataB64 =
                    decryptChunkDataB64
                        ?: run {
                            val envelope = body.stringField("envelope").orEmpty()
                            // Stored mode (no envelope): resolve by (entityId, index), mirroring server retention.
                            val key =
                                if (envelope.isEmpty()) {
                                    chunkKey(
                                        body.stringField("entityId").orEmpty(),
                                        body["index"]?.jsonPrimitive?.int ?: 0,
                                    )
                                } else {
                                    envelope.substringAfter("fake:")
                                }
                            val bytes = chunkBytesByKey[key] ?: ByteArray(0)
                            Base64.getEncoder().encodeToString(bytes)
                        }
                buildJsonObject {
                    put("dataB64", dataB64)
                }.toString()
            }
            else -> "{}"
        }

    private fun chunkKey(
        entityId: String,
        index: Int,
    ): String = "$entityId:$index"
}

class RemoteUserContentPortTest {
    private val target = UserContentTarget(collection = "messages", entityId = "e1", field = "body")

    private fun makePort(
        transport: FakeContentTransport,
        idToken: String? = "test-token",
    ): RemoteUserContentPort {
        val okHttpClient =
            OkHttpClient
                .Builder()
                .addInterceptor(transport)
                .build()
        val userContentTransport =
            UserContentTransport(
                tokenPort = ProvidedInferenceTokenPort { idToken },
                endpointsPort = ProvidedEndpointsPort { name -> "https://example.test/$name" },
                okHttpClient = okHttpClient,
            )
        return RemoteUserContentPort(userContentTransport)
    }

    @Test
    fun `enroll success posts bearer token and parses created`() =
        runTest {
            val transport = FakeContentTransport()
            val port = makePort(transport)

            val result = port.enroll()

            assertEquals(UserContentEnrollResult.Enrolled(created = true), result)
            assertEquals(1, transport.count(USER_CONTENT_ENROLL_FUNCTION))
            val recorded = transport.requests.single()
            assertEquals("Bearer test-token", recorded.authorization)
            assertTrue(recorded.body.isEmpty())
        }

    @Test
    fun `enroll HTTP failure returns Failed without throwing`() =
        runTest {
            val transport = FakeContentTransport().also { it.forcedCode = 500 }
            val port = makePort(transport)

            val result = port.enroll()

            assertEquals(UserContentEnrollResult.Failed(OperationErrorType.HTTP_5XX, 500), result)
        }

    @Test
    fun `enroll transport failure returns Failed without throwing`() =
        runTest {
            val transport = FakeContentTransport().also { it.throwUnknownHost = true }
            val port = makePort(transport)

            val result = port.enroll()

            assertEquals(UserContentEnrollResult.Failed(OperationErrorType.NETWORK_OFFLINE, null), result)
        }

    @Test
    fun `enroll with no signed-in user is a no-op`() =
        runTest {
            val transport = FakeContentTransport()
            val port = makePort(transport, idToken = null)

            val result = port.enroll()

            assertEquals(UserContentEnrollResult.NotSignedIn, result)
            assertTrue(transport.requests.isEmpty())
        }

    @Test
    fun `enroll with array top-level body returns Failed without throwing`() =
        runTest {
            val transport = FakeContentTransport().also { it.forcedBody = """[{"enrolled":true}]""" }
            val port = makePort(transport)

            val result = port.enroll()

            assertEquals(UserContentEnrollResult.Failed(OperationErrorType.UNKNOWN, 200), result)
        }

    @Test
    fun `encryptField sends target and plaintext and parses hash`() =
        runTest {
            val transport = FakeContentTransport()
            val port = makePort(transport)

            val result = port.encryptField(target, "secret text")

            assertEquals(target, result.target)
            assertEquals("hash-abc", result.contentHashSha3Hex)
            val body = transport.lastBody(USER_CONTENT_ENCRYPT_FUNCTION)
            assertEquals("messages", body.stringField("collection"))
            assertEquals("e1", body.stringField("entityId"))
            assertEquals("body", body.stringField("field"))
            assertEquals("secret text", body.stringField("plaintext"))
        }

    @Test
    fun `encryptField without content hash in 200 body throws`() =
        runTest {
            val transport = FakeContentTransport().also { it.forcedBody = "{}" }
            val port = makePort(transport)

            val thrown = captureUserContentException { port.encryptField(target, "secret text") }

            assertEquals(200, thrown?.httpStatus)
            assertEquals(OperationErrorType.UNKNOWN, thrown?.errorType)
        }

    @Test
    fun `decryptField returns plaintext`() =
        runTest {
            val transport = FakeContentTransport()
            val port = makePort(transport)

            assertEquals("hello world", port.decryptField(target))
            assertEquals(1, transport.count(USER_CONTENT_DECRYPT_FUNCTION))
        }

    @Test
    fun `decryptField with nested-object plaintext throws`() =
        runTest {
            val transport = FakeContentTransport().also { it.forcedBody = """{"plaintext":{"nested":true}}""" }
            val port = makePort(transport)

            val thrown = captureUserContentException { port.decryptField(target) }

            assertEquals(200, thrown?.httpStatus)
            assertEquals(OperationErrorType.UNKNOWN, thrown?.errorType)
        }

    @Test
    fun `encryptBatch preserves order and per-item errors without throwing`() =
        runTest {
            val transport = FakeContentTransport()
            val port = makePort(transport)
            val items =
                listOf(
                    UserContentEncryptItem(target, "one"),
                    UserContentEncryptItem(target.copy(entityId = "e2"), ""),
                )

            val results = port.encryptBatch(items)

            assertEquals(listOf("e1", "e2"), results.map { it.entityId })
            assertTrue(results[0].ok)
            assertEquals("hash-1", results[0].contentHashSha3Hex)
            assertTrue(!results[1].ok)
            assertEquals("invalid_plaintext", results[1].error)
            val body = transport.lastBody(USER_CONTENT_ENCRYPT_BATCH_FUNCTION)
            assertEquals(2, body["items"]?.jsonArray?.size)
            assertTrue(body.toString().contains("\"plaintext\":\"one\""))
        }

    @Test
    fun `decryptBatch preserves order and per-item errors without throwing`() =
        runTest {
            val transport = FakeContentTransport()
            val port = makePort(transport)

            val results = port.decryptBatch(listOf(target, target.copy(entityId = "missing")))

            assertEquals(listOf(true, false), results.map { it.ok })
            assertEquals("first", results[0].plaintext)
            assertEquals("not_found", results[1].error)
        }

    @Test
    fun `empty batches make no HTTP calls`() =
        runTest {
            val transport = FakeContentTransport()
            val port = makePort(transport)

            assertTrue(port.encryptBatch(emptyList()).isEmpty())
            assertTrue(port.decryptBatch(emptyList()).isEmpty())
            assertTrue(transport.requests.isEmpty())
        }

    @Test
    fun `decryptBatch of 101 items makes two requests and returns 101 ordered results`() =
        runTest {
            val transport = FakeContentTransport()
            val port = makePort(transport)
            val targets = (0 until 101).map { target.copy(entityId = "e$it") }

            val results = port.decryptBatch(targets)

            assertEquals(101, results.size)
            assertEquals((0 until 101).map { "e$it" }, results.map { it.entityId })
            assertTrue(results.all { it.ok })
            assertEquals(2, transport.count(USER_CONTENT_DECRYPT_BATCH_FUNCTION))
        }

    @Test
    fun `encryptBatch splits when total plaintext chars would exceed the cap`() =
        runTest {
            val transport = FakeContentTransport()
            val port = makePort(transport)
            val big = "x".repeat(600_000)
            val items =
                listOf(
                    UserContentEncryptItem(target.copy(entityId = "e1"), big),
                    UserContentEncryptItem(target.copy(entityId = "e2"), big),
                )

            val results = port.encryptBatch(items)

            assertEquals(listOf("e1", "e2"), results.map { it.entityId })
            assertEquals(2, transport.count(USER_CONTENT_ENCRYPT_BATCH_FUNCTION))
        }

    @Test
    fun `batch response without results array throws`() =
        runTest {
            val transport = FakeContentTransport().also { it.omitBatchResults = true }
            val port = makePort(transport)

            val thrownEncrypt =
                captureUserContentException { port.encryptBatch(listOf(UserContentEncryptItem(target, "one"))) }
            assertEquals(200, thrownEncrypt?.httpStatus)
            assertEquals(OperationErrorType.UNKNOWN, thrownEncrypt?.errorType)

            val thrownDecrypt = captureUserContentException { port.decryptBatch(listOf(target)) }
            assertEquals(200, thrownDecrypt?.httpStatus)
            assertEquals(OperationErrorType.UNKNOWN, thrownDecrypt?.errorType)
        }

    @Test
    fun `batch response with wrong result count throws`() =
        runTest {
            val transport = FakeContentTransport().also { it.forcedBody = """{"results":[]}""" }
            val port = makePort(transport)

            val thrown = captureUserContentException { port.decryptBatch(listOf(target)) }

            assertEquals(200, thrown?.httpStatus)
            assertEquals(OperationErrorType.UNKNOWN, thrown?.errorType)
        }

    @Test
    fun `encryptChunk sends blobs addressing and parses envelope and hash`() =
        runTest {
            val transport = FakeContentTransport()
            val port = makePort(transport)
            val bytes = byteArrayOf(1, 2, 3)

            val chunk = port.encryptChunk("blob1", 2, bytes)

            assertEquals("PCENC:v2:kms:fake:blob1:2", chunk.envelope)
            assertEquals("chunk-hash-2", chunk.chunkHashSha3Hex)
            assertEquals(2, chunk.index)
            val body = transport.lastBody(USER_CONTENT_ENCRYPT_CHUNK_FUNCTION)
            assertEquals("blobs", body.stringField("collection"))
            assertEquals("blob1", body.stringField("entityId"))
            assertEquals(2, body["index"]?.jsonPrimitive?.int)
            assertTrue(bytes.contentEquals(Base64.getDecoder().decode(body.stringField("dataB64").orEmpty())))
        }

    @Test
    fun `decryptChunk with bad base64 data throws`() =
        runTest {
            val transport = FakeContentTransport().also { it.decryptChunkDataB64 = "!!!not-base64!!!" }
            val port = makePort(transport)

            val thrown = captureUserContentException { port.decryptChunk("blob1", 0, "PCENC:v2:kms:fake:blob1:0") }

            assertEquals(200, thrown?.httpStatus)
            assertEquals(OperationErrorType.UNKNOWN, thrown?.errorType)
        }

    @Test
    fun `encryptBlobChunks splits over 256KiB and decryptBlobChunks reassembles original`() =
        runTest {
            val transport = FakeContentTransport()
            val port = makePort(transport)
            val original = ByteArray(300_000) { (it % 251).toByte() }

            val chunks = port.encryptBlobChunks("blob1", original)

            assertEquals(listOf(0, 1), chunks.map { it.index })
            assertEquals(2, transport.count(USER_CONTENT_ENCRYPT_CHUNK_FUNCTION))
            assertEquals(
                listOf(USER_CONTENT_CHUNK_BYTES, original.size - USER_CONTENT_CHUNK_BYTES),
                listOf(
                    transport.chunkBytesByKey["blob1:0"]?.size,
                    transport.chunkBytesByKey["blob1:1"]?.size,
                ),
            )

            val restored = port.decryptBlobChunks("blob1", chunks.map { it.envelope })

            assertTrue(original.contentEquals(restored))
            val decryptBodies =
                transport.requests.filter { it.functionName == USER_CONTENT_DECRYPT_CHUNK_FUNCTION }.map { it.body }
            assertEquals(listOf(0, 1), decryptBodies.map { it["index"]?.jsonPrimitive?.int })
            assertTrue(decryptBodies.all { it.stringField("collection") == "blobs" })
        }

    @Test
    fun `empty blob encrypts and decrypts to empty with no HTTP`() =
        runTest {
            val transport = FakeContentTransport()
            val port = makePort(transport)

            assertTrue(port.encryptBlobChunks("blob1", ByteArray(0)).isEmpty())
            assertTrue(port.decryptBlobChunks("blob1", emptyList()).isEmpty())
            assertTrue(transport.requests.isEmpty())
        }

    @Test
    fun `exact chunk-size blob is a single chunk`() =
        runTest {
            val transport = FakeContentTransport()
            val port = makePort(transport)
            val original = ByteArray(USER_CONTENT_CHUNK_BYTES) { (it % 251).toByte() }

            val chunks = port.encryptBlobChunks("blob1", original)

            assertEquals(listOf(0), chunks.map { it.index })
            assertEquals(1, transport.count(USER_CONTENT_ENCRYPT_CHUNK_FUNCTION))
            assertEquals(
                USER_CONTENT_CHUNK_BYTES,
                transport.chunkBytesByKey["blob1:0"]?.size,
            )

            val restored = port.decryptBlobChunks("blob1", chunks.map { it.envelope })
            assertTrue(original.contentEquals(restored))
        }

    @Test
    fun `decryptChunk without envelope omits envelope in stored mode and supplied mode sends it`() =
        runTest {
            val transport = FakeContentTransport()
            val port = makePort(transport)
            val original = "stored bytes".toByteArray()
            port.encryptChunk("blob1", 0, original)

            val restored = port.decryptChunk("blob1", 0)
            assertTrue(original.contentEquals(restored))
            val storedBody = transport.requests.last { it.functionName == USER_CONTENT_DECRYPT_CHUNK_FUNCTION }.body
            assertEquals(null, storedBody["envelope"])

            transport.forcedCode = 404
            val thrown = captureUserContentException { port.decryptChunk("blob1", 9) }
            assertEquals(404, thrown?.httpStatus)
        }

    private suspend fun captureUserContentException(block: suspend () -> Unit): UserContentException? =
        try {
            block()
            null
        } catch (e: UserContentException) {
            e
        }
}
