package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary

internal fun daemonEnvironmentOrThrow(
    environments: Map<String, CacEnvironmentApprovalSummary>,
    key: String,
): CacEnvironmentApprovalSummary.Daemon =
    environments[key] as? CacEnvironmentApprovalSummary.Daemon
        ?: throw IllegalStateException("Environment '$key' not found")
