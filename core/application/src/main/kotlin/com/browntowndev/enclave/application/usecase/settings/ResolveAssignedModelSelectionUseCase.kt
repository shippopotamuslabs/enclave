package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.usecase.byok.GetApiModelAssetsUseCase
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.GetLocalModelAssetsUseCase
import com.browntowndev.enclave.domain.model.config.ProvidedTtsAsset
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.first
import javax.inject.Inject

open class ResolveAssignedModelSelectionUseCase
    @Inject
    constructor(
        private val getDefaultModelsUseCase: GetDefaultModelsUseCase,
        private val getLocalModelAssetsUseCase: GetLocalModelAssetsUseCase,
        private val getApiModelAssetsUseCase: GetApiModelAssetsUseCase,
        private val getTtsProvidersUseCase: GetTtsProvidersUseCase,
        private val getLiveVoiceProvidersUseCase: GetLiveVoiceProvidersUseCase,
    ) {
        @Suppress("ReturnCount")
        open suspend operator fun invoke(modelType: ModelType): ResolvedAssignedModelSelection? {
            val assignment =
                getDefaultModelsUseCase()
                    .first()
                    .find { it.modelType == modelType }
                    ?: return null

            assignment.localConfigId?.let { localConfigId ->
                val asset =
                    getLocalModelAssetsUseCase()
                        .first()
                        .find { localAsset -> localAsset.configurations.any { it.id == localConfigId } }
                        ?: return null
                return ResolvedAssignedModelSelection(
                    localAsset = asset,
                    localConfig = asset.configurations.find { it.id == localConfigId },
                )
            }

            assignment.apiConfigId?.let { apiConfigId ->
                val asset =
                    getApiModelAssetsUseCase()
                        .first()
                        .find { apiAsset -> apiAsset.configurations.any { it.id == apiConfigId } }
                        ?: return null
                return ResolvedAssignedModelSelection(
                    apiAsset = asset,
                    apiConfig = asset.configurations.find { it.id == apiConfigId },
                )
            }

            assignment.ttsProviderId?.let { ttsProviderId ->
                // Provided TTS (ENC-1158) is a synthetic asset with no
                // repository row; its reserved id resolves directly.
                if (ProvidedTtsAsset.isProvidedTts(ttsProviderId)) {
                    return ResolvedAssignedModelSelection(ttsAsset = ProvidedTtsAsset.asset)
                }
                val asset =
                    getTtsProvidersUseCase()
                        .first()
                        .find { it.id == ttsProviderId }
                        ?: return null
                return ResolvedAssignedModelSelection(
                    ttsAsset = asset,
                )
            }

            assignment.liveVoiceProviderId?.let { liveVoiceProviderId ->
                val asset =
                    getLiveVoiceProvidersUseCase()
                        .first()
                        .find { it.id == liveVoiceProviderId }
                        ?: return null
                return ResolvedAssignedModelSelection(
                    liveVoiceAsset = asset,
                )
            }

            return null
        }
    }
