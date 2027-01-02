package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.usecase.byok.GetApiModelAssetsUseCase
import com.browntowndev.enclave.application.usecase.byok.SaveApiCredentialsUseCase
import com.browntowndev.enclave.application.usecase.byok.SaveApiModelConfigurationUseCase
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.flow.first
import javax.inject.Inject

open class SaveApiProviderDraftUseCase
    @Inject
    constructor(
        private val saveApiCredentialsUseCase: SaveApiCredentialsUseCase,
        private val saveApiModelConfigurationUseCase: SaveApiModelConfigurationUseCase,
        private val getApiModelAssetsUseCase: GetApiModelAssetsUseCase,
        private val apiModelRepository: ApiModelPort,
    ) {
        open suspend operator fun invoke(draft: ApiProviderDraft): Result<ApiProviderDraftSaveResult> =
            suspendRunCatching {
                val existingAssets = getApiModelAssetsUseCase().first()
                val isNewAsset = draft.id.value.isEmpty()
                // F3: a vault-marker alias is final — the key lives in the
                // server vault, so alias generation must never discard it
                // for a generated slug. Matching itself is alias-based
                // (ENC-557), so a marker draft can link to the existing
                // row for the same vault credential id.
                val hasVaultMarkerAlias =
                    ByokVaultCredentialMarker.vaultCredentialIdFromAlias(draft.credentialAlias) != null
                val linkedExistingAsset =
                    findLinkedExistingAsset(
                        draft = draft,
                        existingAssets = existingAssets,
                        isNewAsset = isNewAsset,
                    )
                val finalAlias =
                    if (isNewAsset && linkedExistingAsset == null && !hasVaultMarkerAlias) {
                        generateUniqueAlias(
                            provider = draft.provider.name,
                            existingAliases = apiModelRepository.getAllCredentialAliases(),
                        )
                    } else {
                        draft.credentialAlias
                    }

                val savedId =
                    saveDraftCredentials(
                        draft = draft,
                        finalAlias = finalAlias,
                        linkedExistingAsset = linkedExistingAsset,
                    )

                var persistedAsset =
                    linkedExistingAsset
                        ?: getApiModelAssetsUseCase()
                            .first { assets -> assets.any { it.credentials.id == savedId } }
                            .first { it.credentials.id == savedId }

                val presetResult =
                    createDefaultPreset(
                        draft = draft,
                        isNewAsset = isNewAsset,
                        savedId = savedId,
                        persistedAsset = persistedAsset,
                    )
                persistedAsset = presetResult.first
                val createdPreset = presetResult.second

                ApiProviderDraftSaveResult(
                    persistedAsset = persistedAsset,
                    createdPreset = createdPreset,
                    linkedExistingAssetDisplayName = linkedExistingAsset?.credentials?.displayName,
                )
            }

        private suspend fun findLinkedExistingAsset(
            draft: ApiProviderDraft,
            existingAssets: List<ApiModelAsset>,
            isNewAsset: Boolean,
        ): ApiModelAsset? =
            // ENC-557: the credential alias itself is the matching identity;
            // for enrolled rows it encodes the vault credential id, so a
            // marker draft links to the row already carrying that id.
            if (isNewAsset) {
                // ENC-557/Chomp: the draft resolves its one identity alias
                // here — its own trimmed alias, else the source alias it
                // clones — so the port takes a single resolved identity.
                val identityAlias =
                    draft.credentialAlias.trim().takeIf { it.isNotEmpty() }
                        ?: draft.sourceCredentialAlias?.trim()?.takeIf { it.isNotEmpty() }
                apiModelRepository
                    .findMatchingCredentials(
                        provider = draft.provider,
                        baseUrl = draft.baseUrl,
                        identityAlias = identityAlias,
                    )?.let { matchedCredentials ->
                        existingAssets.firstOrNull { it.credentials.id == matchedCredentials.id }
                            ?: getApiModelAssetsUseCase()
                                .first { assets -> assets.any { it.credentials.id == matchedCredentials.id } }
                                .first { it.credentials.id == matchedCredentials.id }
                    }
            } else {
                null
            }

        private suspend fun saveDraftCredentials(
            draft: ApiProviderDraft,
            finalAlias: String,
            linkedExistingAsset: ApiModelAsset?,
        ): ApiCredentialsId =
            linkedExistingAsset?.credentials?.id ?: saveApiCredentialsUseCase(
                credentials =
                    ApiCredentials(
                        id = draft.id,
                        displayName = draft.displayName,
                        provider = draft.provider,
                        baseUrl = draft.baseUrl.takeIf { !it.isNullOrBlank() } ?: draft.provider.defaultBaseUrl(),
                        credentialAlias = finalAlias,
                        openaiApiMode = draft.openaiApiMode,
                    ),
                apiKey = draft.apiKey,
                sourceCredentialAlias = draft.sourceCredentialAlias,
            )

        private suspend fun createDefaultPreset(
            draft: ApiProviderDraft,
            isNewAsset: Boolean,
            savedId: ApiCredentialsId,
            persistedAsset: ApiModelAsset,
        ): Pair<ApiModelAsset, ApiModelConfiguration?> =
            if (isNewAsset) {
                val configId =
                    saveApiModelConfigurationUseCase(
                        ApiModelConfiguration(
                            apiCredentialsId = savedId,
                            modelId = "",
                            isMultimodal = false,
                            displayName =
                                generateUniquePresetName(
                                    persistedAsset.configurations.map(ApiModelConfiguration::displayName),
                                ),
                            temperature = draft.provider.defaultPresetTemperature(),
                            reasoningEffort = draft.defaultReasoningEffort,
                        ),
                    ).getOrThrow()
                val refreshedAsset =
                    getApiModelAssetsUseCase()
                        .first { assets ->
                            assets.any { asset ->
                                asset.credentials.id == savedId && asset.configurations.any { it.id == configId }
                            }
                        }.first { it.credentials.id == savedId }
                refreshedAsset to refreshedAsset.configurations.firstOrNull { it.id == configId }
            } else {
                persistedAsset to null
            }

        private fun generateUniqueAlias(
            provider: String,
            existingAliases: Set<String>,
        ): String {
            val baseSlug =
                provider
                    .lowercase()
                    .replace(Regex("[^a-z0-9]"), "-")
                    .replace(Regex("-+"), "-")
                    .trim('-')

            if (baseSlug !in existingAliases) {
                return baseSlug
            }

            var counter = 2
            while ("$baseSlug-$counter" in existingAliases) {
                counter++
            }
            return "$baseSlug-$counter"
        }

        private fun generateUniquePresetName(existingNames: List<String>): String {
            val names = existingNames.toSet()
            val baseName = "Default Preset"
            if (baseName !in names) {
                return baseName
            }

            var counter = 2
            while ("$baseName $counter" in names) {
                counter++
            }
            return "$baseName $counter"
        }
    }
