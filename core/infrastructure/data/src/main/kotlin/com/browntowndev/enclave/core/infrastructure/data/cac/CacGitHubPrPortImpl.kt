package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.cac.GitHubPrPort
import com.browntowndev.enclave.domain.model.cac.GitHubFileDiff
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestReviewSnapshot
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestRef
import com.browntowndev.enclave.domain.model.cac.mapSuccess
import okhttp3.OkHttpClient
import javax.inject.Singleton

/**
 * [GitHubPrPort] over CAC session pull-request routes (ENC-1069).
 * Auth is the dashboard Firebase ID token; tenant id is never sent as a query param.
 */
@Singleton
class CacGitHubPrPortImpl
    internal constructor(
        okHttpClient: OkHttpClient,
        endpointResolver: CacEndpointResolver,
        baseUrl: String = CAC_DASHBOARD_BASE_URL,
    ) : GitHubPrPort {
        private val dashboardHttp = CacDashboardHttp(okHttpClient, endpointResolver, baseUrl)

        private val delegate: CacGitHubPrPortImplDelegate =
            CacGitHubPrPortImplDelegate(
                dashboardHttp = dashboardHttp,
                parseDetailProvider = { parseDelegate },
            )
        private val parseDelegate: CacGitHubPrPortImplParseDelegate =
            CacGitHubPrPortImplParseDelegate(fetchDetailProvider = { delegate })

        override suspend fun fetchSessionLinkedPullRequests(sessionId: String): GitHubPrResult<List<GitHubPullRequest>> =
            when (val result = dashboardHttp.get(delegate.listPath(sessionId))) {
                is CacDashboardCall.Body -> parseDelegate.parseList(sessionId, result.body)
                is CacDashboardCall.Http -> parseDelegate.mapHttpError(result)
                is CacDashboardCall.Failed -> GitHubPrResult.Failure(result.diagnostic)
            }

        override suspend fun fetchPullRequest(ref: GitHubSessionPullRequestRef): GitHubPrResult<GitHubPullRequest> =
            delegate.fetchDetail(ref).mapSuccess { it.pullRequest }

        override suspend fun fetchFileDiffs(ref: GitHubSessionPullRequestRef): GitHubPrResult<List<GitHubFileDiff>> =
            delegate.fetchDetail(ref).mapSuccess { it.diffs }

        override suspend fun fetchChecksAndReviewState(
            ref: GitHubSessionPullRequestRef,
        ): GitHubPrResult<GitHubPullRequestReviewSnapshot> = delegate.fetchDetail(ref).mapSuccess { it.checksAndReview }

        override suspend fun fetchSessionPullRequestDetail(
            ref: GitHubSessionPullRequestRef,
        ): GitHubPrResult<GitHubSessionPullRequestDetail> = delegate.fetchDetail(ref)

        override suspend fun mergePullRequest(ref: GitHubSessionPullRequestRef): GitHubPrResult<GitHubPullRequest> =
            when (val result = dashboardHttp.post(delegate.mergePath(ref))) {
                is CacDashboardCall.Body -> parseDelegate.parseMerge(ref, result.body)
                is CacDashboardCall.Http -> parseDelegate.mapMergeHttpError(ref, result)
                is CacDashboardCall.Failed -> GitHubPrResult.Failure(result.diagnostic)
            }
    }
