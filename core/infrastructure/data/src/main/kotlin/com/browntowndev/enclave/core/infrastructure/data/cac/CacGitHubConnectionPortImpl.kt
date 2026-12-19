package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.cac.GitHubConnectionPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import com.browntowndev.enclave.domain.model.cac.toConnectionDiagnostic
import com.browntowndev.enclave.domain.qualifier.CacHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import javax.inject.Inject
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
        return if (connected && login != null) {
            GitHubConnectionState.Connected(accountLogin = login, repositories = repositories)
        } else {
            GitHubConnectionState.Disconnected
        }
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
    @Inject
    constructor(
        @param:CacHttpClient private val okHttpClient: OkHttpClient,
        private val endpointResolver: CacEndpointResolver,
    ) : GitHubConnectionPort {
        private var baseUrl: String = CAC_DASHBOARD_BASE_URL

        internal constructor(
            okHttpClient: OkHttpClient,
            endpointResolver: CacEndpointResolver,
            baseUrl: String,
        ) : this(okHttpClient, endpointResolver) {
            this.baseUrl = baseUrl
        }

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

        private companion object {
            const val HTTP_UNAUTHORIZED = 401
            const val HTTP_NOT_FOUND = 404
        }

        private suspend fun execute(
            method: String,
            path: String,
            notFoundAsSuccess: Boolean = false,
        ): GitHubConnectionResult<String> {
            val token =
                try {
                    endpointResolver.dashboardBearerToken()
                } catch (error: CacRemoteException) {
                    return GitHubConnectionResult.Failure(error.toConnectionDiagnostic())
                }
            return withContext(Dispatchers.IO) {
                val builder =
                    Request.Builder().url(baseUrl.trimEnd('/') + path)
                        .header("Authorization", "Bearer $token").header("Accept", "application/json")
                val request =
                    if (method == "POST") {
                        builder.post("".toRequestBody("application/json".toMediaType())).build()
                    } else {
                        builder.get().build()
                    }
                try {
                    okHttpClient.newCall(request).execute().use { http ->
                        when {
                            http.isSuccessful -> GitHubConnectionResult.Success(http.body.string())
                            http.code == HTTP_UNAUTHORIZED ->
                                GitHubConnectionResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED)
                            http.code == HTTP_NOT_FOUND && notFoundAsSuccess ->
                                GitHubConnectionResult.Success("")
                            else -> GitHubConnectionResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
                        }
                    }
                } catch (error: IOException) {
                    GitHubConnectionResult.Failure(cacIoDiagnostic(error))
                }
            }
        }
    }
