package com.browntowndev.enclave.core.infrastructure.data.content

import com.browntowndev.enclave.application.port.content.UserContentBatchDecryptResult
import com.browntowndev.enclave.application.port.content.UserContentBatchEncryptResult
import com.browntowndev.enclave.application.port.content.UserContentEncryptItem
import com.browntowndev.enclave.application.port.content.UserContentEncryptResult
import com.browntowndev.enclave.application.port.content.UserContentEnrollResult
import com.browntowndev.enclave.application.port.content.UserContentException
import com.browntowndev.enclave.application.port.content.UserContentPort
import com.browntowndev.enclave.application.port.content.UserContentEncryptedChunk
import com.browntowndev.enclave.application.port.content.UserContentTarget
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

/** Max items per batch request; larger inputs split into further client-side requests. */
internal const val USER_CONTENT_BATCH_MAX_ITEMS: Int = 100

/** Max total plaintext chars per encrypt batch request (server `batch_too_large` guard). */
internal const val USER_CONTENT_ENCRYPT_BATCH_MAX_CHARS: Int = 1_000_000

/**
 * HTTP implementation of [UserContentPort] over the deployed content
 * functions (ENC-1386). Field decrypt is a straight server call addressed by
 * target; there is no decrypt cache. Batch calls chunk client-side and
 * concatenate per-request results in order.
 */
