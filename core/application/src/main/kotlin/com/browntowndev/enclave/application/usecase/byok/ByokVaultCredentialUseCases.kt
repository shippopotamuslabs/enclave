package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.application.port.inference.ByokVaultPort
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.OpenAiApiMode
import com.browntowndev.enclave.domain.model.config.supportsByokCustomBaseUrl
import com.browntowndev.enclave.domain.model.config.supportsByokVaultProxyChat
import com.browntowndev.enclave.domain.model.config.supportsOpenAiApiMode
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * The server enroll succeeded but persisting the local credential row
 * failed (ENC-1168): signals a post-enroll persistence failure so the
 * caller reports a save failure, not an enroll failure.
 */
class VaultEnrollPersistenceException(
    val persistenceCause: Throwable,
) : Exception("Vault enrollment succeeded but persisting the local credential failed.", persistenceCause)

/**
 * The vault row was repointed, but removing the legacy device key
 * from the key store failed (ENC-1172): signals a post-enroll
 * legacy-clearing failure so the caller reports it distinctly.
 */
class VaultLegacyKeyClearException(
    val clearCause: Throwable,
) : Exception("Vault enrollment succeeded but removing the legacy device key failed.", clearCause)

/**
 * Enrolls a provider key into the server BYOK vault (ENC-1159) and
 * persists a metadata-only local credential row: the row carries the
 * `vaulted:<id>` alias marker and a null encrypted key (blank-key save
 * path), so no key material is ever stored on device for vaulted
 * credentials. Returns the vault metadata.
 */
interface EnrollByokVaultCredentialUseCase {
    // ENC-1432 (LongParameterList): public use-case contract: callers pass provider, label, and credential by name
    @Suppress("LongParameterList")
    suspend operator fun invoke(
        provider: ApiProvider,
        label: String,
        apiKey: String,
        existingCredentialsId: ApiCredentialsId? = null,
        baseUrl: String? = null,
        previousCredentialAlias: String? = null,
        openaiApiMode: OpenAiApiMode? = null,
    ): ByokVaultCredential
}

