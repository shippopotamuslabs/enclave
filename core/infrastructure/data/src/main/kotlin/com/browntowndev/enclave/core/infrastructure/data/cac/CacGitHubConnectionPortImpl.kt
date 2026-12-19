package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.cac.GitHubConnectionPort
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import com.browntowndev.enclave.domain.qualifier.CacHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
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

/** Tolerant summary parse: missing/null fields degrade; malformed JSON throws. */
internal fun parseGitHubInstallationSummary(body: String): GitHubInstallationSummaryDto {
    val root = Json.parseToJsonElement(body) as? JsonObject ?: throw SerializationException("not an object")
    val repositories =
        (root["repositories"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
    return GitHubInstallationSummaryDto(
        accountLogin = root["accountLogin"]?.jsonPrimitive?.contentOrNull,
        repositories = repositories,
        connected = root["connected"]?.jsonPrimitive?.booleanOrNull ?: false,
    )
}

/**
 * [GitHubConnectionPort] over the CAC dashboard account routes (ENC-1024),
 * mirroring [CacEndpointResolver]'s gateway credential: Firebase ID token
 * as Bearer (dashboard accepts a JWT-shaped Bearer as tenant principal);
 * signed-out is NOT_CONFIGURED. No OkHttp/JSON exception crosses the port.
 */
@Singleton
class CacGitHubConnectionPortImpl
    @Inject
    constructor(
        @param:CacHttpClient private val okHttpClient: OkHttpClient,
        private val idTokenProvider: FirebaseIdTokenProvider,
    ) : GitHubConnectionPort {
        private var baseUrl: String = CAC_DASHBOARD_BASE_URL

        internal constructor(
            okHttpClient: OkHttpClient,
            idTokenProvider: FirebaseIdTokenProvider,
            baseUrl: String,
        ) : this(okHttpClient, idTokenProvider) {
            this.baseUrl = baseUrl
        }

        override suspend fun getConnectionState(): GitHubConnectionResult<GitHubConnectionState> {
            val body = when (val o = execute("GET", "/api/account/github-installation")) {
                is CallOutcome.Success -> o.body
                is CallOutcome.Failure -> return GitHubConnectionResult.Failure(o.diagnostic)
            }
            return try {
                GitHubConnectionResult.Success(parseGitHubInstallationSummary(body).toDomain())
            } catch (_: SerializationException) {
                GitHubConnectionResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
            }
        }

        override suspend fun getConnectUrl(): GitHubConnectionResult<String> {
            val body = when (val o = execute("POST", "/api/account/github/connect")) {
                is CallOutcome.Success -> o.body
                is CallOutcome.Failure -> return GitHubConnectionResult.Failure(o.diagnostic)
            }
            val url =
                try {
                    (Json.parseToJsonElement(body) as? JsonObject)?.get("url")?.jsonPrimitive?.contentOrNull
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
                is CallOutcome.Success -> GitHubConnectionResult.Success(Unit)
                is CallOutcome.Failure -> GitHubConnectionResult.Failure(o.diagnostic)
            }

        private companion object {
            const val HTTP_UNAUTHORIZED = 401
            const val HTTP_NOT_FOUND = 404
        }

        private sealed interface CallOutcome {
            data class Success(val body: String) : CallOutcome

            data class Failure(val diagnostic: CacConnectionDiagnostic) : CallOutcome
        }

        private suspend fun execute(
            method: String,
            path: String,
            notFoundAsSuccess: Boolean = false,
        ): CallOutcome {
            val token =
                try {
                    idTokenProvider.idToken()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Throwable) {
                    null
                }
            if (token.isNullOrBlank()) return CallOutcome.Failure(CacConnectionDiagnostic.NOT_CONFIGURED)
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
                val response =
                    try {
                        okHttpClient.newCall(request).execute()
                    } catch (_: UnknownHostException) {
                        return@withContext CallOutcome.Failure(CacConnectionDiagnostic.UNREACHABLE)
                    } catch (_: ConnectException) {
                        return@withContext CallOutcome.Failure(CacConnectionDiagnostic.UNREACHABLE)
                    } catch (_: SocketTimeoutException) {
                        return@withContext CallOutcome.Failure(CacConnectionDiagnostic.UNREACHABLE)
                    } catch (_: IOException) {
                        return@withContext CallOutcome.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
                    }
                response.use { http ->
                    when {
                        http.isSuccessful -> CallOutcome.Success(http.body.string())
                        http.code == HTTP_UNAUTHORIZED -> CallOutcome.Failure(CacConnectionDiagnostic.UNAUTHORIZED)
                        http.code == HTTP_NOT_FOUND && notFoundAsSuccess -> CallOutcome.Success("")
                        else -> CallOutcome.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
                    }
                }
            }
        }
    }
