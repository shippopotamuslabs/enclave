package com.browntowndev.enclave.application.port.cac

import com.browntowndev.enclave.domain.model.cac.CacArtifactDownload
import com.browntowndev.enclave.domain.model.cac.CacArtifactInfo
import com.browntowndev.enclave.domain.model.cac.CacOutboxManifest
import com.browntowndev.enclave.domain.model.cac.CacRemoteException

/**
 * CAC session artifact egress (ENC-1091): list/download/ack through the
 * cacGateway management routes. The daemon holds unacked artifacts in the
 * session `completing` state until [ackArtifact] returns true (daemon
 * answers 201 Created); every lookup failure is the daemon's uniform 404,
 * surfaced here as [CacRemoteException.SessionGone].
 */
interface CacArtifactPort {
    suspend fun listArtifacts(sessionId: String): List<CacArtifactInfo>

    suspend fun downloadArtifact(
        sessionId: String,
        artifactId: String,
    ): CacArtifactDownload

    /**
     * Downloads and strictly parses the exact-root outbox manifest
     * (CAC-100). Null when the manifest is invalid; transport failures
     * throw so the caller retries the whole pull.
     */
    suspend fun fetchOutboxManifest(
        sessionId: String,
        artifactId: String,
    ): CacOutboxManifest?

    /** True only on the daemon's 201 Created ack response. */
    suspend fun ackArtifact(
        sessionId: String,
        artifactId: String,
    ): Boolean
}
