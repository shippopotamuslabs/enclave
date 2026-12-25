package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.auth.AuthManagerPort
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.repository.ByokEnabledModelsPort
import com.browntowndev.enclave.application.port.repository.EnabledModelsPort
import com.browntowndev.enclave.application.port.repository.LocalEnabledModelsPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.domain.model.auth.AccountPresence
import com.browntowndev.enclave.domain.model.auth.deriveAccountPresence
import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject

data class ChatCapablePresets(
    val localAssets: List<LocalModelAsset>,
    val apiAssets: List<ApiModelAsset>,
    val providedAssets: List<ProvidedRosterModel> = emptyList(),
)

open class GetChatCapablePresetsUseCase
    // ENC-943 (LongParameterList, 8 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val localModelRepository: LocalModelPort,
        private val apiModelRepository: ApiModelPort,
        private val authManager: AuthManagerPort,
        private val enabledModelsPort: EnabledModelsPort,
        private val observeProvidedRoster: ObserveProvidedRosterUseCase,
        private val byokEnabledModelsPort: ByokEnabledModelsPort,
        private val localEnabledModelsPort: LocalEnabledModelsPort,
        private val settingsPort: SettingsPort,
    ) {
        /** Emits whenever local or API model catalogs change. */
        open operator fun invoke(): Flow<ChatCapablePresets> =
            combine(
                combine(
                    combine(
                        localModelRepository.observeAllLocalAssets(),
                        apiModelRepository.observeAllCredentials(),
                        apiModelRepository.observeAllConfigurations(),
                        authManager.authState,
                        enabledModelsPort.observeState(),
                    ) { localAssets, credentials, apiConfigs, authState, enabledState ->
                        ProvidedPresetInputs(
                            localAssets = localAssets,
                            credentials = credentials,
                            apiConfigs = apiConfigs,
                            authState = authState,
                            enabledState = enabledState,
                        )
                    },
                    byokEnabledModelsPort.observeState(),
                    localEnabledModelsPort.observeState(),
                    settingsPort.settingsFlow,
                ) { inputs, byokState, localState, settings ->
                    val presence =
                        deriveAccountPresence(
                            authenticated =
                                when (inputs.authState) {
                                    is AuthState.Authenticated -> true
                                    AuthState.Unauthenticated -> false
                                    else -> null
                                },
                            choice = settings.accountPresenceChoice,
                        )
                    inputs.copy(
                        localAssets =
                            filterLocalAssets(inputs.localAssets)
                                .mapNotNull { asset -> asset.withEnabledLocalConfigs(localState) },
                        apiAssets =
                            if (presence == AccountPresence.NoAccount) {
                                emptyList()
                            } else {
                                groupApiAssets(inputs.credentials, inputs.apiConfigs)
                                    .mapNotNull { asset -> asset.withEnabledApiConfigs(byokState) }
                            },
                    )
                },
                observeProvidedRoster(),
            ) { inputs, snapshot ->
                ChatCapablePresets(
                    localAssets = inputs.localAssets,
                    apiAssets = inputs.apiAssets,
                    // Merged catalog (ENC-1043): live rows when fetched,
                    // Remote Config roster otherwise; collecting this
                    // flow also triggers the background live refresh.
                    providedAssets =
                        providedAssetsFor(
                            authState = inputs.authState,
                            enabledState = inputs.enabledState,
                            roster = snapshot.roster,
                            defaultEnabledModelIds = snapshot.defaultEnabledModelIds,
                        ),
                )
            }

        private data class ProvidedPresetInputs(
            val localAssets: List<LocalModelAsset>,
            val credentials: List<com.browntowndev.enclave.domain.model.config.ApiCredentials>,
            val apiConfigs: List<com.browntowndev.enclave.domain.model.config.ApiModelConfiguration>,
            val apiAssets: List<ApiModelAsset> = emptyList(),
            val authState: AuthState,
            val enabledState: EnabledModelsState,
        )

        private fun providedAssetsFor(
            authState: AuthState,
            enabledState: EnabledModelsState,
            roster: List<ProvidedRosterModel>,
            defaultEnabledModelIds: Set<String>,
        ): List<ProvidedRosterModel> {
            if (authState !is AuthState.Authenticated) return emptyList()
            // Unseeded stores fall back to the roster's default-enabled
            // set (the seeded starter set); seeded stores stay
            // authoritative, so user toggles always win (ENC-1042/1053).
            val effectiveIds = enabledState.effectiveEnabledIds(defaultEnabledModelIds)
            return roster.filter { it.modelId in effectiveIds }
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

        /**
         * Drops local configurations disabled in the local set (ENC-1045);
         * unseeded admits every config. Assets with no surviving config drop out.
         */
        private fun LocalModelAsset.withEnabledLocalConfigs(
            state: LocalEnabledModelsState,
        ): LocalModelAsset? {
            if (!state.isSeeded) return this
            val enabledConfigs = configurations.filter { state.admitsAssignment(it.id.value) }
            return if (enabledConfigs.isEmpty()) null else copy(configurations = enabledConfigs)
        }

        /**
         * Drops OpenRouter BYOK configurations disabled in the BYOK set
         * (ENC-1045); unseeded admits every config and non-OpenRouter assets
         * pass through untouched.
         */
        private fun ApiModelAsset.withEnabledApiConfigs(
            state: ByokEnabledModelsState,
        ): ApiModelAsset? {
            if (!state.isSeeded || credentials.provider != ApiProvider.OPENROUTER) return this
            val enabledConfigs = configurations.filter { state.admitsAssignment(it.id.value) }
            return if (enabledConfigs.isEmpty()) null else copy(configurations = enabledConfigs)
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
