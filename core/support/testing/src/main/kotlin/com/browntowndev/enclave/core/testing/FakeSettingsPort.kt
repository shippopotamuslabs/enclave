package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.domain.model.config.byokSearchPresence
import com.browntowndev.enclave.domain.model.auth.AccountPresenceChoice
import com.browntowndev.enclave.domain.model.settings.AppTheme
import com.browntowndev.enclave.domain.model.settings.CacConfig
import com.browntowndev.enclave.domain.model.settings.DictationStyle
import com.browntowndev.enclave.domain.model.settings.SearchProvider
import com.browntowndev.enclave.domain.model.settings.SystemPromptOption
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import org.junit.jupiter.api.Assertions

/**
 * In-memory [SettingsPort] fake with failure toggles (ENC-17).
 *
 * This is the one shared fake (ENC-568 Chomp fix, PR #830): it carries
 * both the support-module surface (`shouldFail`, `settingsFlowFailure`,
 * `seed`, recorded value lists) and the recording/verify surface that
 * used to live in the duplicate application testFixtures fake
 * (`shouldThrowOn*` toggles, `verify*Called`, `resetCallCounts`, and
 * the readable `onboardingCompleted`/`ageConfirmed` vars). The
 * testFixtures copy was deleted so the two cannot drift apart again.
 */
