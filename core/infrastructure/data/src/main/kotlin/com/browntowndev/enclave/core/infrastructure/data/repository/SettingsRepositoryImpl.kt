package com.browntowndev.enclave.core.infrastructure.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.sync.SearchToolSettingsSyncQueue
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.logging.NoOpLoggingPort
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.settings.AppTheme
import com.browntowndev.enclave.domain.model.settings.CacConfig
import com.browntowndev.enclave.domain.model.settings.DictationStyle
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode
import com.browntowndev.enclave.domain.model.settings.SearchProvider
import com.browntowndev.enclave.domain.model.settings.SettingsPreferenceKeys
import com.browntowndev.enclave.domain.model.settings.SystemPromptOption
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject

/**
 * Implementation of SettingsPort using DataStore.
 */
@Suppress("UnusedPrivateProperty", "UnusedParameter")
class SettingsRepositoryImpl
    @Inject
    internal constructor(
        private val dataStore: DataStore<Preferences>,
        private val apiKeyManager: ApiKeyManager,
        private val localEncryption: LocalDataEncryptionService = LocalDataEncryptionService.NoOp,
        private val loggingPort: LoggingPort = NoOpLoggingPort,
        // The queue is optional only for unit tests that don't exercise the sync path;
        // production wiring always supplies it. Mutators that change user-facing search
        // settings route through `markPendingSync` so the next pending-sync cycle picks
        // up the change.
        private val searchToolSettingsSyncQueue: SearchToolSettingsSyncQueue? = null,
    ) : SettingsPort {
        companion object {
            private val THEME_KEY = stringPreferencesKey(SettingsPreferenceKeys.THEME)
            private val HAPTIC_RESPONSE_KEY = booleanPreferencesKey("settings_haptic_response")
            private val CUSTOMIZATION_ENABLED_KEY = booleanPreferencesKey("settings_customization_enabled")
            private val SELECTED_PROMPT_OPTION_KEY = stringPreferencesKey("settings_selected_prompt_option")
            private val CUSTOM_PROMPT_TEXT_KEY = stringPreferencesKey("settings_custom_prompt_text")
            private val ALLOW_MEMORIES_KEY = booleanPreferencesKey("settings_allow_memories")
            private val SEARCH_ENABLED_KEY = booleanPreferencesKey("settings_search_enabled")
            private val SEARCH_PROVIDER_KEY = stringPreferencesKey("settings_search_provider")
            private val TAVILY_KEY_PRESENT_KEY = booleanPreferencesKey("settings_tavily_key_present")
            private val EXA_KEY_PRESENT_KEY = booleanPreferencesKey("settings_exa_key_present")
            private val X_SEARCH_ENABLED_KEY = booleanPreferencesKey("settings_x_search_enabled")
            private val X_API_KEY_PRESENT_KEY = booleanPreferencesKey("settings_x_api_key_present")
            private val SHOW_SEARCH_PROVIDER_SWITCH_ALERT_KEY = booleanPreferencesKey("settings_show_search_provider_switch_alert")
            private val BACKGROUND_INFERENCE_ENABLED_KEY = booleanPreferencesKey("settings_background_inference_enabled")
            private val TRANSCRIPTION_MODE_KEY = stringPreferencesKey("settings_transcription_mode")
            private val DICTATION_STYLE_KEY = stringPreferencesKey("settings_dictation_style")
            private val ONBOARDING_COMPLETED_KEY = booleanPreferencesKey("settings_onboarding_completed")
            private val AGE_CONFIRMED_KEY = booleanPreferencesKey("settings_age_confirmed")
            private val AUTOMATIC_ERROR_TRACKING_ENABLED_KEY =
                booleanPreferencesKey(SettingsPreferenceKeys.AUTOMATIC_ERROR_TRACKING_ENABLED)
            private val CAC_DAEMON_URL_KEY = stringPreferencesKey("settings_cac_daemon_url")
            private val CAC_DEFAULT_ENVIRONMENT_KEY = stringPreferencesKey("settings_cac_default_environment")
            private val CAC_DEFAULT_PROJECT_KEY = stringPreferencesKey("settings_cac_default_project")
            private val CAC_IDLE_STOP_THRESHOLD_MINUTES_KEY =
                intPreferencesKey("settings_cac_idle_stop_threshold_minutes")
            private val CAC_MCP_PASSWORD_PRESENT_KEY =
                booleanPreferencesKey(SettingsPreferenceKeys.CAC_MCP_PASSWORD_PRESENT)
            private const val TAG = "SettingsPort"

            private fun customPromptTextAad(): ByteArray =
                AadContext(
                    owner = "SettingsRepositoryImpl",
                    field = "settings_custom_prompt_text",
                    entityId = "singleton",
                ).toBytes()
        }

        // ENC-1162: a search alias holding the vault marker carries no device
    // key; surface its vault credential id so routing can pick the proxy
    // BYOK branch. Real keys and missing values both yield null.
    private fun searchVaultCredentialId(alias: String): String? =
        apiKeyManager.get(alias)?.let { ByokVaultCredentialMarker.vaultCredentialIdFromAlias(it) }

    override val settingsFlow: Flow<SettingsData> =
            dataStore.data
                .onEach { preferences ->
                    repairLegacySettings(preferences)
                }.map { preferences ->
                    SettingsData(
                        theme =
                            preferences[THEME_KEY]?.let { name ->
                                try {
                                    AppTheme.valueOf(name)
                                } catch (_: IllegalArgumentException) {
                                    AppTheme.SYSTEM
                                }
                            } ?: AppTheme.SYSTEM,
                        hapticResponse = preferences[HAPTIC_RESPONSE_KEY] ?: true,
                        customizationEnabled = preferences[CUSTOMIZATION_ENABLED_KEY] ?: true,
                        selectedPromptOption =
                            preferences[SELECTED_PROMPT_OPTION_KEY]?.let { name ->
                                try {
                                    SystemPromptOption.valueOf(name)
                                } catch (_: IllegalArgumentException) {
                                    SystemPromptOption.CONCISE
                                }
                            } ?: SystemPromptOption.CONCISE,
                        customPromptText =
                            preferences[CUSTOM_PROMPT_TEXT_KEY]?.let { stored ->
                                localEncryption.decryptString(stored, customPromptTextAad())
                            } ?: "",
                        allowMemories = preferences[ALLOW_MEMORIES_KEY] ?: true,
                        searchEnabled = preferences[SEARCH_ENABLED_KEY] ?: false,
                        searchProvider =
                            preferences[SEARCH_PROVIDER_KEY]?.let { name ->
                                try {
                                    SearchProvider.valueOf(name)
                                } catch (_: IllegalArgumentException) {
                                    SearchProvider.TAVILY
                                }
                            } ?: SearchProvider.TAVILY,
                        tavilyKeyPresent =
                            preferences[TAVILY_KEY_PRESENT_KEY]
                                ?: apiKeyManager.has(ApiKeyManager.TAVILY_SEARCH_ALIAS),
                        exaKeyPresent =
                            preferences[EXA_KEY_PRESENT_KEY]
                                ?: apiKeyManager.has(ApiKeyManager.EXA_SEARCH_ALIAS),
                        xSearchEnabled = preferences[X_SEARCH_ENABLED_KEY] ?: false,
                        xApiKeyPresent =
                            preferences[X_API_KEY_PRESENT_KEY]
                                ?: apiKeyManager.has(ApiKeyManager.X_SEARCH_ALIAS),
                        tavilyVaultCredentialId = searchVaultCredentialId(ApiKeyManager.TAVILY_SEARCH_ALIAS),
                        exaVaultCredentialId = searchVaultCredentialId(ApiKeyManager.EXA_SEARCH_ALIAS),
                        xVaultCredentialId = searchVaultCredentialId(ApiKeyManager.X_SEARCH_ALIAS),
                        showSearchProviderSwitchAlert = preferences[SHOW_SEARCH_PROVIDER_SWITCH_ALERT_KEY] ?: true,
                        backgroundInferenceEnabled = preferences[BACKGROUND_INFERENCE_ENABLED_KEY] ?: true,
                        onboardingCompleted = preferences[ONBOARDING_COMPLETED_KEY] ?: false,
                        ageConfirmed = preferences[AGE_CONFIRMED_KEY] ?: false,
                        automaticErrorTrackingEnabled =
                            preferences[AUTOMATIC_ERROR_TRACKING_ENABLED_KEY] ?: false,
                        cacConfig =
                            CacConfig(
                                defaultEnvironment = preferences[CAC_DEFAULT_ENVIRONMENT_KEY] ?: "",
                                defaultProject = preferences[CAC_DEFAULT_PROJECT_KEY] ?: "",
                                idleStopThresholdMinutes =
                                    preferences[CAC_IDLE_STOP_THRESHOLD_MINUTES_KEY]
                                        ?: CacConfig.DEFAULT_IDLE_STOP_THRESHOLD_MINUTES,
                            ),
                        cacPasswordPresent =
                            preferences[CAC_MCP_PASSWORD_PRESENT_KEY]
                                ?: apiKeyManager.has(ApiKeyManager.CAC_MCP_PASSWORD_ALIAS),
                        transcriptionMode =
                            preferences[TRANSCRIPTION_MODE_KEY]?.let { name ->
                                try {
                                    TranscriptionMode.valueOf(name)
                                } catch (_: IllegalArgumentException) {
                                    TranscriptionMode.LOCAL
                                }
                            } ?: TranscriptionMode.LOCAL,
                        dictationStyle =
                            preferences[DICTATION_STYLE_KEY]?.let { name ->
                                try {
                                    DictationStyle.valueOf(name)
                                } catch (_: IllegalArgumentException) {
                                    DictationStyle.RAW
                                }
                            } ?: DictationStyle.RAW,
                    )
                }

        override suspend fun updateTheme(theme: AppTheme) {
            dataStore.edit { preferences ->
                preferences[THEME_KEY] = theme.name
            }
        }

        override suspend fun updateHapticResponse(value: Boolean) {
            dataStore.edit { preferences ->
                preferences[HAPTIC_RESPONSE_KEY] = value
            }
        }

        override suspend fun updateCustomizationEnabled(enabled: Boolean) {
            dataStore.edit { preferences ->
                preferences[CUSTOMIZATION_ENABLED_KEY] = enabled
            }
        }

        override suspend fun updateSelectedPromptOption(option: SystemPromptOption) {
            dataStore.edit { preferences ->
                preferences[SELECTED_PROMPT_OPTION_KEY] = option.name
            }
        }

        override suspend fun updateCustomPromptText(text: String) {
            dataStore.edit { preferences ->
                preferences[CUSTOM_PROMPT_TEXT_KEY] = localEncryption.encryptString(text, customPromptTextAad())
            }
        }

        /**
         * One read-path repair pass: re-encrypt a legacy plaintext prompt
         * and drop a stored daemon URL from older installs (ENC-1032).
         * Both writes share a single DataStore transaction.
         */
        private suspend fun repairLegacySettings(preferences: Preferences) {
            val storedPrompt = preferences[CUSTOM_PROMPT_TEXT_KEY]
            val repairedPrompt = repairedCustomPromptText(storedPrompt)
            val clearDaemonUrl = preferences.contains(CAC_DAEMON_URL_KEY)
            if (repairedPrompt == null && !clearDaemonUrl) return
            dataStore.edit { mutable ->
                if (repairedPrompt != null) {
                    mutable[CUSTOM_PROMPT_TEXT_KEY] = repairedPrompt
                }
                if (clearDaemonUrl) {
                    mutable.remove(CAC_DAEMON_URL_KEY)
                }
            }
            if (repairedPrompt != null) {
                loggingPort.warning(
                    TAG,
                    "Sensitive persistence self-heal owner=SettingsRepositoryImpl field=customPromptText action=REPAIRED",
                )
            }
        }

        private fun repairedCustomPromptText(stored: String?): String? {
            if (stored.isNullOrEmpty() || localEncryption.isEncrypted(stored)) return null
            if (!localEncryption.isUnlocked()) {
                loggingPort.warning(
                    TAG,
                    "Sensitive persistence self-heal owner=SettingsRepositoryImpl field=customPromptText action=DEFERRED_LOCKED",
                )
                return null
            }
            val encrypted = localEncryption.encryptString(stored, customPromptTextAad())
            return encrypted.takeIf { it != stored }
        }

        override suspend fun updateAllowMemories(allowed: Boolean) {
            dataStore.edit { preferences ->
                preferences[ALLOW_MEMORIES_KEY] = allowed
            }
        }

        override suspend fun updateSearchEnabled(enabled: Boolean) {
            dataStore.edit { preferences ->
                preferences[SEARCH_ENABLED_KEY] = enabled
            }
            // Mark the search-tool-settings doc pending for the next pending sync
            // cycle. The queue is a boolean flag, so calling this twice (combined
            // onSaveSearchSkillSettings path) is idempotent.
            searchToolSettingsSyncQueue?.markPendingSync()
        }

        override suspend fun updateSearchProvider(provider: SearchProvider) {
            dataStore.edit { preferences ->
                preferences[SEARCH_PROVIDER_KEY] = provider.name
            }
            searchToolSettingsSyncQueue?.markPendingSync()
        }

        override suspend fun saveTavilyApiKey(apiKey: String) {
            val normalizedKey = apiKey.trim()
            apiKeyManager.save(ApiKeyManager.TAVILY_SEARCH_ALIAS, normalizedKey)
            dataStore.edit { preferences ->
                preferences[TAVILY_KEY_PRESENT_KEY] = normalizedKey.isNotBlank()
            }
        }

        override suspend fun clearTavilyApiKey() {
            apiKeyManager.delete(ApiKeyManager.TAVILY_SEARCH_ALIAS)
            dataStore.edit { preferences ->
                preferences[TAVILY_KEY_PRESENT_KEY] = false
            }
        }

        override suspend fun saveExaApiKey(apiKey: String) {
            val normalizedKey = apiKey.trim()
            apiKeyManager.save(ApiKeyManager.EXA_SEARCH_ALIAS, normalizedKey)
            dataStore.edit { preferences ->
                preferences[EXA_KEY_PRESENT_KEY] = normalizedKey.isNotBlank()
            }
        }

        override suspend fun clearExaApiKey() {
            apiKeyManager.delete(ApiKeyManager.EXA_SEARCH_ALIAS)
            dataStore.edit { preferences ->
                preferences[EXA_KEY_PRESENT_KEY] = false
            }
        }

        override suspend fun updateXSearchEnabled(enabled: Boolean) {
            dataStore.edit { preferences ->
                preferences[X_SEARCH_ENABLED_KEY] = enabled
            }
            searchToolSettingsSyncQueue?.markPendingSync()
        }

        override suspend fun saveXApiKey(apiKey: String) {
            val normalizedKey = apiKey.trim()
            apiKeyManager.save(ApiKeyManager.X_SEARCH_ALIAS, normalizedKey)
            dataStore.edit { preferences ->
                preferences[X_API_KEY_PRESENT_KEY] = normalizedKey.isNotBlank()
            }
        }

        override suspend fun clearXApiKey() {
            apiKeyManager.delete(ApiKeyManager.X_SEARCH_ALIAS)
            dataStore.edit { preferences ->
                preferences[X_API_KEY_PRESENT_KEY] = false
            }
        }

        override suspend fun updateShowSearchProviderSwitchAlert(show: Boolean) {
            dataStore.edit { preferences ->
                preferences[SHOW_SEARCH_PROVIDER_SWITCH_ALERT_KEY] = show
            }
        }

        override suspend fun updateBackgroundInferenceEnabled(enabled: Boolean) {
            dataStore.edit { preferences ->
                preferences[BACKGROUND_INFERENCE_ENABLED_KEY] = enabled
            }
        }

        override suspend fun updateOnboardingCompleted(completed: Boolean) {
            dataStore.edit { preferences ->
                preferences[ONBOARDING_COMPLETED_KEY] = completed
            }
        }

        override suspend fun updateAgeConfirmed(confirmed: Boolean) {
            dataStore.edit { preferences ->
                preferences[AGE_CONFIRMED_KEY] = confirmed
            }
        }

        override suspend fun updateAutomaticErrorTrackingEnabled(enabled: Boolean) {
            dataStore.edit { preferences ->
                preferences[AUTOMATIC_ERROR_TRACKING_ENABLED_KEY] = enabled
            }
        }

        override suspend fun saveCacConfig(config: CacConfig) {
            dataStore.edit { preferences ->
                preferences.remove(CAC_DAEMON_URL_KEY)
                preferences[CAC_DEFAULT_ENVIRONMENT_KEY] = config.defaultEnvironment.trim()
                preferences[CAC_DEFAULT_PROJECT_KEY] = config.defaultProject.trim()
                preferences[CAC_IDLE_STOP_THRESHOLD_MINUTES_KEY] = config.idleStopThresholdMinutes
            }
        }

        override suspend fun updateTranscriptionMode(mode: TranscriptionMode) {
            dataStore.edit { preferences ->
                preferences[TRANSCRIPTION_MODE_KEY] = mode.name
            }
        }

        override suspend fun updateDictationStyle(style: DictationStyle) {
            dataStore.edit { preferences ->
                preferences[DICTATION_STYLE_KEY] = style.name
            }
        }

        override suspend fun clearCacConfig() {
            dataStore.edit { preferences ->
                preferences.remove(CAC_DAEMON_URL_KEY)
                preferences.remove(CAC_DEFAULT_ENVIRONMENT_KEY)
                preferences.remove(CAC_DEFAULT_PROJECT_KEY)
                preferences.remove(CAC_IDLE_STOP_THRESHOLD_MINUTES_KEY)
            }
        }

        // Internal seam invoked by `SearchToolSettingsSyncHandler.upsertLocal` to
        // write a remote snapshot into the local DataStore without re-enqueuing a
        // pending upload. Honors the local-pending-edit-wins policy: if the local
        // queue has an edit in flight (either pending or claimed) and the caller
        // did not request an overwrite, the remote snapshot is dropped to avoid
        // clobbering the newer local edit. The `hasInFlightLocalEdit` check covers
        // both the pre-claim (PENDING set) and in-flight (CLAIMED_AT set) states so
        // a stale remote echo arriving after `claimPending` still loses to the
        // newer local edit.
        internal suspend fun applyRemoteSearchToolSettings(
            record: SearchToolSettingsRecord,
            overwrite: Boolean,
        ) {
            if (!overwrite && searchToolSettingsSyncQueue?.hasInFlightLocalEdit() == true) return
            dataStore.edit { preferences ->
                preferences[SEARCH_ENABLED_KEY] = record.searchEnabled
                preferences[X_SEARCH_ENABLED_KEY] = record.xSearchEnabled
                preferences[SEARCH_PROVIDER_KEY] = record.searchProvider.name
            }
        }
    }
