package com.browntowndev.enclave.core.infrastructure.data.cac

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.browntowndev.enclave.application.port.cac.CacEnvironmentManagementPort
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentBranchList
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.isValidEnvironmentName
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
    ) : CacEnvironmentManagementPort {
        private val dashboardHttp = CacDashboardHttp(okHttpClient, endpointResolver)

        private val draftDelegate = CacEnvironmentManagementPortImplDraftDelegate(dataStore = dataStore, dashboardHttp = dashboardHttp)
        private val delegate =
            CacEnvironmentManagementPortImplDelegate(
                endpointResolver = endpointResolver,
                mcpClient = mcpClient,
                dashboardHttp = dashboardHttp,
                draftDelegate = draftDelegate,
            )

        override suspend fun saveEnvironmentDraft(draft: CacEnvironmentDraft): CacEnvironmentApprovalSummary {
            val normalized = draft.normalized()
            require(isValidEnvironmentName(normalized.name)) { "Invalid environment name" }
            // Phase 1: check daemon state before any caching try-block so locked
            // or repo-mismatched daemon environments never cache a conflicting draft.
            val existing = delegate.fetchAndValidateForSetup(normalized)
            // Phase 2: submit to daemon; only failures before approval-request
            // completion cache the unsubmitted draft locally.
            val approval = delegate.submitOrCacheLocalDraft(normalized, existing)
            // Phase 3: submission succeeded — clear local draft and never re-cache
            // even if the follow-up read fails.
            draftDelegate.clearLocalDraft(normalized.name)
            return delegate.refetchOrFallback(normalized.name) {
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

        override suspend fun createEnvironment(
            name: String,
            repoSlug: String,
        ): CacEnvironmentApprovalSummary {
            val trimmedName = name.trim()
            val trimmedRepo = repoSlug.trim()
            require(isValidEnvironmentName(trimmedName)) { "Invalid environment name" }
            delegate.postCreateEnvironment(trimmedName, trimmedRepo)
            return delegate.refetchOrFallback(trimmedName) {
                CacEnvironmentApprovalSummary.Daemon(
                    name = trimmedName,
                    repoSlug = trimmedRepo,
                    setupScript = "",
                    status = CacEnvironmentStatus.DRAFT,
                    scriptHash = "",
                    revisionToken = "",
                )
            }
        }

        override suspend fun getEnvironmentForApproval(name: String): CacEnvironmentApprovalSummary? {
            val trimmed = name.trim()
            if (!isValidEnvironmentName(trimmed)) return null
            return try {
                delegate.fetchDaemonEnvironment(trimmed)?.toDomain() ?: draftDelegate.readLocalDraft(trimmed)?.toDomain()
            } catch (error: CacRemoteException) {
                draftDelegate.readLocalDraft(trimmed)?.toDomain() ?: throw error
            }
        }

        override suspend fun approveEnvironment(
            name: String,
            expectedRevisionToken: String,
        ): CacEnvironmentApprovalSummary =
            delegate.postRevisionBoundAction(name, expectedRevisionToken, "approve", CacEnvironmentStatus.APPROVED)

        override suspend fun publishEnvironment(
            name: String,
            expectedRevisionToken: String,
        ): CacEnvironmentApprovalSummary =
            delegate.postRevisionBoundAction(name, expectedRevisionToken, "publish", CacEnvironmentStatus.PUBLISHING)

        override suspend fun listEnvironments(): List<CacEnvironmentApprovalSummary> {
            val localDrafts = draftDelegate.readAllLocalDrafts().map { it.toDomain() }
            val daemonEnvs =
                try {
                    draftDelegate
                        .fetchDaemonEnvironmentList()
                        .filter { !it.curated && !it.archived }
                        .map { it.toDomain() }
                } catch (error: CacRemoteException) {
                    if (localDrafts.isNotEmpty()) return localDrafts
                    throw error
                }
            val daemonNames = daemonEnvs.mapTo(hashSetOf()) { it.name }
            return daemonEnvs + localDrafts.filter { it.name !in daemonNames }
        }

        override suspend fun listEnvironmentBranches(name: String): CacEnvironmentBranchList {
            val trimmed = name.trim()
            require(isValidEnvironmentName(trimmed)) { "Invalid environment name" }
            return delegate.fetchEnvironmentBranches(trimmed)
        }

        internal companion object {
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
