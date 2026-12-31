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
import com.browntowndev.enclave.application.usecase.modelconfig.DeleteModelPackUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.GetLocalModelAssetsUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.GetLocalModelPresenceForSettingsUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.GetModelPacksForSettingsUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.ObserveActiveUtilityModelsUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.ReDownloadModelPackUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.ReDownloadModelUseCase
import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase

interface SettingsPreferencesUseCases {
    val getSettings: GetSettingsUseCase
    val updateTheme: UpdateThemeUseCase
    val updateHapticResponse: UpdateHapticResponseUseCase
    val updateCustomizationEnabled: UpdateCustomizationEnabledUseCase
    val updateSelectedPromptOption: UpdateSelectedPromptOptionUseCase
    val updateCustomPromptText: UpdateCustomPromptTextUseCase
    val updateAllowMemories: UpdateAllowMemoriesUseCase
    val updateSearchEnabled: UpdateSearchEnabledUseCase
    val updateSearchProvider: UpdateSearchProviderUseCase
    val saveTavilyApiKey: SaveTavilyApiKeyUseCase
    val clearTavilyApiKey: ClearTavilyApiKeyUseCase
    val saveExaApiKey: SaveExaApiKeyUseCase
    val clearExaApiKey: ClearExaApiKeyUseCase
    val updateXSearchEnabled: UpdateXSearchEnabledUseCase
    val saveXApiKey: SaveXApiKeyUseCase
    val clearXApiKey: ClearXApiKeyUseCase
    val updateShowSearchProviderSwitchAlert: UpdateShowSearchProviderSwitchAlertUseCase
    val updateBackgroundInferenceEnabled: UpdateBackgroundInferenceEnabledUseCase
    val updateAutomaticErrorTrackingEnabled: UpdateAutomaticErrorTrackingEnabledUseCase
    val saveCacMcpPassword: SaveCacMcpPasswordUseCase
    val clearCacMcpPassword: ClearCacMcpPasswordUseCase
    val saveCacConfig: SaveCacConfigUseCase
    val clearCacConfig: ClearCacConfigUseCase
    val updateTranscriptionMode: UpdateTranscriptionModeUseCase
    val updateDictationStyle: UpdateDictationStyleUseCase
}

interface SettingsLocalModelUseCases {
    val getLocalModelAssets: GetLocalModelAssetsUseCase
    val getRestorableLocalModels: GetRestorableLocalModelsUseCase
    val saveLocalModelPreset: SaveLocalModelPresetUseCase
    val reDownloadModel: ReDownloadModelUseCase
    val getModelPacksForSettings: GetModelPacksForSettingsUseCase
    val getLocalModelPresenceForSettings: GetLocalModelPresenceForSettingsUseCase
    val observeActiveUtilityModels: ObserveActiveUtilityModelsUseCase
    val reDownloadModelPack: ReDownloadModelPackUseCase
    val deleteModelPack: DeleteModelPackUseCase
    val observeOptionalPackDecisions: ObserveOptionalPackDecisionsUseCase
    val observeFailedDownloadShas: ObserveFailedDownloadShasUseCase
}

interface SettingsApiProviderUseCases {
    val getApiModelAssets: GetApiModelAssetsUseCase
    val saveApiProviderDraft: SaveApiProviderDraftUseCase
    val saveApiPreset: SaveApiPresetUseCase
    val discoverApiModels: DiscoverApiModelsUseCase
    val applyApiModelMetadataDefaults: ApplyApiModelMetadataDefaultsUseCase
    val testApiProviderConnection: TestApiProviderConnectionUseCase
}

interface SettingsAssignmentUseCases {
    val getDefaultModels: GetDefaultModelsUseCase
    val setDefaultModel: SetDefaultModelUseCase
    val clearDefaultModel: ClearDefaultModelUseCase
    val resolveAssignedModelSelection: ResolveAssignedModelSelectionUseCase
    val observeEnabledModels: ObserveEnabledModelsUseCase
    val setModelEnabled: SetModelEnabledUseCase
    val observeProvidedRoster: ObserveProvidedRosterUseCase
    val observeByokEnabledModels: ObserveByokEnabledModelsUseCase
    val setByokModelEnabled: SetByokModelEnabledUseCase
    val observeLocalEnabledModels: ObserveLocalEnabledModelsUseCase
    val setLocalModelEnabled: SetLocalModelEnabledUseCase
    val observeProvidedMediaEnabledModels: ObserveProvidedMediaEnabledModelsUseCase
    val setProvidedMediaModelEnabled: SetProvidedMediaModelEnabledUseCase
    val observeProvidedMediaCatalog: ObserveProvidedMediaCatalogUseCase
}

interface SettingsDeletionUseCases {
    val prepareModelDeletion: PrepareModelDeletionUseCase
    val executeModelDeletionWithReassignment: ExecuteModelDeletionWithReassignmentUseCase
}

interface SettingsTtsUseCases {
    val getTtsProviders: GetTtsProvidersUseCase
    val saveTtsProvider: SaveTtsProviderUseCase
    val deleteTtsProvider: DeleteTtsProviderUseCase
}

interface SettingsLiveVoiceUseCases {
    val getLiveVoiceProviders: GetLiveVoiceProvidersUseCase
    val saveLiveVoiceProvider: SaveLiveVoiceProviderUseCase
    val deleteLiveVoiceProvider: DeleteLiveVoiceProviderUseCase
}

interface SettingsMediaUseCases {
    val getMediaProviders: GetMediaProvidersUseCase
    val saveMediaProvider: SaveMediaProviderUseCase
    val deleteMediaProvider: DeleteMediaProviderUseCase
}

interface SettingsAuthUseCases {
    val loginWithGoogle: LoginWithGoogleUseCase
    val logout: LogoutUseCase
    val signOutWithoutLocalTeardown: SignOutWithoutLocalTeardownUseCase
    val getAuthState: GetAuthStateUseCase
}

interface SettingsMemoriesUseCases {
    fun getAllMemoriesFlow(): kotlinx.coroutines.flow.Flow<List<com.browntowndev.enclave.domain.model.memory.Memory>>

    suspend fun insertMemory(
        category: com.browntowndev.enclave.domain.model.memory.MemoryCategory,
        content: String,
    ): com.browntowndev.enclave.domain.model.memory.Memory

    suspend fun updateMemory(
        id: String,
        content: String,
        category: com.browntowndev.enclave.domain.model.memory.MemoryCategory?,
    )

    suspend fun deleteMemory(id: String)
}

interface SettingsDataControlsUseCases {
    val deleteAllChats: DeleteAllChatsUseCase
    val deleteAllMedia: DeleteAllMediaUseCase
    val deleteAllMemories: DeleteAllMemoriesUseCase
    val deleteAllArtifacts: DeleteAllArtifactsUseCase
    val deleteAccount: DeleteAccountUseCase
}

interface SettingsUseCases {
    val preferences: SettingsPreferencesUseCases
    val localModels: SettingsLocalModelUseCases
    val apiProviders: SettingsApiProviderUseCases
    val assignments: SettingsAssignmentUseCases
    val deletion: SettingsDeletionUseCases
    val tts: SettingsTtsUseCases
    val liveVoice: SettingsLiveVoiceUseCases
    val media: SettingsMediaUseCases
    val auth: SettingsAuthUseCases
    val memories: SettingsMemoriesUseCases
    val dataControls: SettingsDataControlsUseCases

    val getSettings: GetSettingsUseCase
        get() = preferences.getSettings
}
