package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.usecase.auth.GetAuthStateUseCase
import com.browntowndev.enclave.application.usecase.auth.LoginWithGoogleUseCase
import com.browntowndev.enclave.application.usecase.auth.LogoutUseCase
import com.browntowndev.enclave.application.usecase.auth.SignOutWithoutLocalTeardownUseCase
import com.browntowndev.enclave.application.usecase.byok.ClearDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.byok.GetApiModelAssetsUseCase
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCase
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.download.ObserveFailedDownloadShasUseCase
import com.browntowndev.enclave.application.usecase.download.ObserveOptionalPackDecisionsUseCase
import com.browntowndev.enclave.application.usecase.media.DeleteMediaProviderUseCase
import com.browntowndev.enclave.application.usecase.media.GetMediaProvidersUseCase
import com.browntowndev.enclave.application.usecase.media.SaveMediaProviderUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.GetLocalModelAssetsUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.ReDownloadModelUseCase
import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.application.port.repository.LiveVoiceProviderPort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject

// ENC-778: Hilt holder aggregating every preferences use case in one constructor;
// splitting it would redesign the Settings DI graph, so the parameter count is
// accepted on this declaration instead of a file-level suppression.
@Suppress("LongParameterList")
class SettingsPreferencesUseCasesImpl
    @Inject
    constructor(
        override val getSettings: GetSettingsUseCase,
        override val updateTheme: UpdateThemeUseCase,
        override val updateHapticResponse: UpdateHapticResponseUseCase,
        override val updateCustomizationEnabled: UpdateCustomizationEnabledUseCase,
        override val updateSelectedPromptOption: UpdateSelectedPromptOptionUseCase,
        override val updateCustomPromptText: UpdateCustomPromptTextUseCase,
        override val updateAllowMemories: UpdateAllowMemoriesUseCase,
        override val updateSearchEnabled: UpdateSearchEnabledUseCase,
        override val updateSearchProvider: UpdateSearchProviderUseCase,
        override val saveTavilyApiKey: SaveTavilyApiKeyUseCase,
        override val clearTavilyApiKey: ClearTavilyApiKeyUseCase,
        override val saveExaApiKey: SaveExaApiKeyUseCase,
        override val clearExaApiKey: ClearExaApiKeyUseCase,
        override val updateXSearchEnabled: UpdateXSearchEnabledUseCase,
        override val saveXApiKey: SaveXApiKeyUseCase,
        override val clearXApiKey: ClearXApiKeyUseCase,
        override val updateShowSearchProviderSwitchAlert: UpdateShowSearchProviderSwitchAlertUseCase,
        override val updateBackgroundInferenceEnabled: UpdateBackgroundInferenceEnabledUseCase,
        override val updateAutomaticErrorTrackingEnabled: UpdateAutomaticErrorTrackingEnabledUseCase,
        override val saveCacMcpPassword: SaveCacMcpPasswordUseCase,
        override val clearCacMcpPassword: ClearCacMcpPasswordUseCase,
        override val saveCacConfig: SaveCacConfigUseCase,
        override val clearCacConfig: ClearCacConfigUseCase,
        override val updateTranscriptionMode: UpdateTranscriptionModeUseCase,
        override val updateDictationStyle: UpdateDictationStyleUseCase,
    ) : SettingsPreferencesUseCases

class SettingsLocalModelUseCasesImpl
    // ENC-943 (LongParameterList, 11 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        override val getLocalModelAssets: GetLocalModelAssetsUseCase,
        override val getRestorableLocalModels: GetRestorableLocalModelsUseCase,
        override val saveLocalModelPreset: SaveLocalModelPresetUseCase,
        override val reDownloadModel: ReDownloadModelUseCase,
        override val getModelPacksForSettings: com.browntowndev.enclave.application.usecase.modelconfig.GetModelPacksForSettingsUseCase,
        override val getLocalModelPresenceForSettings:
            com.browntowndev.enclave.application.usecase.modelconfig.GetLocalModelPresenceForSettingsUseCase,
        override val observeActiveUtilityModels: com.browntowndev.enclave.application.usecase.modelconfig.ObserveActiveUtilityModelsUseCase,
        override val reDownloadModelPack: com.browntowndev.enclave.application.usecase.modelconfig.ReDownloadModelPackUseCase,
        override val deleteModelPack: com.browntowndev.enclave.application.usecase.modelconfig.DeleteModelPackUseCase,
        override val observeOptionalPackDecisions: ObserveOptionalPackDecisionsUseCase,
        override val observeFailedDownloadShas: ObserveFailedDownloadShasUseCase,
    ) : SettingsLocalModelUseCases

