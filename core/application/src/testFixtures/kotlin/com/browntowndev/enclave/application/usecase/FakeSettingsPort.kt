package com.browntowndev.enclave.application.usecase
import com.browntowndev.enclave.domain.model.settings.AppTheme
import com.browntowndev.enclave.domain.model.settings.CacConfig
import com.browntowndev.enclave.domain.model.settings.SearchProvider
import com.browntowndev.enclave.domain.model.settings.SystemPromptOption
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.domain.model.config.byokSearchPresence
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.junit.jupiter.api.Assertions
import com.browntowndev.enclave.domain.model.settings.DictationStyle
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode

/**
 * Fake implementation of SettingsPort for testing.
 * Allows controlling the settings flow and verifying method calls.
 */
class FakeSettingsPort : SettingsPort {
    private val _settingsFlow = MutableStateFlow(SettingsData())
    override val settingsFlow: Flow<SettingsData> = _settingsFlow.asStateFlow()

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

    // Methods to simulate errors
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

    override suspend fun updateTheme(theme: AppTheme) {
        if (shouldThrowOnUpdateTheme) throw RuntimeException("Simulated error")
        updateThemeCallCount++
        lastThemeValue = theme
        _settingsFlow.value = _settingsFlow.value.copy(theme = theme)
    }

    override suspend fun updateHapticResponse(value: Boolean) {
        if (shouldThrowOnUpdateHapticResponse) throw RuntimeException("Simulated error")
        updateHapticResponseCallCount++
        lastHapticResponseValue = value
        _settingsFlow.value = _settingsFlow.value.copy(hapticResponse = value)
    }

    override suspend fun updateCustomizationEnabled(enabled: Boolean) {
        if (shouldThrowOnUpdateCustomizationEnabled) throw RuntimeException("Simulated error")
        updateCustomizationEnabledCallCount++
        lastCustomizationEnabledValue = enabled
        _settingsFlow.value = _settingsFlow.value.copy(customizationEnabled = enabled)
    }

    override suspend fun updateSelectedPromptOption(option: SystemPromptOption) {
        if (shouldThrowOnUpdateSelectedPromptOption) throw RuntimeException("Simulated error")
        updateSelectedPromptOptionCallCount++
        lastPromptOptionValue = option
        _settingsFlow.value = _settingsFlow.value.copy(selectedPromptOption = option)
    }

    override suspend fun updateCustomPromptText(text: String) {
        if (shouldThrowOnUpdateCustomPromptText) throw RuntimeException("Simulated error")
        updateCustomPromptTextCallCount++
        lastCustomPromptTextValue = text
        _settingsFlow.value = _settingsFlow.value.copy(customPromptText = text)
    }

    override suspend fun updateAllowMemories(allowed: Boolean) {
        if (shouldThrowOnUpdateAllowMemories) throw RuntimeException("Simulated error")
        updateAllowMemoriesCallCount++
        lastAllowMemoriesValue = allowed
        _settingsFlow.value = _settingsFlow.value.copy(allowMemories = allowed)
    }

    override suspend fun updateSearchEnabled(enabled: Boolean) {
        _settingsFlow.value = _settingsFlow.value.copy(searchEnabled = enabled)
    }

    override suspend fun updateSearchProvider(provider: SearchProvider) {
        _settingsFlow.value = _settingsFlow.value.copy(searchProvider = provider)
    }

    override suspend fun updateBackgroundInferenceEnabled(enabled: Boolean) {
        if (shouldThrowOnUpdateBackgroundInferenceEnabled) throw RuntimeException("Simulated error")
        updateBackgroundInferenceEnabledCallCount++
        lastBackgroundInferenceEnabledValue = enabled
        _settingsFlow.value = _settingsFlow.value.copy(backgroundInferenceEnabled = enabled)
    }

    // ENC-568: presence mirrors the production single derivation — the
    // stored value counts as present only when it is a vault marker.
    override suspend fun saveTavilyApiKey(apiKey: String) {
        if (shouldThrowOnSaveTavilyApiKey) throw RuntimeException("Simulated error")
        saveTavilyApiKeyCallCount++
        lastSavedTavilyApiKey = apiKey
        val presence = byokSearchPresence(apiKey)
        _settingsFlow.value =
            _settingsFlow.value.copy(
                tavilyKeyPresent = presence.isPresent,
                tavilyVaultCredentialId = presence.vaultCredentialId,
            )
    }

    override suspend fun clearTavilyApiKey() {
        if (shouldThrowOnClearTavilyApiKey) throw RuntimeException("Simulated error")
        clearTavilyApiKeyCallCount++
        lastSavedTavilyApiKey = null
        _settingsFlow.value =
            _settingsFlow.value.copy(tavilyKeyPresent = false, tavilyVaultCredentialId = null)
    }

    override suspend fun saveExaApiKey(apiKey: String) {
        val presence = byokSearchPresence(apiKey)
        _settingsFlow.value =
            _settingsFlow.value.copy(
                exaKeyPresent = presence.isPresent,
                exaVaultCredentialId = presence.vaultCredentialId,
            )
    }

    override suspend fun clearExaApiKey() {
        _settingsFlow.value =
            _settingsFlow.value.copy(exaKeyPresent = false, exaVaultCredentialId = null)
    }

