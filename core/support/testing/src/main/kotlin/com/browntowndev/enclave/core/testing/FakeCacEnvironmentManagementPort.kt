package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.CacEnvironmentManagementPort
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus

/** In-memory test double for [CacEnvironmentManagementPort] (ENC-814). */
class FakeCacEnvironmentManagementPort : CacEnvironmentManagementPort {
    val savedDrafts = mutableListOf<CacEnvironmentDraft>()
    val approvedCalls = mutableListOf<Pair<String, String>>()
    val environmentsByName = mutableMapOf<String, CacEnvironmentApprovalSummary>()

    override suspend fun saveEnvironment(draft: CacEnvironmentDraft): CacEnvironmentApprovalSummary {
        savedDrafts.add(draft)
        val summary =
            CacEnvironmentApprovalSummary(
                name = draft.name,
                repoSlug = draft.repoSlug,
                setupScript = draft.setupScript,
                scriptHash = "sha256:fake-${draft.setupScript.length}",
                computeSizeLabel = draft.computeSize.label,
                status = CacEnvironmentStatus.PENDING_APPROVAL,
            )
        environmentsByName[draft.name] = summary
        return summary
    }

    override suspend fun getEnvironmentForApproval(name: String): CacEnvironmentApprovalSummary? =
        environmentsByName[name]

    override suspend fun approveEnvironment(
        name: String,
        expectedScriptHash: String,
    ): CacEnvironmentApprovalSummary {
        approvedCalls.add(name to expectedScriptHash)
        val existing =
            environmentsByName[name]
                ?: error("Environment '$name' not found in FakeCacEnvironmentManagementPort")
        val approved = existing.copy(status = CacEnvironmentStatus.APPROVED)
        environmentsByName[name] = approved
        return approved
    }
}
