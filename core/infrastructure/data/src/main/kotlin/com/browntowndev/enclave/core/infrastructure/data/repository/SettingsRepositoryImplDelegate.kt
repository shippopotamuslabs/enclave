package com.browntowndev.enclave.core.infrastructure.data.repository
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.logging.LoggingPort

internal val CUSTOM_PROMPT_TEXT_KEY = stringPreferencesKey("settings_custom_prompt_text")

internal val CAC_DAEMON_URL_KEY = stringPreferencesKey("settings_cac_daemon_url")

internal const val SETTINGS_REPOSITORY_TAG = "SettingsPort"

internal fun customPromptTextAad(): ByteArray =
    AadContext(
        owner = "SettingsRepositoryImpl",
        field = "settings_custom_prompt_text",
        entityId = "singleton",
    ).toBytes()

internal class SettingsRepositoryImplDelegate(
    private val dataStore: DataStore<Preferences>,
    private val localEncryption: LocalDataEncryptionService,
    private val loggingPort: LoggingPort,
) {
    /**
     * One read-path repair pass: re-encrypt a legacy plaintext prompt
     * and drop a stored daemon URL from older installs (ENC-1032).
     * Both writes share a single DataStore transaction.
     */
    suspend fun repairLegacySettings(preferences: Preferences) {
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
                SETTINGS_REPOSITORY_TAG,
                "Sensitive persistence self-heal owner=SettingsRepositoryImpl field=customPromptText action=REPAIRED",
            )
        }
    }

    fun repairedCustomPromptText(stored: String?): String? {
        if (stored.isNullOrEmpty() || localEncryption.isEncrypted(stored)) return null
        if (!localEncryption.isUnlocked()) {
            loggingPort.warning(
                SETTINGS_REPOSITORY_TAG,
                "Sensitive persistence self-heal owner=SettingsRepositoryImpl field=customPromptText action=DEFERRED_LOCKED",
            )
            return null
        }
        val encrypted = localEncryption.encryptString(stored, customPromptTextAad())
        return encrypted.takeIf { it != stored }
    }
}
