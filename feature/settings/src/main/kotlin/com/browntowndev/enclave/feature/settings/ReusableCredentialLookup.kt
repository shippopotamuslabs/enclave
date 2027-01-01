package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.flow.first

internal suspend fun findReusableCredentialMatch(
    assetFlows: CredentialAssetFlows,
    provider: ApiProvider,
    credentialAlias: String?,
    excludeMediaProviderId: MediaProviderId? = null,
): ReusableCredentialMatch? {
    if (credentialAlias.isNullOrBlank()) return null
    return assetFlows.apiAssets
        .first()
        .firstOrNull { asset ->
            asset.credentials.provider == provider &&
                asset.credentials.credentialAlias == credentialAlias
        }?.let { asset ->
            ReusableCredentialMatch(
                credentialAlias = asset.credentials.credentialAlias,
                displayName = asset.credentials.displayName,
            )
        }
        ?: assetFlows.mediaAssets
            .first()
            .firstOrNull { asset ->
                asset.provider == provider &&
                    asset.id != excludeMediaProviderId &&
                    asset.credentialAlias == credentialAlias
            }?.let { asset ->
                ReusableCredentialMatch(
                    credentialAlias = asset.credentialAlias,
                    displayName = asset.displayName,
                )
            }
        ?: assetFlows.ttsAssets
            .first()
            .firstOrNull { asset ->
                asset.provider == provider &&
                    asset.credentialAlias == credentialAlias
            }?.let { asset ->
                ReusableCredentialMatch(
                    credentialAlias = asset.credentialAlias,
                    displayName = asset.displayName,
                )
            }
        ?: assetFlows.liveVoiceAssets
            .first()
            .firstOrNull { asset ->
                asset.provider == provider &&
                    asset.credentialAlias == credentialAlias
            }?.let { asset ->
                ReusableCredentialMatch(
                    credentialAlias = asset.credentialAlias,
                    displayName = asset.displayName,
                )
            }
}
