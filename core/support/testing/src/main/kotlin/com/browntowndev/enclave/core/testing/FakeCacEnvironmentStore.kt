package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.domain.model.cac.CacComputeSpec
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus

/**
 * In-memory store for [FakeCacEnvironmentManagementPort]. Owns the
 * environment and compute-spec maps and the daemon lookup the fake's
 * revision-bound transitions require.
 */
internal class FakeCacEnvironmentStore {
    private val environments = linkedMapOf<String, CacEnvironmentApprovalSummary>()
    private val computeSpecs = linkedMapOf<String, CacComputeSpec>()

    fun computeSpecFor(name: String): CacComputeSpec? = computeSpecs[name.trim()]

    fun seed(summary: CacEnvironmentApprovalSummary) {
        environments[summary.name.trim()] = summary
        if (summary is CacEnvironmentApprovalSummary.LocalDraft) {
            computeSpecs[summary.name.trim()] = summary.computeSpec
        }
    }

    fun markPublished(name: String) {
        val key = name.trim()
        val daemon = environments[key] as? CacEnvironmentApprovalSummary.Daemon ?: return
        environments[key] =
            daemon.copy(
                status = CacEnvironmentStatus.PUBLISHED,
                publishError = null,
                checkpointRef = daemon.checkpointRef ?: "checkpoint-1",
            )
    }

    fun get(name: String): CacEnvironmentApprovalSummary? = environments[name.trim()]

    fun put(summary: CacEnvironmentApprovalSummary) {
        environments[summary.name.trim()] = summary
    }

    fun putComputeSpec(
        name: String,
        spec: CacComputeSpec,
    ) {
        computeSpecs[name.trim()] = spec
    }

    fun all(): List<CacEnvironmentApprovalSummary> = environments.values.toList()

    fun daemonOrThrow(key: String): CacEnvironmentApprovalSummary.Daemon =
        environments[key] as? CacEnvironmentApprovalSummary.Daemon
            ?: throw IllegalStateException("Environment '$key' not found")
}
