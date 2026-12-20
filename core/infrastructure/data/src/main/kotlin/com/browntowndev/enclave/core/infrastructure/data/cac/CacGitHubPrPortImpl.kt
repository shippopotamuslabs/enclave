package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.cac.GitHubPrPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubFileDiff
import com.browntowndev.enclave.domain.model.cac.GitHubMergeBlockReason
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestReviewSnapshot
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail
import kotlinx.serialization.SerializationException
import okhttp3.OkHttpClient
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import javax.inject.Singleton

private const val HTTP_BAD_REQUEST = 400
private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_NOT_FOUND = 404
private const val HTTP_CONFLICT = 409
private const val HTTP_PAYLOAD_TOO_LARGE = 413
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

        override suspend fun fetchPullRequest(
            sessionId: String,
            number: Int,
        ): GitHubPrResult<GitHubPullRequest> = fetchDetail(sessionId, number).mapSuccess { it.pullRequest }

        override suspend fun fetchFileDiffs(
            sessionId: String,
            number: Int,
        ): GitHubPrResult<List<GitHubFileDiff>> = fetchDetail(sessionId, number).mapSuccess { it.diffs }

        override suspend fun fetchChecksAndReviewState(
            sessionId: String,
            number: Int,
        ): GitHubPrResult<GitHubPullRequestReviewSnapshot> =
            fetchDetail(sessionId, number).mapSuccess { it.checksAndReview }

        override suspend fun fetchSessionPullRequestDetail(
            sessionId: String,
            number: Int,
        ): GitHubPrResult<GitHubSessionPullRequestDetail> = fetchDetail(sessionId, number)

        override suspend fun mergePullRequest(
            sessionId: String,
            number: Int,
        ): GitHubPrResult<GitHubPullRequest> =
            when (val result = dashboardHttp.post(mergePath(sessionId, number))) {
                is CacDashboardCall.Body -> parseMerge(sessionId, number, result.body)
                is CacDashboardCall.Http -> mapMergeHttpError(sessionId, number, result)
                is CacDashboardCall.Failed -> GitHubPrResult.Failure(result.diagnostic)
            }

        private suspend fun fetchDetail(
            sessionId: String,
            number: Int,
        ): GitHubPrResult<GitHubSessionPullRequestDetail> =
            when (val result = dashboardHttp.get(detailPath(sessionId, number))) {
                is CacDashboardCall.Body -> parseDetail(sessionId, number, result.body)
                is CacDashboardCall.Http -> mapHttpError(result)
                is CacDashboardCall.Failed -> GitHubPrResult.Failure(result.diagnostic)
            }

        private fun parseList(
            sessionId: String,
            body: String,
        ): GitHubPrResult<List<GitHubPullRequest>> =
            parseBody { parseSessionPullRequestList(body, sessionId) }

        private fun parseDetail(
            sessionId: String,
            number: Int,
            body: String,
        ): GitHubPrResult<GitHubSessionPullRequestDetail> =
            parseBody { parseSessionPullRequestDetail(body, sessionId, number) }

        private fun parseMerge(
            sessionId: String,
            number: Int,
            body: String,
        ): GitHubPrResult<GitHubPullRequest> =
            parseBody { parseSessionPullRequestMerge(body, sessionId, number).pullRequest }

        private fun mapHttpError(result: CacDashboardCall.Http): GitHubPrResult<Nothing> {
            val message = parseErrorMessage(result.body)
            return when (result.code) {
                HTTP_UNAUTHORIZED -> GitHubPrResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED)
                HTTP_NOT_FOUND -> GitHubPrResult.NotFound
                HTTP_BAD_REQUEST, HTTP_PAYLOAD_TOO_LARGE -> GitHubPrResult.InvalidInput
                HTTP_CONFLICT -> mapConflict(message)
                else -> GitHubPrResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
            }
        }

        private suspend fun mapMergeHttpError(
            sessionId: String,
            number: Int,
            result: CacDashboardCall.Http,
        ): GitHubPrResult<GitHubPullRequest> {
            val message = parseErrorMessage(result.body)
            if (result.code == HTTP_CONFLICT && (message == ERROR_NOT_MERGEABLE || message == ERROR_MERGE_CONFLICT)) {
                return mergeBlockedFromDetail(sessionId, number, message)
            }
            return mapHttpError(result)
        }

        private suspend fun mergeBlockedFromDetail(
            sessionId: String,
            number: Int,
            message: String?,
        ): GitHubPrResult<GitHubPullRequest> {
            val fallback =
                if (message == ERROR_MERGE_CONFLICT) {
                    GitHubMergeBlockReason.CONFLICTS
                } else {
                    GitHubMergeBlockReason.UNKNOWN
                }
            return when (val detail = fetchDetail(sessionId, number)) {
                is GitHubPrResult.Success -> GitHubPrResult.MergeBlocked(detail.value.pullRequest.mergeBlockReason())
                else -> GitHubPrResult.MergeBlocked(fallback)
            }
        }

        private fun mapConflict(message: String?): GitHubPrResult<Nothing> =
            when (message) {
                ERROR_NO_REPOSITORY -> GitHubPrResult.NoBoundRepository
                ERROR_NO_HEAD_BRANCH -> GitHubPrResult.NoHeadBranch
                ERROR_MINTING_UNCONFIGURED, ERROR_NO_INSTALLATION -> GitHubPrResult.NotConnected
                else -> GitHubPrResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
            }

        private fun <T> parseBody(block: () -> T): GitHubPrResult<T> =
            try {
                GitHubPrResult.Success(block())
            } catch (_: SerializationException) {
                GitHubPrResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
            } catch (_: IllegalArgumentException) {
                GitHubPrResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
            }

        private fun listPath(sessionId: String): String = "/api/sessions/${encode(sessionId)}/pull-requests"

        private fun detailPath(
            sessionId: String,
            number: Int,
        ): String = "/api/sessions/${encode(sessionId)}/pull-requests/$number"

        private fun mergePath(
            sessionId: String,
            number: Int,
        ): String = "/api/sessions/${encode(sessionId)}/pull-requests/$number/merge"

        private fun encode(sessionId: String): String =
            URLEncoder.encode(sessionId, StandardCharsets.UTF_8.name()).replace("+", "%20")
    }

private fun <T, R> GitHubPrResult<T>.mapSuccess(transform: (T) -> R): GitHubPrResult<R> =
    when (this) {
        is GitHubPrResult.Success -> GitHubPrResult.Success(transform(value))
        GitHubPrResult.InvalidInput -> GitHubPrResult.InvalidInput
        GitHubPrResult.NotFound -> GitHubPrResult.NotFound
        GitHubPrResult.NotConnected -> GitHubPrResult.NotConnected
        GitHubPrResult.NoBoundRepository -> GitHubPrResult.NoBoundRepository
        GitHubPrResult.NoHeadBranch -> GitHubPrResult.NoHeadBranch
        is GitHubPrResult.MergeBlocked -> this
        is GitHubPrResult.Failure -> this
    }
