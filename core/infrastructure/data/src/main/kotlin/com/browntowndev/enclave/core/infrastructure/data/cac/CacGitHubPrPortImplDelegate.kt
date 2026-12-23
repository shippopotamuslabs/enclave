package com.browntowndev.enclave.core.infrastructure.data.cac
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestRef

internal const val ERROR_NO_REPOSITORY = "session has no bound repository"

internal const val ERROR_NO_HEAD_BRANCH = "session has no head branch"

internal const val ERROR_MINTING_UNCONFIGURED = "github app minting is not configured on the daemon"

internal const val ERROR_NO_INSTALLATION = "no github app installation is registered for this tenant"

internal const val ERROR_NOT_MERGEABLE = "pull request is not mergeable"

internal const val ERROR_MERGE_CONFLICT = "pull request merge conflict"

internal class CacGitHubPrPortImplDelegate(
    private val dashboardHttp: CacDashboardHttp,
    private val parseDetailProvider: () -> CacGitHubPrPortImplParseDelegate,
) {
    suspend fun fetchDetail(ref: GitHubSessionPullRequestRef): GitHubPrResult<GitHubSessionPullRequestDetail> =
        when (val result = dashboardHttp.get(detailPath(ref))) {
            is CacDashboardCall.Body -> parseDetailProvider().parseDetail(ref, result.body)
            is CacDashboardCall.Http -> parseDetailProvider().mapHttpError(result)
            is CacDashboardCall.Failed -> GitHubPrResult.Failure(result.diagnostic)
        }

    fun listPath(sessionId: String): String =
        "/api/sessions/${encodeDashboardPathSegment(sessionId)}/pull-requests"

    fun detailPath(ref: GitHubSessionPullRequestRef): String =
        "/api/sessions/${encodeDashboardPathSegment(ref.sessionId)}/pull-requests/${ref.number}"

    fun mergePath(ref: GitHubSessionPullRequestRef): String = "${detailPath(ref)}/merge"
}
