package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.cac.CacArtifactPort
import com.browntowndev.enclave.domain.model.cac.CacArtifactDownload
import com.browntowndev.enclave.domain.model.cac.CacArtifactInfo
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import javax.inject.Singleton

/**
 * [CacArtifactPort] over the gateway artifact routes (ENC-1091): list,
 * raw download, and ack expecting the daemon's 201 Created. Every daemon
 * lookup failure is the uniform 404, mapped to [CacRemoteException.SessionGone].
 */
@Singleton
class CacArtifactPortImpl
    internal constructor(
        okHttpClient: OkHttpClient,
        endpointResolver: CacEndpointResolver,
    ) : CacArtifactPort {
        private val dashboardHttp = CacDashboardHttp(okHttpClient, endpointResolver)

        override suspend fun listArtifacts(sessionId: String): List<CacArtifactInfo> {
            val encodedId = encodeDashboardPathSegment(sessionId)
            val body =
                when (val result = dashboardHttp.get("/api/sessions/$encodedId/artifacts")) {
                    is CacDashboardCall.Body -> result.body
                    is CacDashboardCall.Http -> throw artifactHttpError(sessionId, result.code, result.body)
                    is CacDashboardCall.Failed -> throw result.diagnostic.toRemoteException()
                }
            return parseArtifactList(body) ?: throw CacRemoteException.TransportIo()
        }

        override suspend fun downloadArtifact(
            sessionId: String,
            artifactId: String,
        ): CacArtifactDownload {
            val path = artifactPath(sessionId, artifactId)
            return when (val result = dashboardHttp.getBytes(path)) {
                is CacDashboardBytesCall.Body ->
                    CacArtifactDownload(
                        bytes = result.bytes,
                        mimeType = result.contentType ?: DEFAULT_MIME_TYPE,
                    )
                is CacDashboardBytesCall.Http -> throw artifactHttpError(sessionId, result.code, result.body)
                is CacDashboardBytesCall.Failed -> throw result.diagnostic.toRemoteException()
            }
        }

        override suspend fun ackArtifact(
            sessionId: String,
            artifactId: String,
        ): Boolean {
            val path = artifactPath(sessionId, artifactId) + "/ack"
            return when (val result = dashboardHttp.postExpecting(path, HTTP_CREATED)) {
                is CacDashboardBytesCall.Body -> true
                is CacDashboardBytesCall.Http -> throw artifactHttpError(sessionId, result.code, result.body)
                is CacDashboardBytesCall.Failed -> throw result.diagnostic.toRemoteException()
            }
        }

        private fun artifactPath(
            sessionId: String,
            artifactId: String,
        ): String {
            val encodedSession = encodeDashboardPathSegment(sessionId)
            val encodedArtifact = encodeDashboardPathSegment(artifactId)
            return "/api/sessions/$encodedSession/artifacts/$encodedArtifact"
        }

        private fun artifactHttpError(
            sessionId: String,
            code: Int,
            body: String,
        ): CacRemoteException =
            when (code) {
                HTTP_NOT_FOUND -> CacRemoteException.SessionGone(sessionId)
                HTTP_UNAUTHORIZED -> CacRemoteException.Unauthorized
                else -> CacRemoteException.DaemonError(parseErrorMessage(body) ?: "HTTP $code")
            }

        private fun parseArtifactList(body: String): List<CacArtifactInfo>? {
            val root =
                runCatching { parser.parseToJsonElement(body) as? JsonObject }.getOrNull()
            val artifacts = root?.get("artifacts") as? JsonArray
            val parsed = artifacts?.map { element -> parseArtifactInfo(element) }
            return if (parsed != null && parsed.none { it == null }) parsed.filterNotNull() else null
        }

        private fun parseArtifactInfo(element: kotlinx.serialization.json.JsonElement): CacArtifactInfo? {
            val obj = element as? JsonObject
            val artifactId = obj?.let { primitiveString(it, "artifact_id") }
            val filename = obj?.let { primitiveString(it, "filename") }
            val sizeBytes = (obj?.get("size") as? JsonPrimitive)?.content?.toLongOrNull()
            val sha256 = obj?.let { primitiveString(it, "sha256") }
            val valid = obj != null && artifactId != null && filename != null && sizeBytes != null && sha256 != null
            return if (valid) {
                CacArtifactInfo(
                    artifactId = artifactId.orEmpty(),
                    filename = filename.orEmpty(),
                    mimeType = obj?.let { primitiveString(it, "mime") } ?: DEFAULT_MIME_TYPE,
                    sizeBytes = sizeBytes ?: 0L,
                    sha256 = sha256.orEmpty(),
                )
            } else {
                null
            }
        }

        private fun primitiveString(
            obj: JsonObject,
            key: String,
        ): String? = (obj[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

        private companion object {
            const val HTTP_CREATED: Int = 201
            const val DEFAULT_MIME_TYPE: String = "application/octet-stream"
            val parser = Json { ignoreUnknownKeys = true }
        }
    }
