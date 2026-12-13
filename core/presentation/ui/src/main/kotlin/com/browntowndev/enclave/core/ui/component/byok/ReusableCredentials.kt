package com.browntowndev.enclave.core.ui.component.byok

import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ReusableApiCredentialUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain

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
    val fromMedia =
        mediaAssets
            .filter { asset ->
                asset.provider == provider &&
                    asset.id != excludeMediaProviderId &&
                    asset.credentialAlias.isNotBlank()
            }.map { asset ->
                ReusableApiCredentialUi(
                    credentialsId =
                        "",
                    displayName = asset.displayName,
                    providerLabel = "${asset.provider.displayName} • ${asset.capability.toDomain().displayName}",
                    credentialAlias = asset.credentialAlias,
                )
            }
    val fromTts =
        ttsAssets
            .filter { asset ->
                asset.provider == provider &&
                    asset.id != excludeTtsProviderId &&
                    asset.credentialAlias.isNotBlank()
            }.map { asset ->
                ReusableApiCredentialUi(
                    credentialsId =
                        "",
                    displayName = asset.displayName,
                    providerLabel = asset.provider.displayName,
                    credentialAlias = asset.credentialAlias,
                )
            }
    val fromLiveVoice =
        liveVoiceAssets
            .filter { asset ->
                asset.provider == provider &&
                    asset.id != excludeLiveVoiceProviderId &&
                    asset.credentialAlias.isNotBlank()
            }.map { asset ->
                ReusableApiCredentialUi(
                    credentialsId =
                        "",
                    displayName = asset.displayName,
                    providerLabel = asset.provider.displayName,
                    credentialAlias = asset.credentialAlias,
                )
            }
    return (fromApi + fromMedia + fromTts + fromLiveVoice).distinctBy { it.credentialAlias }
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
