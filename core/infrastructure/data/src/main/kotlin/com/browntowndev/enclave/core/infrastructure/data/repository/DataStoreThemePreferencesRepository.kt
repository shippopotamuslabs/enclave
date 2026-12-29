package com.browntowndev.enclave.core.infrastructure.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.application.port.repository.ThemePreferencesPort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.settings.SettingsPreferenceKeys
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.model.telemetry.TelemetryEventId
import com.browntowndev.enclave.domain.theme.ColorMode
import com.browntowndev.enclave.domain.theme.ThemePreferences
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject

/**
 * DataStore-backed [ThemePreferencesPort] over the shared settings store (ENC-7).
 * When no explicit color mode is stored yet, the legacy `settings_theme` value
 * (AppTheme) is honoured as a migration fallback so existing users keep their mode.
 *
 * Theme family (ENC-1050, ENC-1032 phase 1): the family was deleted — only the
 * Tonal spec remains, so no family value is read at runtime. A one-time
 * migration runs on the first observation: a stored `theme_family` value of
 * `Tonal` is deleted silently; any other stored (legacy non-Tonal) value
 * logs a local warning, emits a bounded [OperationOutcome] via [Telemetry]
 * (recoverable preference corruption — never CrashBoundary in data, ENC-1288),
 * deletes the key, and falls back to Tonal at the stored color mode. An absent
 * value migrates silently. Nothing writes `theme_family` any more.
 */
class DataStoreThemePreferencesRepository
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
        private val loggingPort: LoggingPort,
        private val telemetry: Telemetry,
        private val clock: Clock,
    ) : ThemePreferencesPort {
        override fun observe(): Flow<ThemePreferences> =
            flow {
                migrateLegacyFamily(dataStore.data.first()[FAMILY_KEY])
                emitAll(
                    dataStore.data.map { prefs ->
                        ThemePreferences(
                            colorMode =
                                prefs[COLOR_MODE_KEY]?.let { runCatching { ColorMode.valueOf(it) }.getOrNull() }
                                    ?: legacyColorMode(prefs[LEGACY_THEME_KEY]),
                        )
                    },
                )
            }

        override suspend fun setColorMode(colorMode: ColorMode) {
            dataStore.edit { it[COLOR_MODE_KEY] = colorMode.name }
        }

        private suspend fun migrateLegacyFamily(storedFamily: String?) {
            if (storedFamily == null) return
            if (storedFamily != LEGACY_TONAL_FAMILY) {
                val failure =
                    IllegalStateException("Stored theme_family value '$storedFamily' is not supported")
                loggingPort.warning(TAG, failure.message.orEmpty(), failure)
                suspendRunCatching {
                    telemetry.emit(
                        OperationOutcome(
                            eventId = TelemetryEventId(UUID.randomUUID().toString()),
                            timestampMs = clock.currentTimeMillis(),
                            operationName = OperationName(MIGRATE_LEGACY_FAMILY_OPERATION),
                            outcome = OperationOutcomeKind.FAILURE,
                            errorType = OperationErrorType.UNEXPECTED_FAILURE,
                            isTerminal = false,
                        ),
                    )
                }.onFailure { emitFailure ->
                    loggingPort.warning(
                        TAG,
                        "Failed to emit theme family migration outcome: ${emitFailure::class.simpleName}",
                    )
                }
            }
            dataStore.edit { it.remove(FAMILY_KEY) }
        }

        private fun legacyColorMode(legacy: String?): ColorMode =
            when (legacy) {
                "DARK" -> ColorMode.Dark
                "LIGHT" -> ColorMode.Light
                else -> ColorMode.System
            }

        private companion object {
            const val TAG = "DataStoreThemePreferences"
            const val MIGRATE_LEGACY_FAMILY_OPERATION = "theme.family.migrate"
            const val LEGACY_TONAL_FAMILY = "Tonal"
            val FAMILY_KEY = stringPreferencesKey("theme_family")
            val COLOR_MODE_KEY = stringPreferencesKey("theme_color_mode")
            val LEGACY_THEME_KEY = stringPreferencesKey(SettingsPreferenceKeys.THEME)
        }
    }
