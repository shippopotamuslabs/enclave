package com.browntowndev.enclave.core.infrastructure.data.cac
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentBranchList
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.isValidEnvironmentName
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal class CacEnvironmentManagementPortImplDelegate(
    private val endpointResolver: CacEndpointResolver,
    private val mcpClient: CacMcpClient,
    private val dashboardHttp: CacDashboardHttp,
    private val draftDelegate: CacEnvironmentManagementPortImplDraftDelegate,
) {
    suspend fun fetchAndValidateForSetup(draft: CacEnvironmentDraft): DaemonEnvironmentDto? {
        val existing = fetchDaemonEnvironment(draft.name) ?: return null
        val status = CacEnvironmentStatus.fromWire(existing.status)
        if (status in CacEnvironmentManagementPortImpl.LOCKED_FOR_NEW_SETUP_STATUSES) {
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

    suspend fun submitOrCacheLocalDraft(
        draft: CacEnvironmentDraft,
        existing: DaemonEnvironmentDto?,
    ): DaemonApprovalRequestedDto =
        try {
            val sessionId = resolveSetupSessionId(draft, existing)
            val endpoint = endpointResolver.resolveEndpoint()
            submitScriptAndRequestApproval(endpoint, sessionId, draft.setupScript)
        } catch (error: CacRemoteException) {
            draftDelegate.cacheLocalDraft(draft)
            throw error
        }

    suspend fun postCreateEnvironment(
        name: String,
        repoSlug: String?,
    ): DaemonSetupStartedDto {
        val payload =
            buildJsonObject {
                put("environment", name)
                if (repoSlug != null) put("repo", repoSlug)
            }.toString()
        val body = dashboardHttp.postJson("/api/environments", payload).unwrapOrThrow(name)
        return decodeCacPayload<DaemonSetupStartedDto>(body)
    }

    suspend fun resolveSetupSessionId(
        draft: CacEnvironmentDraft,
        existing: DaemonEnvironmentDto?,
    ): String {
        val liveSessionId = existing?.setupSessionId?.takeIf { existing.setupSessionLive && it.isNotBlank() }
        if (liveSessionId != null) return liveSessionId
        val repo = draft.repoSlug.takeIf { existing == null || existing.repo == draft.repoSlug }
        return postCreateEnvironment(draft.name, repo).sessionId
    }

    suspend fun submitScriptAndRequestApproval(
        endpoint: CacEndpoint,
        sessionId: String,
        setupScript: String,
    ): DaemonApprovalRequestedDto {
        mcpClient.callEnvironmentSetupTool(
            endpoint = endpoint,
            toolName = CacEnvironmentManagementPortImpl.TOOL_ENV_SET_SCRIPT,
            arguments =
                buildJsonObject {
                    put("session_id", sessionId)
                    put("script", setupScript)
                },
        )
        val approvalText =
            mcpClient.callEnvironmentSetupTool(
                endpoint = endpoint,
                toolName = CacEnvironmentManagementPortImpl.TOOL_ENV_REQUEST_APPROVAL,
                arguments = buildJsonObject { put("session_id", sessionId) },
            )
        return decodeCacPayload<DaemonApprovalRequestedDto>(approvalText)
    }

    suspend fun postRevisionBoundAction(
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
        call.unwrapOrThrow(trimmed, conflictAsState = true)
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

    suspend fun refetchOrFallback(
        name: String,
        fallback: () -> CacEnvironmentApprovalSummary.Daemon,
    ): CacEnvironmentApprovalSummary.Daemon =
        try {
            fetchDaemonEnvironment(name)?.toDomain() ?: fallback()
        } catch (_: CacRemoteException) {
            fallback()
        }

    suspend fun fetchDaemonEnvironment(name: String): DaemonEnvironmentDto? {
        val encodedName = encodeDashboardPathSegment(name)
        val call = dashboardHttp.get("/api/environments/$encodedName")
        if (call is CacDashboardCall.Http && call.code == HTTP_NOT_FOUND) return null
        return decodeCacPayload<DaemonEnvironmentDto>(call.unwrapOrThrow(name))
    }

    suspend fun fetchEnvironmentBranches(name: String): CacEnvironmentBranchList {
        val encodedName = encodeDashboardPathSegment(name)
        val call = dashboardHttp.get("/api/environments/$encodedName/branches")
        return decodeCacPayload<DaemonEnvironmentBranchListDto>(call.unwrapOrThrow(name)).toDomain()
    }
}
