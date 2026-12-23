package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.auth.AuthManagerPort
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.repository.EnabledModelsPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.ProvidedCatalogModel
import com.browntowndev.enclave.domain.model.config.ProvidedModelCatalog
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject

data class ChatCapablePresets(
    val localAssets: List<LocalModelAsset>,
    val apiAssets: List<ApiModelAsset>,
    val providedAssets: List<ProvidedCatalogModel> = emptyList(),
)

open class GetChatCapablePresetsUseCase
    @Inject
    constructor(
        private val localModelRepository: LocalModelPort,
        private val apiModelRepository: ApiModelPort,
        private val authManager: AuthManagerPort,
        private val enabledModelsPort: EnabledModelsPort,
    ) {
        /** Emits whenever local or API model catalogs change. */
        open operator fun invoke(): Flow<ChatCapablePresets> =
            combine(
                localModelRepository.observeAllLocalAssets(),
                apiModelRepository.observeAllCredentials(),
                apiModelRepository.observeAllConfigurations(),
                authManager.authState,
                enabledModelsPort.observeState(),
            ) { localAssets, credentials, apiConfigs, authState, enabledState ->
                ChatCapablePresets(
                    localAssets = filterLocalAssets(localAssets),
                    apiAssets = groupApiAssets(credentials, apiConfigs),
                    providedAssets = providedAssetsFor(authState, enabledState),
                )
            }

        private fun providedAssetsFor(
            authState: AuthState,
            enabledState: EnabledModelsState,
        ): List<ProvidedCatalogModel> {
            if (authState !is AuthState.Authenticated) return emptyList()
            val catalogIds = ProvidedModelCatalog.models.map { it.modelId }.toSet()
            val effectiveIds = enabledState.effectiveEnabledIds(catalogIds)
            return ProvidedModelCatalog.models.filter { it.modelId in effectiveIds }
        }

        // Diffusion pack members carry no utilityType on device, so the utility check
        // alone leaks image models into chat (ENC-1036). The registry predicate is
        // the kind filter: SHA-pinned packs and stale-SHA assets that still carry a
        // diffusion catalog config id are both image-generation assets, never chat.
        private fun filterLocalAssets(assets: List<LocalModelAsset>): List<LocalModelAsset> =
            assets.filter { asset ->
                asset.configurations.isNotEmpty() &&
                    asset.metadata.utilityType == null &&
                    !LocalImageGenerationModelRegistry.isImageGenerationAsset(asset)
            }

        private fun groupApiAssets(
            credentials: List<com.browntowndev.enclave.domain.model.config.ApiCredentials>,
            configs: List<com.browntowndev.enclave.domain.model.config.ApiModelConfiguration>,
        ): List<ApiModelAsset> =
            credentials.mapNotNull { cred ->
                val credConfigs = configs.filter { it.apiCredentialsId == cred.id }
                if (credConfigs.isNotEmpty()) {
                    ApiModelAsset(credentials = cred, configurations = credConfigs)
                } else {
                    null
                }
            }
    }