class EnrollByokVaultCredentialUseCaseImpl
    @Inject
    constructor(
        private val byokVaultPort: ByokVaultPort,
        private val apiModelRepository: ApiModelPort,
        private val apiKeyProvider: ApiKeyProviderPort,
    ) : EnrollByokVaultCredentialUseCase {
        override suspend fun invoke(
            provider: ApiProvider,
            label: String,
            apiKey: String,
            existingCredentialsId: ApiCredentialsId?,
            baseUrl: String?,
            previousCredentialAlias: String?,
            openaiApiMode: OpenAiApiMode?,
        ): ByokVaultCredential {
            // Vaulted chat runs through the BYOK proxy, which can only
            // drive OpenAI-compatible providers today. Reject before any
            // server enroll so no orphan vault row is created.
            if (!provider.supportsByokVaultProxyChat) {
                throw InferenceModelNotConfiguredException(
                    "${provider.displayName} credentials cannot be stored in the BYOK vault: " +
                        "vault proxy chat is not supported for this provider.",
                )
            }
            // Presence checks only: the device key is never read into
            // enroll. A blank-key save onto a row that already resolves
            // to a device key would resurrect that device key under the
            // new vault alias, so it stays rejected (ENC-1172). A typed
            // key over a legacy row migrates instead: enroll the new
            // key, repoint the row, then remove the legacy device key.
            // Vault rotation onto an existing vaulted row (no local key
            // anywhere) stays allowed.
            val existingRowContext =
                existingRowContext(existingCredentialsId, apiKey, previousCredentialAlias)
            val legacyAlias = existingRowContext.legacyAlias
            val supersedesCredentialId = existingRowContext.supersedesCredentialId
            val effectiveBaseUrl =
                baseUrl
                    ?.trim()
                    ?.takeIf { provider.supportsByokCustomBaseUrl && it.isNotBlank() }
            val effectiveMode = openaiApiMode?.takeIf { provider.supportsOpenAiApiMode }
            val metadata =
                byokVaultPort.enroll(
                    provider = provider,
                    label = label,
                    apiKey = apiKey,
                    supersedesCredentialId = supersedesCredentialId,
                    baseUrl = effectiveBaseUrl,
                    openaiApiMode = effectiveMode,
                )
            // Blank-key save: only the enroll call above ever sees the key.
            // With an existing id this updates that row in place (presets
            // stay linked). A vaulted alias row never carries a device
            // key (the repository enforces this), so a legacy row's
            // encrypted blob does not survive the repoint (ENC-1172).
            val vaultedAlias = ByokVaultCredentialMarker.aliasFor(metadata.id)
            try {
                apiModelRepository.saveCredentials(
                    credentials =
                        ApiCredentials(
                            id = existingCredentialsId ?: ApiCredentialsId(""),
                            displayName = metadata.label.ifBlank { provider.displayName },
                            provider = provider,
                            baseUrl =
                                if (provider.supportsByokCustomBaseUrl) {
                                    metadata.baseUrl ?: effectiveBaseUrl
                                } else {
                                    provider.defaultBaseUrl()
                                },
                            credentialAlias = vaultedAlias,
                            encryptedApiKey = null,
                            openaiApiMode =
                                if (provider.supportsOpenAiApiMode) {
                                    metadata.openaiApiMode ?: effectiveMode
                                } else {
                                    null
                                },
                        ),
                    apiKey = "",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw VaultEnrollPersistenceException(e)
            }
            clearLegacyAlias(legacyAlias ?: retryLegacyAlias(previousCredentialAlias, vaultedAlias))
            return metadata
        }

        private data class ExistingRowContext(
            val legacyAlias: String?,
            val supersedesCredentialId: String?,
        )

        /**
         * The existing row's alias when it carries a device key
         * (presence checks only), else null, paired with the vault
         * credential id to supersede on rotation: the row's vault id,
         * else the vault id from [previousCredentialAlias], unless
         * another local row still references that credential (server
         * dedupe can make two rows share one vault credential, so
         * superseding from one row must not delete the shared copy).
         * Throws for a blank-key save over a device-key row so the
         * device key cannot resurrect under the new vault alias.
         */
        private suspend fun existingRowContext(
            existingCredentialsId: ApiCredentialsId?,
            apiKey: String,
            previousCredentialAlias: String?,
        ): ExistingRowContext {
            fun previousVaultId(): String? =
                previousCredentialAlias?.let {
                    ByokVaultCredentialMarker.vaultCredentialIdFromAlias(it)
                }
            if (existingCredentialsId == null) {
                return ExistingRowContext(
                    legacyAlias = null,
                    supersedesCredentialId =
                        soleReferrerSupersedes(previousVaultId(), existingCredentialsId),
                )
            }
            val existing =
                apiModelRepository.getCredentialsById(existingCredentialsId)
                    ?: return ExistingRowContext(
                        legacyAlias = null,
                        supersedesCredentialId =
                            soleReferrerSupersedes(previousVaultId(), existingCredentialsId),
                    )
            val vaultId =
                ByokVaultCredentialMarker.vaultCredentialIdFromAlias(existing.credentialAlias)
            val candidate = vaultId ?: previousVaultId()
            val hasDeviceKey =
                existing.encryptedApiKey != null ||
                    apiKeyProvider.hasApiKey(existing.credentialAlias)
            if (!hasDeviceKey) {
                return ExistingRowContext(
                    legacyAlias = null,
                    supersedesCredentialId = soleReferrerSupersedes(candidate, existingCredentialsId),
                )
            }
            if (apiKey.isBlank()) {
                throw InferenceModelNotConfiguredException(
                    "Existing credential already holds a device API key; " +
                        "vault enrollment cannot reuse it. Delete it or enroll as a new credential.",
                )
            }
            return ExistingRowContext(
                legacyAlias = existing.credentialAlias,
                supersedesCredentialId = soleReferrerSupersedes(candidate, existingCredentialsId),
            )
        }

        private suspend fun soleReferrerSupersedes(
            candidate: String?,
            existingCredentialsId: ApiCredentialsId?,
        ): String? {
            if (candidate == null) return null
            val shared =
                apiModelRepository.getAllCredentials().any { row ->
                    (existingCredentialsId == null || row.id != existingCredentialsId) &&
                        ByokVaultCredentialMarker.vaultCredentialIdFromAlias(row.credentialAlias) ==
                        candidate
                }
            return if (shared) null else candidate
        }

        /**
         * Legacy migration only: the device key must not survive under
         * its old alias. This enroll path is the single delete owner
         * (the repository never deletes the old alias). Deleting even
         * when the old alias equals the new vaulted alias is safe:
         * vault resolution never needs the manager entry, and a stale
         * device-key entry there is exactly what [ApiKeyProviderPort.getApiKey]
         * would wrongly return for a blob-less vaulted alias.
         */
        /**
         * Retry after a legacy-clear failure (ENC-1172): the first
         * attempt already repointed the row, so [existingRowContext]
         * derives null and the old key would orphan. The caller-known
         * previous alias (the draft alias captured before enroll)
         * still names it. The equal case is excluded: deleting the
         * resulting vaulted alias would enqueue a spurious pending
         * delete for it (ApiKeyManager.delete always marks pending
         * delete), and no legacy key lives under the new alias.
         */
        private fun retryLegacyAlias(
            previousCredentialAlias: String?,
            vaultedAlias: String,
        ): String? =
            previousCredentialAlias
                ?.takeIf { it.isNotBlank() && it != vaultedAlias }

        private fun clearLegacyAlias(legacyAlias: String?) {
            if (legacyAlias == null) return
            try {
                apiKeyProvider.deleteApiKey(legacyAlias)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw VaultLegacyKeyClearException(e)
            }
        }
    }

/**
 * Enrolls a key under a raw server vault provider id (search/media
 * rows, ENC-1165) and returns the vault credential id. The plaintext
 * key goes only to the enroll call; callers persist the
 * `vaulted:<id>` marker in their own settings storage (search alias
 * slot, media credential alias) — no device key is ever written.
 */
interface EnrollVaultCredentialByServerIdUseCase {
    suspend operator fun invoke(
        serverProviderId: String,
        label: String,
        apiKey: String,
        supersedesCredentialId: String? = null,
    ): String
}

class EnrollVaultCredentialByServerIdUseCaseImpl
    @Inject
    constructor(
        private val byokVaultPort: ByokVaultPort,
    ) : EnrollVaultCredentialByServerIdUseCase {
        override suspend fun invoke(
            serverProviderId: String,
            label: String,
            apiKey: String,
            supersedesCredentialId: String?,
        ): String {
            require(serverProviderId.isNotBlank()) { "Vault provider id is required." }
            require(apiKey.isNotBlank()) { "API key is required to store a credential in the vault." }
            val vaultCredentialId =
                byokVaultPort.enrollWithServerProviderId(
                    serverProviderId = serverProviderId,
                    label = label,
                    apiKey = apiKey,
                    supersedesCredentialId = supersedesCredentialId,
                )
            require(vaultCredentialId.isNotBlank()) { "Vault enrollment returned no credential id." }
            return vaultCredentialId
        }
    }

/**
 * Deletes a vaulted credential server-side only (ENC-1165 review F12):
 * local row/marker cleanup is owned by each caller's own flow (chat
 * asset deletion, media asset deletion, search-key clear), never here.
 * Idempotent: a server 404 `credential_not_found` counts as success
 * (the port also maps it); any other server error surfaces.
 */
interface DeleteByokVaultCredentialUseCase {
    suspend operator fun invoke(vaultCredentialId: String)
}

class DeleteByokVaultCredentialUseCaseImpl
    @Inject
    constructor(
        private val byokVaultPort: ByokVaultPort,
    ) : DeleteByokVaultCredentialUseCase {
        override suspend fun invoke(vaultCredentialId: String) {
            try {
                byokVaultPort.delete(vaultCredentialId)
            } catch (e: ProvidedInferenceException.Upstream) {
                // Idempotent delete: already gone server-side is success.
                // The port maps this too; this catch keeps the use case
                // correct for any port implementation that surfaces it.
                if (e.status != HTTP_NOT_FOUND || e.code != CREDENTIAL_NOT_FOUND_CODE) throw e
            }
        }

        private companion object {
            const val HTTP_NOT_FOUND = 404
            const val CREDENTIAL_NOT_FOUND_CODE = "credential_not_found"
        }
    }
