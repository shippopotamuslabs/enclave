package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import javax.inject.Inject

/** Outcome of the one shared BYOK credential save (ENC-1345). */
sealed interface SaveByokCredentialOutcome {
    /** The typed key enrolled in the vault; [localCredentialsId] is the marker row. */
    data class Enrolled(
        val metadata: ByokVaultCredential,
        val localCredentialsId: ApiCredentialsId,
    ) : SaveByokCredentialOutcome

    /** Blank key: saved through the local device-key path as before. */
    data class SavedLocally(
        val localCredentialsId: ApiCredentialsId,
    ) : SaveByokCredentialOutcome

    data class Updated(
        val metadata: ByokVaultCredential,
        val localCredentialsId: ApiCredentialsId,
    ) : SaveByokCredentialOutcome

    /** Typed key that cannot enroll; nothing was saved. */
    data class Blocked(
        val reason: BlockedSaveReason,
    ) : SaveByokCredentialOutcome
}

/**
 * The single BYOK credential save (ENC-1345): a blank key saves
 * locally through [SaveApiCredentialsUseCase]; a typed key goes
 * through the vault save gate ([vaultBlockedReasonCode]) and, when
 * in scope, enrolls via [EnrollByokVaultCredentialUseCase] so the
 * plaintext never reaches the local store. Gate-blocked typed keys
 * save nothing. Enrollment failures (including
 * [VaultEnrollPersistenceException] and [VaultLegacyKeyClearException])
 * propagate unchanged.
 */
interface SaveByokCredentialUseCase {
    suspend operator fun invoke(
        credentials: ApiCredentials,
        apiKey: String,
        isSignedIn: Boolean,
    ): SaveByokCredentialOutcome
}

class SaveByokCredentialUseCaseImpl
    @Inject
    constructor(
        private val enrollByokVaultCredentialUseCase: EnrollByokVaultCredentialUseCase,
        private val saveApiCredentialsUseCase: SaveApiCredentialsUseCase,
        private val apiModelRepository: ApiModelPort,
        private val updateByokVaultCredentialUseCase: UpdateByokVaultCredentialUseCase,
    ) : SaveByokCredentialUseCase {
        override suspend fun invoke(
            credentials: ApiCredentials,
            apiKey: String,
            isSignedIn: Boolean,
        ): SaveByokCredentialOutcome {
            if (apiKey.isBlank()) {
                val vaultCredentialId =
                    ByokVaultCredentialMarker.vaultCredentialIdFromAlias(credentials.credentialAlias)
                if (isSignedIn && vaultCredentialId != null && credentials.id.value.isNotEmpty()) {
                    val metadata =
                        updateByokVaultCredentialUseCase(
                            credentialsId = credentials.id,
                            label = credentials.displayName,
                            baseUrl = credentials.baseUrl,
                            openaiApiMode = credentials.openaiApiMode,
                        )
                    return SaveByokCredentialOutcome.Updated(metadata, credentials.id)
                }
                return SaveByokCredentialOutcome.SavedLocally(
                    saveApiCredentialsUseCase(credentials, apiKey),
                )
            }
            val existingId = credentials.id.value.takeIf { it.isNotEmpty() }
            val rowShape =
                vaultSaveRowShapeCode(
                    existingCredentialsId = existingId,
                    isVaulted = ByokVaultCredentialMarker.vaultCredentialIdFromAlias(credentials.credentialAlias) != null,
                )
            val blockedCode =
                vaultBlockedReasonCode(
                    isSignedIn = isSignedIn,
                    provider = credentials.provider,
                )
            if (blockedCode != null) {
                return SaveByokCredentialOutcome.Blocked(
                    blockedSaveReason(blockedCode, credentials.provider, rowShape),
                )
            }
            val existingCredentialsId = credentials.id.takeIf { it.value.isNotEmpty() }
            val metadata =
                enrollByokVaultCredentialUseCase(
                    provider = credentials.provider,
                    label = credentials.displayName,
                    apiKey = apiKey,
                    existingCredentialsId = existingCredentialsId,
                    baseUrl = credentials.baseUrl,
                    previousCredentialAlias = credentials.credentialAlias.takeIf { it.isNotBlank() },
                    openaiApiMode = credentials.openaiApiMode,
                )
            val localCredentialsId =
                existingCredentialsId
                    ?: apiModelRepository
                        .getAllCredentials()
                        .firstOrNull {
                            it.credentialAlias == ByokVaultCredentialMarker.aliasFor(metadata.id)
                        }?.id
                        ?: error("Enrolled vault credential row not found")
            return SaveByokCredentialOutcome.Enrolled(metadata, localCredentialsId)
        }
    }
