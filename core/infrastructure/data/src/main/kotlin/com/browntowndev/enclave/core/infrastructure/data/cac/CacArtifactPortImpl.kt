package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.cac.CacArtifactPort
import com.browntowndev.enclave.domain.model.cac.CacArtifactDownload
import com.browntowndev.enclave.domain.model.cac.CacArtifactInfo
import com.browntowndev.enclave.domain.model.cac.CacOutboxManifest
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import okhttp3.OkHttpClient
import javax.inject.Singleton

/** Wire shape of `GET /api/sessions/:id/artifacts` (ENC-1091). */
@Serializable
internal data class CacArtifactListDto(
    @SerialName("session_id") val sessionId: String? = null,
    val artifacts: List<CacArtifactListItemDto> = emptyList(),
)

@Serializable
internal data class CacArtifactListItemDto(
    @SerialName("artifact_id") val artifactId: String,
    val filename: String,
    val mime: String = "application/octet-stream",
    val size: Long,
    val sha256: String,
)

/**
 * [CacArtifactPort] over the gateway artifact routes (ENC-1091): list,
 * raw download, strict manifest fetch, and ack expecting the daemon's
 * 201 Created. Every daemon lookup failure is the uniform 404, mapped
 * to [CacRemoteException.SessionGone].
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
            val dto =
                try {
                    cacMcpJson.decodeFromString<CacArtifactListDto>(body)
                } catch (_: SerializationException) {
                    throw CacRemoteException.TransportIo()
                }
            return dto.artifacts.map { item ->
                CacArtifactInfo(
                    artifactId = item.artifactId,
                    filename = item.filename,
                    mimeType = item.mime,
                    sizeBytes = item.size,
                    sha256 = item.sha256,
                )
            }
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

        override suspend fun fetchOutboxManifest(
            sessionId: String,
            artifactId: String,
        ): CacOutboxManifest? {
            val download = downloadArtifact(sessionId, artifactId)
            return CacOutboxManifestParser.parse(download.bytes.toString(Charsets.UTF_8))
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

        private companion object {
            const val HTTP_CREATED: Int = 201
            const val DEFAULT_MIME_TYPE: String = "application/octet-stream"
        }
    }
