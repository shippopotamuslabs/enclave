package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.cac.CacWorkingDiffPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFile
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffFileStatus
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffResult
import com.browntowndev.enclave.domain.model.cac.toConnectionDiagnostic
import com.browntowndev.enclave.domain.qualifier.CacHttpClient
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import javax.inject.Singleton

private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_NOT_FOUND = 404
private const val HTTP_CONFLICT = 409
private const val ERROR_WORKSPACE_UNAVAILABLE = "session workspace is unavailable"
private const val ERROR_NO_GIT_BASELINE = "session has no git baseline"

/**
 * [CacWorkingDiffPort] over `GET /api/sessions/:id/working-diff` (ENC-1066).
 * Auth is the dashboard Firebase ID token; tenant id is never sent as a query param.
 */
@Singleton
class CacWorkingDiffPortImpl
    @Inject
    constructor(
        @param:CacHttpClient private val okHttpClient: OkHttpClient,
        private val endpointResolver: CacEndpointResolver,
    ) : CacWorkingDiffPort {
        private var baseUrl: String = CAC_DASHBOARD_BASE_URL

        internal constructor(
            okHttpClient: OkHttpClient,
            endpointResolver: CacEndpointResolver,
            baseUrl: String,
        ) : this(okHttpClient, endpointResolver) {
            this.baseUrl = baseUrl
        }

        override suspend fun fetchWorkingDiff(sessionId: String): CacWorkingDiffResult<CacWorkingDiff> {
            val token =
                try {
                    endpointResolver.dashboardBearerToken()
                } catch (error: CacRemoteException) {
                    return CacWorkingDiffResult.Failure(error.toConnectionDiagnostic())
                }
            val encodedId = URLEncoder.encode(sessionId, StandardCharsets.UTF_8.name()).replace("+", "%20")
            val request =
                Request.Builder()
                    .url(baseUrl.trimEnd('/') + "/api/sessions/$encodedId/working-diff")
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "application/json")
                    .get()
                    .build()
            return when (val result = executeCacHttp(okHttpClient.newCall(request))) {
                is CacHttpCallResult.Success -> parseSuccess(sessionId, result.body)
                is CacHttpCallResult.HttpError -> mapHttpError(result)
                is CacHttpCallResult.Failure -> CacWorkingDiffResult.Failure(result.diagnostic)
            }
        }

        private fun parseSuccess(
            sessionId: String,
            body: String,
        ): CacWorkingDiffResult<CacWorkingDiff> =
            try {
                CacWorkingDiffResult.Success(parseWorkingDiff(body, sessionId))
            } catch (_: SerializationException) {
                CacWorkingDiffResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
            } catch (_: IllegalArgumentException) {
                CacWorkingDiffResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
            }

        private fun mapHttpError(result: CacHttpCallResult.HttpError): CacWorkingDiffResult<Nothing> {
            val message = parseErrorMessage(result.body)
            return when (result.code) {
                HTTP_UNAUTHORIZED -> CacWorkingDiffResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED)
                HTTP_NOT_FOUND -> CacWorkingDiffResult.NotFound
                HTTP_CONFLICT ->
                    when (message) {
                        ERROR_WORKSPACE_UNAVAILABLE -> CacWorkingDiffResult.WorkspaceUnavailable
                        ERROR_NO_GIT_BASELINE -> CacWorkingDiffResult.NoGitBaseline
                        else -> CacWorkingDiffResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
                    }
                else -> CacWorkingDiffResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
            }
        }
    }

internal fun parseErrorMessage(body: String): String? =
    try {
        ((Json.parseToJsonElement(body) as? JsonObject)?.get("error") as? JsonPrimitive)?.contentOrNull
    } catch (_: SerializationException) {
        null
    }

internal fun parseWorkingDiff(
    body: String,
    expectedSessionId: String,
): CacWorkingDiff {
    val root = Json.parseToJsonElement(body) as? JsonObject ?: throw SerializationException("not an object")
    val sessionId = root.string("session_id") ?: throw SerializationException("missing session_id")
    if (sessionId != expectedSessionId) throw SerializationException("session_id mismatch")
    val files = (root["files"] as? JsonArray)?.map { parseFile(it) } ?: throw SerializationException("missing files")
    val clean = root.boolean("clean") ?: throw SerializationException("missing clean")
    val truncated = root.boolean("truncated") ?: throw SerializationException("missing truncated")
    return CacWorkingDiff(
        sessionId = sessionId,
        baseRef = root.string("base_ref") ?: throw SerializationException("missing base_ref"),
        baseSha = root.string("base_sha") ?: throw SerializationException("missing base_sha"),
        headSha = root.string("head_sha") ?: throw SerializationException("missing head_sha"),
        clean = clean,
        truncated = truncated,
        fileMaxBytes = root.int("file_max_bytes") ?: throw SerializationException("missing file_max_bytes"),
        totalMaxBytes = root.int("total_max_bytes") ?: throw SerializationException("missing total_max_bytes"),
        files = files.sortedBy { it.path },
    )
}

private fun parseFile(element: kotlinx.serialization.json.JsonElement): CacWorkingDiffFile {
    val obj = element as? JsonObject ?: throw SerializationException("file is not an object")
    val unifiedDiff = obj.string("diff") ?: ""
    val status =
        when (obj.string("status")) {
            "added" -> CacWorkingDiffFileStatus.ADDED
            "deleted" -> CacWorkingDiffFileStatus.DELETED
            "modified" -> CacWorkingDiffFileStatus.MODIFIED
            else -> throw SerializationException("unknown status")
        }
    return CacWorkingDiffFile(
        path = obj.string("path") ?: throw SerializationException("missing path"),
        oldPath = obj.string("old_path"),
        status = status,
        additions = obj.int("additions") ?: 0,
        deletions = obj.int("deletions") ?: 0,
        binary = obj.boolean("binary") ?: false,
        unifiedDiff = unifiedDiff,
        hunks = parseUnifiedDiff(unifiedDiff),
        truncated = obj.boolean("truncated") ?: false,
    )
}

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.boolean(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
