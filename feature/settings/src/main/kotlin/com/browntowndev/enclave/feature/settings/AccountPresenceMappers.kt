package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.domain.model.auth.AccountPresence
import com.browntowndev.enclave.domain.model.auth.AccountPresenceChoice
import com.browntowndev.enclave.domain.model.auth.deriveAccountPresence
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode

internal fun accountPresenceFor(
    authState: AuthState,
    choice: AccountPresenceChoice?,
): AccountPresence =
    deriveAccountPresence(
        authenticated =
            when (authState) {
                is AuthState.Authenticated -> true
                AuthState.Unauthenticated -> false
                else -> null
            },
        choice = choice,
    )

internal fun <T> cloudAssetsOrEmpty(
    isNoAccount: Boolean,
    assets: () -> List<T>,
): List<T> = if (isNoAccount) emptyList() else assets()

internal fun transcriptionModeFor(
    isNoAccount: Boolean,
    persisted: TranscriptionMode,
): TranscriptionModeUi =
    if (isNoAccount) TranscriptionModeUi.LOCAL else persisted.toUi()

internal fun byokCatalogEntries(
    isNoAccount: Boolean,
    apiAssets: List<ApiModelAsset>,
): List<ByokEnabledModelCatalogEntry> =
    cloudAssetsOrEmpty(isNoAccount) {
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

internal fun cloudFlagOrFalse(
    isNoAccount: Boolean,
    flag: Boolean,
): Boolean = !isNoAccount && flag

internal fun AccountPresence.toUi(): AccountPresenceUi =
    when (this) {
        AccountPresence.NoAccount -> AccountPresenceUi.NO_ACCOUNT
        AccountPresence.SignedIn -> AccountPresenceUi.SIGNED_IN
    }