class SettingsApiProviderUseCasesImpl
    @Inject
    constructor(
        override val getApiModelAssets: GetApiModelAssetsUseCase,
        override val saveApiProviderDraft: SaveApiProviderDraftUseCase,
        override val saveApiPreset: SaveApiPresetUseCase,
        override val discoverApiModels: DiscoverApiModelsUseCase,
        override val applyApiModelMetadataDefaults: ApplyApiModelMetadataDefaultsUseCase,
        override val testApiProviderConnection: TestApiProviderConnectionUseCase,
    ) : SettingsApiProviderUseCases

class SettingsAssignmentUseCasesImpl
    // ENC-943 (LongParameterList, 11 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        override val getDefaultModels: GetDefaultModelsUseCase,
        override val setDefaultModel: SetDefaultModelUseCase,
        override val clearDefaultModel: ClearDefaultModelUseCase,
        override val resolveAssignedModelSelection: ResolveAssignedModelSelectionUseCase,
        override val observeEnabledModels: ObserveEnabledModelsUseCase,
        override val setModelEnabled: SetModelEnabledUseCase,
        override val observeProvidedRoster: ObserveProvidedRosterUseCase,
        override val observeByokEnabledModels: ObserveByokEnabledModelsUseCase,
        override val setByokModelEnabled: SetByokModelEnabledUseCase,
        override val observeLocalEnabledModels: ObserveLocalEnabledModelsUseCase,
        override val setLocalModelEnabled: SetLocalModelEnabledUseCase,
        override val observeProvidedMediaEnabledModels: ObserveProvidedMediaEnabledModelsUseCase,
        override val setProvidedMediaModelEnabled: SetProvidedMediaModelEnabledUseCase,
        override val observeProvidedMediaCatalog: ObserveProvidedMediaCatalogUseCase,
    ) : SettingsAssignmentUseCases

class SettingsDeletionUseCasesImpl
    @Inject
    constructor(
        override val prepareModelDeletion: PrepareModelDeletionUseCase,
        override val executeModelDeletionWithReassignment: ExecuteModelDeletionWithReassignmentUseCase,
    ) : SettingsDeletionUseCases

class SettingsTtsUseCasesImpl
    @Inject
    constructor(
        override val getTtsProviders: GetTtsProvidersUseCase,
        override val saveTtsProvider: SaveTtsProviderUseCase,
        override val deleteTtsProvider: DeleteTtsProviderUseCase,
    ) : SettingsTtsUseCases

class SettingsLiveVoiceUseCasesImpl
    @Inject
    constructor(
        override val getLiveVoiceProviders: GetLiveVoiceProvidersUseCase,
        override val saveLiveVoiceProvider: SaveLiveVoiceProviderUseCase,
        override val deleteLiveVoiceProvider: DeleteLiveVoiceProviderUseCase,
    ) : SettingsLiveVoiceUseCases

class SettingsMediaUseCasesImpl
    @Inject
    constructor(
        override val getMediaProviders: GetMediaProvidersUseCase,
        override val saveMediaProvider: SaveMediaProviderUseCase,
        override val deleteMediaProvider: DeleteMediaProviderUseCase,
    ) : SettingsMediaUseCases

class SettingsAuthUseCasesImpl
    @Inject
    constructor(
        override val loginWithGoogle: LoginWithGoogleUseCase,
        override val logout: LogoutUseCase,
        override val signOutWithoutLocalTeardown: SignOutWithoutLocalTeardownUseCase,
        override val getAuthState: GetAuthStateUseCase,
    ) : SettingsAuthUseCases

