package com.browntowndev.enclave.core.infrastructure.data.cac

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.application.port.cac.CacEnvironmentManagementPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import javax.inject.Singleton

/**
 * Daemon-backed [CacEnvironmentManagementPort] (ENC-814, ENC-1132).
 *
 * Transport split matches the live CAC ENC-805 contract:
 * - `GET /api/environments`, `GET /api/environments/:name`,
 *   `POST /api/environments`, `POST /api/environments/:name/approve`, and
 *   `POST /api/environments/:name/publish` go over [CacDashboardHttp] with the
 *   user's Firebase ID token.
 * - `env.set_script` and `env.request_approval` have no authenticated HTTP route
 *   on the daemon, so they go over [CacMcpClient] (which resolves to the
 *   authenticated ENC-1030 gateway in production).
 *
 * Local DataStore holds unsubmitted drafts only (never fake hashes, revision
 * tokens, or approvals). Once submitted to the daemon, daemon state is the
 * sole source of truth and wins on matching names.
 */
@Singleton
class CacEnvironmentManagementPortImpl
    internal constructor(
        okHttpClient: OkHttpClient,
        private val endpointResolver: CacEndpointResolver,
        private val mcpClient: CacMcpClient,
        private val dataStore: DataStore<Preferences>,
        baseUrl: String = CAC_DASHBOARD_BASE_URL,
    ) : CacEnvironmentManagementPort {
        private val dashboardHttp = CacDashboardHttp(okHttpClient, endpointResolver, baseUrl)

        override suspend fun saveEnvironmentDraft(draft: CacEnvironmentDraft): CacEnvironmentApprovalSummary {
            val normalized = draft.normalized()
            var mayCacheLocalDraft = true
            try {
                val existing = fetchDaemonEnvironment(normalized.name)
                if (existing != null) {
                    val status = CacEnvironmentStatus.fromWire(existing.status)
                    if (status in LOCKED_FOR_NEW_SETUP_STATUSES) {
                        mayCacheLocalDraft = false
                        throw CacRemoteException.DaemonError(
                            "Environment '${normalized.name}' is ${existing.status}; publish or reject it first",
                        )
                    }
                    if (!existing.repo.isNullOrBlank() && existing.repo != normalized.repoSlug) {
                        mayCacheLocalDraft = false
                        throw CacRemoteException.DaemonError(
                            "Environment '${normalized.name}' is bound to ${existing.repo}, not ${normalized.repoSlug}",
                        )
                    }
                }
                val sessionId = resolveSetupSessionId(normalized, existing)
                val endpoint = endpointResolver.resolveEndpoint()
                submitScriptAndRequestApproval(endpoint, sessionId, normalized.setupScript)
                clearLocalDraft(normalized.name)
                return fetchDaemonEnvironment(normalized.name)?.toDomain()
                    ?: throw CacRemoteException.DaemonError(
                        "Environment '${normalized.name}' was not found after requesting approval",
                    )
            } catch (error: CacRemoteException) {
                if (mayCacheLocalDraft) {
                    cacheLocalDraft(normalized)
                }
                throw error
            }
        }

        override suspend fun getEnvironmentForApproval(name: String): CacEnvironmentApprovalSummary? {
            val trimmed = name.trim()
            fetchDaemonEnvironment(trimmed)?.let { return it.toDomain() }
            return readLocalDraft(trimmed)?.toDomain()
        }

        override suspend fun approveEnvironment(
            name: String,
            expectedRevisionToken: String,
        ): CacEnvironmentApprovalSummary =
            postRevisionBoundAction(
                name = name,
                expectedRevisionToken = expectedRevisionToken,
                action = "approve",
            )

        override suspend fun publishEnvironment(
            name: String,
            expectedRevisionToken: String,
        ): CacEnvironmentApprovalSummary =
            postRevisionBoundAction(
                name = name,
                expectedRevisionToken = expectedRevisionToken,
                action = "publish",
            )

        override suspend fun listEnvironments(): List<CacEnvironmentApprovalSummary> {
            val daemonEnvs =
                fetchDaemonEnvironmentList()
                    .filter { !it.curated && !it.archived }
                    .map { it.toDomain() }
            val daemonNames = daemonEnvs.mapTo(hashSetOf()) { it.name }
            val localDrafts = readAllLocalDrafts().filter { it.name !in daemonNames }.map { it.toDomain() }
            return daemonEnvs + localDrafts
        }

        private suspend fun resolveSetupSessionId(
            draft: CacEnvironmentDraft,
            existing: DaemonEnvironmentDto?,
        ): String {
            val liveSessionId = existing?.setupSessionId?.takeIf { existing.setupSessionLive && it.isNotBlank() }
            if (liveSessionId != null) return liveSessionId
            val payload =
                buildJsonObject {
                    put("environment", draft.name)
                    if (existing == null || existing.repo == draft.repoSlug) {
                        put("repo", draft.repoSlug)
                    }
                }.toString()
            return when (val result = dashboardHttp.postJson("/api/environments", payload)) {
                is CacDashboardCall.Body -> decodeCacPayload<DaemonSetupStartedDto>(result.body).sessionId
                is CacDashboardCall.Http -> throw mapHttpError(result)
                is CacDashboardCall.Failed -> throw result.diagnostic.toRemoteException()
            }
        }

        private suspend fun submitScriptAndRequestApproval(
            endpoint: CacEndpoint,
            sessionId: String,
            setupScript: String,
        ) {
            mcpClient.callTool(
                endpoint = endpoint,
                toolName = TOOL_ENV_SET_SCRIPT,
                arguments =
                    buildJsonObject {
                        put("session_id", sessionId)
                        put("script", setupScript)
                    },
            )
            val approvalText =
                mcpClient.callTool(
                    endpoint = endpoint,
                    toolName = TOOL_ENV_REQUEST_APPROVAL,
                    arguments = buildJsonObject { put("session_id", sessionId) },
                )
            decodeCacPayload<DaemonApprovalRequestedDto>(approvalText)
        }

        private suspend fun postRevisionBoundAction(
            name: String,
            expectedRevisionToken: String,
            action: String,
        ): CacEnvironmentApprovalSummary {
            val trimmed = name.trim()
            val (revision, sha256) =
                parseDaemonRevisionToken(expectedRevisionToken)
                    ?: throw IllegalStateException("Revision token mismatch for '$trimmed'")
            val payload =
                buildJsonObject {
                    put("script_revision", revision)
                    put("script_sha256", sha256)
                }.toString()
            val encodedName = encodeDashboardPathSegment(trimmed)
            val call = dashboardHttp.postJson("/api/environments/$encodedName/$action", payload)
            requireDashboardSuccess(trimmed, call)
            return fetchDaemonEnvironment(trimmed)?.toDomain()
                ?: throw CacRemoteException.DaemonError("Environment '$trimmed' missing after $action")
        }

        private fun requireDashboardSuccess(
            name: String,
            result: CacDashboardCall,
        ) {
            val error =
                when (result) {
                    is CacDashboardCall.Body -> null
                    is CacDashboardCall.Http -> mapRevisionBoundHttpError(name, result)
                    is CacDashboardCall.Failed -> result.diagnostic.toRemoteException()
                }
            if (error != null) throw error
        }

        private fun mapRevisionBoundHttpError(
            name: String,
            result: CacDashboardCall.Http,
        ): Throwable {
            val message = parseErrorMessage(result.body)
            return when (result.code) {
                HTTP_CONFLICT -> IllegalStateException(message ?: "Revision conflict for '$name'")
                HTTP_NOT_FOUND -> IllegalStateException(message ?: "Environment '$name' not found")
                HTTP_UNAUTHORIZED -> CacRemoteException.Unauthorized
                else -> CacRemoteException.DaemonError(message ?: "HTTP ${result.code}")
            }
        }

        private suspend fun fetchDaemonEnvironment(name: String): DaemonEnvironmentDto? {
            val encodedName = encodeDashboardPathSegment(name)
            return when (val result = dashboardHttp.get("/api/environments/$encodedName")) {
                is CacDashboardCall.Body -> decodeCacPayload<DaemonEnvironmentDto>(result.body)
                is CacDashboardCall.Http -> {
                    if (result.code == HTTP_NOT_FOUND) null else throw mapHttpError(result)
                }
                is CacDashboardCall.Failed -> throw result.diagnostic.toRemoteException()
            }
        }

        private suspend fun fetchDaemonEnvironmentList(): List<DaemonEnvironmentDto> =
            when (val result = dashboardHttp.get("/api/environments")) {
                is CacDashboardCall.Body -> decodeCacPayload<List<DaemonEnvironmentDto>>(result.body)
                is CacDashboardCall.Http -> throw mapHttpError(result)
                is CacDashboardCall.Failed -> throw result.diagnostic.toRemoteException()
            }

        private fun mapHttpError(result: CacDashboardCall.Http): CacRemoteException {
            val message = parseErrorMessage(result.body)
            return if (result.code == HTTP_UNAUTHORIZED) {
                CacRemoteException.Unauthorized
            } else {
                CacRemoteException.DaemonError(message ?: "HTTP ${result.code}")
            }
        }

        private suspend fun cacheLocalDraft(draft: CacEnvironmentDraft) {
            dataStore.edit { preferences ->
                preferences[keyFor(draft.name)] = cacMcpJson.encodeToString(LocalEnvironmentDraftDto.from(draft))
            }
        }

        private suspend fun clearLocalDraft(name: String) {
            dataStore.edit { preferences -> preferences.remove(keyFor(name)) }
        }

        private suspend fun readLocalDraft(name: String): LocalEnvironmentDraftDto? {
            val raw = dataStore.data.first()[keyFor(name)] ?: return null
            return decodeLocalDraft(raw)
        }

        private suspend fun readAllLocalDrafts(): List<LocalEnvironmentDraftDto> {
            val entries = dataStore.data.first().asMap()
            return entries.entries
                .filter { (key, value) -> key.name.startsWith(KEY_PREFIX) && value is String }
                .mapNotNull { (_, value) -> decodeLocalDraft(value as String) }
        }

        private fun decodeLocalDraft(raw: String): LocalEnvironmentDraftDto? =
            try {
                cacMcpJson.decodeFromString<LocalEnvironmentDraftDto>(raw)
            } catch (_: SerializationException) {
                null
            }

        private fun keyFor(environmentName: String) = stringPreferencesKey(KEY_PREFIX + environmentName)

        private companion object {
            const val KEY_PREFIX = "cac_environment_draft_"
            const val TOOL_ENV_SET_SCRIPT = "env.set_script"
            const val TOOL_ENV_REQUEST_APPROVAL = "env.request_approval"
            val LOCKED_FOR_NEW_SETUP_STATUSES =
                setOf(
                    CacEnvironmentStatus.PENDING_APPROVAL,
                    CacEnvironmentStatus.APPROVED,
                    CacEnvironmentStatus.PUBLISHING,
                )
        }
    }

private fun CacConnectionDiagnostic.toRemoteException(): CacRemoteException =
    when (this) {
        CacConnectionDiagnostic.NOT_CONFIGURED -> CacRemoteException.NotConfigured
        CacConnectionDiagnostic.INVALID_URL -> CacRemoteException.InvalidUrl
        CacConnectionDiagnostic.UNAUTHORIZED -> CacRemoteException.Unauthorized
        CacConnectionDiagnostic.UNREACHABLE -> CacRemoteException.Unreachable()
        CacConnectionDiagnostic.NOT_MCP_ENDPOINT -> CacRemoteException.NotMcpEndpoint
        else -> CacRemoteException.TransportIo()
    }
