package com.browntowndev.enclave.domain.model.cac

/**
 * Live Git branch summary returned by `GET /api/environments/:name/branches` (CAC-120 / ENC-1494).
 */
data class CacBranchSummary(
    val name: String,
    val sha: String,
    val isProtected: Boolean = false,
)

/**
 * Live branch list for a repo-bound environment (CAC-120 / ENC-1494).
 */
data class CacEnvironmentBranchList(
    val environment: String,
    val repo: String,
    val defaultBranch: String? = null,
    val branches: List<CacBranchSummary> = emptyList(),
)
