package com.browntowndev.enclave.domain.util

import kotlinx.coroutines.CancellationException

/**
 * Runs [block] and captures the outcome as a [Result], like [runCatching],
 * except that [CancellationException] is rethrown unchanged (same instance)
 * instead of being captured as a failure.
 *
 * Use this instead of [runCatching] inside `suspend fun` bodies and
 * `launch`/`async` blocks whenever [block] may suspend: [runCatching]
 * catches every [Throwable], so a cancelled coroutine's
 * [CancellationException] would be swallowed into `Result.failure` and
 * cancellation would never reach the caller. Cancellation must propagate
 * unchanged, with no failure result and no retry.
 *
 * Prefer an explicit `try`/`catch` when the call site needs typed recovery
 * (different handling per failure type), cleanup ordering around the catch
 * clauses, or a `finally` block. This helper is only the envelope swap for
 * sites that already treat failures as one ordinary [Result] value.
 *
 * Every other [Throwable] — including [Error] — becomes `Result.failure`,
 * matching [runCatching] exactly.
 */
suspend inline fun <T> suspendRunCatching(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        Result.failure(t)
    }
