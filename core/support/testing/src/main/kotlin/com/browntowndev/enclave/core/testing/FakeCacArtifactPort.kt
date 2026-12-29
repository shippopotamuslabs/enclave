package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.CacArtifactPort
import com.browntowndev.enclave.domain.model.cac.CacArtifactDownload
import com.browntowndev.enclave.domain.model.cac.CacArtifactInfo
import com.browntowndev.enclave.domain.model.cac.CacRemoteException

/** In-memory [CacArtifactPort] fake (ENC-1091) with failure injection. */
class FakeCacArtifactPort : CacArtifactPort {
    val artifactsBySession = mutableMapOf<String, MutableList<CacArtifactInfo>>()
    val downloadsByArtifactId = mutableMapOf<String, CacArtifactDownload>()
    val ackedArtifactIds = mutableListOf<String>()
    val ackResults = mutableMapOf<String, Boolean>()

    var listFailure: Throwable? = null
    var downloadFailures = mutableMapOf<String, Throwable>()
    var ackFailure: Throwable? = null

    fun seed(
        sessionId: String,
        info: CacArtifactInfo,
        download: CacArtifactDownload,
    ) {
        artifactsBySession.getOrPut(sessionId) { mutableListOf() } += info
        downloadsByArtifactId[info.artifactId] = download
    }

    override suspend fun listArtifacts(sessionId: String): List<CacArtifactInfo> {
        listFailure?.let { throw it }
        return artifactsBySession[sessionId].orEmpty().toList()
    }

    override suspend fun downloadArtifact(
        sessionId: String,
        artifactId: String,
    ): CacArtifactDownload {
        downloadFailures[artifactId]?.let { throw it }
        return downloadsByArtifactId[artifactId]
            ?: throw CacRemoteException.SessionGone(sessionId)
    }

    override suspend fun ackArtifact(
        sessionId: String,
        artifactId: String,
    ): Boolean {
        ackFailure?.let { throw it }
        ackedArtifactIds += artifactId
        return ackResults[artifactId] ?: true
    }
}
