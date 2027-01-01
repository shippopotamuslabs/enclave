package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.core.support.debuglog.DebugLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Fold-failure rollback for [RustAgentActionLoop] (ENC-1434): rolls a folded
 * cloud steer back to pending host-side when the model turn never consumed
 * it, so a transient retry re-folds it and a terminal failure degrades plain.
 */
internal class RustAgentSteerRollback {
    private companion object {
        const val TAG = "RustAgentEngineAdapter"
    }

    /**
     * Rolls the folded steer back to pending host-side. Clears [RustAgentActionLoop.ActionLoopState.foldedSteer]
     * only after the host call returns normally, so a failed attempt stays retryable by a
     * later path. Cancellation propagates silently; other exceptions are logged and
     * swallowed (the steer stays marked folded); Errors propagate.
     */
    suspend fun rollbackFoldedSteer(state: RustAgentActionLoop.ActionLoopState) {
        val folded = state.steer.foldedSteer ?: return
        try {
            state.host.onCloudSteerFoldFailed(folded.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DebugLog.e(
                TAG,
                "cloud steer rollback failed for ${folded.id}: ${e.message ?: e.toString()}",
                e,
            )
            return
        }
        state.steer.foldedSteer = null
    }

    /**
     * Runs the rollback under [NonCancellable] and suppresses any rollback failure onto
     * [original], so the provider failure or cancellation is never masked or replaced.
     */
    suspend fun rollbackSuppressingOnto(
        state: RustAgentActionLoop.ActionLoopState,
        original: Throwable,
    ) {
        try {
            withContext(NonCancellable) { rollbackFoldedSteer(state) }
        } catch (e: CancellationException) {
            throw e
        } catch (rollbackError: Throwable) {
            if (rollbackError !== original) {
                original.addSuppressed(rollbackError)
            }
        }
    }
}
