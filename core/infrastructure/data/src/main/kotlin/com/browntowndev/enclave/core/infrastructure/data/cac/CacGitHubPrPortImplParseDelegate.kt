package com.browntowndev.enclave.core.infrastructure.data.cac
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubMergeBlockReason
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestRef
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.serialization.SerializationException

internal class CacGitHubPrPortImplParseDelegate(private val fetchDetailProvider: () -> CacGitHubPrPortImplDelegate) {
    fun parseList(
        sessionId: String,
        body: String,
    ): GitHubPrResult<List<GitHubPullRequest>> = parseBody { parseSessionPullRequestList(body, sessionId) }

    fun parseDetail(
        ref: GitHubSessionPullRequestRef,
        body: String,
    ): GitHubPrResult<GitHubSessionPullRequestDetail> =
        parseBody { parseSessionPullRequestDetail(body, ref.sessionId, ref.number) }

    fun parseMerge(
        ref: GitHubSessionPullRequestRef,
        body: String,
    ): GitHubPrResult<GitHubPullRequest> =
        parseBody { parseSessionPullRequestMerge(body, ref.sessionId, ref.number).pullRequest }

    fun mapHttpError(result: CacDashboardCall.Http): GitHubPrResult<Nothing> {
        val message = parseErrorMessage(result.body)
        return when (result.code) {
            HTTP_UNAUTHORIZED -> GitHubPrResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED, result.errorType)
            HTTP_NOT_FOUND -> GitHubPrResult.NotFound
            HTTP_BAD_REQUEST, HTTP_PAYLOAD_TOO_LARGE -> GitHubPrResult.InvalidInput
            HTTP_CONFLICT -> mapConflict(message, result.errorType)
            else -> GitHubPrResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO, result.errorType)
        }
    }

    suspend fun mapMergeHttpError(
        ref: GitHubSessionPullRequestRef,
        result: CacDashboardCall.Http,
    ): GitHubPrResult<GitHubPullRequest> {
        val message = parseErrorMessage(result.body)
        if (result.code == HTTP_CONFLICT && (message == ERROR_NOT_MERGEABLE || message == ERROR_MERGE_CONFLICT)) {
            return mergeBlockedFromDetail(ref, message)
        }
        return mapHttpError(result)
    }

    suspend fun mergeBlockedFromDetail(
        ref: GitHubSessionPullRequestRef,
        message: String?,
    ): GitHubPrResult<GitHubPullRequest> {
        val fallback =
            if (message == ERROR_MERGE_CONFLICT) {
                GitHubMergeBlockReason.CONFLICTS
            } else {
                GitHubMergeBlockReason.UNKNOWN
            }
        return when (val detail = fetchDetailProvider().fetchDetail(ref)) {
            is GitHubPrResult.Success -> GitHubPrResult.MergeBlocked(detail.value.pullRequest.mergeBlockReason())
            else -> GitHubPrResult.MergeBlocked(fallback)
        }
    }

    fun mapConflict(
        message: String?,
        errorType: OperationErrorType,
    ): GitHubPrResult<Nothing> =
        when (message) {
            ERROR_NO_REPOSITORY -> GitHubPrResult.NoBoundRepository
            ERROR_NO_HEAD_BRANCH -> GitHubPrResult.NoHeadBranch
            ERROR_MINTING_UNCONFIGURED, ERROR_NO_INSTALLATION -> GitHubPrResult.NotConnected
            else -> GitHubPrResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO, errorType)
        }

    fun <T> parseBody(block: () -> T): GitHubPrResult<T> =
        try {
            GitHubPrResult.Success(block())
        } catch (_: SerializationException) {
            GitHubPrResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
        } catch (_: IllegalArgumentException) {
            GitHubPrResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
        }
}
