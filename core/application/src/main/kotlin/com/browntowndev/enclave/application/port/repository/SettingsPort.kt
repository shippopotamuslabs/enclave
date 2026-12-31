package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.auth.AccountPresenceChoice
import com.browntowndev.enclave.domain.model.settings.AppTheme
import com.browntowndev.enclave.domain.model.settings.CacConfig
import com.browntowndev.enclave.domain.model.settings.SearchProvider
import com.browntowndev.enclave.domain.model.settings.DictationStyle
import com.browntowndev.enclave.domain.model.settings.SystemPromptOption
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode
import kotlinx.coroutines.flow.Flow

/**
 * Domain model representing persisted settings.
 */
data class SettingsData(
    val theme: AppTheme = AppTheme.SYSTEM,
    val hapticResponse: Boolean = true,
    val customizationEnabled: Boolean = true,
    val selectedPromptOption: SystemPromptOption = SystemPromptOption.CONCISE,
    val customPromptText: String = "",
    val allowMemories: Boolean = true,
    val searchEnabled: Boolean = false,
    val searchProvider: SearchProvider = SearchProvider.TAVILY,
    val tavilyKeyPresent: Boolean = false,
    val exaKeyPresent: Boolean = false,
    val xSearchEnabled: Boolean = false,
    val xApiKeyPresent: Boolean = false,
    val showSearchProviderSwitchAlert: Boolean = true,
    val backgroundInferenceEnabled: Boolean = true,
    val onboardingCompleted: Boolean = false,
    val accountPresenceChoice: AccountPresenceChoice? = null,
    val ageConfirmed: Boolean = false,
    val automaticErrorTrackingEnabled: Boolean = false,
    val cacConfig: CacConfig = CacConfig(),
    val cacPasswordPresent: Boolean = false,
    val transcriptionMode: TranscriptionMode = TranscriptionMode.LOCAL,
    val dictationStyle: DictationStyle = DictationStyle.RAW,
    // ENC-1162: vault credential ids for the search providers (marker
    // alias value behind each search settings alias, no device key).
    val tavilyVaultCredentialId: String? = null,
    val exaVaultCredentialId: String? = null,
    val xVaultCredentialId: String? = null,
    // ENC-1372: persisted uid that owns the local data on this device. Survives
    // process death and sign-out so a later sign-in as a different account can be
    // detected after a cold start. Null on fresh installs and legacy data.
    val localDataOwnerUid: String? = null,
) {
    /**
     * Whether the selected web-search backend can run: the toggle is on and
     * that provider's API key is present. The model must not be told a search
     * backend exists when it cannot run.
     */
    val isWebSearchSkillConfigured: Boolean
        get() {
            if (!searchEnabled) return false
            return when (searchProvider) {
                SearchProvider.TAVILY -> tavilyKeyPresent
                SearchProvider.EXA -> exaKeyPresent
            }
        }

    val isXSearchSkillConfigured: Boolean
        get() = xSearchEnabled && xApiKeyPresent
}

/**
 * Port (interface) for settings persistence.
 * Implemented by the data layer.
 */
// ENC-1432 (TooManyFunctions): port contract: the method set is the interface surface external implementers mirror
@Suppress("TooManyFunctions")
interface SettingsPort {
    /**
     * Flow of settings data that emits whenever preferences change.
     */
    val settingsFlow: Flow<SettingsData>

    suspend fun updateTheme(theme: AppTheme)

    suspend fun updateHapticResponse(value: Boolean)

    suspend fun updateCustomizationEnabled(enabled: Boolean)

    suspend fun updateSelectedPromptOption(option: SystemPromptOption)

    suspend fun updateCustomPromptText(text: String)

    suspend fun updateAllowMemories(allowed: Boolean)

    suspend fun updateSearchEnabled(enabled: Boolean)

    suspend fun updateSearchProvider(provider: SearchProvider)

    suspend fun saveTavilyApiKey(apiKey: String)

    suspend fun clearTavilyApiKey()

    suspend fun saveExaApiKey(apiKey: String)

    suspend fun clearExaApiKey()

    suspend fun updateXSearchEnabled(enabled: Boolean)

    suspend fun saveXApiKey(apiKey: String)

    suspend fun clearXApiKey()

    suspend fun updateShowSearchProviderSwitchAlert(show: Boolean)

    suspend fun updateBackgroundInferenceEnabled(enabled: Boolean)

    suspend fun updateOnboardingCompleted(completed: Boolean)

    suspend fun updateAccountPresenceChoice(choice: AccountPresenceChoice)

    /** Persists the uid that owns local data; `null` clears it (ENC-1372). */
    suspend fun updateLocalDataOwnerUid(uid: String?)

    suspend fun updateAgeConfirmed(confirmed: Boolean)

    suspend fun updateAutomaticErrorTrackingEnabled(enabled: Boolean)

    suspend fun saveCacConfig(config: CacConfig)

    suspend fun clearCacConfig()

    suspend fun updateTranscriptionMode(mode: TranscriptionMode)

    suspend fun updateDictationStyle(style: DictationStyle)
}
