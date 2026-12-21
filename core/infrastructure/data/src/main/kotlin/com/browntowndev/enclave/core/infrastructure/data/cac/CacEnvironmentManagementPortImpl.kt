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
import com.browntowndev.enclave.domain.model.cac.isValidEnvironmentName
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
 *   on the daemon, so they go over [CacMcpClient.callEnvironmentSetupTool].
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
            require(isValidEnvironmentName(normalized.name)) { "Invalid environment name" }
            // Phase 1: check daemon state before any caching try-block so locked
            // or repo-mismatched daemon environments never cache a conflicting draft.
            val existing = fetchAndValidateForSetup(normalized)
            // Phase 2: submit to daemon; only failures before approval-request
            // completion cache the unsubmitted draft locally.
            val approval = submitOrCacheLocalDraft(normalized, existing)
            // Phase 3: submission succeeded — clear local draft and never re-cache
            // even if the follow-up read fails.
            clearLocalDraft(normalized.name)
            return refetchOrFallback(normalized.name) {
                CacEnvironmentApprovalSummary.Daemon(
                    name = approval.environment,
                    repoSlug = normalized.repoSlug,
                    setupScript = normalized.setupScript,
                    status = CacEnvironmentStatus.fromWire(approval.status),
                    scriptHash = approval.scriptSha256,
                    revisionToken = formatDaemonRevisionToken(approval.scriptRevision, approval.scriptSha256),
                    scriptRevision = approval.scriptRevision,
                )
            }
        }

        override suspend fun getEnvironmentForApproval(name: String): CacEnvironmentApprovalSummary? {
            val trimmed = name.trim()
            if (!isValidEnvironmentName(trimmed)) return null
            return try {
                fetchDaemonEnvironment(trimmed)?.toDomain() ?: readLocalDraft(trimmed)?.toDomain()
            } catch (error: CacRemoteException) {
                readLocalDraft(trimmed)?.toDomain() ?: throw error
            }
        }

        override suspend fun approveEnvironment(
            name: String,
            expectedRevisionToken: String,
        ): CacEnvironmentApprovalSummary =
            postRevisionBoundAction(name, expectedRevisionToken, "approve", CacEnvironmentStatus.APPROVED)

        override suspend fun publishEnvironment(
            name: String,
            expectedRevisionToken: String,
        ): CacEnvironmentApprovalSummary =
            postRevisionBoundAction(name, expectedRevisionToken, "publish", CacEnvironmentStatus.PUBLISHING)

        override suspend fun listEnvironments(): List<CacEnvironmentApprovalSummary> {
            val localDrafts = readAllLocalDrafts().map { it.toDomain() }
            val daemonEnvs =
                try {
                    fetchDaemonEnvironmentList()
                        .filter { !it.curated && !it.archived }
                        .map { it.toDomain() }
                } catch (error: CacRemoteException) {
                    if (localDrafts.isNotEmpty()) return localDrafts
                    throw error
                }
            val daemonNames = daemonEnvs.mapTo(hashSetOf()) { it.name }
            return daemonEnvs + localDrafts.filter { it.name !in daemonNames }
        }

        private suspend fun fetchAndValidateForSetup(draft: CacEnvironmentDraft): DaemonEnvironmentDto? {
            val existing = fetchDaemonEnvironment(draft.name) ?: return null
            val status = CacEnvironmentStatus.fromWire(existing.status)
            if (status in LOCKED_FOR_NEW_SETUP_STATUSES) {
                throw CacRemoteException.DaemonError(
                    "Environment '${draft.name}' is ${existing.status}; publish or reject it first",
                )
            }
            if (!existing.repo.isNullOrBlank() && existing.repo != draft.repoSlug) {
                throw CacRemoteException.DaemonError(
                    "Environment '${draft.name}' is bound to ${existing.repo}, not ${draft.repoSlug}",
                )
            }
            return existing
        }

        private suspend fun submitOrCacheLocalDraft(
            draft: CacEnvironmentDraft,
            existing: DaemonEnvironmentDto?,
        ): DaemonApprovalRequestedDto =
            try {
                val sessionId = resolveSetupSessionId(draft, existing)
                val endpoint = endpointResolver.resolveEndpoint()
                submitScriptAndRequestApproval(endpoint, sessionId, draft.setupScript)
            } catch (error: CacRemoteException) {
                cacheLocalDraft(draft)
                throw error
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
            val body = unwrapDashboardCall(dashboardHttp.postJson("/api/environments", payload), draft.name)
            return decodeCacPayload<DaemonSetupStartedDto>(body).sessionId
        }

        private suspend fun submitScriptAndRequestApproval(
            endpoint: CacEndpoint,
            sessionId: String,
            setupScript: String,
        ): DaemonApprovalRequestedDto {
            mcpClient.callEnvironmentSetupTool(
                endpoint = endpoint,
                toolName = TOOL_ENV_SET_SCRIPT,
                arguments =
                    buildJsonObject {
                        put("session_id", sessionId)
                        put("script", setupScript)
                    },
            )
            val approvalText =
                mcpClient.callEnvironmentSetupTool(
                    endpoint = endpoint,
                    toolName = TOOL_ENV_REQUEST_APPROVAL,
                    arguments = buildJsonObject { put("session_id", sessionId) },
                )
            return decodeCacPayload<DaemonApprovalRequestedDto>(approvalText)
        }

        private suspend fun postRevisionBoundAction(
            name: String,
            expectedRevisionToken: String,
            action: String,
            resultingStatus: CacEnvironmentStatus,
        ): CacEnvironmentApprovalSummary {
            val trimmed = name.trim()
            require(isValidEnvironmentName(trimmed)) { "Invalid environment name" }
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
            unwrapDashboardCall(call, trimmed, conflictAsState = true)
            return refetchOrFallback(trimmed) {
                CacEnvironmentApprovalSummary.Daemon(
                    name = trimmed,
                    repoSlug = "",
                    setupScript = "",
                    status = resultingStatus,
                    scriptHash = sha256,
                    revisionToken = formatDaemonRevisionToken(revision, sha256),
                    scriptRevision = revision,
                )
            }
        }

        private suspend fun refetchOrFallback(
            name: String,
            fallback: () -> CacEnvironmentApprovalSummary.Daemon,
        ): CacEnvironmentApprovalSummary.Daemon =
            try {
                fetchDaemonEnvironment(name)?.toDomain() ?: fallback()
            } catch (_: CacRemoteException) {
                fallback()
            }

        private suspend fun fetchDaemonEnvironment(name: String): DaemonEnvironmentDto? {
            val encodedName = encodeDashboardPathSegment(name)
            val call = dashboardHttp.get("/api/environments/$encodedName")
            if (call is CacDashboardCall.Http && call.code == HTTP_NOT_FOUND) return null
            return decodeCacPayload<DaemonEnvironmentDto>(unwrapDashboardCall(call, name))
        }

        private suspend fun fetchDaemonEnvironmentList(): List<DaemonEnvironmentDto> {
            val body = unwrapDashboardCall(dashboardHttp.get("/api/environments"), "environments")
            return decodeCacPayload<List<DaemonEnvironmentDto>>(body)
        }

        private fun unwrapDashboardCall(
            result: CacDashboardCall,
            name: String,
            conflictAsState: Boolean = false,
        ): String =
            when (result) {
                is CacDashboardCall.Body -> result.body
                is CacDashboardCall.Http -> throw mapDashboardHttpError(name, result, conflictAsState)
                is CacDashboardCall.Failed -> throw result.diagnostic.toRemoteException()
            }

        private fun mapDashboardHttpError(
            name: String,
            result: CacDashboardCall.Http,
            conflictAsState: Boolean,
        ): Throwable {
            val message = parseErrorMessage(result.body)
            return when {
                conflictAsState && result.code == HTTP_CONFLICT ->
                    IllegalStateException(message ?: "Revision conflict for '$name'")
                conflictAsState && result.code == HTTP_NOT_FOUND ->
                    IllegalStateException(message ?: "Environment '$name' not found")
                result.code == HTTP_UNAUTHORIZED -> CacRemoteException.Unauthorized
                else -> CacRemoteException.DaemonError(message ?: "HTTP ${result.code}")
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
