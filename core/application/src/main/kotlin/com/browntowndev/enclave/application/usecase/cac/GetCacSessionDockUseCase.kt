package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStateResult
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffResult
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * One concurrent session-dock fetch cycle (ENC-1448): the typed results of
 * the session-state, pull-request, and working-diff sources for one chat,
 * plus the preferred head branch derived from this cycle's PR list alone.
 *
 * [preferredBranch] is the first OPEN pull request's head branch, else the
 * first pull request's; a blank head branch yields null, as do an empty PR
 * list and any non-success PR result. Typed failures stay values in the
 * three result fields, exactly as the individual use cases return them.
 */
data class CacSessionDockOutcome(
    val state: CacSessionStateResult<CacSessionState>,
    val pullRequests: GitHubPrResult<List<GitHubPullRequest>>,
    val diff: CacWorkingDiffResult<CacWorkingDiff>,
    val preferredBranch: String?,
)

/**
 * Application read model for the chat session dock (ENC-1448): combines the
 * session-state, session pull-request, and working-diff fetches for one
 * chat concurrently and derives the preferred branch. Cross-cycle retained
 * state (last-good counts, rows, snapshots, dedupe) stays with the feature
 * holder; this use case holds no state between calls. Cancellation
 * propagates to all three sources; unexpected exceptions propagate to the
 * caller unchanged.
 */
class GetCacSessionDockUseCase
    @Inject
    constructor(
        private val getCacSessionState: GetCacSessionStateUseCase,
        private val fetchChatSessionPullRequests: FetchChatSessionPullRequestsUseCase,
        private val fetchChatWorkingDiff: FetchChatWorkingDiffUseCase,
    ) {
        suspend operator fun invoke(chatId: String): CacSessionDockOutcome =
            coroutineScope {
                val stateDeferred = async { getCacSessionState(chatId) }
                val pullRequestsDeferred = async { fetchChatSessionPullRequests(chatId) }
                val diffDeferred = async { fetchChatWorkingDiff(chatId) }
                val state = stateDeferred.await()
                val pullRequests = pullRequestsDeferred.await()
                CacSessionDockOutcome(
                    state = state,
                    pullRequests = pullRequests,
                    diff = diffDeferred.await(),
                    preferredBranch = preferredBranchOf(pullRequests),
                )
            }
    }

private fun preferredBranchOf(result: GitHubPrResult<List<GitHubPullRequest>>): String? {
    val pullRequests = (result as? GitHubPrResult.Success)?.value ?: return null
    val preferred =
        pullRequests.firstOrNull { it.state == GitHubPullRequestState.OPEN }
            ?: pullRequests.firstOrNull()
    return preferred?.headBranch?.takeIf { it.isNotBlank() }
}
