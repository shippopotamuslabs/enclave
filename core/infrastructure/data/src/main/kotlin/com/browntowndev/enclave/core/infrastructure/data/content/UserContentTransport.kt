package com.browntowndev.enclave.core.infrastructure.data.content

import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.typedSignalOperationErrorType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import javax.inject.Inject

internal const val USER_CONTENT_ENROLL_FUNCTION: String = "userContentEnroll"
internal const val USER_CONTENT_ENCRYPT_FUNCTION: String = "userContentEncrypt"
internal const val USER_CONTENT_DECRYPT_FUNCTION: String = "userContentDecrypt"
internal const val USER_CONTENT_ENCRYPT_BATCH_FUNCTION: String = "userContentEncryptBatch"
internal const val USER_CONTENT_DECRYPT_BATCH_FUNCTION: String = "userContentDecryptBatch"
internal const val USER_CONTENT_ENCRYPT_CHUNK_FUNCTION: String = "userContentEncryptChunk"
internal const val USER_CONTENT_DECRYPT_CHUNK_FUNCTION: String = "userContentDecryptChunk"

/** Server collection for chunk handlers only (ENC-1385); field handlers keep their own collections. */
internal const val USER_CONTENT_CHUNK_COLLECTION: String = "blobs"

/** Result of one HTTP call to a content function. */
internal sealed interface UserContentHttpResult {
    data class Success(
        val body: JsonObject,
    ) : UserContentHttpResult

    data object NotSignedIn : UserContentHttpResult

    data class Failed(
        val errorType: OperationErrorType,
        val httpStatus: Int?,
        val cause: Throwable? = null,
    ) : UserContentHttpResult
}

/**
 * HTTP transport for the content functions (ENC-1386). Mirrors the enroll
 * pattern in `FirestoreShareRepositoryDelegate`: bearer ID token from
 * [ProvidedInferenceTokenPort], Gen 2 URL from [ProvidedEndpointsPort], raw
 * JSON body (the handlers read the body directly via `parseRequestJson`).
 */
internal class UserContentTransport
    @Inject
    constructor(
        private val tokenPort: ProvidedInferenceTokenPort,
        private val endpointsPort: ProvidedEndpointsPort,
        private val okHttpClient: OkHttpClient,
    ) {
        suspend fun postJson(
            functionName: String,
            body: JsonObject,
        ): UserContentHttpResult =
            try {
                val idToken =
                    tokenPort.idToken()?.takeIf { it.isNotBlank() }
                        ?: return UserContentHttpResult.NotSignedIn
                val endpoint =
                    endpointsPort.url(functionName)
                        ?: return UserContentHttpResult.Failed(OperationErrorType.UNKNOWN, httpStatus = null)
                val request =
                    Request
                        .Builder()
                        .url(endpoint)
                        .header("Authorization", "Bearer $idToken")
                        .header("Accept", "application/json")
                        .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
                        .build()
                executePost(request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UserContentHttpResult.Failed(
                    errorType = typedSignalOperationErrorType(e) ?: OperationErrorType.UNKNOWN,
                    httpStatus = null,
                    cause = e,
                )
            }

        private suspend fun executePost(request: Request): UserContentHttpResult =
            try {
                withContext(Dispatchers.IO) {
                    val call = okHttpClient.newCall(request)
                    currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
                    call.execute().use { response ->
                        val text = response.body.string()
                        if (!response.isSuccessful) {
                            UserContentHttpResult.Failed(
                                errorType = OperationErrorType.fromHttpStatus(response.code),
                                httpStatus = response.code,
                            )
                        } else {
                            parseSuccessBody(text, response.code)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                UserContentHttpResult.Failed(
                    errorType = typedSignalOperationErrorType(e) ?: OperationErrorType.UNKNOWN,
                    httpStatus = null,
                    cause = e,
                )
            }

        private fun parseSuccessBody(
            text: String,
            httpStatus: Int,
        ): UserContentHttpResult =
            try {
                (Json.parseToJsonElement(text) as? JsonObject)?.let { body ->
                    UserContentHttpResult.Success(body)
                } ?: UserContentHttpResult.Failed(OperationErrorType.UNKNOWN, httpStatus = httpStatus)
            } catch (e: SerializationException) {
                malformedBody(httpStatus, e)
            } catch (e: IllegalStateException) {
                malformedBody(httpStatus, e)
            } catch (e: IllegalArgumentException) {
                malformedBody(httpStatus, e)
            }

        private fun malformedBody(
            httpStatus: Int,
            cause: Throwable,
        ): UserContentHttpResult =
            UserContentHttpResult.Failed(
                OperationErrorType.UNKNOWN,
                httpStatus = httpStatus,
                cause = cause,
            )

        private companion object {
            val JSON_MEDIA_TYPE = "application/json".toMediaType()
        }
    }
