package com.browntowndev.enclave.domain.model.inference

/**
 * One month of Provided-pool usage for the signed-in user (ENC-1155),
 * mirroring the server ledger summary (`usageLedger.ts`): all amounts
 * are integer micro-USD (1 USD = 1_000_000 micro) drawn from the single
 * monthly allowance pool. `settled*` is spend already consumed;
 * `reserved*` is held by in-flight reservations. The Tokens/Compute
 * split is per-kind settled micro-USD — the ledger aggregates no token
 * counts, so none are modeled here.
 */
data class ProvidedMonthlyUsage(
    val periodKey: String,
    val planKey: String,
    val allowanceMicroUsd: Long,
    val settledTokensMicroUsd: Long,
    val settledComputeMicroUsd: Long,
    val reservedTokensMicroUsd: Long,
    val reservedComputeMicroUsd: Long,
    val periodEndMillis: Long,
) {
    /** Settled spend across both kinds. */
    val usedMicroUsd: Long get() = settledTokensMicroUsd + settledComputeMicroUsd

    /** Held reservations across both kinds. */
    val reservedMicroUsd: Long get() = reservedTokensMicroUsd + reservedComputeMicroUsd

    /** Allowance minus settled and reserved; may go negative after an over-hold settle. */
    val remainingMicroUsd: Long get() = allowanceMicroUsd - usedMicroUsd - reservedMicroUsd
}

/**
 * Outcome of a monthly-usage read. `SignedOut` is an expected state
 * (nobody signed in; the usage sheet renders its local section only),
 * distinct from `Unauthenticated` (a token existed but was rejected).
 * No variant carries zero-filled usage: failures never masquerade as
 * an empty pool.
 */
sealed interface ProvidedMonthlyUsageResult {
    data class Success(val usage: ProvidedMonthlyUsage) : ProvidedMonthlyUsageResult

    data object SignedOut : ProvidedMonthlyUsageResult

    data object Unauthenticated : ProvidedMonthlyUsageResult

    data class EntitlementRequired(val code: String) : ProvidedMonthlyUsageResult

    data object RateLimited : ProvidedMonthlyUsageResult

    /** Endpoint unconfigured, unreachable, or unparsable — retryable later. */
    data class Unavailable(val code: String) : ProvidedMonthlyUsageResult
}
