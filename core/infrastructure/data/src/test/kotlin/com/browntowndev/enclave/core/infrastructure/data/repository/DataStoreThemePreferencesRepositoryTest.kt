package com.browntowndev.enclave.core.infrastructure.data.repository

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.domain.theme.ColorMode
import com.browntowndev.enclave.domain.theme.ThemeFamily
import com.browntowndev.enclave.domain.theme.ThemePreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class DataStoreThemePreferencesRepositoryTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun defaultsAreTonalSystem_andWritesPersist() =
        runTest {
            // ENC-430: a fresh install (nothing stored) defaults to Tonal.
            val repo = createRepository()
            assertEquals(ThemePreferences(), repo.observe().first())
            assertEquals(ThemeFamily.Tonal, repo.observe().first().family)
            assertEquals(ColorMode.System, repo.observe().first().colorMode)

            repo.setFamily(ThemeFamily.NeoBrutalist)
            repo.setColorMode(ColorMode.Dark)

            assertEquals(
                ThemePreferences(ThemeFamily.NeoBrutalist, ColorMode.Dark),
                repo.observe().first(),
            )
        }

    @Test
    fun storedFamilyIsPreservedOnExistingInstalls() =
        runTest {
            // ENC-430: existing installs keep their persisted choice; the Tonal
            // default only applies when no family was ever stored.
            val store = createStore("stored")
            store.edit { it[stringPreferencesKey("theme_family")] = ThemeFamily.NeoBrutalist.name }
            val repo = DataStoreThemePreferencesRepository(store)

            assertEquals(ThemeFamily.NeoBrutalist, repo.observe().first().family)
        }

    @Test
    fun legacySettingsThemeIsHonouredWhenNoColorModeStored() =
        runTest {
            val repo = createRepository()
            // Recreate over a store that only carries the legacy AppTheme key.
            val store = createStore("legacy")
            store.edit { it[stringPreferencesKey("settings_theme")] = "DARK" }
            val legacyRepo = DataStoreThemePreferencesRepository(store)

            assertEquals(ColorMode.Dark, legacyRepo.observe().first().colorMode)
            assertEquals(ThemeFamily.Tonal, repo.observe().first().family)
        }

    private fun createRepository() = DataStoreThemePreferencesRepository(createStore("theme"))

    private fun createStore(name: String) =
        PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.Unconfined),
            produceFile = { tempDir.resolve("$name.preferences_pb").toFile() },
        )
}
