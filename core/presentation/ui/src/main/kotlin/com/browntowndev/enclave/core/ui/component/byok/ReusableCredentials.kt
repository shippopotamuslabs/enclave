package com.browntowndev.enclave.core.ui.component.byok

import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ReusableApiCredentialUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain

// ENC-943 (LongParameterList, 9 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
fun reusableCredentialsForProvider(
    provider: ApiProviderUi,
    apiAssets: List<ApiModelAssetUi>,
    mediaAssets: List<MediaProviderAssetUi> = emptyList(),
    ttsAssets: List<TtsProviderAssetUi> = emptyList(),
    liveVoiceAssets: List<LiveVoiceProviderAssetUi> = emptyList(),
    excludeApiCredentialsId: String? = null,
    excludeMediaProviderId: String? = null,
    excludeTtsProviderId: String? = null,
    excludeLiveVoiceProviderId: String? = null,
): List<ReusableApiCredentialUi> {
    val fromApi =
        apiAssets
            .filter { asset ->
                asset.provider == provider &&
                    asset.credentialsId != excludeApiCredentialsId &&
                    asset.credentialAlias.isNotBlank()
            }.map { asset ->
                ReusableApiCredentialUi(
                    credentialsId = asset.credentialsId,
                    displayName = asset.displayName,
                    providerLabel = asset.provider.displayName,
                    credentialAlias = asset.credentialAlias,
                )
            }
    val fromMedia = reusableFromMedia(provider = provider, mediaAssets = mediaAssets, excludeId = excludeMediaProviderId)
    val fromTts = reusableFromTts(provider = provider, ttsAssets = ttsAssets, excludeId = excludeTtsProviderId)
    val fromLiveVoice =
        reusableFromLiveVoice(provider = provider, liveVoiceAssets = liveVoiceAssets, excludeId = excludeLiveVoiceProviderId)
    return (fromApi + fromMedia + fromTts + fromLiveVoice).distinctBy { it.credentialAlias }
}

private fun reusableFromMedia(
    provider: ApiProviderUi,
    mediaAssets: List<MediaProviderAssetUi>,
    excludeId: String?,
): List<ReusableApiCredentialUi> =
    mediaAssets
        .filter { asset ->
            asset.provider == provider && asset.id != excludeId && asset.credentialAlias.isNotBlank()
        }.map { asset ->
            ReusableApiCredentialUi(
                credentialsId = "",
                displayName = asset.displayName,
                providerLabel = "${asset.provider.displayName} • ${asset.capability.toDomain().displayName}",
                credentialAlias = asset.credentialAlias,
            )
        }

private fun reusableFromTts(
    provider: ApiProviderUi,
    ttsAssets: List<TtsProviderAssetUi>,
    excludeId: String?,
): List<ReusableApiCredentialUi> =
    ttsAssets
        .filter { asset ->
            asset.provider == provider && asset.id != excludeId && asset.credentialAlias.isNotBlank()
        }.map { asset ->
            ReusableApiCredentialUi(
                credentialsId = "",
                displayName = asset.displayName,
                providerLabel = asset.provider.displayName,
                credentialAlias = asset.credentialAlias,
            )
        }

private fun reusableFromLiveVoice(
    provider: ApiProviderUi,
    liveVoiceAssets: List<LiveVoiceProviderAssetUi>,
    excludeId: String?,
): List<ReusableApiCredentialUi> =
    liveVoiceAssets
        .filter { asset ->
            asset.provider == provider && asset.id != excludeId && asset.credentialAlias.isNotBlank()
        }.map { asset ->
            ReusableApiCredentialUi(
                credentialsId = "",
                displayName = asset.displayName,
                providerLabel = asset.provider.displayName,
                credentialAlias = asset.credentialAlias,
            )
        }

fun resolveSelectedReusableCredential(
    alias: String?,
    displayNameFallback: String?,
    apiModels: List<ApiModelAssetUi>,
    mediaModels: List<MediaProviderAssetUi>,
    ttsModels: List<TtsProviderAssetUi>,
): ReusableApiCredentialUi? {
    if (alias.isNullOrBlank()) return null
    apiModels.find { it.credentialAlias == alias }?.let { asset ->
        return ReusableApiCredentialUi(
            credentialsId = asset.credentialsId,
            displayName = asset.displayName,
            providerLabel = asset.provider.displayName,
            credentialAlias = asset.credentialAlias,
        )
    }
    mediaModels.find { it.credentialAlias == alias }?.let { asset ->
        return ReusableApiCredentialUi(
            credentialsId =
                "",
            displayName = asset.displayName,
            providerLabel = "${asset.provider.displayName} • ${asset.capability.toDomain().displayName}",
            credentialAlias = asset.credentialAlias,
        )
    }
    ttsModels.find { it.credentialAlias == alias }?.let { asset ->
        return ReusableApiCredentialUi(
            credentialsId =
                "",
            displayName = asset.displayName,
            providerLabel = asset.provider.displayName,
            credentialAlias = asset.credentialAlias,
        )
    }
    return displayNameFallback?.let { displayName ->
        ReusableApiCredentialUi(
            credentialsId =
                "",
            displayName = displayName,
            providerLabel = "",
            credentialAlias = alias,
        )
    }
}