// ENC-943 (TooManyFunctions, 27 functions): Test fake mirrors the port contract it substitutes.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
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

    // Per-method failure toggles and call recording, merged from the
    // former application testFixtures fake. A set toggle throws
    // RuntimeException("Simulated error") before anything is recorded.
    var shouldThrowOnUpdateTheme = false
    var shouldThrowOnUpdateHapticResponse = false
    var shouldThrowOnUpdateCustomizationEnabled = false
    var shouldThrowOnUpdateSelectedPromptOption = false
    var shouldThrowOnUpdateCustomPromptText = false
    var shouldThrowOnUpdateAllowMemories = false
    var shouldThrowOnUpdateSearchEnabled = false
    var shouldThrowOnUpdateBackgroundInferenceEnabled = false
    var shouldThrowOnSaveTavilyApiKey = false
    var shouldThrowOnClearTavilyApiKey = false
    var shouldThrowOnUpdateAccountPresenceChoice = false

    private var updateThemeCallCount = 0
    private var lastThemeValue: AppTheme? = null
    private var updateHapticResponseCallCount = 0
    private var lastHapticResponseValue: Boolean? = null
    private var updateCustomizationEnabledCallCount = 0
    private var lastCustomizationEnabledValue: Boolean? = null
    private var updateSelectedPromptOptionCallCount = 0
    private var lastPromptOptionValue: SystemPromptOption? = null
    private var updateCustomPromptTextCallCount = 0
    private var lastCustomPromptTextValue: String? = null
    private var updateAllowMemoriesCallCount = 0
    private var lastAllowMemoriesValue: Boolean? = null
    private var updateSearchEnabledCallCount = 0
    private var lastSearchEnabledValue: Boolean? = null
    private var updateBackgroundInferenceEnabledCallCount = 0
    private var lastBackgroundInferenceEnabledValue: Boolean? = null
    private var saveTavilyApiKeyCallCount = 0
    private var lastSavedTavilyApiKey: String? = null
    private var clearTavilyApiKeyCallCount = 0

    var onboardingCompleted: Boolean = initial.onboardingCompleted
        private set

    var ageConfirmed: Boolean = initial.ageConfirmed
        private set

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

    override suspend fun updateTheme(theme: AppTheme) {
        if (shouldThrowOnUpdateTheme) throw RuntimeException("Simulated error")
        updateThemeCallCount++
        lastThemeValue = theme
        mutate { it.copy(theme = theme) }
    }

    override suspend fun updateHapticResponse(value: Boolean) {
        if (shouldThrowOnUpdateHapticResponse) throw RuntimeException("Simulated error")
        updateHapticResponseCallCount++
        lastHapticResponseValue = value
        mutate { it.copy(hapticResponse = value) }
    }

    override suspend fun updateCustomizationEnabled(enabled: Boolean) {
        if (shouldThrowOnUpdateCustomizationEnabled) throw RuntimeException("Simulated error")
        updateCustomizationEnabledCallCount++
        lastCustomizationEnabledValue = enabled
        customizationEnabledUpdates += enabled
        mutate { it.copy(customizationEnabled = enabled) }
    }

    override suspend fun updateSelectedPromptOption(option: SystemPromptOption) {
        if (shouldThrowOnUpdateSelectedPromptOption) throw RuntimeException("Simulated error")
        updateSelectedPromptOptionCallCount++
        lastPromptOptionValue = option
        selectedPromptOptionUpdates += option
        mutate { it.copy(selectedPromptOption = option) }
    }

    override suspend fun updateCustomPromptText(text: String) {
        if (shouldThrowOnUpdateCustomPromptText) throw RuntimeException("Simulated error")
        updateCustomPromptTextCallCount++
        lastCustomPromptTextValue = text
        mutate { it.copy(customPromptText = text) }
    }

    override suspend fun updateAllowMemories(allowed: Boolean) {
        if (shouldThrowOnUpdateAllowMemories) throw RuntimeException("Simulated error")
        updateAllowMemoriesCallCount++
        lastAllowMemoriesValue = allowed
        allowMemoriesUpdates += allowed
        mutate { it.copy(allowMemories = allowed) }
    }

    override suspend fun updateSearchEnabled(enabled: Boolean) {
        if (shouldThrowOnUpdateSearchEnabled) throw RuntimeException("Simulated error")
        updateSearchEnabledCallCount++
        lastSearchEnabledValue = enabled
        mutate { it.copy(searchEnabled = enabled) }
    }

    override suspend fun updateSearchProvider(provider: SearchProvider) = mutate { it.copy(searchProvider = provider) }

    // ENC-568: presence mirrors the production single derivation — the
    // stored value counts as present only when it is a vault marker.
    // Trimming mirrors ApiKeyManager.save, which trims before storing,
    // so the fake derives presence from the trimmed stored value.
    override suspend fun saveTavilyApiKey(apiKey: String) {
        if (shouldThrowOnSaveTavilyApiKey) throw RuntimeException("Simulated error")
        saveTavilyApiKeyCallCount++
        val stored = apiKey.trim()
        lastSavedTavilyApiKey = stored
        mutate {
            val presence = byokSearchPresence(stored)
            it.copy(tavilyKeyPresent = presence.isPresent, tavilyVaultCredentialId = presence.vaultCredentialId)
        }
    }

    override suspend fun clearTavilyApiKey() {
        if (shouldThrowOnClearTavilyApiKey) throw RuntimeException("Simulated error")
        clearTavilyApiKeyCallCount++
        lastSavedTavilyApiKey = null
        mutate { it.copy(tavilyKeyPresent = false, tavilyVaultCredentialId = null) }
    }

    override suspend fun saveExaApiKey(apiKey: String) {
        val stored = apiKey.trim()
        mutate {
            val presence = byokSearchPresence(stored)
            it.copy(exaKeyPresent = presence.isPresent, exaVaultCredentialId = presence.vaultCredentialId)
        }
    }

    override suspend fun clearExaApiKey() = mutate { it.copy(exaKeyPresent = false, exaVaultCredentialId = null) }

    override suspend fun updateXSearchEnabled(enabled: Boolean) = mutate { it.copy(xSearchEnabled = enabled) }

    override suspend fun saveXApiKey(apiKey: String) {
        val stored = apiKey.trim()
        mutate {
            val presence = byokSearchPresence(stored)
            it.copy(xApiKeyPresent = presence.isPresent, xVaultCredentialId = presence.vaultCredentialId)
        }
    }

    override suspend fun clearXApiKey() = mutate { it.copy(xApiKeyPresent = false, xVaultCredentialId = null) }

    override suspend fun updateShowSearchProviderSwitchAlert(show: Boolean) = mutate { it.copy(showSearchProviderSwitchAlert = show) }

    override suspend fun updateBackgroundInferenceEnabled(enabled: Boolean) {
        if (shouldThrowOnUpdateBackgroundInferenceEnabled) throw RuntimeException("Simulated error")
        updateBackgroundInferenceEnabledCallCount++
        lastBackgroundInferenceEnabledValue = enabled
        mutate { it.copy(backgroundInferenceEnabled = enabled) }
    }

    override suspend fun updateOnboardingCompleted(completed: Boolean) {
        onboardingCompleted = completed
        mutate { it.copy(onboardingCompleted = completed) }
    }

    override suspend fun updateAccountPresenceChoice(choice: AccountPresenceChoice) {
        if (shouldThrowOnUpdateAccountPresenceChoice) throw RuntimeException("Simulated error")
        mutate { it.copy(accountPresenceChoice = choice) }
    }

    override suspend fun updateLocalDataOwnerUid(uid: String?) {
        mutate { it.copy(localDataOwnerUid = uid) }
    }

    override suspend fun updateAgeConfirmed(confirmed: Boolean) {
        ageConfirmed = confirmed
        mutate { it.copy(ageConfirmed = confirmed) }
    }

    override suspend fun updateAutomaticErrorTrackingEnabled(enabled: Boolean) = mutate { it.copy(automaticErrorTrackingEnabled = enabled) }

    override suspend fun saveCacConfig(config: CacConfig) = mutate { it.copy(cacConfig = config) }

    override suspend fun clearCacConfig() = mutate { it.copy(cacConfig = CacConfig()) }

    override suspend fun updateTranscriptionMode(mode: TranscriptionMode) = mutate { it.copy(transcriptionMode = mode) }

    override suspend fun updateDictationStyle(style: DictationStyle) = mutate { it.copy(dictationStyle = style) }

    // Verification methods, merged from the former testFixtures fake.
    fun verifyUpdateThemeCalled(
        times: Int,
        theme: AppTheme? = null,
    ) {
        Assertions.assertEquals(times, updateThemeCallCount)
        if (theme != null) {
            Assertions.assertEquals(theme, lastThemeValue)
        }
    }

    fun verifyUpdateHapticResponseCalled(
        times: Int,
        value: Boolean? = null,
    ) {
        Assertions.assertEquals(times, updateHapticResponseCallCount)
        if (value != null) {
            Assertions.assertEquals(value, lastHapticResponseValue)
        }
    }

    fun verifyUpdateCustomizationEnabledCalled(
        times: Int,
        enabled: Boolean? = null,
    ) {
        Assertions.assertEquals(times, updateCustomizationEnabledCallCount)
        if (enabled != null) {
            Assertions.assertEquals(enabled, lastCustomizationEnabledValue)
        }
    }

    fun verifyUpdateSelectedPromptOptionCalled(
        times: Int,
        option: SystemPromptOption? = null,
    ) {
        Assertions.assertEquals(times, updateSelectedPromptOptionCallCount)
        if (option != null) {
            Assertions.assertEquals(option, lastPromptOptionValue)
        }
    }

    fun verifyUpdateCustomPromptTextCalled(
        times: Int,
        text: String? = null,
    ) {
        Assertions.assertEquals(times, updateCustomPromptTextCallCount)
        if (text != null) {
            Assertions.assertEquals(text, lastCustomPromptTextValue)
        }
    }

    fun verifyUpdateAllowMemoriesCalled(
        times: Int,
        allowed: Boolean? = null,
    ) {
        Assertions.assertEquals(times, updateAllowMemoriesCallCount)
        if (allowed != null) {
            Assertions.assertEquals(allowed, lastAllowMemoriesValue)
        }
    }

    fun verifyUpdateSearchEnabledCalled(
        times: Int,
        enabled: Boolean? = null,
    ) {
        Assertions.assertEquals(times, updateSearchEnabledCallCount)
        if (enabled != null) {
            Assertions.assertEquals(enabled, lastSearchEnabledValue)
        }
    }

    fun verifyUpdateBackgroundInferenceEnabledCalled(
        times: Int,
        enabled: Boolean? = null,
    ) {
        Assertions.assertEquals(times, updateBackgroundInferenceEnabledCallCount)
        if (enabled != null) {
            Assertions.assertEquals(enabled, lastBackgroundInferenceEnabledValue)
        }
    }

    fun verifySaveTavilyApiKeyCalled(
        times: Int,
        apiKey: String? = null,
    ) {
        Assertions.assertEquals(times, saveTavilyApiKeyCallCount)
        if (apiKey != null) {
            Assertions.assertEquals(apiKey, lastSavedTavilyApiKey)
        }
    }

    fun verifyClearTavilyApiKeyCalled(times: Int) {
        Assertions.assertEquals(times, clearTavilyApiKeyCallCount)
    }

    fun resetCallCounts() {
        updateThemeCallCount = 0
        updateHapticResponseCallCount = 0
        updateCustomizationEnabledCallCount = 0
        updateSelectedPromptOptionCallCount = 0
        updateCustomPromptTextCallCount = 0
        updateAllowMemoriesCallCount = 0
        updateSearchEnabledCallCount = 0
        updateBackgroundInferenceEnabledCallCount = 0
        saveTavilyApiKeyCallCount = 0
        clearTavilyApiKeyCallCount = 0
    }
}

/** Consolidated test factory (ENC-784): a [FakeSettingsPort] seeded with [settings]. */
fun fakeSettingsRepository(settings: SettingsData = SettingsData()): FakeSettingsPort =
    FakeSettingsPort(initial = settings)
