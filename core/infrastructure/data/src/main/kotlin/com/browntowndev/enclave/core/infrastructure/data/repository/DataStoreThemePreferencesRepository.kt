package com.browntowndev.enclave.core.infrastructure.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.application.port.repository.ThemePreferencesPort
import com.browntowndev.enclave.domain.model.settings.SettingsPreferenceKeys
import com.browntowndev.enclave.domain.theme.ColorMode
import com.browntowndev.enclave.domain.theme.ThemeFamily
import com.browntowndev.enclave.domain.theme.ThemePreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * DataStore-backed [ThemePreferencesPort] over the shared settings store (ENC-7).
 * When no explicit color mode is stored yet, the legacy `settings_theme` value
 * (AppTheme) is honoured as a migration fallback so existing users keep their mode.
 * When no family is stored yet (fresh install), the family falls back to
 * [ThemePreferences]' default (Tonal, ENC-430); a stored family always wins,
 * so existing installs keep their persisted choice untouched.
 */
class DataStoreThemePreferencesRepository
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
    ) : ThemePreferencesPort {
        override fun observe(): Flow<ThemePreferences> =
            dataStore.data.map { prefs ->
                ThemePreferences(
                    family =
                        prefs[FAMILY_KEY]?.let { runCatching { ThemeFamily.valueOf(it) }.getOrNull() }
                            ?: ThemePreferences().family,
                    colorMode =
                        prefs[COLOR_MODE_KEY]?.let { runCatching { ColorMode.valueOf(it) }.getOrNull() }
                            ?: legacyColorMode(prefs[LEGACY_THEME_KEY]),
                )
            }

        override suspend fun setFamily(family: ThemeFamily) {
            dataStore.edit { it[FAMILY_KEY] = family.name }
        }

        override suspend fun setColorMode(colorMode: ColorMode) {
            dataStore.edit { it[COLOR_MODE_KEY] = colorMode.name }
        }

        private fun legacyColorMode(legacy: String?): ColorMode =
            when (legacy) {
                "DARK" -> ColorMode.Dark
                "LIGHT" -> ColorMode.Light
                else -> ColorMode.System
            }

        private companion object {
            val FAMILY_KEY = stringPreferencesKey("theme_family")
            val COLOR_MODE_KEY = stringPreferencesKey("theme_color_mode")
            val LEGACY_THEME_KEY = stringPreferencesKey(SettingsPreferenceKeys.THEME)
        }
    }