class SettingsDataControlsUseCasesImpl
    @Inject
    constructor(
        override val deleteAllChats: DeleteAllChatsUseCase,
        override val deleteAllMedia: DeleteAllMediaUseCase,
        override val deleteAllMemories: DeleteAllMemoriesUseCase,
        override val deleteAllArtifacts: DeleteAllArtifactsUseCase,
        override val deleteAccount: DeleteAccountUseCase,
    ) : SettingsDataControlsUseCases

class SettingsMemoriesUseCasesImpl
    @Inject
    constructor(
        private val memoriesRepository: com.browntowndev.enclave.application.port.repository.MemoriesPort,
    ) : SettingsMemoriesUseCases {
        override fun getAllMemoriesFlow() = memoriesRepository.getAllMemoriesFlow()

        override suspend fun insertMemory(
            category: com.browntowndev.enclave.domain.model.memory.MemoryCategory,
            content: String,
        ) = memoriesRepository.insertMemory(category, content)

        override suspend fun updateMemory(
            id: String,
            content: String,
            category: com.browntowndev.enclave.domain.model.memory.MemoryCategory?,
        ) = memoriesRepository.updateMemory(id, content, category)

        override suspend fun deleteMemory(id: String) = memoriesRepository.deleteMemory(id)
    }

object EmptySettingsLiveVoiceUseCases : SettingsLiveVoiceUseCases {
    private val repository =
        object : LiveVoiceProviderPort {
            override fun getLiveVoiceProviders(): Flow<List<LiveVoiceProviderAsset>> = flowOf(emptyList())

            override suspend fun getLiveVoiceProvidersSync(): List<LiveVoiceProviderAsset> = emptyList()

            override suspend fun getLiveVoiceProvider(id: LiveVoiceProviderId): LiveVoiceProviderAsset? = null

            override suspend fun saveLiveVoiceProvider(
                asset: LiveVoiceProviderAsset,
                apiKey: String?,
            ): LiveVoiceProviderId = asset.id

            override suspend fun deleteLiveVoiceProvider(id: LiveVoiceProviderId) = Unit
        }

    override val getLiveVoiceProviders = GetLiveVoiceProvidersUseCase(repository)
    override val saveLiveVoiceProvider = SaveLiveVoiceProviderUseCase(repository)
    override val deleteLiveVoiceProvider = DeleteLiveVoiceProviderUseCase(repository)
}

class SettingsUseCasesImpl
    // ENC-943 (LongParameterList, 11 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        override val preferences: SettingsPreferencesUseCases,
        override val localModels: SettingsLocalModelUseCases,
        override val apiProviders: SettingsApiProviderUseCases,
        override val assignments: SettingsAssignmentUseCases,
        override val deletion: SettingsDeletionUseCases,
        override val tts: SettingsTtsUseCases,
        override val liveVoice: SettingsLiveVoiceUseCases,
        override val media: SettingsMediaUseCases,
        override val auth: SettingsAuthUseCases,
        override val memories: SettingsMemoriesUseCases,
        override val dataControls: SettingsDataControlsUseCases,
    ) : SettingsUseCases {
        // ENC-943 (LongParameterList, 10 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
        @Suppress("LongParameterList")
        constructor(
            preferences: SettingsPreferencesUseCases,
            localModels: SettingsLocalModelUseCases,
            apiProviders: SettingsApiProviderUseCases,
            assignments: SettingsAssignmentUseCases,
            deletion: SettingsDeletionUseCases,
            tts: SettingsTtsUseCases,
            media: SettingsMediaUseCases,
            auth: SettingsAuthUseCases,
            memories: SettingsMemoriesUseCases,
            dataControls: SettingsDataControlsUseCases,
        ) : this(
            preferences = preferences,
            localModels = localModels,
            apiProviders = apiProviders,
            assignments = assignments,
            deletion = deletion,
            tts = tts,
            liveVoice = EmptySettingsLiveVoiceUseCases,
            media = media,
            auth = auth,
            memories = memories,
            dataControls = dataControls,
        )
    }
