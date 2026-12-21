package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.cac.GitHubPrPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubFileDiff
import com.browntowndev.enclave.domain.model.cac.GitHubMergeBlockReason
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestReviewSnapshot
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestRef
import com.browntowndev.enclave.domain.model.cac.mapSuccess
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.serialization.SerializationException
import okhttp3.OkHttpClient
import javax.inject.Singleton

private const val ERROR_NO_REPOSITORY = "session has no bound repository"
private const val ERROR_NO_HEAD_BRANCH = "session has no head branch"
private const val ERROR_MINTING_UNCONFIGURED = "github app minting is not configured on the daemon"
private const val ERROR_NO_INSTALLATION = "no github app installation is registered for this tenant"
private const val ERROR_NOT_MERGEABLE = "pull request is not mergeable"
private const val ERROR_MERGE_CONFLICT = "pull request merge conflict"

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

        override suspend fun fetchSessionLinkedPullRequests(sessionId: String): GitHubPrResult<List<GitHubPullRequest>> =
            when (val result = dashboardHttp.get(listPath(sessionId))) {
                is CacDashboardCall.Body -> parseList(sessionId, result.body)
                is CacDashboardCall.Http -> mapHttpError(result)
                is CacDashboardCall.Failed -> GitHubPrResult.Failure(result.diagnostic)
            }

        override suspend fun fetchPullRequest(ref: GitHubSessionPullRequestRef): GitHubPrResult<GitHubPullRequest> =
            fetchDetail(ref).mapSuccess { it.pullRequest }

        override suspend fun fetchFileDiffs(ref: GitHubSessionPullRequestRef): GitHubPrResult<List<GitHubFileDiff>> =
            fetchDetail(ref).mapSuccess { it.diffs }

        override suspend fun fetchChecksAndReviewState(
            ref: GitHubSessionPullRequestRef,
        ): GitHubPrResult<GitHubPullRequestReviewSnapshot> = fetchDetail(ref).mapSuccess { it.checksAndReview }

        override suspend fun fetchSessionPullRequestDetail(
            ref: GitHubSessionPullRequestRef,
        ): GitHubPrResult<GitHubSessionPullRequestDetail> = fetchDetail(ref)

        override suspend fun mergePullRequest(ref: GitHubSessionPullRequestRef): GitHubPrResult<GitHubPullRequest> =
            when (val result = dashboardHttp.post(mergePath(ref))) {
                is CacDashboardCall.Body -> parseMerge(ref, result.body)
                is CacDashboardCall.Http -> mapMergeHttpError(ref, result)
                is CacDashboardCall.Failed -> GitHubPrResult.Failure(result.diagnostic)
            }

        private suspend fun fetchDetail(ref: GitHubSessionPullRequestRef): GitHubPrResult<GitHubSessionPullRequestDetail> =
            when (val result = dashboardHttp.get(detailPath(ref))) {
                is CacDashboardCall.Body -> parseDetail(ref, result.body)
                is CacDashboardCall.Http -> mapHttpError(result)
                is CacDashboardCall.Failed -> GitHubPrResult.Failure(result.diagnostic)
            }

        private fun parseList(
            sessionId: String,
            body: String,
        ): GitHubPrResult<List<GitHubPullRequest>> = parseBody { parseSessionPullRequestList(body, sessionId) }

        private fun parseDetail(
            ref: GitHubSessionPullRequestRef,
            body: String,
        ): GitHubPrResult<GitHubSessionPullRequestDetail> =
            parseBody { parseSessionPullRequestDetail(body, ref.sessionId, ref.number) }

        private fun parseMerge(
            ref: GitHubSessionPullRequestRef,
            body: String,
        ): GitHubPrResult<GitHubPullRequest> =
            parseBody { parseSessionPullRequestMerge(body, ref.sessionId, ref.number).pullRequest }

        private fun mapHttpError(result: CacDashboardCall.Http): GitHubPrResult<Nothing> {
            val message = parseErrorMessage(result.body)
            val errorType = OperationErrorType.fromHttpStatus(result.code)
            return when (result.code) {
                HTTP_UNAUTHORIZED -> GitHubPrResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED, errorType)
                HTTP_NOT_FOUND -> GitHubPrResult.NotFound
                HTTP_BAD_REQUEST, HTTP_PAYLOAD_TOO_LARGE -> GitHubPrResult.InvalidInput
                HTTP_CONFLICT -> mapConflict(message, errorType)
                else -> GitHubPrResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO, errorType)
            }
        }

        private suspend fun mapMergeHttpError(
            ref: GitHubSessionPullRequestRef,
            result: CacDashboardCall.Http,
        ): GitHubPrResult<GitHubPullRequest> {
            val message = parseErrorMessage(result.body)
            if (result.code == HTTP_CONFLICT && (message == ERROR_NOT_MERGEABLE || message == ERROR_MERGE_CONFLICT)) {
                return mergeBlockedFromDetail(ref, message)
            }
            return mapHttpError(result)
        }

        private suspend fun mergeBlockedFromDetail(
            ref: GitHubSessionPullRequestRef,
            message: String?,
        ): GitHubPrResult<GitHubPullRequest> {
            val fallback =
                if (message == ERROR_MERGE_CONFLICT) {
                    GitHubMergeBlockReason.CONFLICTS
                } else {
                    GitHubMergeBlockReason.UNKNOWN
                }
            return when (val detail = fetchDetail(ref)) {
                is GitHubPrResult.Success -> GitHubPrResult.MergeBlocked(detail.value.pullRequest.mergeBlockReason())
                else -> GitHubPrResult.MergeBlocked(fallback)
            }
        }

        private fun mapConflict(
            message: String?,
            errorType: OperationErrorType,
        ): GitHubPrResult<Nothing> =
            when (message) {
                ERROR_NO_REPOSITORY -> GitHubPrResult.NoBoundRepository
                ERROR_NO_HEAD_BRANCH -> GitHubPrResult.NoHeadBranch
                ERROR_MINTING_UNCONFIGURED, ERROR_NO_INSTALLATION -> GitHubPrResult.NotConnected
                else -> GitHubPrResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO, errorType)
            }

        private fun <T> parseBody(block: () -> T): GitHubPrResult<T> =
            try {
                GitHubPrResult.Success(block())
            } catch (_: SerializationException) {
                GitHubPrResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
            } catch (_: IllegalArgumentException) {
                GitHubPrResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
            }

        private fun listPath(sessionId: String): String =
            "/api/sessions/${encodeDashboardPathSegment(sessionId)}/pull-requests"

        private fun detailPath(ref: GitHubSessionPullRequestRef): String =
            "/api/sessions/${encodeDashboardPathSegment(ref.sessionId)}/pull-requests/${ref.number}"

        private fun mergePath(ref: GitHubSessionPullRequestRef): String = "${detailPath(ref)}/merge"
    }