@Singleton
class RemoteUserContentPort
    internal constructor(
        private val transport: UserContentTransport,
    ) : UserContentPort {
        @Inject
        constructor(
            tokenPort: ProvidedInferenceTokenPort,
            endpointsPort: ProvidedEndpointsPort,
            okHttpClient: OkHttpClient,
        ) : this(
            transport = UserContentTransport(tokenPort, endpointsPort, okHttpClient),
        )

        override suspend fun enroll(): UserContentEnrollResult =
            when (val result = transport.postJson(USER_CONTENT_ENROLL_FUNCTION, buildJsonObject { })) {
                is UserContentHttpResult.Success -> {
                    UserContentEnrollResult.Enrolled(created = result.body.booleanField("created"))
                }
                UserContentHttpResult.NotSignedIn -> UserContentEnrollResult.NotSignedIn
                is UserContentHttpResult.Failed -> {
                    UserContentEnrollResult.Failed(errorType = result.errorType, httpStatus = result.httpStatus)
                }
            }

        override suspend fun encryptField(
            target: UserContentTarget,
            plaintext: String,
        ): UserContentEncryptResult {
            val body =
                buildJsonObject {
                    put("collection", target.collection)
                    put("entityId", target.entityId)
                    put("field", target.field)
                    put("plaintext", plaintext)
                }
            val result =
                transport.postJson(USER_CONTENT_ENCRYPT_FUNCTION, body).requireSuccess()
            return UserContentEncryptResult(
                target = result.targetOrFallback(target),
                contentHashSha3Hex =
                    result.stringField("contentHashSha3Hex")
                        ?: throw malformed("Malformed encrypt response."),
            )
        }

        override suspend fun decryptField(target: UserContentTarget): String {
            // The server reads the stored envelope by target and returns no
            // envelope or hash, so decrypt is always a straight server call.
            val body = transport.postJson(USER_CONTENT_DECRYPT_FUNCTION, target.toJsonObject()).requireSuccess()
            return body.stringField("plaintext")
                ?: throw malformed("Malformed decrypt response.")
        }

        override suspend fun encryptBatch(items: List<UserContentEncryptItem>): List<UserContentBatchEncryptResult> {
            if (items.isEmpty()) return emptyList()
            val results = mutableListOf<UserContentBatchEncryptResult>()
            for (chunk in chunkEncryptItems(items)) {
                val body =
                    buildJsonObject {
                        put("items", JsonArray(chunk.map { it.toJsonObject() }))
                    }
                val elements = batchResults(transport.postJson(USER_CONTENT_ENCRYPT_BATCH_FUNCTION, body).requireSuccess(), chunk.size)
                results +=
                    elements.map { element ->
                        val item = element as? JsonObject
                        UserContentBatchEncryptResult(
                            collection = item?.stringField("collection").orEmpty(),
                            entityId = item?.stringField("entityId").orEmpty(),
                            field = item?.stringField("field").orEmpty(),
                            ok = item?.booleanField("ok") ?: false,
                            contentHashSha3Hex = item?.stringField("contentHashSha3Hex"),
                            error = item?.stringField("error"),
                        )
                    }
            }
            return results
        }

        override suspend fun decryptBatch(targets: List<UserContentTarget>): List<UserContentBatchDecryptResult> {
            if (targets.isEmpty()) return emptyList()
            val results = mutableListOf<UserContentBatchDecryptResult>()
            for (chunk in targets.chunked(USER_CONTENT_BATCH_MAX_ITEMS)) {
                val body =
                    buildJsonObject {
                        put("items", JsonArray(chunk.map { it.toJsonObject() }))
                    }
                val elements = batchResults(transport.postJson(USER_CONTENT_DECRYPT_BATCH_FUNCTION, body).requireSuccess(), chunk.size)
                results +=
                    elements.map { element ->
                        val item = element as? JsonObject
                        UserContentBatchDecryptResult(
                            collection = item?.stringField("collection").orEmpty(),
                            entityId = item?.stringField("entityId").orEmpty(),
                            field = item?.stringField("field").orEmpty(),
                            ok = item?.booleanField("ok") ?: false,
                            plaintext = item?.stringField("plaintext"),
                            error = item?.stringField("error"),
                        )
                    }
            }
            return results
        }

        override suspend fun encryptChunk(
            entityId: String,
            index: Int,
            bytes: ByteArray,
        ): UserContentEncryptedChunk {
            val body =
                buildJsonObject {
                    put("collection", USER_CONTENT_CHUNK_COLLECTION)
                    put("entityId", entityId)
                    put("index", index)
                    put("dataB64", Base64.getEncoder().encodeToString(bytes))
                }
            val result =
                transport.postJson(USER_CONTENT_ENCRYPT_CHUNK_FUNCTION, body).requireSuccess()
            return UserContentEncryptedChunk(
                entityId = result.stringField("entityId") ?: entityId,
                index = index,
                envelope =
                    result.stringField("envelope")
                        ?: throw malformed("Malformed chunk response."),
                chunkHashSha3Hex = result.stringField("chunkHashSha3Hex").orEmpty(),
            )
        }

        override suspend fun decryptChunk(
            entityId: String,
            index: Int,
            envelope: String?,
        ): ByteArray {
            // Null/empty envelope omits the field entirely: stored mode, the
            // server decrypts the retained chunk (a stored-missing chunk
            // answers 404 chunk_not_found, which requireSuccess surfaces as
            // a UserContentException carrying httpStatus 404).
            val body =
                buildJsonObject {
                    put("collection", USER_CONTENT_CHUNK_COLLECTION)
                    put("entityId", entityId)
                    put("index", index)
                    if (!envelope.isNullOrEmpty()) {
                        put("envelope", envelope)
                    }
                }
            val result =
                transport.postJson(USER_CONTENT_DECRYPT_CHUNK_FUNCTION, body).requireSuccess()
            val dataB64 =
                result.stringField("dataB64")
                    ?: throw malformed("Malformed chunk response.")
            return try {
                Base64.getDecoder().decode(dataB64)
            } catch (e: IllegalArgumentException) {
                throw UserContentException(
                    errorType = OperationErrorType.UNKNOWN,
                    message = "Malformed chunk data",
                    cause = e,
                    httpStatus = HTTP_OK,
                )
            }
        }

        private fun batchResults(
            body: JsonObject,
            expectedSize: Int,
        ): JsonArray {
            val results = body["results"] as? JsonArray ?: throw malformed("Malformed batch response")
            if (results.size != expectedSize) throw malformed("Malformed batch response")
            return results
        }

        private fun UserContentHttpResult.requireSuccess(): JsonObject =
            when (this) {
                is UserContentHttpResult.Success -> body
                UserContentHttpResult.NotSignedIn -> {
                    throw UserContentException(
                        errorType = OperationErrorType.AUTH_UNAUTHENTICATED,
                        message = "User must be signed in for user content.",
                        httpStatus = null,
                    )
                }
                is UserContentHttpResult.Failed -> {
                    throw UserContentException(
                        errorType = errorType,
                        message = "User content request failed (${httpStatus ?: "transport"}).",
                        cause = cause,
                        httpStatus = httpStatus,
                    )
                }
            }

        private fun malformed(message: String): UserContentException =
            UserContentException(
                errorType = OperationErrorType.UNKNOWN,
                message = message,
                httpStatus = HTTP_OK,
            )

        private companion object {
            const val HTTP_OK: Int = 200
        }
    }

    internal fun chunkEncryptItems(items: List<UserContentEncryptItem>): List<List<UserContentEncryptItem>> {
        val chunks = mutableListOf<List<UserContentEncryptItem>>()
        var current = mutableListOf<UserContentEncryptItem>()
        var currentChars = 0
        for (item in items) {
            val itemChars = item.plaintext.length
            if (
                current.isNotEmpty() &&
                (current.size >= USER_CONTENT_BATCH_MAX_ITEMS ||
                    currentChars + itemChars > USER_CONTENT_ENCRYPT_BATCH_MAX_CHARS)
            ) {
                chunks += current
                current = mutableListOf()
                currentChars = 0
            }
            current += item
            currentChars += itemChars
        }
        if (current.isNotEmpty()) chunks += current
        return chunks
    }

internal fun JsonObject.stringField(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.booleanField(name: String): Boolean? = (this[name] as? JsonPrimitive)?.booleanOrNull

internal fun JsonObject.targetOrFallback(fallback: UserContentTarget): UserContentTarget =
    UserContentTarget(
        collection = stringField("collection") ?: fallback.collection,
        entityId = stringField("entityId") ?: fallback.entityId,
        field = stringField("field") ?: fallback.field,
    )

internal fun UserContentTarget.toJsonObject(): JsonObject =
    buildJsonObject {
        put("collection", collection)
        put("entityId", entityId)
        put("field", field)
    }

internal fun UserContentEncryptItem.toJsonObject(): JsonObject =
    buildJsonObject {
        put("collection", target.collection)
        put("entityId", target.entityId)
        put("field", target.field)
        put("plaintext", plaintext)
    }