    override suspend fun updateXSearchEnabled(enabled: Boolean) {
        _settingsFlow.value = _settingsFlow.value.copy(xSearchEnabled = enabled)
    }

    override suspend fun saveXApiKey(apiKey: String) {
        val presence = byokSearchPresence(apiKey)
        _settingsFlow.value =
            _settingsFlow.value.copy(
                xApiKeyPresent = presence.isPresent,
                xVaultCredentialId = presence.vaultCredentialId,
            )
    }

    override suspend fun clearXApiKey() {
        _settingsFlow.value =
            _settingsFlow.value.copy(xApiKeyPresent = false, xVaultCredentialId = null)
    }

    override suspend fun updateShowSearchProviderSwitchAlert(show: Boolean) {
        _settingsFlow.value = _settingsFlow.value.copy(showSearchProviderSwitchAlert = show)
    }

    var onboardingCompleted: Boolean = false
        private set
    var ageConfirmed: Boolean = false
        private set

    override suspend fun updateOnboardingCompleted(completed: Boolean) {
        onboardingCompleted = completed
        _settingsFlow.value = _settingsFlow.value.copy(onboardingCompleted = completed)
    }

    override suspend fun updateAgeConfirmed(confirmed: Boolean) {
        ageConfirmed = confirmed
        _settingsFlow.value = _settingsFlow.value.copy(ageConfirmed = confirmed)
    }

    override suspend fun updateAutomaticErrorTrackingEnabled(enabled: Boolean) {
        _settingsFlow.value = _settingsFlow.value.copy(automaticErrorTrackingEnabled = enabled)
    }

    override suspend fun saveCacConfig(config: CacConfig) {
        _settingsFlow.value = _settingsFlow.value.copy(cacConfig = config)
    }

    override suspend fun clearCacConfig() {
        _settingsFlow.value = _settingsFlow.value.copy(cacConfig = CacConfig())
    }

    // Verification methods
    fun verifyUpdateThemeCalled(
        times: Int,
        theme: AppTheme? = null,
    ) {
        assertEquals(times, updateThemeCallCount)
        if (theme != null) {
            assertEquals(theme, lastThemeValue)
        }
    }

    fun verifyUpdateHapticResponseCalled(
        times: Int,
        value: Boolean? = null,
    ) {
        assertEquals(times, updateHapticResponseCallCount)
        if (value != null) {
            assertEquals(value, lastHapticResponseValue)
        }
    }

    fun verifyUpdateCustomizationEnabledCalled(
        times: Int,
        enabled: Boolean? = null,
    ) {
        assertEquals(times, updateCustomizationEnabledCallCount)
        if (enabled != null) {
            assertEquals(enabled, lastCustomizationEnabledValue)
        }
    }

    fun verifyUpdateSelectedPromptOptionCalled(
        times: Int,
        option: SystemPromptOption? = null,
    ) {
        assertEquals(times, updateSelectedPromptOptionCallCount)
        if (option != null) {
            assertEquals(option, lastPromptOptionValue)
        }
    }

    fun verifyUpdateCustomPromptTextCalled(
        times: Int,
        text: String? = null,
    ) {
        assertEquals(times, updateCustomPromptTextCallCount)
        if (text != null) {
            assertEquals(text, lastCustomPromptTextValue)
        }
    }

    fun verifyUpdateAllowMemoriesCalled(
        times: Int,
        allowed: Boolean? = null,
    ) {
        assertEquals(times, updateAllowMemoriesCallCount)
        if (allowed != null) {
            assertEquals(allowed, lastAllowMemoriesValue)
        }
    }

    fun verifyUpdateSearchEnabledCalled(
        times: Int,
        enabled: Boolean? = null,
    ) {
        assertEquals(times, updateSearchEnabledCallCount)
        if (enabled != null) {
            assertEquals(enabled, lastSearchEnabledValue)
        }
    }

    fun verifyUpdateBackgroundInferenceEnabledCalled(
        times: Int,
        enabled: Boolean? = null,
    ) {
        assertEquals(times, updateBackgroundInferenceEnabledCallCount)
        if (enabled != null) {
            assertEquals(enabled, lastBackgroundInferenceEnabledValue)
        }
    }

    fun verifySaveTavilyApiKeyCalled(
        times: Int,
        apiKey: String? = null,
    ) {
        assertEquals(times, saveTavilyApiKeyCallCount)
        if (apiKey != null) {
            assertEquals(apiKey, lastSavedTavilyApiKey)
        }
    }

    fun verifyClearTavilyApiKeyCalled(times: Int) {
        assertEquals(times, clearTavilyApiKeyCallCount)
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

    override suspend fun updateTranscriptionMode(mode: TranscriptionMode) {
        _settingsFlow.value = _settingsFlow.value.copy(transcriptionMode = mode)
    }

    override suspend fun updateDictationStyle(style: DictationStyle) {
        _settingsFlow.value = _settingsFlow.value.copy(dictationStyle = style)
    }

    private fun assertEquals(
        expected: Any?,
        actual: Any?,
    ) {
        Assertions.assertEquals(expected, actual)
    }
}
