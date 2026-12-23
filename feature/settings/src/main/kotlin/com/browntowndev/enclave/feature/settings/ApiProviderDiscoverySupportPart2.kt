package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ApiModelDiscoveryScope
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel

internal fun apiConnectionFingerprint(
    provider: com.browntowndev.enclave.domain.model.inference.ApiProvider,
    baseUrl: String?,
    apiKey: String,
    credentialAlias: String?,
): String = "${provider.name}|${baseUrl.normalizedDiscoveryBaseUrl()}|${apiKey.ifBlank { credentialAlias.orEmpty() }}"

internal fun List<DiscoveredApiModel>.filterLiveVoiceModels(provider: ApiProvider): List<DiscoveredApiModel> =
    filter { model ->
        when (provider) {
            ApiProvider.OPENAI -> model.id.contains("realtime", ignoreCase = true)
            ApiProvider.XAI -> model.id.contains("voice", ignoreCase = true) || model.isAudioGenerationCapable
            ApiProvider.GOOGLE -> model.id.contains("live", ignoreCase = true) || model.isAudioGenerationCapable
            else -> false
        }
    }

internal fun List<DiscoveredApiModel>.filterTtsModels(provider: ApiProvider): List<DiscoveredApiModel> =
    ApiProviderModelPolicy.filterTtsModels(this, provider)

internal fun List<DiscoveredApiModel>.filterChatModels(): List<DiscoveredApiModel> = filter { it.isChatCapable }

internal fun String.isFalTtsModelCandidate(): Boolean = ApiProviderModelPolicy.isFalTtsModelCandidate(this)

internal fun String.isFalMusicModelCandidate(): Boolean = ApiProviderModelPolicy.isFalMusicModelCandidate(this)

internal fun ApiModelAssetUi.toDiscoveryScope(): ApiModelDiscoveryScope =
    ApiModelDiscoveryScope(
        provider = provider.toDomain(),
        baseUrl = baseUrl.normalizedDiscoveryBaseUrl(),
        credentialAlias = credentialAlias.takeIf(String::isNotBlank),
    )
