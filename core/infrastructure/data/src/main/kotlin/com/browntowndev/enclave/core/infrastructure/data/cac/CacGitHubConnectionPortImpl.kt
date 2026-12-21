package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.cac.GitHubConnectionPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import javax.inject.Singleton
/** Dashboard host serving the `/api/account/github*` routes (ENC-1024). */
internal const val CAC_DASHBOARD_BASE_URL = "https://cac.enclave-app.com"
/** Wire DTO for the summary route; id/account/registered fields are never read. */
internal data class GitHubInstallationSummaryDto(
    val accountLogin: String?,
    val repositories: List<String>,
    val connected: Boolean,
) {
    fun toDomain(): GitHubConnectionState {
        val login = accountLogin?.takeIf { it.isNotBlank() }
        return if (connected && login != null) GitHubConnectionState.Connected(login, repositories) else GitHubConnectionState.Disconnected
    }
}
/** Tolerant summary parse: non-object/non-primitive fields degrade to missing; malformed JSON throws. */
internal fun parseGitHubInstallationSummary(body: String): GitHubInstallationSummaryDto {
    val root = Json.parseToJsonElement(body) as? JsonObject ?: throw SerializationException("not an object")
    val repositories =
        (root["repositories"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
    return GitHubInstallationSummaryDto(
        accountLogin = (root["accountLogin"] as? JsonPrimitive)?.contentOrNull,
        repositories = repositories,
        connected = (root["connected"] as? JsonPrimitive)?.booleanOrNull ?: false,
    )
}
/** [GitHubConnectionPort] over the CAC dashboard routes (ENC-1024); credential via [CacEndpointResolver]. */
@Singleton
class CacGitHubConnectionPortImpl
    internal constructor(
        okHttpClient: OkHttpClient,
        endpointResolver: CacEndpointResolver,
        baseUrl: String = CAC_DASHBOARD_BASE_URL,
    ) : GitHubConnectionPort {
        private val dashboardHttp = CacDashboardHttp(okHttpClient, endpointResolver, baseUrl)

        override suspend fun getConnectionState(): GitHubConnectionResult<GitHubConnectionState> {
            val body = when (val o = execute("GET", "/api/account/github-installation")) {
                is GitHubConnectionResult.Success -> o.value
                is GitHubConnectionResult.Failure -> return o
            }
            return try {
                GitHubConnectionResult.Success(parseGitHubInstallationSummary(body).toDomain())
            } catch (_: SerializationException) {
                GitHubConnectionResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
            }
        }

        override suspend fun getConnectUrl(): GitHubConnectionResult<String> {
            val body = when (val o = execute("POST", "/api/account/github/connect")) {
                is GitHubConnectionResult.Success -> o.value
                is GitHubConnectionResult.Failure -> return o
            }
            val url =
                try {
                    ((Json.parseToJsonElement(body) as? JsonObject)?.get("url") as? JsonPrimitive)?.contentOrNull
                } catch (_: SerializationException) {
                    null
                }
            return if (url.isNullOrBlank()) {
                GitHubConnectionResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
            } else {
                GitHubConnectionResult.Success(url)
            }
        }

        override suspend fun disconnect(): GitHubConnectionResult<Unit> =
            when (val o = execute("POST", "/api/account/github-installation/unregister", notFoundAsSuccess = true)) {
                is GitHubConnectionResult.Success -> GitHubConnectionResult.Success(Unit)
                is GitHubConnectionResult.Failure -> o
            }

        private suspend fun execute(
            method: String,
            path: String,
            notFoundAsSuccess: Boolean = false,
        ): GitHubConnectionResult<String> {
            val result = if (method == "POST") dashboardHttp.post(path) else dashboardHttp.get(path)
            return when (result) {
                is CacDashboardCall.Body -> GitHubConnectionResult.Success(result.body)
                is CacDashboardCall.Http -> {
                    val errorType = OperationErrorType.fromHttpStatus(result.code)
                    when {
                        result.code == HTTP_UNAUTHORIZED ->
                            GitHubConnectionResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED, errorType)
                        result.code == HTTP_NOT_FOUND && notFoundAsSuccess -> GitHubConnectionResult.Success("")
                        else -> GitHubConnectionResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO, errorType)
                    }
                }
                is CacDashboardCall.Failed -> GitHubConnectionResult.Failure(result.diagnostic)
            }
        }
    }
