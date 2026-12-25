package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.isNoAccount
import com.browntowndev.enclave.domain.model.auth.AccountPresence
import com.browntowndev.enclave.domain.model.auth.AccountPresenceChoice
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode

internal fun <T> cloudAssetsOrEmpty(
    presence: AccountPresence,
    assets: () -> List<T>,
): List<T> = if (presence.isNoAccount) emptyList() else assets()

internal fun AccountPresence.cloudEnabled(flag: Boolean): Boolean = !isNoAccount && flag

internal fun transcriptionModeFor(
    presence: AccountPresence,
    persisted: TranscriptionMode,
): TranscriptionModeUi =
    if (presence.isNoAccount) TranscriptionModeUi.LOCAL else persisted.toUi()

internal fun byokCatalogEntries(
    presence: AccountPresence,
    apiAssets: List<ApiModelAsset>,
): List<ByokEnabledModelCatalogEntry> =
    cloudAssetsOrEmpty(presence) {
        apiAssets
            .filter { it.credentials.provider == ApiProvider.OPENROUTER }
            .flatMap { asset ->
                asset.configurations.map { config ->
                    ByokEnabledModelCatalogEntry(
                        configId = config.id.value,
                        displayName = config.displayName,
                        modelId = config.modelId,
                        isMultimodal = config.isMultimodal,
                        promptUsdPerMillion = config.pricing.promptUsdPerMillion ?: 0.0,
                        completionUsdPerMillion = config.pricing.completionUsdPerMillion ?: 0.0,
                        contextLength = config.contextWindow,
                    )
                }
            }
    }

internal fun AccountPresence.toUi(): AccountPresenceUi =
    when (this) {
        AccountPresence.NoAccount -> AccountPresenceUi.NO_ACCOUNT
        AccountPresence.SignedIn -> AccountPresenceUi.SIGNED_IN
    }

