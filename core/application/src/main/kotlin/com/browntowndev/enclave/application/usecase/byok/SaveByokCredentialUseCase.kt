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

/** Blank key: local save, or vault metadata update on a signed-in vaulted row. Typed key: enrolls when in scope. */
fun shouldBlankSaveUpdateVaultMetadata(
    isSignedIn: Boolean,
    credentialsId: ApiCredentialsId,
    vaultCredentialId: String?,
    hasReusableSelection: Boolean,
): Boolean =
    isSignedIn &&
        vaultCredentialId != null &&
        credentialsId.value.isNotEmpty() &&
        !hasReusableSelection

interface SaveByokCredentialUseCase {
    suspend operator fun invoke(
        credentials: ApiCredentials,
        apiKey: String,
        isSignedIn: Boolean,
        hasReusableSelection: Boolean = false,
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
            hasReusableSelection: Boolean,
        ): SaveByokCredentialOutcome {
            if (apiKey.isBlank()) {
                return blankSaveOutcome(credentials, isSignedIn, hasReusableSelection)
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

        private suspend fun blankSaveOutcome(
            credentials: ApiCredentials,
            isSignedIn: Boolean,
            hasReusableSelection: Boolean,
        ): SaveByokCredentialOutcome {
            val vaultCredentialId =
                ByokVaultCredentialMarker.vaultCredentialIdFromAlias(credentials.credentialAlias)
            if (
                shouldBlankSaveUpdateVaultMetadata(
                    isSignedIn = isSignedIn,
                    credentialsId = credentials.id,
                    vaultCredentialId = vaultCredentialId,
                    hasReusableSelection = hasReusableSelection,
                )
            ) {
                val metadata =
                    updateByokVaultCredentialUseCase(
                        credentialsId = credentials.id,
                        provider = credentials.provider,
                        label = credentials.displayName,
                        baseUrl = credentials.baseUrl,
                        openaiApiMode = credentials.openaiApiMode,
                    )
                return SaveByokCredentialOutcome.Updated(metadata, credentials.id)
            }
            return SaveByokCredentialOutcome.SavedLocally(
                saveApiCredentialsUseCase(credentials, ""),
            )
        }
    }
