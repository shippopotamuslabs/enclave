package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.cac.CacWorkingDiffPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffResult
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.serialization.SerializationException
import okhttp3.OkHttpClient
import javax.inject.Singleton

private const val ERROR_WORKSPACE_UNAVAILABLE = "session workspace is unavailable"
private const val ERROR_NO_GIT_BASELINE = "session has no git baseline"

/**
 * [CacWorkingDiffPort] over `GET /api/sessions/:id/working-diff` (ENC-1066).
 * Auth is the dashboard Firebase ID token; tenant id is never sent as a query param.
 */
@Singleton
class CacWorkingDiffPortImpl
    internal constructor(
        okHttpClient: OkHttpClient,
        endpointResolver: CacEndpointResolver,
        baseUrl: String = CAC_DASHBOARD_BASE_URL,
    ) : CacWorkingDiffPort {
        private val dashboardHttp = CacDashboardHttp(okHttpClient, endpointResolver, baseUrl)

        override suspend fun fetchWorkingDiff(sessionId: String): CacWorkingDiffResult<CacWorkingDiff> {
            val encodedId = encodeDashboardPathSegment(sessionId)
            return when (val result = dashboardHttp.get("/api/sessions/$encodedId/working-diff")) {
                is CacDashboardCall.Body -> parseSuccess(sessionId, result.body)
                is CacDashboardCall.Http -> mapHttpError(result)
                is CacDashboardCall.Failed -> CacWorkingDiffResult.Failure(result.diagnostic)
            }
        }

        private fun parseSuccess(
            sessionId: String,
            body: String,
        ): CacWorkingDiffResult<CacWorkingDiff> =
            try {
                CacWorkingDiffResult.Success(parseWorkingDiff(body, sessionId))
            } catch (_: SerializationException) {
                CacWorkingDiffResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
            } catch (_: IllegalArgumentException) {
                CacWorkingDiffResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
            }

        private fun mapHttpError(result: CacDashboardCall.Http): CacWorkingDiffResult<Nothing> {
            val message = parseErrorMessage(result.body)
            val errorType = OperationErrorType.fromHttpStatus(result.code)
            return when (result.code) {
                HTTP_UNAUTHORIZED -> CacWorkingDiffResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED, errorType)
                HTTP_NOT_FOUND -> CacWorkingDiffResult.NotFound
                HTTP_CONFLICT ->
                    when (message) {
                        ERROR_WORKSPACE_UNAVAILABLE -> CacWorkingDiffResult.WorkspaceUnavailable
                        ERROR_NO_GIT_BASELINE -> CacWorkingDiffResult.NoGitBaseline
                        else -> CacWorkingDiffResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO, errorType)
                    }
                else -> CacWorkingDiffResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO, errorType)
            }
        }
    }
