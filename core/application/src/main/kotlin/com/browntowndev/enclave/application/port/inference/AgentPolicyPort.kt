package com.browntowndev.enclave.application.port.inference

data class AgentPolicyRepairResult(
    val resolvedName: String,
    val argumentsJson: String,
    val confidence: Float,
)

/**
 * Policy helpers backed by the Rust agent engine. Semantics and catalog
 * specs are generated from tool definitions by the infrastructure
 * implementation (ENC-701); callers pass the in-scope tool names, with an
 * empty list meaning the full generated catalog.
 */
interface AgentPolicyPort {
    fun repairTool(
        name: String,
        argsJson: String,
        toolNames: Collection<String> = emptyList(),
    ): AgentPolicyRepairResult

    fun truncateResult(
        json: String,
        budgetBytes: ULong,
    ): String

    fun shouldAllowTool(
        softFailureStreak: UInt,
        maxStreak: UInt,
    ): Boolean

    fun resultJsonLooksSoftFailure(json: String): Boolean
}
