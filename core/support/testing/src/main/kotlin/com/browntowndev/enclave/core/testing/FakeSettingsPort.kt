package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.domain.model.settings.AppTheme
import com.browntowndev.enclave.domain.model.settings.CacConfig
import com.browntowndev.enclave.domain.model.settings.SearchProvider
import com.browntowndev.enclave.domain.model.settings.DictationStyle
import com.browntowndev.enclave.domain.model.settings.SystemPromptOption
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.domain.model.config.byokSearchPresence
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update

/** In-memory [SettingsPort] fake with failure toggle (ENC-17). */
// ENC-943 (TooManyFunctions, 26 functions): Test fake mirrors the port contract it substitutes.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
class FakeSettingsPort(
    initial: SettingsData = SettingsData(),
) : SettingsPort {
    private val state = MutableStateFlow(initial)

    var shouldFail: Boolean = false

    /** When set, [settingsFlow] throws it instead of emitting (ENC-842 worker-failure tests). */
    var settingsFlowFailure: Throwable? = null

    /** Recorded [updateAllowMemories] values, in call order (ENC-28). */
    val allowMemoriesUpdates = mutableListOf<Boolean>()

    /** Recorded [updateCustomizationEnabled] values, in call order (ENC-28). */
    val customizationEnabledUpdates = mutableListOf<Boolean>()

    /** Recorded [updateSelectedPromptOption] values, in call order (ENC-28). */
    val selectedPromptOptionUpdates = mutableListOf<SystemPromptOption>()

    override val settingsFlow: Flow<SettingsData> =
        flow {
            settingsFlowFailure?.let { throw it }
            emitAll(state.asStateFlow())
        }

    fun seed(data: SettingsData) {
        state.value = data
    }

    private fun mutate(transform: (SettingsData) -> SettingsData) {
        check(!shouldFail) { "FakeSettingsPort: shouldFail" }
        state.update(transform)
    }

    override suspend fun updateTheme(theme: AppTheme) = mutate { it.copy(theme = theme) }

    override suspend fun updateHapticResponse(value: Boolean) = mutate { it.copy(hapticResponse = value) }

    override suspend fun updateCustomizationEnabled(enabled: Boolean) {
        customizationEnabledUpdates += enabled
        mutate { it.copy(customizationEnabled = enabled) }
    }

    override suspend fun updateSelectedPromptOption(option: SystemPromptOption) {
        selectedPromptOptionUpdates += option
        mutate { it.copy(selectedPromptOption = option) }
    }

    override suspend fun updateCustomPromptText(text: String) = mutate { it.copy(customPromptText = text) }

    override suspend fun updateAllowMemories(allowed: Boolean) {
        allowMemoriesUpdates += allowed
        mutate { it.copy(allowMemories = allowed) }
    }

    override suspend fun updateSearchEnabled(enabled: Boolean) = mutate { it.copy(searchEnabled = enabled) }

    override suspend fun updateSearchProvider(provider: SearchProvider) = mutate { it.copy(searchProvider = provider) }

    // ENC-568: presence mirrors the production single derivation — the
    // stored value counts as present only when it is a vault marker.
    override suspend fun saveTavilyApiKey(apiKey: String) =
        mutate {
            val presence = byokSearchPresence(apiKey)
            it.copy(tavilyKeyPresent = presence.isPresent, tavilyVaultCredentialId = presence.vaultCredentialId)
        }

    override suspend fun clearTavilyApiKey() =
        mutate { it.copy(tavilyKeyPresent = false, tavilyVaultCredentialId = null) }

    override suspend fun saveExaApiKey(apiKey: String) =
        mutate {
            val presence = byokSearchPresence(apiKey)
            it.copy(exaKeyPresent = presence.isPresent, exaVaultCredentialId = presence.vaultCredentialId)
        }

    override suspend fun clearExaApiKey() = mutate { it.copy(exaKeyPresent = false, exaVaultCredentialId = null) }

    override suspend fun updateXSearchEnabled(enabled: Boolean) = mutate { it.copy(xSearchEnabled = enabled) }

    override suspend fun saveXApiKey(apiKey: String) =
        mutate {
            val presence = byokSearchPresence(apiKey)
            it.copy(xApiKeyPresent = presence.isPresent, xVaultCredentialId = presence.vaultCredentialId)
        }

    override suspend fun clearXApiKey() = mutate { it.copy(xApiKeyPresent = false, xVaultCredentialId = null) }

    override suspend fun updateShowSearchProviderSwitchAlert(show: Boolean) = mutate { it.copy(showSearchProviderSwitchAlert = show) }

    override suspend fun updateBackgroundInferenceEnabled(enabled: Boolean) = mutate { it.copy(backgroundInferenceEnabled = enabled) }

    override suspend fun updateOnboardingCompleted(completed: Boolean) = mutate { it.copy(onboardingCompleted = completed) }

    override suspend fun updateAgeConfirmed(confirmed: Boolean) = mutate { it.copy(ageConfirmed = confirmed) }

    override suspend fun updateAutomaticErrorTrackingEnabled(enabled: Boolean) = mutate { it.copy(automaticErrorTrackingEnabled = enabled) }

    override suspend fun saveCacConfig(config: CacConfig) = mutate { it.copy(cacConfig = config) }

    override suspend fun clearCacConfig() = mutate { it.copy(cacConfig = CacConfig()) }

    override suspend fun updateTranscriptionMode(mode: TranscriptionMode) = mutate { it.copy(transcriptionMode = mode) }

    override suspend fun updateDictationStyle(style: DictationStyle) = mutate { it.copy(dictationStyle = style) }
}

/** Consolidated test factory (ENC-784): a [FakeSettingsPort] seeded with [settings]. */
fun fakeSettingsRepository(settings: SettingsData = SettingsData()): FakeSettingsPort =
    FakeSettingsPort(initial = settings)
