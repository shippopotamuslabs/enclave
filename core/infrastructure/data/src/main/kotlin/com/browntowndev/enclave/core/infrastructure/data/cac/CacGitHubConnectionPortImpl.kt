package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.cac.GitHubConnectionPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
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

/**
 * Tolerant summary parse: non-object/non-primitive fields degrade to missing; malformed JSON throws.
 *
 * Repository wire shapes (ENC-1038): the dashboard returns either plain strings
 * (`["owner/repo", ...]`, the shipped shape) or GitHub-API-shaped objects
 * (`[{"fullName": "owner/repo"}, {"full_name": ...}, {"name": ...}]`). Both
 * forms — and mixes of them — parse to repository names. Entries that are
 * neither (numbers, booleans, null, nested arrays, objects without a
 * recognized name field, blank strings) are dropped, and duplicate names
 * are kept once in first-occurrence order. Object entries take the first
 * present non-blank string field in `fullName`, `full_name`, `name` order.
 */
internal fun parseGitHubInstallationSummary(body: String): GitHubInstallationSummaryDto {
    val root = Json.parseToJsonElement(body) as? JsonObject ?: throw SerializationException("not an object")
    val repositories =
        (root["repositories"] as? JsonArray)?.mapNotNull { repositoryName(it) }?.distinct() ?: emptyList()
    return GitHubInstallationSummaryDto(
        accountLogin = root["accountLogin"].stringContentOrNull(),
        repositories = repositories,
        connected = (root["connected"] as? JsonPrimitive)?.booleanOrNull ?: false,
    )
}

/** One `repositories` entry: a plain string, or an object carrying its name in a recognized field. */
private fun repositoryName(entry: JsonElement): String? =
    when (entry) {
        is JsonPrimitive -> entry.stringContentOrNull()
        is JsonObject ->
            REPOSITORY_NAME_FIELDS.firstNotNullOfOrNull { field -> entry[field].stringContentOrNull() }
        else -> null
    }

/** Non-blank string-primitive content only; numbers, booleans, null and blanks never count. */
private fun JsonElement?.stringContentOrNull(): String? {
    val primitive = this as? JsonPrimitive ?: return null
    return if (primitive.isString && primitive.content.isNotBlank()) primitive.content else null
}

private val REPOSITORY_NAME_FIELDS = listOf("fullName", "full_name", "name")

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
            val body =
                when (val o = execute("GET", "/api/account/github-installation")) {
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
            val body =
                when (val o = execute("POST", "/api/account/github/connect")) {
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
                    when {
                        result.code == HTTP_UNAUTHORIZED ->
                            GitHubConnectionResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED, result.errorType)
                        result.code == HTTP_NOT_FOUND && notFoundAsSuccess -> GitHubConnectionResult.Success("")
                        else -> GitHubConnectionResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO, result.errorType)
                    }
                }
                is CacDashboardCall.Failed -> GitHubConnectionResult.Failure(result.diagnostic)
            }
        }
    }
